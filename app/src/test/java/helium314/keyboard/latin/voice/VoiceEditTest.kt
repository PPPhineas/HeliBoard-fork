// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.app.Activity
import android.app.Application
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VoiceEditTest {
    private fun editor(): EditText {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        return EditText(activity).also { activity.setContentView(it); it.requestFocus() }
    }

    @Test fun undoRestoresReplacedSelection() {
        val field = editor()
        field.setText("甲旧词乙")
        field.setSelection(1, 3)
        val connection = assertNotNull(field.onCreateInputConnection(EditorInfo()))
        val before = assertNotNull(VoiceEdit.capture(connection))
        connection.commitText("新词", 1)
        val edit = assertNotNull(before.afterInsert(connection, "新词"))
        assertTrue(edit.undo(connection))
        assertEquals("甲旧词乙", field.text.toString())
        assertEquals(1, field.selectionStart)
        assertEquals(3, field.selectionEnd)
    }

    @Test fun staleUndoPreservesSubsequentTyping() {
        val field = editor()
        val connection = assertNotNull(field.onCreateInputConnection(EditorInfo()))
        val before = assertNotNull(VoiceEdit.capture(connection))
        connection.commitText("你好", 1)
        val edit = assertNotNull(before.afterInsert(connection, "你好"))
        connection.commitText("！", 1)
        assertFalse(edit.undo(connection))
        assertEquals("你好！", field.text.toString())
    }

    @Test
    @Config(shadows = [ShadowInputMethodManager2::class], application = helium314.keyboard.latin.App::class)
    fun insertionOffersOneCenteredUndoButton() {
        val ime = Robolectric.setupService(LatinIME::class.java)
        val field = editor()
        val connection = assertNotNull(field.onCreateInputConnection(EditorInfo()))
        val before = assertNotNull(VoiceEdit.capture(connection))
        connection.commitText("你好", 1)
        val edit = assertNotNull(before.afterInsert(connection, "你好"))
        VoiceDictation(ime).showUndo(field, connection, edit)
        val popup = assertNotNull(shadowOf(ime.application).latestPopupWindow)
        val row = popup.contentView as FrameLayout
        assertEquals(1, row.childCount)
        val button = row.getChildAt(0) as Button
        assertEquals(ime.getString(R.string.voice_undo), button.text)
        assertEquals(Gravity.CENTER, (button.layoutParams as FrameLayout.LayoutParams).gravity)
        popup.dismiss()
    }
}
