// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.AttributeSet
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.KeyDrawParams
import helium314.keyboard.keyboard.internal.KeyVisualAttributes
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.ClipboardHistoryManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.prefs

@SuppressLint("CustomViewStyleable")
class ClipboardHistoryView @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet?,
        defStyle: Int = R.attr.clipboardHistoryViewStyle
) : LinearLayout(context, attrs, defStyle),
    ClipboardDao.Listener, OnKeyEventListener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private val clipboardLayoutParams = ClipboardLayoutParams(context)
    private val pinIconId: Int
    private val keyBackgroundId: Int

    private lateinit var clipboardRecyclerView: ClipboardHistoryRecyclerView
    private lateinit var placeholderView: TextView
    private lateinit var clipboardAdapter: ClipboardAdapter
    private lateinit var screenshots: RecentScreenshotsView

    lateinit var keyboardActionListener: KeyboardActionListener
    private lateinit var clipboardHistoryManager: ClipboardHistoryManager

    init {
        val clipboardViewAttr = context.obtainStyledAttributes(attrs,
                R.styleable.ClipboardHistoryView, defStyle, R.style.ClipboardHistoryView)
        pinIconId = clipboardViewAttr.getResourceId(R.styleable.ClipboardHistoryView_iconPinnedClip, 0)
        clipboardViewAttr.recycle()
        @SuppressLint("UseKtx") // suggestion does not work
        val keyboardViewAttr = context.obtainStyledAttributes(attrs, R.styleable.KeyboardView, defStyle, R.style.KeyboardView)
        keyBackgroundId = keyboardViewAttr.getResourceId(R.styleable.KeyboardView_keyBackground, 0)
        keyboardViewAttr.recycle()
        fitsSystemWindows = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val res = context.resources
        // The main keyboard expands to the entire this {@link KeyboardView}.
        val width = ResourceUtils.getKeyboardWidth(context, Settings.getValues()) + paddingLeft + paddingRight
        val height = ResourceUtils.getSecondaryKeyboardHeight(res, Settings.getValues()) + paddingTop + paddingBottom
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initialize() { // needs to be delayed for access to ClipboardStrip, which is not a child of this view
        if (this::clipboardAdapter.isInitialized) return
        val colors = Settings.getValues().mColors
        clipboardAdapter = ClipboardAdapter(clipboardLayoutParams, this).apply {
            itemBackgroundId = keyBackgroundId
            pinnedIconResId = pinIconId
        }
        placeholderView = findViewById(R.id.clipboard_empty_view)
        screenshots = RecentScreenshotsView(context) { content ->
            keyboardActionListener.onContent(content)
            if (Settings.getValues().mAlphaAfterClipHistoryEntry)
                keyboardActionListener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
        }
        addView(screenshots, 0, LayoutParams(-1, -2))
        clipboardRecyclerView = findViewById<ClipboardHistoryRecyclerView>(R.id.clipboard_list).apply {
            layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
            @Suppress("deprecation") // "no cache" should be fine according to warning in https://developer.android.com/reference/android/view/ViewGroup#setPersistentDrawingCache(int)
            persistentDrawingCache = PERSISTENT_NO_CACHE
            placeholderView = this@ClipboardHistoryView.placeholderView
        }
        val clipboardStrip = KeyboardSwitcher.getInstance().clipboardStrip
        clipboardStrip.removeAllViews()
        val zh = resources.configuration.locale.language == "zh"
        fun text(zhText: String, english: String) = if (zh) zhText else english
        fun icon(id: Int, title: String, click: () -> Unit): ImageButton = ImageButton(context).apply {
            setImageResource(id)
            contentDescription = title
            setColorFilter(colors.get(ColorType.KEY_TEXT))
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setOnClickListener { click() }
            clipboardStrip.addView(this, dp(44), -1)
        }
        icon(R.drawable.ic_arrow_back, text("返回键盘", "Back to keyboard")) {
            keyboardActionListener.onCodeInput(KeyCode.ALPHA, -1, -1, false)
        }
        val title = TextView(context).apply {
            this.text = text("剪贴板", "Clipboard")
            setTextColor(colors.get(ColorType.KEY_TEXT))
            textSize = 19f
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        clipboardStrip.addView(title, LayoutParams(0, -1, 1f))
        val historySwitch = android.widget.Switch(context).apply {
            contentDescription = text("剪贴板历史记录", "Clipboard history")
            isChecked = Settings.getValues().mClipboardHistoryEnabled
            setOnCheckedChangeListener { _, checked ->
                context.prefs().edit().putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, checked).apply()
            }
        }
        clipboardStrip.addView(historySwitch)
        val pin = icon(pinIconId, text("固定或取消固定", "Toggle pin")) {
            selectedIds.toList().forEach(clipboardHistoryManager::toggleClipPinned)
            finishEditing()
        }
        val delete = icon(R.drawable.sym_keyboard_delete_rounded, text("删除所选", "Delete selected")) {
            for (pos in clipboardHistoryManager.getHistorySize()-1 downTo 0)
                if (clipboardHistoryManager.getHistoryEntry(pos)?.id in selectedIds) clipboardHistoryManager.removeEntry(pos)
            finishEditing()
        }
        val edit = icon(R.drawable.ic_edit, text("编辑", "Edit")) {
            editing = !editing
            if (!editing) selectedIds.clear()
            updateEditing()
            refreshScreenshots()
        }
        refreshControls = {
            pin.visibility = if (editing) View.VISIBLE else View.GONE
            delete.visibility = pin.visibility
            pin.isEnabled = selectedIds.isNotEmpty()
            delete.isEnabled = selectedIds.isNotEmpty()
            historySwitch.visibility = if (editing) View.GONE else View.VISIBLE
            edit.setImageResource(if (editing) R.drawable.ic_close_rounded else R.drawable.ic_edit)
            title.text = if (editing) text("已选 ", "Selected ") + selectedIds.size else text("剪贴板", "Clipboard")
        }
        updateEditing()
        findViewById<TextView>(R.id.clipboard_recent_title).apply {
            this.text = text("最近", "Recent")
            setTextColor(colors.get(ColorType.KEY_TEXT))
        }
        placeholderView.text = text("复制的内容会显示在这里", "Copied items appear here")
    }

    private val selectedIds = mutableSetOf<Long>()
    private var editing = false
    private var refreshControls: (() -> Unit)? = null
    private fun dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
    private fun updateEditing() {
        refreshControls?.invoke()
        clipboardAdapter.selectedIds = selectedIds
        clipboardAdapter.notifyDataSetChanged()
    }
    private fun finishEditing() {
        editing = false
        selectedIds.clear()
        updateEditing()
        refreshScreenshots()
    }

    private fun refreshScreenshots() {
        val settings = Settings.getValues()
        if (clipboardAdapter.clipboardHistoryManager != null && !editing && !settings.mIsLocked
            && !settings.mInputAttributes.mIsPasswordField
            && context.prefs().getBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY)) {
            screenshots.open()
        } else screenshots.close()
    }

    private fun setupClipKey(params: KeyDrawParams) {
        clipboardAdapter.apply {
            itemBackgroundId = keyBackgroundId
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
            itemTextSize = params.mLabelSize.toFloat()
        }
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (!enabled) return
        // TODO: Should use LAYER_TYPE_SOFTWARE when hardware acceleration is off?
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startClipboardHistory(
            historyManager: ClipboardHistoryManager,
            keyVisualAttr: KeyVisualAttributes?,
            editorInfo: EditorInfo,
            keyboardActionListener: KeyboardActionListener
    ) {
        clipboardHistoryManager = historyManager
        initialize()
        historyManager.prepareClipboardHistory()
        historyManager.setHistoryChangeListener(this)
        clipboardAdapter.clipboardHistoryManager = historyManager

        val params = KeyDrawParams()
        params.updateParams(clipboardLayoutParams.bottomRowKeyboardHeight, keyVisualAttr)
        val settings = Settings.getInstance()
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }
        setupClipKey(params)
        this.keyboardActionListener = keyboardActionListener
        finishEditing()

        placeholderView.apply {
            KeyboardTypeface.applyToTextView(this)
            setTextColor(params.mTextColor)
            textSize = 15f
        }
        clipboardRecyclerView.apply {
            adapter = clipboardAdapter
            val keyboardWidth = ResourceUtils.getKeyboardWidth(context, settings.current)
            layoutParams.width = keyboardWidth

            // set side padding
            val keyboardAttr = context.obtainStyledAttributes(
                null, R.styleable.Keyboard, R.attr.keyboardStyle, R.style.Keyboard)
            val leftPadding = (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardLeftPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            val rightPadding =  (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardRightPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            keyboardAttr.recycle()
            setPadding(leftPadding + dp(4), paddingTop, rightPadding + dp(4), paddingBottom)
        }


    }

    fun stopClipboardHistory() {
        if (!this::clipboardAdapter.isInitialized) return
        screenshots.close()
        clipboardRecyclerView.adapter = null
        clipboardHistoryManager.setHistoryChangeListener(null)
        clipboardAdapter.clipboardHistoryManager = null
    }

    override fun onKeyDown(clipId: Long) {
        keyboardActionListener.onPressKey(KeyCode.NOT_SPECIFIED, 0, true, HapticEvent.KEY_PRESS)
    }

    override fun onKeyUp(clipId: Long) {
        if (editing) {
            if (!selectedIds.add(clipId)) selectedIds.remove(clipId)
            updateEditing()
            keyboardActionListener.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
            return
        }
        val clipContent = clipboardHistoryManager.getHistoryEntryContent(clipId)
        if (clipContent?.filename != null) keyboardActionListener.onContent(clipContent.getContentInfo(context))
        else keyboardActionListener.onTextInput(clipContent?.text)
        keyboardActionListener.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
        if (Settings.getValues().mAlphaAfterClipHistoryEntry)
            keyboardActionListener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    override fun onClipInserted(position: Int) {
        clipboardAdapter.notifyItemInserted(position)
        clipboardRecyclerView.smoothScrollToPosition(position)
    }

    override fun onClipsRemoved(position: Int, count: Int) {
        clipboardAdapter.notifyItemRangeRemoved(position, count)
    }

    override fun onClipMoved(oldPosition: Int, newPosition: Int) {
        clipboardAdapter.notifyItemMoved(oldPosition, newPosition)
        clipboardAdapter.notifyItemChanged(newPosition)
        if (newPosition < oldPosition) clipboardRecyclerView.smoothScrollToPosition(newPosition)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (::screenshots.isInitialized && (key == ScreenshotFolderActivity.FOLDER || key == Settings.PREF_ENABLE_CLIPBOARD_HISTORY))
            refreshScreenshots()

        // The setting can only be changed from a settings screen, but adding it to this listener seems necessary: https://github.com/HeliBorg/HeliBoard/pull/1903#issuecomment-3478424606
        if (::clipboardHistoryManager.isInitialized && key == Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST) {
            // Ensure settings are reloaded first
            Settings.getInstance().onSharedPreferenceChanged(prefs, key)
            clipboardHistoryManager.sortHistoryEntries()
            clipboardAdapter.notifyDataSetChanged()
        }
    }
}
