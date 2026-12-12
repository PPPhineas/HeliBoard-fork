// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.graphics.*
import android.view.*
import android.widget.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import kotlinx.coroutines.*
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private class InkPoint(var x: Float, var y: Float, val time: Long)

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

internal class HandwritingPad(
    private val ime: LatinIME, private val strip: SuggestionStripView,
    private val resize: (Boolean) -> Unit, private val back: () -> Unit
) : LinearLayout(ime) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recognition: Job? = null
    private val strokes = mutableListOf<List<InkPoint>>()
    private val current = mutableListOf<InkPoint>()
    private var recognizer: DigitalInkRecognizer? = null
    private var preparation: Job? = null
    private var modelMessage = 0
    private var full = false
    private var overlay: PopupWindow? = null
    private var candidates = emptyList<String>()
    private val surface = FrameLayout(context)
    private val punctuation = LinearLayout(context)
    private lateinit var sizeKey: ImageButton
    private val colors = Settings.getValues().mColors
    private val zh = resources.configuration.locale.language == "zh"
    private fun dp(n: Int) = (resources.displayMetrics.density*n + .5f).toInt()
    private val pad = object : View(context) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.get(ColorType.KEY_TEXT)
            strokeWidth = dp(3).toFloat()
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            if (minOf(w, h, oldw, oldh) <= 0 || strokes.isEmpty()) return
            val scale = minOf(w.toFloat() / oldw, h.toFloat() / oldh)
            for (line in strokes) for (point in line) {
                point.x = (point.x - oldw / 2f) * scale + w / 2f
                point.y = (point.y - oldh / 2f) * scale + h / 2f
            }
        }
        override fun onDraw(canvas: Canvas) {
            if (!full && strokes.isEmpty() && current.isEmpty()) {
                val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.get(ColorType.KEY_TEXT)
                    alpha = 150
                    textSize = 16 * resources.displayMetrics.scaledDensity
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(if (zh) "在这里手写输入文字！" else "Write here", width / 2f,
                    height / 2f - (label.ascent() + label.descent()) / 2, label)
            }
            for (line in strokes + listOf(current)) {
                if (line.isEmpty()) continue
                path.reset()
                path.moveTo(line.first().x, line.first().y)
                for (p in line) path.lineTo(p.x, p.y)
                canvas.drawPath(path, ink)
                if (line.size == 1) canvas.drawPoint(line.first().x, line.first().y, ink)
            }
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    recognition?.cancel()
                    current.clear()
                    if (candidates.isNotEmpty()) { candidates = emptyList(); paintStrip() }
                }
                MotionEvent.ACTION_CANCEL -> { current.clear(); refresh(); invalidate(); return true }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
                else -> return true
            }
            for (i in 0 until event.historySize) current.add(InkPoint(event.getHistoricalX(i), event.getHistoricalY(i), event.getHistoricalEventTime(i)))
            current.add(InkPoint(event.x, event.y, event.eventTime))
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                strokes.add(current.toList())
                current.clear()
                refresh()
            }
            invalidate()
            return true
        }
    }
    init {
        orientation = VERTICAL
        pad.contentDescription = if (zh) "中文手写区" else "Chinese handwriting area"
        surface.addView(pad, -1, -1)
        addView(surface, LayoutParams(-1, 0, 1f))
        for (symbol in listOf("'", "?", "!", ",", "。", "@", ":", ";")) {
            punctuation.key(symbol, 1f, ColorType.KEY_BACKGROUND) { commitPending(); ime.onTextInput(symbol) }
        }
        punctuation.visibility = GONE
        addView(punctuation, -1, dp(52))
        val keys = LinearLayout(context)
        keys.key("?123", 1.15f, ColorType.FUNCTIONAL_KEY_BACKGROUND, pill = true) { commitPending(); back(); send(KeyCode.SYMBOL) }
        keys.icon(R.drawable.ic_handwriting_emoji, if (zh) "表情" else "Emoji", 1f) { commitPending(); back(); send(KeyCode.EMOJI) }
        keys.key(if (zh) "手写" else "Handwriting", 2.8f, ColorType.KEY_BACKGROUND) {
            if (!commitPending()) send(32)
        }.setOnLongClickListener { back(); true }
        sizeKey = keys.icon(R.drawable.ic_handwriting_expand, "", .85f, ColorType.KEY_BACKGROUND) { toggleSize() }
        updateSizeIcon()
        keys.icon(R.drawable.sym_keyboard_delete_rounded, if (zh) "退格" else "Delete", 1f) {
            if (strokes.isEmpty()) send(KeyCode.DELETE)
            else { strokes.removeAt(strokes.lastIndex); refresh(); pad.invalidate() }
        }.setOnLongClickListener { clearInk(); true }
        keys.icon(R.drawable.ic_handwriting_enter, if (zh) "回车" else "Enter", 1.15f,
            ColorType.FUNCTIONAL_KEY_BACKGROUND, true) { if (!commitPending()) send(10) }
        addView(keys, -1, dp(52))
        paintStrip()
    }

    private fun send(code: Int) = ime.onCodeInput(code, -1, -1, false)
    private fun LinearLayout.addKey(view: View, weight: Float, color: ColorType, pill: Boolean, click: () -> Unit) {
        view.background = GradientDrawable().apply {
            cornerRadius = dp(if (pill) 40 else 6).toFloat()
            setColor(this@HandwritingPad.colors.get(color))
        }
        view.isFocusable = true
        view.setOnClickListener { click() }
        addView(view, LayoutParams(0, -1, weight).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
    }
    private fun LinearLayout.key(label: String, weight: Float, color: ColorType, pill: Boolean = false,
                                 click: () -> Unit) = TextView(context).also {
        it.text = label
        it.textSize = 17f
        it.gravity = Gravity.CENTER
        it.setTextColor(colors.get(ColorType.KEY_TEXT))
        addKey(it, weight, color, pill, click)
    }
    private fun LinearLayout.icon(resource: Int, label: String, weight: Float,
                                  color: ColorType = ColorType.FUNCTIONAL_KEY_BACKGROUND,
                                  pill: Boolean = false, click: () -> Unit) = ImageButton(context).also {
        it.contentDescription = label
        it.setImageResource(resource)
        it.setColorFilter(colors.get(ColorType.KEY_TEXT))
        it.scaleType = ImageView.ScaleType.CENTER
        addKey(it, weight, color, pill, click)
    }

    private fun updateSizeIcon() {
        sizeKey.setImageResource(if (full) R.drawable.ic_handwriting_collapse else R.drawable.ic_handwriting_expand)
        sizeKey.contentDescription = if (full) context.getString(R.string.handwriting_half) else context.getString(R.string.handwriting_full)
    }

    private fun toggleSize() {
        full = !full
        strip.closeCandidatePanel()
        resize(full)
        punctuation.visibility = if (full) VISIBLE else GONE
        surface.visibility = if (full) GONE else VISIBLE
        updateSizeIcon()
        (pad.parent as? ViewGroup)?.removeView(pad)
        if (full) {
            // The IME only reserves the toolbar and two key rows. Ink is drawn over the editor.
            viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    viewTreeObserver.removeOnGlobalLayoutListener(this)
                    if (!full || !isShown) return
                    val pos = IntArray(2)
                    strip.getLocationOnScreen(pos)
                    val frame = Rect()
                    strip.getWindowVisibleDisplayFrame(frame)
                    val top = frame.top + dp(48)
                    val area = FrameLayout(context).apply {
                        setBackgroundColor(0x18000000)
                        addView(pad, -1, -1)
                    }
                    val height = (pos[1] - top).coerceAtLeast(1)
                    overlay = PopupWindow(area, strip.width, height, false).apply {
                        setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                        isClippingEnabled = false
                        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
                        if (android.os.Build.VERSION.SDK_INT >= 29) setIsLaidOutInScreen(true)
                        showAtLocation(strip, Gravity.TOP or Gravity.LEFT, pos[0], top)
                    }
                }
            })
        } else {
            overlay?.dismiss()
            overlay = null
            surface.addView(pad, -1, -1)
        }
        pad.invalidate()
    }

    private fun commitPending(): Boolean {
        val word = candidates.firstOrNull() ?: return strokes.isNotEmpty()
        insert(word)
        return true
    }
    private fun insert(word: String) {
        ime.onTextInput(word)
        clearInk()
    }
    private fun paintStrip() {
        if (modelMessage != 0) {
            val status = TextView(context).apply {
                setText(modelMessage)
                gravity = Gravity.CENTER
                setTextColor(colors.get(ColorType.KEY_TEXT))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                if (modelMessage == R.string.handwriting_download_failed || modelMessage == R.string.handwriting_recognition_failed)
                    setOnClickListener { prepareModel() }
            }
            strip.setExternalSuggestionView(status, false)
            strip.setToolbarVisibility(false)
        } else if (candidates.isEmpty()) {
            ime.setNeutralSuggestionStrip()
            strip.setToolbarVisibility(true)
        } else {
            val options = candidates
            strip.setCandidateList(options) { insert(options[it]) }
        }
    }
    private fun clearInk() { strokes.clear(); pad.invalidate(); refresh() }
    private fun refresh() {
        recognition?.cancel()
        candidates = emptyList()
        paintStrip()
        val client = recognizer ?: return
        if (strokes.isEmpty() || current.isNotEmpty()) return
        recognition = scope.launch {
            delay(100)
            val ink = Ink.builder()
            for (line in strokes) {
                val stroke = Ink.Stroke.builder()
                for (p in line) stroke.addPoint(Ink.Point.create(p.x, p.y, p.time))
                ink.addStroke(stroke.build())
            }
            try {
                candidates = client.recognize(ink.build()).awaitResult().candidates
                    .map { it.text }.filter { it.isNotBlank() }.distinct()
                modelMessage = 0
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                modelMessage = R.string.handwriting_recognition_failed
            }
            paintStrip()
        }
    }

    private fun prepareModel() {
        preparation?.cancel()
        recognition?.cancel()
        preparation = scope.launch {
            try {
                val model = DigitalInkRecognitionModel.builder(DigitalInkRecognitionModelIdentifier.ZH_HANI_CN).build()
                val manager = RemoteModelManager.getInstance()
                if (!manager.isModelDownloaded(model).awaitResult()) {
                    modelMessage = R.string.handwriting_downloading
                    paintStrip()
                    manager.download(model, DownloadConditions.Builder().build()).awaitResult()
                }
                if (recognizer == null)
                    recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
                modelMessage = 0
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                modelMessage = R.string.handwriting_download_failed
                paintStrip()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prepareModel()
    }

    override fun onDetachedFromWindow() {
        overlay?.dismiss()
        overlay = null
        scope.coroutineContext.cancelChildren()
        recognizer?.close()
        recognizer = null
        super.onDetachedFromWindow()
    }
}
