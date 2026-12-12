// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.pinyin

import android.view.Gravity
import android.view.ViewGroup.LayoutParams
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import kotlin.math.roundToInt

class PinyinInput {
    private var spelling = ""
    private var choices = emptyList<PinyinChoice>()
    private var lexicon: PinyinLexicon? = null
    val active get() = spelling.isNotEmpty()

    fun reset() {
        spelling = ""
        choices = emptyList()
    }

    fun handle(event: Event, connection: RichInputConnection, strip: SuggestionStripView,
               onDone: Runnable): Boolean {
        val ch = event.codePoint
        if (event.metaState == 0 && (ch in 65..90 || ch in 97..122 || (ch == 39 && active))) {
            if (spelling.length >= 80) finish(connection)
            if (ch != 39 || !spelling.endsWith("'")) spelling += ch.toChar().lowercaseChar()
        } else if (!active) return false
        else if (event.keyCode == KeyCode.DELETE) spelling = spelling.dropLast(1)
        else {
            if (ch == 32) {
                choose(choices.firstOrNull() ?: PinyinChoice(spelling, spelling.length), connection, strip, onDone)
                return true
            }
            // Enter keeps the literal spelling. Punctuation and mode changes accept the conversion.
            if (ch == 10) {
                connection.commitText(spelling, 1)
                reset()
                onDone.run()
                return true
            }
            finish(connection)
            onDone.run()
            return false
        }

        if (!active) {
            connection.commitText("", 1)
            reset()
            onDone.run()
        } else update(connection, strip, onDone)
        return true
    }

    fun finish(connection: RichInputConnection) {
        if (!active) return
        val best = choices.firstOrNull()
        val text = if (best == null) spelling else best.text + spelling.drop(best.consumed)
        connection.commitText(text, 1)
        reset()
    }

    private fun choose(choice: PinyinChoice, connection: RichInputConnection,
                       strip: SuggestionStripView, onDone: Runnable) {
        connection.beginBatchEdit()
        try {
            connection.commitText(choice.text, 1)
            spelling = spelling.drop(choice.consumed)
            if (active) update(connection, strip, onDone)
            else {
                reset()
                onDone.run()
            }
        } finally {
            connection.endBatchEdit()
        }
    }

    private fun update(connection: RichInputConnection, strip: SuggestionStripView, onDone: Runnable) {
        val assets = strip.context.applicationContext.assets
        val dict = lexicon ?: PinyinLexicon { assets.open("pinyin/$it.tsv") }.also { lexicon = it }
        choices = dict.candidates(spelling)
        connection.setComposingText(spelling, 1)
        val context = strip.context
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context)
        val padding = (14 * context.resources.displayMetrics.density).roundToInt()
        for (choice in choices + PinyinChoice(spelling, spelling.length)) {
            val button = TextView(context).apply {
                text = choice.text
                typeface = helium314.keyboard.keyboard.KeyboardTypeface.keyLabel(choice.text, android.graphics.Typeface.DEFAULT)
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(padding, 0, padding, 0)
                setTextColor(Settings.getValues().mColors.get(ColorType.SUGGESTED_WORD))
                isFocusable = true
                setOnClickListener { choose(choice, connection, strip, onDone) }
            }
            row.addView(button, LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }
        scroll.addView(row, LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        scroll.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        strip.setExternalSuggestionView(scroll, false)
        strip.setToolbarVisibility(false)
    }
}

