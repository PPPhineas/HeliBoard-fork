// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.app.Application
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.RectF
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.view.LayoutInflater
import android.view.View.MeasureSpec
import android.widget.LinearLayout
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.R
import helium314.keyboard.latin.databinding.ClipboardImageSuggestionBinding
import helium314.keyboard.latin.utils.dpToPx
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RecentScreenshotsTest {
    @Test fun compactSuggestionFitsPortraitLandscapeAndLongScreenshots() {
        val context = RuntimeEnvironment.getApplication()
        val strip = LinearLayout(context)
        val binding = ClipboardImageSuggestionBinding.inflate(LayoutInflater.from(context), strip, true)
        val preview = binding.clipboardPreview
        for ((width, height) in listOf(240 to 480, 480 to 240, 240 to 1440)) {
            preview.setImageBitmap(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
            for (barHeight in listOf(44, 22)) {
                strip.measure(MeasureSpec.makeMeasureSpec(320.dpToPx(context.resources), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(barHeight.dpToPx(context.resources), MeasureSpec.EXACTLY))
                strip.layout(0, 0, strip.measuredWidth, strip.measuredHeight)
                val rendered = RectF(preview.drawable.bounds)
                preview.imageMatrix.mapRect(rendered)
                assertTrue(rendered.width() > 0 && rendered.height() > 0)
                assertEquals(width.toFloat() / height, rendered.width() / rendered.height(), 0.01f)
                assertTrue(rendered.left >= -0.01f && rendered.right <= preview.width + 0.01f)
                assertTrue(rendered.top >= -0.01f && rendered.bottom <= preview.height + 0.01f)
                assertTrue(preview.width <= 40.dpToPx(context.resources))
                assertTrue(preview.height <= minOf(barHeight, 28).dpToPx(context.resources))
                assertEquals(48.dpToPx(context.resources), binding.root.width)
            }
        }
    }

    @Test fun screenshotSuggestionRequiresAMatchingImageTypeAndANonPasswordField() {
        val editor = android.view.inputmethod.EditorInfo().apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
        fun accept(vararg mime: String) = androidx.core.view.inputmethod.EditorInfoCompat.setContentMimeTypes(editor, arrayOf(*mime))
        accept()
        assertEquals(false, acceptsScreenshot(editor, "image/png"))
        accept("text/plain", "image/jpeg")
        assertEquals(false, acceptsScreenshot(editor, "image/png"))
        accept("image/*")
        assertEquals(true, acceptsScreenshot(editor, "image/png"))
        accept("*/*")
        assertEquals(false, acceptsScreenshot(editor, "application/pdf"))
        assertEquals(true, acceptsScreenshot(editor, "image/png"))
        editor.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertEquals(false, acceptsScreenshot(editor, "image/png"))
    }

    @Test fun recentMixesScreenshotsAndTextByTimeBeforeTips() {
        val uri = DocumentsContract.buildDocumentUri("test.documents", "screenshots/shot.png")
        val photo = ClipboardRow.Photo(Screenshot(uri, "shot.png", "image/png", 20), false)
        fun text(id: Long, time: Long) = ClipboardRow.Clip(ClipboardHistoryEntry(id, time, false, "example", null, null))
        val older = text(1, 10)
        val newer = text(2, 30)
        val tip = ClipboardRow.Tip(R.string.clipboard_tip_pin, R.drawable.ic_clipboard_pin_rounded)
        assertEquals(listOf(ClipboardRow.Heading(R.string.clipboard_section_recent), newer, photo, older,
            ClipboardRow.Heading(R.string.clipboard_section_tips), tip), clipboardRows(listOf(older, photo, newer), true, listOf(tip)))
    }

    @Test fun pinnedScreenshotSurvivesTheEightRecentImageLimitAndTrashedFilesAreSkipped() {
        val tree = DocumentsContract.buildTreeDocumentUri("test.documents", "screenshots")
        val pinned = DocumentsContract.buildDocumentUriUsingTree(tree, "1").toString()
        MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED)).use { cursor ->
            for (time in 1..12) cursor.addRow(arrayOf<Any>(time.toString(), "$time.png", "image/png", time))
            cursor.addRow(arrayOf<Any>("trash", ".trashed-old.png", "image/png", 20))
            val photos = newestScreenshots(cursor, tree, setOf(pinned))
            assertEquals((12 downTo 5).map { "$it.png" } + "1.png", photos.map { it.name })
        }
    }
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
