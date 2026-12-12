// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.dpToPx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

class VoiceDictation(private val ime: LatinIME) {
    private class Session {
        val stopped = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val connection = AtomicReference<HttpsURLConnection?>()
        val released = kotlinx.coroutines.CompletableDeferred<Unit>()
        var heldPanel: HeldVoicePanel? = null
        var job: Job? = null
        fun stop() {
            stopped.set(true)
            released.complete(Unit)
        }
        var popup: PopupWindow? = null
    }
    private var current: Session? = null

    private var undoPopup: PopupWindow? = null
    private val keyboardPosition = IntArray(2)

    fun dismissUndo() { undoPopup?.dismiss() }

    fun cancel() {
        dismissUndo()
        val session = current ?: return
        current = null
        session.cancelled.set(true)
        session.job?.cancel()
        session.connection.getAndSet(null)?.let { connection ->
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { connection.disconnect() })
        }
        session.popup?.dismiss()
    }

    fun onHeldPointer(x: Int, y: Int, released: Boolean) {
        val session = current ?: return
        val panel = session.heldPanel ?: return
        val keyboard = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView ?: return
        keyboard.getLocationOnScreen(keyboardPosition)
        val discard = panel.track(x + keyboardPosition[0], y + keyboardPosition[1])
        if (released) {
            if (discard) cancel() else session.stop()
        }
    }

    @JvmOverloads fun start(anchor: View?, held: Boolean = false) {
        undoPopup?.dismiss()
        current?.let { it.stop(); return }
        if (anchor == null || !anchor.isAttachedToWindow) return
        if (android.os.Build.VERSION.SDK_INT >= 24 && ime.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked != true) {
            toast(R.string.asr_key_error)
            return
        }
        val target = ime.currentInputConnection ?: return
        val key = runCatching { VoiceKey.read(ime) }.getOrDefault("")
        if (key.isEmpty() || ContextCompat.checkSelfPermission(ime, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VoiceSetupActivity.open(ime)
            return
        }
        val session = Session()
        current = session
        val status = TextView(ime).apply {
            setText(if (held) R.string.voice_hold_listening else R.string.asr_listening)
            textSize = 16f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val finish = Button(ime, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.asr_finish)
            setOnClickListener { session.stop(); isEnabled = false }
        }
        val dismiss = Button(ime, null, android.R.attr.borderlessButtonStyle).apply {
            setText(android.R.string.cancel)
            setOnClickListener { cancel() }
        }
        val dark = ime.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val ink = if (dark) Color.WHITE else Color.rgb(32, 33, 36)
        val surface = if (dark) Color.rgb(48, 49, 52) else Color.rgb(235, 240, 251)
        val dp = ime.resources.displayMetrics.density
        val row = LinearLayout(ime).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            background = GradientDrawable().apply { setColor(surface); cornerRadius = 16 * dp }
            status.setTextColor(ink); finish.setTextColor(ink); dismiss.setTextColor(ink)
            addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(dismiss)
            if (!held) addView(finish)
        }
        val keyboard = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView
        val height = keyboard?.keyboard?.takeIf { held }?.let { keyboard.paddingTop + it.mKeyAreaBottom }
            ?: ViewGroup.LayoutParams.WRAP_CONTENT
        val holder = FrameLayout(ime)
        if (held) {
            val panel = HeldVoicePanel(ime, ::cancel, session::stop)
            session.heldPanel = panel
            holder.addView(panel, FrameLayout.LayoutParams(-1, -1))
        } else holder.addView(row)
        session.popup = PopupWindow(holder, anchor.width, height, false).apply {
            isTouchable = !held
            isOutsideTouchable = false
            setOnDismissListener { if (current === session) cancel() }
            showAsDropDown(anchor, 0, if (held) 0 else -anchor.height)
        }
        var showingError = false
        fun showError(message: Int) {
            if (current !== session) return
            showingError = true
            session.heldPanel = null
            if (row.parent == null) {
                holder.removeAllViews()
                holder.addView(row)
            }
            status.setText(message)
            finish.visibility = View.GONE
            dismiss.visibility = View.VISIBLE
            dismiss.setText(android.R.string.ok)
            session.popup?.isTouchable = true
            session.popup?.update(anchor.width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        session.job = CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val pcm = withContext(Dispatchers.IO) { DeepSeekAsr.record(session.stopped::get) }
                // Reaching the recording limit must still leave the choice to discard with the user.
                if (held) session.released.await()
                if (pcm.isEmpty()) { showError(R.string.asr_empty); return@launch }
                session.heldPanel?.processing()
                session.popup?.let { it.isTouchable = true; it.update() }
                status.setText(R.string.asr_processing)
                finish.visibility = View.GONE
                val text = withContext(Dispatchers.IO) {
                    DeepSeekAsr.transcribe(key, pcm) { connection ->
                        session.connection.set(connection)
                        if (session.cancelled.get()) throw CancellationException()
                    }
                }
                if (current === session && ime.currentInputConnection === target) {
                    if (text.isEmpty()) showError(R.string.asr_empty) else {
                        val before = VoiceEdit.capture(target)
                        ime.onTextInput(text)
                        val edit = before?.afterInsert(target, text)
                        if (edit != null) showUndo(anchor, target, edit)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DeepSeekAsr.HttpError) {
                val message = when (e.status) {
                    401, 403 -> R.string.asr_invalid_key
                    402 -> R.string.asr_balance
                    429 -> R.string.asr_busy
                    else -> R.string.asr_request_failed
                }
                android.util.Log.w("DeepSeekAsr", "Transcription returned HTTP ${e.status}")
                showError(message)
            } catch (e: Exception) {
                android.util.Log.w("DeepSeekAsr", "Dictation failed (${e.javaClass.simpleName})")
                showError(if (finish.visibility == View.GONE) R.string.asr_request_failed else R.string.asr_record_failed)
            } finally {
                session.connection.set(null)
                if (current === session && !showingError) {
                    current = null
                    session.popup?.dismiss()
                }
            }
        }
    }

    @androidx.annotation.VisibleForTesting(otherwise = androidx.annotation.VisibleForTesting.PRIVATE)
    internal fun showUndo(anchor: View, target: android.view.inputmethod.InputConnection, edit: VoiceEdit) {
        if (!anchor.isAttachedToWindow) return
        val colors = Settings.getValues().mColors
        val row = FrameLayout(ime).apply { setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND)) }
        val height = if (anchor is SuggestionStripView && anchor.isShown) anchor.height else 48.dpToPx(ime.resources)
        val popup = PopupWindow(row, anchor.width, height, false)
        val button = Button(ime, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.voice_undo)
            isAllCaps = false
            setTextColor(colors.get(ColorType.ACTION_KEY_ICON))
            setPadding(20.dpToPx(resources), 0, 20.dpToPx(resources), 0)
            background = GradientDrawable().apply {
                cornerRadius = height / 2f
                setColor(colors.get(ColorType.ACTION_KEY_BACKGROUND))
            }
            setOnClickListener {
                if (ime.currentInputConnection === target) edit.undo(target)
                popup.dismiss()
            }
        }
        row.addView(button, FrameLayout.LayoutParams(-2, minOf(height, 36.dpToPx(ime.resources)), Gravity.CENTER))
        popup.setOnDismissListener { if (undoPopup === popup) undoPopup = null }
        undoPopup = popup
        popup.showAsDropDown(anchor, 0, -anchor.height)
        anchor.postDelayed({ popup.dismiss() }, 5000)
    }

    private fun toast(message: Int) = Toast.makeText(ime, message, Toast.LENGTH_LONG).show()
}
