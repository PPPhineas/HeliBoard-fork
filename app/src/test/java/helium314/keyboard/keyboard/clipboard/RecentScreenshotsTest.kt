// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.app.Application
import android.database.MatrixCursor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RecentScreenshotsTest {
    @Test fun newestImagesFromUnsortedFolderKeepTheirDocumentUris() {
        val tree = DocumentsContract.buildTreeDocumentUri("test.documents", "screenshots")
        MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED)).use { cursor ->
            for (time in listOf(4, 9, 1, 6, 2, 8, 5, 3, 10, 7))
                cursor.addRow(arrayOf<Any>("screenshots/$time", "$time.png", "image/png", time))
            cursor.addRow(arrayOf<Any>("other", "folder", Document.MIME_TYPE_DIR, 100))
            cursor.addRow(arrayOf<Any>("movie", "movie.mp4", "video/mp4", 101))
            val images = newestScreenshots(cursor, tree)
            assertEquals((10 downTo 3).map { "$it.png" }, images.map { it.name })
            assertEquals(DocumentsContract.buildDocumentUriUsingTree(tree, "screenshots/10"), images.first().uri)
            assertEquals("image/png", images.first().mime)
        }
    }
}
