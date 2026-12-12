// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.*
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.settings.SettingsActivity2
import helium314.keyboard.settings.SettingsDestination

class KeyboardToolPanel(private val ime: LatinIME) {
    private var endEditing: (() -> Unit)? = null
    private var restorePanelSize: (() -> Unit)? = null
    private var panel: LinearLayout? = null
    private var host: FrameLayout? = null
    private var section = 0
    private var page = 0
    private var locked = true
    private val colors get() = Settings.getValues().mColors
    @Suppress("DEPRECATION")
    private val chinese get() = ime.resources.configuration.locale.language == "zh"
    private fun label(zh: String, en: String) = if (chinese) zh else en
    private fun dp(n: Int) = (ime.resources.displayMetrics.density * n + .5f).toInt()
    private fun col() = LinearLayout(ime).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(ime).apply { gravity = Gravity.CENTER_VERTICAL }
    private val recentKey = "tool_panel_recent_symbols"
    private val recentDefaults = "， 。 ？ … ！ 、 . ： ～ …… @ $ + - () ；".split(" ")
    private val groups = listOf(
        "， 。 ？ ！ 、 ； ： “ ” ‘ ’ （ ） 《 》 【 】 〈 〉 「 」 『 』 ～ … —— · ￥ ％ ＃ ＆ ＊ ｜ ＋ ＝".split(" "),
        ", . ? ! : ; ' \" ( ) [ ] { } < > / \\ | @ # $ % & * + - = _ ~ ^ `".split(" "),
        "☺ ☹ ♥ ♡ ★ ☆ ♪ ♫ ✓ ✗ 😀 😂 🥰 😊 😎 🤔 😭 😅 👍 👏 🙏 🎉 🔥 ✨ 💯".split(" "),
        "@ # https:// http:// www. .com .cn .org .net .edu .io .app / : // ? & = % + - _ ~".split(" ")
    )

    fun close(): Boolean {
        val content = panel ?: return false
        endEditing?.invoke()
        endEditing = null
        restorePanelSize?.invoke()
        restorePanelSize = null
        host?.removeView(content)
        panel = null
        host = null
        ime.setToolsExpanded(false)
        return true
    }

    private fun show(anchor: View, content: LinearLayout = col()): LinearLayout? {
        val container = anchor.rootView.findViewById<FrameLayout>(R.id.keyboard_panel_host) ?: return null
        close()
        host = container
        content.apply {
            isClickable = true
            setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND))
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        val keyboardView = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView
        val bottom = keyboardView?.keyboard?.mKeyAreaBottom
        val height = if (bottom == null) container.height else
            (keyboardView.top + keyboardView.paddingTop + bottom).coerceAtLeast(1)
        container.addView(content, FrameLayout.LayoutParams(-1, height))
        panel = content
        ime.setToolsExpanded(true)
        return content
    }

    private fun button(text: String, active: Boolean = false,
                       pill: Boolean = false, action: () -> Unit) = TextView(ime).apply {
        this.text = text
        typeface = helium314.keyboard.keyboard.KeyboardTypeface.keyLabel(text, android.graphics.Typeface.DEFAULT)
        textSize = if (pill) 16f else 15f
        gravity = Gravity.CENTER
        isFocusable = true
        background = GradientDrawable().apply {
            cornerRadius = dp(if (pill) 32 else 7).toFloat()
            setColor(this@KeyboardToolPanel.colors.get(if (active) ColorType.FUNCTIONAL_KEY_BACKGROUND else ColorType.KEY_BACKGROUND))
        }
        setTextColor(colors.get(ColorType.KEY_TEXT))
        setOnClickListener { action() }
    }

    private fun LinearLayout.cell(view: View) {
        val vertical = orientation == LinearLayout.VERTICAL
        val params = LinearLayout.LayoutParams(if (vertical) -1 else 0, if (vertical) 0 else -1, 1f)
        val gap = dp(2)
        params.setMargins(gap, gap, gap, gap)
        addView(view, params)
    }

    private fun send(code: Int) = ime.onCodeInput(code, -1, -1, false)
    private fun settings(route: String) {
        close()
        ime.startActivity(Intent(ime, SettingsActivity2::class.java)
            .putExtra("keyboard_settings_page", route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    fun toggle(anchor: View) {
        if (restorePanelSize != null || !close()) menu(anchor, false)
    }

    fun openMenuTool(key: ToolbarKey, anchor: View): Boolean {
        when (key) {
            ToolbarKey.THEME -> settings(SettingsDestination.Appearance)
            ToolbarKey.IME_PICKER -> {
                close()
                (ime.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showInputMethodPicker()
            }
            ToolbarKey.HANDWRITING -> handwriting(anchor)
            ToolbarKey.TEXT_EDITING -> editing(anchor)
            ToolbarKey.SYMBOLS -> symbols(anchor)
            ToolbarKey.LANGUAGES -> settings(SettingsDestination.Languages)
            ToolbarKey.TOOLBAR_SETTINGS -> settings(SettingsDestination.Toolbar)
            ToolbarKey.PREFERENCES -> settings(SettingsDestination.Preferences)
            else -> return false
        }
        return true
    }

    private val pages = listOf(
        listOf(ToolbarKey.THEME, ToolbarKey.IME_PICKER, ToolbarKey.HANDWRITING, ToolbarKey.EMOJI, ToolbarKey.CLIPBOARD, ToolbarKey.TEXT_EDITING),
        listOf(ToolbarKey.SYMBOLS, ToolbarKey.SETTINGS, ToolbarKey.NUMPAD, ToolbarKey.LANGUAGES, ToolbarKey.TOOLBAR_SETTINGS, ToolbarKey.PREFERENCES)
    )

    private fun menu(anchor: View, second: Boolean, editMode: Boolean = false) {
        val strip = anchor.rootView.findViewById<SuggestionStripView>(R.id.suggestion_strip_view)
        val pager = object : LinearLayout(ime) {
            var downX = 0f
            var downY = 0f
            val slop = ViewConfiguration.get(ime).scaledTouchSlop
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y }
                val dx = e.x - downX
                return e.actionMasked == MotionEvent.ACTION_MOVE && kotlin.math.abs(dx) > slop &&
                    kotlin.math.abs(dx) > kotlin.math.abs(e.y - downY)
            }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(e.x - downX) > dp(28)) {
                    val next = e.x < downX
                    if (next != second) menu(anchor, next, editMode)
                }
                return true
            }
        }.apply { orientation = LinearLayout.VERTICAL }
        val content = show(anchor, pager) ?: return
        content.setPadding(dp(16), dp(10), dp(16), dp(5))
        val active = getEnabledToolbarKeys(ime.prefs()).toMutableList()
        val bar = strip.findViewById<LinearLayout>(R.id.toolbar)
        fun save() {
            val all = defaultToolbarPref.split(Separators.ENTRY).map { it.substringBefore(Separators.KV) }
            val enabled = active.map { it.name }
            val ordered = (enabled + all).distinct()
            ime.prefs().edit { putString(Settings.PREF_TOOLBAR_KEYS, ordered.joinToString(Separators.ENTRY) {
                it + Separators.KV + (it in enabled)
            }) }
            strip.rebuildToolbar()
        }
        var ghost: TextView? = null
        fun removeGhost() {
            ghost?.let { (anchor.rootView as? android.view.ViewGroup)?.overlay?.remove(it) }
            ghost = null
        }
        fun draggable(view: View, key: ToolbarKey, inBar: Boolean) {
            var startX = 0f
            var startY = 0f
            view.setOnTouchListener { v, event ->
                val x = event.rawX
                val y = event.rawY
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = x; startY = y
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        v.isPressed = true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (ghost == null && kotlin.math.hypot(x - startX, y - startY) > ViewConfiguration.get(ime).scaledTouchSlop) {
                            val root = anchor.rootView as? android.view.ViewGroup ?: return@setOnTouchListener false
                            val source = createToolbarKey(ime, key)
                            ghost = button(source.contentDescription.toString(), active = true, pill = true) {}.also {
                                it.measure(View.MeasureSpec.makeMeasureSpec(dp(120), View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(dp(42), View.MeasureSpec.EXACTLY))
                                it.layout(0, 0, it.measuredWidth, it.measuredHeight)
                                it.alpha = .9f
                                root.overlay.add(it)
                            }
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        }
                        val origin = IntArray(2)
                        anchor.rootView.getLocationOnScreen(origin)
                        ghost?.translationX = x - origin[0] - dp(60)
                        ghost?.translationY = y - origin[1] - dp(32)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val dragged = ghost != null
                        removeGhost()
                        if (event.actionMasked == MotionEvent.ACTION_UP && !dragged) v.performClick()
                        else if (event.actionMasked == MotionEvent.ACTION_UP) {
                            val bounds = android.graphics.Rect()
                            val pos = IntArray(2)
                            strip.getLocationOnScreen(pos)
                            bounds.set(pos[0], pos[1], pos[0] + strip.width, pos[1] + strip.height)
                            var changed = false
                            if (bounds.contains(x.toInt(), y.toInt())) {
                                bar.getLocationOnScreen(pos)
                                val target = (0 until bar.childCount).firstOrNull {
                                    val child = bar.getChildAt(it)
                                    x - pos[0] < child.left + child.width / 2f
                                } ?: active.size
                                val old = active.indexOf(key)
                                active.remove(key)
                                active.add((if (old in 0 until target) target - 1 else target).coerceIn(0, active.size), key)
                                changed = true
                            } else if (inBar) {
                                content.getLocationOnScreen(pos)
                                bounds.set(pos[0], pos[1], pos[0]+content.width, pos[1]+content.height)
                                if (bounds.contains(x.toInt(), y.toInt())) changed = active.remove(key)
                            }
                            if (changed) { save(); menu(anchor, second, true) }
                        }
                    }
                }
                true
            }
        }
        fun bindBar() {
            for (i in 0 until bar.childCount) {
                val view = bar.getChildAt(i)
                val key = view.tag as? ToolbarKey ?: continue
                draggable(view, key, true)
                view.setOnClickListener { active.remove(key); save(); menu(anchor, second, true) }
            }
        }
        if (editMode) {
            bindBar()
            endEditing = { removeGhost(); strip.rebuildToolbar() }
        }
        for (pair in pages[if (second) 1 else 0].chunked(2)) content.cell(row().apply {
            for (key in pair) {
                val source = createToolbarKey(ime, key)
                val tile = button(source.contentDescription.toString(), pill = true) {
                    if (editMode) {
                        if (!active.remove(key)) active.add(key)
                        save(); bindBar()
                    } else if (!openMenuTool(key, anchor)) { close(); send(getCodeForToolbarKey(key)) }
                }
                val glyph = source.drawable?.mutate()
                glyph?.setBounds(0, 0, dp(22), dp(22))
                glyph?.setTint(colors.get(ColorType.KEY_TEXT))
                val arrow = ime.getDrawable(R.drawable.ic_arrow_right_rounded)?.mutate()
                arrow?.setTint(colors.get(ColorType.KEY_TEXT))
                arrow?.setBounds(0, 0, dp(17), dp(17))
                tile.setCompoundDrawablesRelative(glyph, null, arrow, null)
                tile.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                tile.compoundDrawablePadding = dp(9)
                tile.setPadding(dp(14), 0, dp(12), 0)
                if (editMode) { tile.contentDescription = source.contentDescription; draggable(tile, key, false) }
                cell(tile)
            }
        })
        val footer = FrameLayout(ime)
        footer.addView(button(if (second) "○  ●" else "●  ○") { menu(anchor, !second, editMode) }.apply {
            contentDescription = label("切换工具页", "Switch tools page")
            background = null
            textSize = 10f
        }, FrameLayout.LayoutParams(dp(82), -1, Gravity.CENTER))
        val edit = android.widget.ImageButton(ime).apply {
            contentDescription = if (editMode) label("完成", "Done") else label("编辑工具栏", "Edit toolbar")
            setImageResource(if (editMode) R.drawable.ic_tools_done else R.drawable.ic_tools_pencil)
            setColorFilter(colors.get(ColorType.KEY_TEXT))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(android.graphics.Color.TRANSPARENT)
                setStroke(dp(1), this@KeyboardToolPanel.colors.get(ColorType.SUGGESTED_WORD))
            }
            setOnClickListener { menu(anchor, second, !editMode) }
        }
        if (editMode) footer.addView(TextView(ime).apply {
            text = label("长按拖动工具", "Drag tools to reorder")
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(colors.get(ColorType.KEY_TEXT))
        }, FrameLayout.LayoutParams(-2, -1, Gravity.START))
        footer.addView(edit, FrameLayout.LayoutParams(dp(60), dp(26), Gravity.END or Gravity.CENTER_VERTICAL))
        content.addView(footer, -1, dp(32))
    }

    private fun handwriting(anchor: View) {
        val content = show(anchor) ?: return
        ime.setToolsExpanded(false)
        val container = host ?: return
        val strip = anchor.rootView.findViewById<SuggestionStripView>(R.id.suggestion_strip_view)
        val normalHeight = content.layoutParams.height
        val wrapper = container.findViewById<View>(R.id.keyboard_view_wrapper)
        val originalAlpha = wrapper.alpha
        val hostHeight = container.layoutParams.height
        val bottom = (container.height - normalHeight).coerceAtLeast(0)
        content.setPadding(dp(2), 0, dp(2), 0)
        restorePanelSize = {
            wrapper.alpha = originalAlpha
            container.layoutParams = container.layoutParams.apply { height = hostHeight }
            strip.closeCandidatePanel()
            ime.setNeutralSuggestionStrip()
        }
        content.addView(HandwritingPad(ime, strip, { full ->
            wrapper.alpha = if (full) 0f else originalAlpha
            val height = if (full) dp(104) else normalHeight
            content.layoutParams = content.layoutParams.apply { this.height = height }
            container.layoutParams = container.layoutParams.apply { this.height = if (full) height + bottom else hostHeight }
        }, { close() }), -1, -1)
    }

    private fun editing(anchor: View) {
        val content = show(anchor) ?: return
        val keys = listOf(
            Triple("全选", "Select all", KeyCode.CLIPBOARD_SELECT_ALL), Triple("复制", "Copy", KeyCode.CLIPBOARD_COPY),
            Triple("剪切", "Cut", KeyCode.CLIPBOARD_CUT), Triple("粘贴", "Paste", KeyCode.CLIPBOARD_PASTE),
            Triple("←", "←", KeyCode.ARROW_LEFT), Triple("↑", "↑", KeyCode.ARROW_UP),
            Triple("↓", "↓", KeyCode.ARROW_DOWN), Triple("→", "→", KeyCode.ARROW_RIGHT),
            Triple("撤销", "Undo", KeyCode.UNDO), Triple("重做", "Redo", KeyCode.REDO),
            Triple("行首", "Home", KeyCode.MOVE_START_OF_LINE), Triple("行尾", "End", KeyCode.MOVE_END_OF_LINE)
        )
        keys.chunked(4).forEach { group -> content.cell(row().apply {
            group.forEach { (zh, en, code) -> cell(button(label(zh, en)) { send(code) }) }
        }) }
        content.addView(button(label("返回", "Back")) { menu(anchor, false) }, -1, dp(36))
    }

    fun symbols(anchor: View) {
        section = 0
        page = 0
        drawSymbols(anchor)
    }

    private fun recent() = ime.prefs().getString(recentKey, null)?.split(" ").orEmpty().ifEmpty { recentDefaults }

    private fun drawSymbols(anchor: View) {
        val content = show(anchor) ?: return
        val body = row()
        val sidebar = col()
        listOf(label("最近", "Recent"), label("中文", "Chinese"), label("英文", "English"),
            label("表情", "Emoji"), label("网络", "Web")).forEachIndexed { index, name ->
            sidebar.cell(button(name, section == index) { section = index; page = 0; drawSymbols(anchor) })
        }
        body.addView(sidebar, dp(58), -1)
        val grid = col()
        body.cell(grid)
        content.cell(body)
        val items = if (section == 0) recent() else groups[section - 1]
        val pages = (items.size + 15) / 16
        repeat(4) { r -> grid.cell(row().apply {
            repeat(4) { c ->
                val value = items.getOrNull(page * 16 + r * 4 + c)
                if (value == null) cell(View(ime)) else cell(button(value) {
                    ime.onTextInput(value)
                    if (!Settings.getValues().mIncognitoModeEnabled && !Settings.getValues().mInputAttributes.mIsPasswordField)
                        ime.prefs().edit { putString(recentKey, (listOf(value) + recent()).distinct().take(32).joinToString(" ")) }
                    if (!locked) close() else if (section == 0) drawSymbols(anchor)
                })
            }
        }) }
        content.addView(row().apply {
            cell(button(label("返回", "Back")) { close() })
            cell(android.widget.ImageButton(ime).apply {
                setImageResource(if (locked) R.drawable.ic_symbol_lock else R.drawable.ic_symbol_unlock)
                setColorFilter(colors.get(ColorType.KEY_TEXT))
                setBackgroundColor(colors.get(if (locked) ColorType.FUNCTIONAL_KEY_BACKGROUND else ColorType.KEY_BACKGROUND))
                contentDescription = if (locked) label("已锁定", "Locked") else label("单次", "Once")
                setOnClickListener { locked = !locked; drawSymbols(anchor) }
            })
            cell(button("▲") { if (page > 0) { page--; drawSymbols(anchor) } }.apply { isEnabled = page > 0; alpha = if (isEnabled) 1f else .45f })
            cell(button("▼") { if (page + 1 < pages) { page++; drawSymbols(anchor) } }.apply { isEnabled = page + 1 < pages; alpha = if (isEnabled) 1f else .45f })
            cell(button("⌫") { send(KeyCode.DELETE) })
        }, -1, dp(39))
    }

}
