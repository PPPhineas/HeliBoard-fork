// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.Patterns
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import kotlinx.coroutines.*

class ClipboardPreview(context: Context, attrs: AttributeSet?) : ImageView(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val edge = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(edge, edge)
    }
}

internal class ClipboardAdapter(
    val click: (ClipboardRow) -> Unit,
    val pin: (ClipboardRow.Entry) -> Unit
) : ListAdapter<ClipboardRow, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<ClipboardRow>() {
    override fun areItemsTheSame(a: ClipboardRow, b: ClipboardRow) =
        if (a is ClipboardRow.Entry && b is ClipboardRow.Entry) a.key == b.key else a == b
    override fun areContentsTheSame(a: ClipboardRow, b: ClipboardRow) =
        a == b && (a !is ClipboardRow.Entry || b !is ClipboardRow.Entry || (a.pinned == b.pinned && a.time == b.time))
}) {
    var selection: Set<String> = emptySet()
    private val palette get() = Settings.getValues().mColors
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    fun stopLoading() = scope.coroutineContext.cancelChildren()

    override fun getItemViewType(position: Int) = if (getItem(position) is ClipboardRow.Heading) 0 else 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val view = TextView(parent.context).apply {
                typeface = KeyboardTypeface.medium
                textSize = 13f
                setTextColor(androidx.core.graphics.ColorUtils.blendARGB(
                    palette.get(ColorType.STRIP_BACKGROUND), palette.get(ColorType.KEY_TEXT), .55f))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(8.dpToPx(resources), 0, 0, 0)
                layoutParams = StaggeredGridLayoutManager.LayoutParams(-1, 28.dpToPx(resources)).apply { isFullSpan = true }
            }
            return object : RecyclerView.ViewHolder(view) {}
        }
        val card = LayoutInflater.from(parent.context).inflate(R.layout.clipboard_entry_key, parent, false)
        val gap = 4.dpToPx(parent.resources)
        card.layoutParams = StaggeredGridLayoutManager.LayoutParams(-1, -2).apply {
            setMargins(gap, 0, gap, gap * 2)
        }
        return CardHolder(card)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        if (row is ClipboardRow.Heading) (holder.itemView as TextView).setText(row.title)
        else (holder as CardHolder).bind(row)
    }
    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        (holder as? CardHolder)?.previewJob?.cancel()
    }

    inner class CardHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val image: ImageView = view.findViewById(R.id.clipboard_entry_image_content)
        private val label: TextView = view.findViewById(R.id.clipboard_entry_text_content)
        private val body: View = view.findViewById(R.id.clipboard_card_body)
        private val icon: ImageView = view.findViewById(R.id.clipboard_card_icon)
        private val badge: ImageView = view.findViewById(R.id.clipboard_entry_pinned_icon)
        var previewJob: Job? = null
        init {
            label.setTextColor(palette.get(ColorType.KEY_TEXT))
            KeyboardTypeface.customTypeface()?.let { label.typeface = it }
            icon.setColorFilter(palette.get(ColorType.KEY_ICON))
            badge.setColorFilter(palette.get(ColorType.KEY_ICON))
            view.setOnClickListener { currentList.getOrNull(bindingAdapterPosition)?.let(click) }
            view.setOnLongClickListener {
                val entry = currentList.getOrNull(bindingAdapterPosition) as? ClipboardRow.Entry ?: return@setOnLongClickListener false
                pin(entry)
                true
            }
        }

        fun bind(row: ClipboardRow) {
            previewJob?.cancel()
            val res = itemView.resources
            val entry = row as? ClipboardRow.Entry
            val selected = entry != null && entry.key in selection
            itemView.background = GradientDrawable().apply {
                cornerRadius = 8.dpToPx(res).toFloat()
                setColor(palette.get(if (selected) ColorType.FUNCTIONAL_KEY_BACKGROUND else ColorType.KEY_BACKGROUND))
            }
            badge.isVisible = selected || entry?.pinned == true
            if (badge.isVisible) {
                badge.setImageResource(if (selected) R.drawable.ic_tools_done else R.drawable.ic_clipboard_pin_rounded)
                badge.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.get(ColorType.FUNCTIONAL_KEY_BACKGROUND))
                }
            }
            image.setImageDrawable(null)
            image.isVisible = false
            label.text = null
            body.isVisible = true
            icon.isVisible = false
            itemView.contentDescription = null
            itemView.isClickable = entry != null || (row is ClipboardRow.Tip && row.text == R.string.clipboard_choose_screenshots)
            itemView.isLongClickable = entry != null
            when (row) {
                is ClipboardRow.Photo -> {
                    body.isVisible = false
                    image.isVisible = true
                    itemView.contentDescription = row.shot.name
                    image.setImageResource(android.R.drawable.ic_menu_gallery)
                    val size = res.displayMetrics.widthPixels / 2
                    previewJob = scope.launch {
                        val bitmap = withContext(Dispatchers.IO) { screenshotThumbnail(resolver = itemView.context.contentResolver, uri = row.shot.uri, size = size) }
                        if (bitmap != null) image.setImageBitmap(bitmap)
                    }
                }
                is ClipboardRow.Clip -> {
                    if (row.clip.filename != null) {
                        row.clip.setImageAndDescription(image, label)
                        image.isVisible = true
                        body.isVisible = !label.text.isNullOrEmpty()
                        itemView.contentDescription = row.clip.text
                    } else {
                        label.text = row.clip.text?.take(1000)
                        val text = label.text
                        if (text.length in 6..24 && Patterns.PHONE.matcher(text).matches()) showIcon(R.drawable.ic_clip_call, false)
                    }
                }
                is ClipboardRow.Tip -> {
                    showIcon(row.icon, true)
                    label.setText(row.text)
                }
                is ClipboardRow.Heading -> Unit
            }
        }

        private fun showIcon(resource: Int, tip: Boolean) {
            val res = icon.resources
            icon.isVisible = true
            icon.setImageResource(resource)
            val edge = (if (tip) 24 else 16).dpToPx(res)
            icon.layoutParams = icon.layoutParams.apply { width = edge; height = edge }
            val pad = if (tip) 4.dpToPx(res) else 0
            icon.setPadding(pad, pad, pad, pad)
            icon.background = if (tip) GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.get(ColorType.FUNCTIONAL_KEY_BACKGROUND))
            } else null
        }
    }
}
