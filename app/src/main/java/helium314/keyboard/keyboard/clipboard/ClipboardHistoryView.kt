// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.prefs

class ClipboardHistoryView @JvmOverloads constructor(context: Context, attrs: AttributeSet?,
    defStyle: Int = R.attr.clipboardHistoryViewStyle) : LinearLayout(context, attrs, defStyle),
    ClipboardDao.Listener, SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = context.prefs()
    private val colors get() = Settings.getValues().mColors
    private val cards = ClipboardAdapter(::onClick, ::togglePin)
    private val selection = mutableSetOf<String>()
    private lateinit var list: RecyclerView
    private lateinit var action: KeyboardActionListener
    private lateinit var title: TextView
    private lateinit var history: ImageButton
    private lateinit var edit: ImageButton
    private lateinit var pin: ImageButton
    private lateinit var delete: ImageButton
    private var manager: ClipboardHistoryManager? = null
    private var editing = false
    private var loader: ScreenshotLoader? = null
    private var photos = emptyList<Screenshot>()
    private var folderError = false
    private var typingHeight = 0

    private val enabledHistory get() = prefs.getBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY)
    private val allowPhotos get() = enabledHistory && !Settings.getValues().mIsLocked && !Settings.getValues().mInputAttributes.mIsPasswordField
    private fun stored(key: String) = prefs.getStringSet(key, emptySet()).orEmpty()
    private fun dp(n: Int) = n.dpToPx(resources)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val settings = Settings.getValues()
        val width = ResourceUtils.getKeyboardWidth(context, settings)
        val height = maxOf(typingHeight, ResourceUtils.getSecondaryKeyboardHeight(resources, settings)) + paddingTop + paddingBottom
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    private fun initialize() {
        if (::list.isInitialized) return
        setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND))
        list = findViewById(R.id.clipboard_list)
        list.layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        list.itemAnimator = null
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            override fun onMove(rv: RecyclerView, holder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false
            override fun getSwipeDirs(rv: RecyclerView, holder: RecyclerView.ViewHolder): Int {
                val entry = cards.currentList.getOrNull(holder.bindingAdapterPosition) as? ClipboardRow.Entry
                return if (!editing && entry?.pinned == false) ItemTouchHelper.LEFT else 0
            }
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
                val entry = cards.currentList.getOrNull(holder.bindingAdapterPosition) as? ClipboardRow.Entry ?: return
                remove(listOf(entry))
            }
        }).attachToRecyclerView(list)

        val bar = KeyboardSwitcher.getInstance().clipboardStrip
        bar.removeAllViews()
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(0, 0, 0, 0)
        fun button(icon: Int, description: Int, click: () -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = context.getString(description)
            setColorFilter(colors.get(ColorType.KEY_ICON))
            background = InsetDrawable(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(this@ClipboardHistoryView.colors.get(ColorType.KEY_BACKGROUND))
            }, dp(5))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { click() }
            bar.addView(this, LayoutParams(dp(44), dp(44)))
        }
        button(R.drawable.ic_arrow_back, R.string.close_history) {
            action.onCodeInput(KeyCode.ALPHA, -1, -1, false)
        }
        title = TextView(context).apply {
            setTextColor(colors.get(ColorType.KEY_TEXT))
            textSize = 20f
            typeface = KeyboardTypeface.medium
            setPadding(dp(7), 0, 0, 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(title, LayoutParams(0, -1, 1f))
        history = button(R.drawable.ic_clip_toggle_on, R.string.enable_clipboard_history) {
            prefs.edit().putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, !enabledHistory).apply()
        }
        history.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Switch::class.java.name
                info.isCheckable = true
                info.isChecked = enabledHistory
            }
        }
        pin = button(R.drawable.ic_clipboard_pin_rounded, R.string.clipboard_toggle_pin) {
            selectedEntries().forEach(::togglePin)
            setEditing(false)
        }
        delete = button(R.drawable.sym_keyboard_delete_rounded, R.string.clipboard_delete_selected) {
            remove(selectedEntries())
            setEditing(false)
        }
        edit = button(R.drawable.ic_clip_edit, R.string.clipboard_edit) { setEditing(!editing) }
        (edit.layoutParams as LayoutParams).marginStart = dp(4)
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (enabled) setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startClipboardHistory(historyManager: ClipboardHistoryManager, keyboardActionListener: KeyboardActionListener) {
        initialize()
        action = keyboardActionListener
        historyManager.prepareClipboardHistory()
        typingHeight = KeyboardSwitcher.getInstance().mainKeyboardView?.measuredHeight ?: 0
        manager = historyManager
        historyManager.setHistoryChangeListener(this)
        list.adapter = cards
        setEditing(false)
        loadScreenshots()
        list.scrollToPosition(0)
    }

    fun stopClipboardHistory() {
        loader?.reset()
        loader = null
        photos = emptyList()
        manager?.setHistoryChangeListener(null)
        manager = null
        cards.stopLoading()
        cards.submitList(null)
        if (::list.isInitialized) list.adapter = null
    }

    private fun loadScreenshots() {
        loader?.reset()
        loader = null
        photos = emptyList()
        folderError = false
        render()
        val folder = prefs.getString(ScreenshotFolderActivity.FOLDER, null) ?: return
        if (!allowPhotos || manager == null) return
        val source = ScreenshotLoader(context, Uri.parse(folder), stored(PINNED_PHOTOS))
        loader = source
        source.registerListener(0) { sender, cursor ->
            if (sender === loader) {
                val result = cursor as? ScreenshotCursor
                folderError = result == null
                photos = result?.images.orEmpty()
                render()
            }
        }
        source.startLoading()
    }

    private fun render() {
        val historyManager = manager ?: return
        val settings = Settings.getValues()
        val entries = mutableListOf<ClipboardRow.Entry>()
        for (i in 0 until historyManager.getHistorySize())
            historyManager.getHistoryEntry(i)?.let { entries.add(ClipboardRow.Clip(it)) }
        if (allowPhotos) {
            val pinned = stored(PINNED_PHOTOS)
            val hidden = stored(HIDDEN_PHOTOS)
            val retention = settings.mClipboardHistoryRetentionTime
            val since = if (retention > 120) 0L else System.currentTimeMillis() - retention * 60000L
            val cleared = prefs.getLong(SCREENSHOTS_CLEARED_AT, 0L)
            for (shot in photos) {
                val key = shot.uri.toString()
                if (key !in hidden && (key in pinned || (shot.modified >= since && shot.modified > cleared)))
                    entries.add(ClipboardRow.Photo(shot, key in pinned))
            }
        }
        selection.retainAll(entries.mapTo(hashSetOf()) { it.key })
        val tips = buildList {
            if (!editing) {
                add(ClipboardRow.Tip(R.string.clipboard_tip_paste, R.drawable.sym_keyboard_clipboard_rounded))
                add(ClipboardRow.Tip(R.string.clipboard_tip_pin, R.drawable.ic_clipboard_pin_rounded))
                if (allowPhotos && (folderError || !prefs.contains(ScreenshotFolderActivity.FOLDER)))
                    add(ClipboardRow.Tip(R.string.clipboard_choose_screenshots, android.R.drawable.ic_menu_gallery))
            }
        }
        val changed = cards.selection != selection
        cards.selection = selection.toSet()
        cards.submitList(clipboardRows(entries, settings.mClipboardHistoryPinnedFirst, tips))
        if (changed) cards.notifyItemRangeChanged(0, cards.itemCount)
        title.text = if (editing) context.getString(R.string.clipboard_selected, selection.size) else context.getString(R.string.clipboard_title)
        pin.isVisible = editing
        delete.isVisible = editing
        pin.isEnabled = selection.isNotEmpty()
        delete.isEnabled = entries.any { it.key in selection && !it.pinned }
        history.isVisible = !editing
        history.setImageResource(if (enabledHistory) R.drawable.ic_clip_toggle_on else R.drawable.ic_clip_toggle_off)
        edit.setImageResource(if (editing) R.drawable.ic_tools_done else R.drawable.ic_clip_edit)
        edit.contentDescription = context.getString(if (editing) android.R.string.ok else R.string.clipboard_edit)
    }

    private fun selectedEntries() = cards.currentList.filterIsInstance<ClipboardRow.Entry>().filter { it.key in selection }

    private fun setEditing(value: Boolean) {
        editing = value
        selection.clear()
        render()
    }

    private fun onClick(row: ClipboardRow) {
        if (row is ClipboardRow.Tip && row.text == R.string.clipboard_choose_screenshots) {
            context.startActivity(Intent(context, ScreenshotFolderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (row !is ClipboardRow.Entry) return
        if (editing) {
            if (!selection.add(row.key)) selection.remove(row.key)
            render()
            return
        }
        action.onPressKey(KeyCode.NOT_SPECIFIED, 0, true, HapticEvent.KEY_PRESS)
        when (row) {
            is ClipboardRow.Photo -> action.onContent(InputContentInfoCompat(row.shot.uri, ClipDescription(row.shot.name, arrayOf(row.shot.mime)), null))
            is ClipboardRow.Clip -> if (row.clip.filename != null) action.onContent(row.clip.getContentInfo(context)) else action.onTextInput(row.clip.text)
        }
        action.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
        if (Settings.getValues().mAlphaAfterClipHistoryEntry)
            action.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    private fun togglePin(row: ClipboardRow.Entry) {
        when (row) {
            is ClipboardRow.Clip -> manager?.toggleClipPinned(row.clip.id)
            is ClipboardRow.Photo -> {
                val pins = stored(PINNED_PHOTOS).toMutableSet()
                if (!pins.add(row.key)) pins.remove(row.key)
                prefs.edit().putStringSet(PINNED_PHOTOS, pins).apply()
            }
        }
        render()
    }
    private fun remove(entries: List<ClipboardRow.Entry>) {
        val ids = entries.filterIsInstance<ClipboardRow.Clip>().mapTo(hashSetOf()) { it.clip.id }
        val historyManager = manager ?: return
        for (i in historyManager.getHistorySize() - 1 downTo 0)
            if (historyManager.getHistoryEntry(i)?.id in ids) historyManager.removeEntry(i)
        val hidden = entries.filterIsInstance<ClipboardRow.Photo>().filterNot { it.pinned }.map { it.key }
        if (hidden.isNotEmpty()) prefs.edit().putStringSet(HIDDEN_PHOTOS, stored(HIDDEN_PHOTOS) + hidden).apply()
        render()
    }

    override fun onClipInserted(position: Int) = render()
    override fun onClipsRemoved(position: Int, count: Int) = render()
    override fun onClipMoved(oldPosition: Int, newPosition: Int) = render()

    override fun onSharedPreferenceChanged(shared: SharedPreferences?, key: String?) {
        if (manager == null) return
        when (key) {
            ScreenshotFolderActivity.FOLDER, Settings.PREF_ENABLE_CLIPBOARD_HISTORY, PINNED_PHOTOS -> loadScreenshots()
            HIDDEN_PHOTOS, SCREENSHOTS_CLEARED_AT, Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST -> render()
        }
    }

    companion object {
        private const val PINNED_PHOTOS = "clipboard_pinned_screenshots"
        internal const val HIDDEN_PHOTOS = "clipboard_hidden_screenshots"
        internal const val SCREENSHOTS_CLEARED_AT = "clipboard_screenshots_cleared_at"
    }
}
