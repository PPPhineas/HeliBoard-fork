// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

internal class HeldVoicePanel(context: Context, cancel: () -> Unit, accept: () -> Unit) : LinearLayout(context) {
    private val colors = Settings.getValues().mColors
    private val position = IntArray(2)
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = 17f
        typeface = KeyboardTypeface.medium
        setTextColor(colors.get(ColorType.KEY_TEXT))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val undo = action(R.drawable.ic_undo_rounded, R.string.voice_discard, cancel)
    private val insert = action(R.drawable.ic_dpad_up_rounded, R.string.voice_insert, accept)
    private enum class Target { NONE, DISCARD, INSERT }
    private var target: Target? = null
    private var listening = true
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND))
        addView(status, LayoutParams(-1, 0, 1f))
        addView(actions, LayoutParams(-1, 0, 1.5f))
        addView(View(context), LayoutParams(-1, 0, .45f))
        highlight(Target.NONE)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private fun action(icon: Int, title: Int, click: () -> Unit): ImageButton {
        val group = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER }
        val button = ImageButton(context).apply {
            contentDescription = context.getString(title)
            setImageResource(icon)
            setColorFilter(colors.get(ColorType.KEY_TEXT))
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener { click() }
        }
        group.addView(button, dp(54), dp(54))
        group.addView(TextView(context).apply {
            setText(title)
            gravity = Gravity.CENTER
            textSize = 14f
            setPadding(0, dp(4), 0, 0)
            setTextColor(colors.get(ColorType.KEY_TEXT))
            setOnClickListener { click() }
        })
        actions.addView(group, LayoutParams(0, -1, 1f))
        return button
    }

    private fun highlight(next: Target) {
        if (target == next) return
        target = next
        status.setText(when (next) {
            Target.NONE -> R.string.voice_hold_listening
            Target.DISCARD -> R.string.voice_release_discard
            Target.INSERT -> R.string.voice_release_insert
        })
        styleAction(undo, next == Target.DISCARD)
        styleAction(insert, next == Target.INSERT)
    }

    private fun styleAction(button: ImageButton, selected: Boolean) {
        button.isSelected = selected
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(this@HeldVoicePanel.colors.get(if (selected) ColorType.ACTION_KEY_BACKGROUND else ColorType.KEY_BACKGROUND))
        }
        button.setColorFilter(colors.get(if (selected) ColorType.ACTION_KEY_ICON else ColorType.KEY_ICON))
        button.scaleX = if (selected) 1.14f else 1f
        button.scaleY = button.scaleX
    }

    fun track(screenX: Int, screenY: Int): Boolean {
        if (!listening) return false
        getLocationOnScreen(position)
        val x = screenX - position[0]
        val y = screenY - position[1]
        val next = when {
            y < 0 -> Target.DISCARD
            y !in actions.top until actions.bottom || x !in 0 until width -> Target.NONE
            x in (undo.parent as View).left until (undo.parent as View).right -> Target.DISCARD
            else -> Target.INSERT
        }
        highlight(next)
        return next == Target.DISCARD
    }

    fun processing() {
        listening = false
        styleAction(undo, false)
        styleAction(insert, false)
        status.setText(R.string.asr_processing)
        (insert.parent as View).visibility = INVISIBLE
    }
}
