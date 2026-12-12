// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ClipDescription
import android.content.ContentResolver
import android.content.Context
import android.content.CursorLoader
import android.content.Intent
import android.database.Cursor
import android.database.CursorWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.inputmethod.InputContentInfoCompat
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.PriorityQueue

internal data class Screenshot(val uri: Uri, val name: String, val mime: String, val modified: Long)

internal fun newestScreenshots(cursor: Cursor, tree: Uri): List<Screenshot> {
    val order = compareBy<Screenshot> { it.modified }.thenBy { it.name }
    val newest = PriorityQueue(8, order)
    while (cursor.moveToNext()) {
        val mime = cursor.getString(2) ?: continue
        if (!mime.startsWith("image/")) continue
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
        newest.add(Screenshot(uri, cursor.getString(1).orEmpty(), mime, cursor.getLong(3)))
        if (newest.size > 8) newest.remove()
    }
    return newest.sortedWith(order.reversed())
}

// Keep the provider cursor alive while the panel is open so directory changes trigger a reload.
private class ScreenshotCursor(cursor: Cursor, val images: List<Screenshot>) : CursorWrapper(cursor)

@Suppress("DEPRECATION")
private class ScreenshotLoader(context: Context, private val tree: Uri) : CursorLoader(context,
    DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
    arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_LAST_MODIFIED), null, null, null) {
    override fun loadInBackground(): Cursor? {
        var cursor: Cursor? = null
        try {
            cursor = super.loadInBackground() ?: return null
            return ScreenshotCursor(cursor, newestScreenshots(cursor, tree))
        } catch (e: android.os.OperationCanceledException) {
            cursor?.close()
            throw e
        } catch (_: RuntimeException) {
            cursor?.close()
            return null
        }
    }
}

internal class RecentScreenshotsView(context: Context, private val paste: (InputContentInfoCompat) -> Unit)
    : LinearLayout(context) {
    private val palette = Settings.getValues().mColors
    private val choose = TextView(context)
    private val images = LinearLayout(context)
    private val scroller = HorizontalScrollView(context)
    private val message = TextView(context)
    private var loader: ScreenshotLoader? = null
    private var previews: Job? = null

    init {
        orientation = VERTICAL
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(context).apply {
            setText(R.string.clipboard_screenshots)
            textSize = 13f
            setTextColor(palette.get(ColorType.KEY_TEXT))
        }
        header.setPadding(12.dpToPx(resources), 0, 8.dpToPx(resources), 0)
        header.addView(title, LayoutParams(0, -2, 1f))
        choose.apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(palette.get(ColorType.SUGGESTED_WORD))
            setOnClickListener {
                context.startActivity(Intent(context, ScreenshotFolderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        header.addView(choose, LayoutParams(-2, -1))
        addView(header, LayoutParams(-1, 40.dpToPx(resources)))
        scroller.isHorizontalScrollBarEnabled = false
        scroller.addView(images)
        addView(scroller)
        message.textSize = 13f
        message.setPadding(12.dpToPx(resources), 0, 0, 0)
        message.setTextColor(palette.get(ColorType.KEY_HINT_TEXT))
        addView(message)
        visibility = GONE
    }

    fun open() {
        close()
        visibility = VISIBLE
        val folder = context.prefs().getString(ScreenshotFolderActivity.FOLDER, null)
        choose.setText(if (folder == null) R.string.clipboard_choose_screenshots else R.string.clipboard_change_screenshots)
        if (folder == null) return
        val source = ScreenshotLoader(context, Uri.parse(folder))
        loader = source
        source.registerListener(0) { sender, result ->
            if (loader === sender) render((result as? ScreenshotCursor)?.images)
        }
        source.startLoading()
    }

    fun close() {
        loader?.reset()
        loader = null
        previews?.cancel()
        previews = null
        images.removeAllViews()
        scroller.visibility = GONE
        message.visibility = GONE
        visibility = GONE
    }

    private fun render(items: List<Screenshot>?) {
        previews?.cancel()
        images.removeAllViews()
        scroller.visibility = if (items.isNullOrEmpty()) GONE else VISIBLE
        message.visibility = if (items.isNullOrEmpty()) VISIBLE else GONE
        if (items.isNullOrEmpty()) {
            message.setText(if (items == null) R.string.clipboard_screenshot_folder_error else R.string.clipboard_no_screenshots)
            return
        }
        val buttons = items.map { item ->
            ImageButton(context).apply {
                contentDescription = item.name
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    cornerRadius = 8.dpToPx(resources).toFloat()
                    setColor(palette.get(ColorType.KEY_BACKGROUND))
                }
                clipToOutline = true
                setPadding(0, 0, 0, 0)
                setImageResource(android.R.drawable.ic_menu_gallery)
                setOnClickListener {
                    paste(InputContentInfoCompat(item.uri, ClipDescription(item.name, arrayOf(item.mime)), null))
                }
                images.addView(this, LayoutParams(74.dpToPx(resources), 52.dpToPx(resources)).apply {
                    marginStart = 4.dpToPx(resources)
                })
            }
        }
        val size = 80.dpToPx(resources)
        previews = CoroutineScope(Dispatchers.Main.immediate).launch {
            items.forEachIndexed { i, item ->
                val bitmap = withContext(Dispatchers.IO) { thumbnail(context.contentResolver, item.uri, size) }
                if (bitmap != null) buttons[i].setImageBitmap(bitmap)
            }
        }
    }

    private fun thumbnail(resolver: ContentResolver, uri: Uri, size: Int): Bitmap? {
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > size * 2) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: java.io.IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
    }
}
