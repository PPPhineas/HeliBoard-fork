// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.latin

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import androidx.core.view.inputmethod.InputContentInfoCompat
import helium314.keyboard.keyboard.clipboard.ScreenshotPasteSuggestions
import helium314.keyboard.keyboard.clipboard.acceptsScreenshot
import androidx.core.view.isGone
import androidx.core.view.isVisible
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.compat.ClipboardManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.isValidNumber
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.databinding.ClipboardImageSuggestionBinding
import helium314.keyboard.latin.databinding.ClipboardSuggestionBinding
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ClipboardHistoryManager(
        private val latinIME: LatinIME
) : ClipboardManager.OnPrimaryClipChangedListener {

    private lateinit var clipboardManager: ClipboardManager
    private var clipboardSuggestionView: View? = null
    private var clipboardDao: ClipboardDao? = null
    private var tempPrimaryClip = false

    private var primaryChangedAt = 0L
    private val screenshots = ScreenshotPasteSuggestions(latinIME) { latinIME.refreshClipboardPasteSuggestion() }

    fun startScreenshotSuggestions(editor: EditorInfo) = screenshots.start(editor)
    fun stopScreenshotSuggestions() {
        screenshots.stop()
        clipboardSuggestionView = null
    }

    fun onCreate() {
        clipboardManager = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.addPrimaryClipChangedListener(this)
        clipboardDao = ClipboardDao.getInstance(latinIME)
        if (latinIME.mSettings.current.mClipboardHistoryEnabled)
            fetchPrimaryClip()
    }

    fun onDestroy() {
        screenshots.stop()
        clipboardManager.removePrimaryClipChangedListener(this)
    }

    override fun onPrimaryClipChanged() {
        primaryChangedAt = System.currentTimeMillis()
        dontShowCurrentSuggestion = false
        // Make sure we read clipboard content only if history settings is set
        if (latinIME.mSettings.current.mClipboardHistoryEnabled) {
            fetchPrimaryClip()
        }
        if (clipboardSuggestionView?.isShown == true) latinIME.refreshClipboardPasteSuggestion()
    }

    // todo for later
    //  setting whether to store sensitive clip data?
    //  care about other clip items than first?
    private fun fetchPrimaryClip() {
        if (tempPrimaryClip) return // avoid updating history
        val clipData = clipboardManager.primaryClip ?: return
        if (clipData.itemCount == 0) return
        val clipItem = clipData.getItemAt(0) ?: return
        val description = clipData.description ?: return
        val timeStamp = ClipboardManagerCompat.getClipTimestamp(clipData)

        if (description.hasMimeType("text/*")) {
            val content = clipItem.coerceToText(latinIME)
            if (TextUtils.isEmpty(content)) return
            clipboardDao?.addClip(timeStamp, false, content.toString())
        } else if (maySaveFromUri(clipItem.uri, latinIME)) {
            clipboardDao?.addClipUri(timeStamp, false, clipItem.uri, description, latinIME)
        }
    }

    // fallback method because in some apps there is no supported mime type and commitContend does nothing,
    // but KeyEvent.KEYCODE_PASTE for pasting from primary clip works fine
    // (actually we do change the primary clip, but (try to) revert immediately)
    fun pasteWithoutChangingClips(content: InputContentInfoCompat) {
        Log.d(TAG, "trying fallback pasting with system clipboard")
        val primaryClip = clipboardManager.primaryClip
        val tempClip = ClipData(content.description, ClipData.Item(content.contentUri))
        tempPrimaryClip = true
        clipboardManager.setPrimaryClip(tempClip)
        latinIME.onEvent(Event.createSoftwareKeypressEvent(KeyCode.CLIPBOARD_PASTE, 0,
            Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        tempPrimaryClip = false
        if (primaryClip == null)
            return
        // we need to wait a little before switching back to the original primary clip
        // a. it can happen that we switch back before the pasting has started, in that case we only past the primary clip
        // b. if we switch while the clip is pasted, it might crash the app (tested with joplin and logseq)
        // todo: replacing the current primary clip is far from ideal, try finding a different way
        GlobalScope.launch {
            delay(500)
            try {
                clipboardManager.setPrimaryClip(primaryClip)
            } catch (e: Exception) {
                Log.i(TAG, "could not go back to old primary clip", e)
                // happens wen the clip was a file
                // try to find it in out clipboard entries
                val clip = clipboardDao?.getAll()?.firstOrNull { it.timeStamp == ClipboardManagerCompat.getClipTimestamp(primaryClip) }
                if (clip?.filename != null)
                    clipboardManager.setPrimaryClip(ClipData(
                        ClipDescription(clip.text, clip.mimeTypes?.toTypedArray()),
                        ClipData.Item(clip.getContentUri(latinIME))
                    ))
                else if (clip != null)
                    clipboardManager.setPrimaryClip(ClipData(
                        ClipDescription("", arrayOf("text/*")),
                        ClipData.Item(clip.text)
                    ))
            }
        }
    }

    fun toggleClipPinned(id: Long) {
        clipboardDao?.togglePinned(id)
    }

    fun clearHistory() {
        latinIME.prefs().edit().putLong(helium314.keyboard.keyboard.clipboard.ClipboardHistoryView.SCREENSHOTS_CLEARED_AT,
            System.currentTimeMillis()).apply()
        clipboardDao?.clearNonPinned()
        ClipboardManagerCompat.clearPrimaryClip(clipboardManager)
        dontShowCurrentSuggestion = true
        removeClipboardSuggestion()
    }

    fun canRemove(index: Int) = clipboardDao?.isPinned(index) == false

    fun removeEntry(index: Int) {
        if (canRemove(index))
            clipboardDao?.deleteClipAt(index)
    }

    fun sortHistoryEntries() {
        clipboardDao?.sort()
    }

    // We do not want to update history while user is visualizing it, so we check retention only
    // when history is about to be shown
    fun prepareClipboardHistory() = clipboardDao?.clearOldClips(true)

    fun getHistorySize() = clipboardDao?.count() ?: 0

    fun getHistoryEntry(position: Int) = clipboardDao?.getAt(position)

    fun getHistoryEntryContent(id: Long) = clipboardDao?.get(id)

    fun setHistoryChangeListener(listener: ClipboardDao.Listener?) {
        clipboardDao?.listener = listener
    }

    private fun isClipSensitive(inputType: Int): Boolean {
        ClipboardManagerCompat.getClipSensitivity(clipboardManager.primaryClip?.description)?.let { return it }
        return InputTypeUtils.isPasswordInputType(inputType)
    }

    fun getClipboardSuggestionView(editorInfo: EditorInfo?, parent: ViewGroup?): View? {
        if (!latinIME.mSettings.current.mSuggestClipboardContent || parent == null) return null
        val clipData = clipboardManager.primaryClip
        val clipItem = clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        val description = clipData?.description
        val hasImage = clipItem?.uri != null && description?.hasMimeType("image/*") == true
        val hasText = clipItem != null && description?.hasMimeType("text/*") == true &&
            (!hasImage || !clipItem.text.isNullOrEmpty() || !clipItem.htmlText.isNullOrEmpty())
        val compatibleImage = hasImage && description != null &&
            (0 until description.mimeTypeCount).any { acceptsScreenshot(editorInfo, description.getMimeType(it)) }
        val timeStamp = clipData?.let(ClipboardManagerCompat::getClipTimestamp) ?: 0L
        // Before Android 8 the system provides no timestamp. Use the last observed clipboard change for ordering.
        val orderTime = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) timeStamp else primaryChangedAt
        val screenshot = screenshots.current(editorInfo)?.takeIf { (!hasText && !compatibleImage) || it.first.modified >= orderTime }
        if (screenshot != null) {
            if (screenshots.isDismissed(screenshot.first)) return null
        } else {
            if (dontShowCurrentSuggestion || clipItem == null || (!hasText && !compatibleImage) ||
                System.currentTimeMillis() - timeStamp > RECENT_TIME_MILLIS) return null
        }
        val inflater = LayoutInflater.from(latinIME)
        if (screenshot != null || !hasText) {
            val binding = ClipboardImageSuggestionBinding.inflate(inflater, parent, false)
            val shot = screenshot?.first
            val uri = shot?.uri ?: clipItem?.uri ?: return null
            val imageType = shot?.let { ClipDescription(it.name, arrayOf(it.mime)) } ?: description ?: return null
            if (screenshot != null) binding.clipboardPreview.setImageBitmap(screenshot.second)
            else if (!binding.clipboardPreview.loadClipboardImage(uri)) return null

            val colors = latinIME.mSettings.current.mColors
            binding.clipboardPasteSuggestion.backgroundTintList = ColorStateList.valueOf(colors.get(ColorType.KEY_BACKGROUND))
            binding.clipboardPreview.backgroundTintList = ColorStateList.valueOf(colors.get(ColorType.STRIP_BACKGROUND))
            binding.clipboardImageLabel.setText(if (shot != null) R.string.clipboard_screenshot_label else R.string.clipboard_image_label)
            binding.clipboardImageLabel.setTextColor(colors.get(ColorType.KEY_TEXT))
            KeyboardTypeface.applyToTextView(binding.clipboardImageLabel)

            fun dismiss() {
                if (shot != null) screenshots.dismiss(shot) else dontShowCurrentSuggestion = true
            }
            binding.root.contentDescription = latinIME.getString(
                if (shot != null) R.string.clipboard_paste_screenshot else R.string.clipboard_paste_image)
            binding.root.setOnClickListener {
                if (shot != null && screenshots.current(latinIME.currentInputEditorInfo)?.first != shot) return@setOnClickListener
                dismiss()
                latinIME.mKeyboardActionListener.onContent(InputContentInfoCompat(uri, imageType, null))
                finishPaste(it)
            }
            binding.root.setOnLongClickListener {
                dismiss()
                removeClipboardSuggestion()
                true
            }
            clipboardSuggestionView = binding.root
            return binding.root
        }

        val inputType = editorInfo?.inputType ?: InputType.TYPE_NULL
        val content = clipItem?.coerceToText(latinIME)
        if (content.isNullOrEmpty() || (InputTypeUtils.isNumberInputType(inputType) && !content.isValidNumber())) return null
        val binding = ClipboardSuggestionBinding.inflate(inflater, parent, false)
        val textView = binding.clipboardSuggestionText
        val clipIcon = KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.PASTE.name.lowercase())
        textView.setCompoundDrawablesRelativeWithIntrinsicBounds(clipIcon, null, null, null)
        KeyboardTypeface.applyToTextView(textView)
        textView.text = if (isClipSensitive(inputType)) "*".repeat(content.length.coerceAtMost(200)) else content
        val onClickListener = View.OnClickListener {
            dontShowCurrentSuggestion = true
            latinIME.onTextInput(content.toString())
            finishPaste(it)
        }
        textView.setOnClickListener(onClickListener)
        if (hasImage) {
            if (InputTypeUtils.isNumberInputType(inputType)) return null
            val imageView = binding.clipboardSuggestionImage
            imageView.isVisible = true
            if (!imageView.loadClipboardImage(clipItem?.uri)) return null
            imageView.setOnClickListener(onClickListener)
        }
        val closeButton = binding.clipboardSuggestionClose
        closeButton.setImageDrawable(KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.CLOSE_HISTORY.name.lowercase()))
        closeButton.setOnClickListener {
            dontShowCurrentSuggestion = true
            removeClipboardSuggestion()
        }

        val colors = latinIME.mSettings.current.mColors
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        clipIcon?.let { colors.setColor(it, ColorType.KEY_ICON) }
        colors.setColor(closeButton, ColorType.REMOVE_SUGGESTION_ICON)
        colors.setBackground(binding.root, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)

        clipboardSuggestionView = binding.root
        return clipboardSuggestionView
    }

    private fun ImageView.loadClipboardImage(uri: Uri?): Boolean = try {
        setImageURI(uri)
        drawable != null
    } catch (e: Exception) {
        Log.w(TAG, "Could not load the clipboard image", e)
        false
    }

    private fun finishPaste(view: View) {
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
        removeClipboardSuggestion()
    }

    private fun removeClipboardSuggestion() {
        val csv = clipboardSuggestionView ?: return
        if (csv.parent != null && !csv.isGone) {
            // clipboard view is shown ->
            latinIME.setNeutralSuggestionStrip()
            latinIME.mHandler.postResumeSuggestions(false)
        }
        csv.isGone = true
    }

    companion object {
        private val TAG = "ClipboardHistoryManager"

        // avoid showing the current suggestion because it has been dismissed or pasted
        private var dontShowCurrentSuggestion: Boolean = false

        const val RECENT_TIME_MILLIS = 3 * 60 * 1000L // 3 minutes (for clipboard suggestions)

        private fun maySaveFromUri(uri: Uri?, context: Context): Boolean {
            val maxSize = context.prefs().getInt(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT, Defaults.PREF_CLIPBOARD_FILES_SIZE_LIMIT)
            val saveUriData = context.prefs().getBoolean(Settings.PREF_CLIPBOARD_USE_FILES, Defaults.PREF_CLIPBOARD_USE_FILES)
            if (uri == null || !saveUriData) return false
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null).use {
                    if (it?.moveToFirst() != true) return false
                    val size = it.getLong(0)
                    return size <= maxSize * 1000000 // maxSize is megabytes
                }
            } catch (e: Exception) {
                Log.w(TAG, "error checking clip size", e) // happens with SecurityException: Permission Denial
                return false
            }
        }
    }
}
