// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** A single dictation edit. An undo is valid only in the original editor at the recorded selection. */
internal class VoiceEdit private constructor(
    private val start: Int, private val original: String, private val inserted: String
) {
    class Before internal constructor(private val start: Int, private val original: String) {
        fun afterInsert(ic: InputConnection, transcript: String): VoiceEdit? {
            val (a, b) = selection(ic) ?: return null
            val length = a - start
            if (a != b || length !in 1..(transcript.length + 2)) return null
            val actual = ic.getTextBeforeCursor(length, 0)?.toString() ?: return null
            if (actual.length != length || actual.trim() != transcript.trim()) return null
            return VoiceEdit(start, original, actual)
        }
    }

    fun undo(ic: InputConnection): Boolean {
        ic.beginBatchEdit()
        try {
            val end = start + inserted.length
            if (selection(ic) != Pair(end, end) || ic.getTextBeforeCursor(inserted.length, 0)?.toString() != inserted)
                return false
            if (!ic.setSelection(start, end) || !ic.commitText(original, 1)) return false
            if (original.isNotEmpty()) ic.setSelection(start, start + original.length)
            return true
        } finally {
            ic.endBatchEdit()
        }
    }

    companion object {
        private fun selection(ic: InputConnection): Pair<Int, Int>? {
            val bounds = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 1; hintMaxLines = 1 }, 0) ?: return null
            if (bounds.selectionStart < 0 || bounds.selectionEnd < 0) return null
            return (bounds.startOffset + bounds.selectionStart) to (bounds.startOffset + bounds.selectionEnd)
        }

        fun capture(ic: InputConnection): Before? {
            val (a, b) = selection(ic) ?: return null
            val count = kotlin.math.abs(a - b)
            if (count > 4096) return null
            val previous = if (count == 0) "" else ic.getSelectedText(0)?.toString() ?: return null
            return if (previous.length == count) Before(minOf(a, b), previous) else null
        }
    }
}
