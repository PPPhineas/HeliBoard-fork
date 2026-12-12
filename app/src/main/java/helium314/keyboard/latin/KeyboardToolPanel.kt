// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import android.content.ClipDescription
import android.net.Uri
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity2
import helium314.keyboard.settings.SettingsDestination

class KeyboardToolPanel(private val ime: LatinIME) {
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
        host?.removeView(content)
        panel = null
        host = null
        ime.setToolsExpanded(false)
        return true
    }

    private fun show(anchor: View): LinearLayout? {
        val container = anchor.rootView.findViewById<FrameLayout>(R.id.keyboard_panel_host) ?: return null
        close()
        host = container
        val content = col().apply {
            isClickable = true
            setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND))
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        val keyboardView = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView
        val bottom = keyboardView?.keyboard?.mKeyAreaBottom
        val height = if (bottom == null) container.height else
            (keyboardView.top + keyboardView.paddingTop + bottom).coerceIn(1, container.height.coerceAtLeast(1))
        container.addView(content, FrameLayout.LayoutParams(-1, height))
        panel = content
        ime.setToolsExpanded(true)
        return content
    }

    private fun button(text: String, active: Boolean = false, icon: Int = 0,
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
        if (icon != 0) {
            val drawable = ime.getDrawable(icon)?.mutate()
            drawable?.setTint(colors.get(ColorType.KEY_TEXT))
            drawable?.setBounds(0, 0, dp(21), dp(21))
            val arrow = if (pill) ime.getDrawable(R.drawable.ic_arrow_right_rounded)?.mutate() else null
            arrow?.setTint(colors.get(ColorType.KEY_TEXT))
            arrow?.setBounds(0, 0, dp(15), dp(15))
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(7)
            setCompoundDrawablesRelative(drawable, null, arrow, null)
            setPadding(dp(13), 0, dp(10), 0)
        }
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
        if (!close()) menu(anchor, false)
    }

    private fun menu(anchor: View, second: Boolean) {
        val content = show(anchor) ?: return
        content.setPadding(dp(15), dp(12), dp(15), dp(5))
        fun line(a: TextView, b: TextView) = content.cell(row().apply { cell(a); cell(b) })
        fun tile(zh: String, en: String, icon: Int, act: () -> Unit) =
            button(label(zh, en), icon = icon, pill = true, action = act)
        if (!second) {
            line(tile("主题", "Theme", R.drawable.ic_settings_appearance) { settings(SettingsDestination.Appearance) },
                tile("贴纸", "Stickers", R.drawable.ic_panel_sticker) { media(anchor, false) })
            line(tile("GIF", "GIF", R.drawable.ic_panel_gif) { media(anchor, true) },
                tile("表情符号", "Emoji", R.drawable.ic_emoji_smileys_emotion) { close(); send(KeyCode.EMOJI) })
            line(tile("单手", "One-handed", R.drawable.sym_keyboard_start_onehanded_rounded) { close(); send(KeyCode.TOGGLE_ONE_HANDED_MODE) },
                tile("文本编辑", "Text editing", R.drawable.ic_panel_edit_text) { editing(anchor) })
        } else {
            line(tile("符号", "Symbols", R.drawable.ic_emoji_symbols_rounded) { symbols(anchor) },
                tile("剪贴板", "Clipboard", R.drawable.sym_keyboard_clipboard_rounded) { close(); send(KeyCode.CLIPBOARD) })
            line(tile("数字键盘", "Number pad", R.drawable.ic_settings_default) { close(); send(KeyCode.NUMPAD) },
                tile("语言", "Languages", R.drawable.ic_settings_languages) { settings(SettingsDestination.Languages) })
            line(tile("工具栏设置", "Toolbar settings", R.drawable.ic_settings_toolbar) { settings(SettingsDestination.Toolbar) },
                tile("偏好设置", "Preferences", R.drawable.ic_settings_preferences) { settings(SettingsDestination.Preferences) })
        }
        val footer = FrameLayout(ime)
        footer.addView(button(if (second) "○  ●" else "●  ○") { menu(anchor, !second) }.apply {
            contentDescription = label("切换工具页", "Switch tools page")
            background = null
            textSize = 10f
        }, FrameLayout.LayoutParams(dp(82), -1, Gravity.CENTER))
        val edit = android.widget.ImageButton(ime).apply {
            contentDescription = label("编辑工具栏", "Edit toolbar")
            setImageResource(R.drawable.ic_edit)
            setColorFilter(colors.get(ColorType.KEY_TEXT))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(android.graphics.Color.TRANSPARENT)
                setStroke(dp(1), this@KeyboardToolPanel.colors.get(ColorType.SUGGESTED_WORD))
            }
            setOnClickListener { settings(SettingsDestination.Toolbar) }
        }
        footer.addView(edit, FrameLayout.LayoutParams(dp(60), dp(26), Gravity.END or Gravity.CENTER_VERTICAL))
        content.addView(footer, -1, dp(32))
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
            cell(button(if (locked) label("已锁定", "Locked") else label("单次", "Once"), locked) { locked = !locked; drawSymbols(anchor) })
            cell(button("▲") { if (page > 0) { page--; drawSymbols(anchor) } }.apply { isEnabled = page > 0; alpha = if (isEnabled) 1f else .45f })
            cell(button("▼") { if (page + 1 < pages) { page++; drawSymbols(anchor) } }.apply { isEnabled = page + 1 < pages; alpha = if (isEnabled) 1f else .45f })
            cell(button("⌫") { send(KeyCode.DELETE) })
        }, -1, dp(39))
    }

    private fun media(anchor: View, gif: Boolean) {
        val content = show(anchor) ?: return
        val type = if (gif) "image/gif" else "image/*"
        val uri = PanelMediaPicker.selected(ime, gif)
        content.cell(button(label("从设备选择", "Choose from device") + if (gif) " GIF" else label("贴纸", " sticker")) {
            close()
            PanelMediaPicker.open(ime, gif)
        })
        if (uri != null) content.cell(button(label("插入已选文件", "Insert selected file")) {
            val editor = ime.currentInputEditorInfo
            val mime = runCatching { ime.contentResolver.getType(uri) }.getOrNull()
            val connection = ime.currentInputConnection
            val ok = editor != null && connection != null && mime != null && ClipDescription.compareMimeTypes(mime, type)
                && EditorInfoCompat.getContentMimeTypes(editor).any { ClipDescription.compareMimeTypes(mime, it) }
                && runCatching { InputConnectionCompat.commitContent(connection, editor,
                    InputContentInfoCompat(uri, ClipDescription("Media", arrayOf(mime)), null),
                    InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) }.getOrDefault(false)
            if (ok) close() else Toast.makeText(ime, label("此输入框无法插入该图片", "This field cannot insert this image"), Toast.LENGTH_SHORT).show()
        })
        content.addView(button(label("返回", "Back")) { menu(anchor, false) }, -1, dp(38))
    }
}

