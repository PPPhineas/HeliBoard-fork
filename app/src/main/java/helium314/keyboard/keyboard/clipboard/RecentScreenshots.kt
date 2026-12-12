// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ContentResolver
import android.content.Context
import android.content.CursorLoader
import android.database.Cursor
import android.database.CursorWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.util.PriorityQueue

internal data class Screenshot(val uri: Uri, val name: String, val mime: String, val modified: Long)

internal fun newestScreenshots(cursor: Cursor, tree: Uri, pinned: Set<String> = emptySet()): List<Screenshot> {
    val order = compareBy<Screenshot> { it.modified }.thenBy { it.name }
    val newest = PriorityQueue(8, order)
    val saved = mutableListOf<Screenshot>()
    while (cursor.moveToNext()) {
        val mime = cursor.getString(2) ?: continue
        val name = cursor.getString(1).orEmpty()
        if (!mime.startsWith("image/") || name.startsWith('.')) continue
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
        val image = Screenshot(uri, name, mime, cursor.getLong(3))
        if (uri.toString() in pinned) saved.add(image) else {
            newest.add(image)
            if (newest.size > 8) newest.remove()
        }
    }
    return (saved + newest).sortedWith(order.reversed())
}

// Keeping the provider cursor open lets CursorLoader watch the authorized folder while the panel is visible.
internal class ScreenshotCursor(cursor: Cursor, val images: List<Screenshot>) : CursorWrapper(cursor)

@Suppress("DEPRECATION")
internal class ScreenshotLoader(context: Context, private val tree: Uri, private val pinned: Set<String>) : CursorLoader(context,
    DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
    arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_LAST_MODIFIED), null, null, null) {
    override fun loadInBackground(): Cursor? {
        var cursor: Cursor? = null
        try {
            cursor = super.loadInBackground() ?: return null
            return ScreenshotCursor(cursor, newestScreenshots(cursor, tree, pinned))
        } catch (e: android.os.OperationCanceledException) {
            cursor?.close()
            throw e
        } catch (_: RuntimeException) {
            cursor?.close()
            return null
        }
    }
}

internal fun screenshotThumbnail(resolver: ContentResolver, uri: Uri, size: Int): Bitmap? {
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
