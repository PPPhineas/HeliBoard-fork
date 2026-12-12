// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.inputmethod.EditorInfo
import androidx.core.view.inputmethod.EditorInfoCompat
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun acceptsScreenshot(editor: EditorInfo?, mime: String): Boolean =
    editor != null && mime.startsWith("image/") && !InputTypeUtils.isAnyPasswordInputType(editor.inputType) &&
        !InputTypeUtils.isNumberInputType(editor.inputType) &&
        EditorInfoCompat.getContentMimeTypes(editor).any { ClipDescription.compareMimeTypes(mime, it) }

internal class ScreenshotPasteSuggestions(private val context: Context, private val refresh: () -> Unit) {
    private var loader: ScreenshotLoader? = null
    private var previewJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val prefs get() = context.prefs()
    private var latest: Pair<Screenshot, Bitmap>? = null
    private var dismissed: Screenshot? = null

    private fun eligible(shot: Screenshot, editor: EditorInfo?): Boolean {
        val settings = Settings.getValues()
        return settings.mSuggestClipboardContent && settings.mClipboardHistoryEnabled && !settings.mIsLocked &&
            !settings.mInputAttributes.mIsPasswordField && acceptsScreenshot(editor, shot.mime) &&
            System.currentTimeMillis() - shot.modified in 0L..ClipboardHistoryManager.RECENT_TIME_MILLIS &&
            shot.modified > prefs.getLong(ClipboardHistoryView.SCREENSHOTS_CLEARED_AT, 0L) &&
            shot.uri.toString() !in prefs.getStringSet(ClipboardHistoryView.HIDDEN_PHOTOS, emptySet()).orEmpty()
    }

    fun current(editor: EditorInfo?) = latest?.takeIf { eligible(it.first, editor) }

    fun isDismissed(shot: Screenshot) = dismissed == shot

    fun dismiss(shot: Screenshot) { dismissed = shot }

    fun start(editor: EditorInfo) {
        stop()
        val settings = Settings.getValues()
        if (!settings.mClipboardHistoryEnabled || !settings.mSuggestClipboardContent || settings.mIsLocked ||
            settings.mInputAttributes.mIsPasswordField || InputTypeUtils.isNumberInputType(editor.inputType) ||
            EditorInfoCompat.getContentMimeTypes(editor).none { it.startsWith("image/") || it == "*/*" }) return
        val folder = prefs.getString(ScreenshotFolderActivity.FOLDER, null) ?: return
        val source = ScreenshotLoader(context, Uri.parse(folder), emptySet())
        loader = source
        source.registerListener(0) { sender, cursor ->
            if (sender !== loader) return@registerListener
            val shot = (cursor as? ScreenshotCursor)?.images?.firstOrNull { eligible(it, editor) }
            if (shot != null && shot == latest?.first) return@registerListener
            previewJob?.cancel()
            val hadSuggestion = latest != null
            latest = null
            if (hadSuggestion) refresh()
            if (shot == null) return@registerListener
            previewJob = scope.launch {
                val size = 48.dpToPx(context.resources)
                val bitmap = withContext(Dispatchers.IO) {
                    screenshotThumbnail(context.contentResolver, shot.uri, size)
                } ?: return@launch
                latest = shot to bitmap
                refresh()
                delay((shot.modified + ClipboardHistoryManager.RECENT_TIME_MILLIS + 1 - System.currentTimeMillis()).coerceAtLeast(0))
                latest = null
                refresh()
            }
        }
        source.startLoading()
    }

    fun stop() {
        loader?.reset()
        loader = null
        previewJob?.cancel()
        previewJob = null
        latest = null
    }
}
