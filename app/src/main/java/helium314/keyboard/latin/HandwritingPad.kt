// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import kotlinx.coroutines.*
import java.io.DataInputStream

/** Single-character recognition using stroke order, direction and relative position. */
private object StrokeDictionary {
    private data class Glyph(val text: String, val shape: ByteArray)
    private var index: Map<Int, List<Glyph>>? = null

    @Synchronized private fun load(context: Context): Map<Int, List<Glyph>> {
        index?.let { return it }
        val groups = mutableMapOf<Int, MutableList<Glyph>>()
        DataInputStream(context.assets.open("handwriting/strokes.bin").buffered()).use { input ->
            while (input.available() > 0) {
                val text = String(Character.toChars(input.readInt()))
                val strokes = input.readUnsignedByte()
                val bytes = ByteArray(strokes * 12)
                input.readFully(bytes)
                groups.getOrPut(strokes) { mutableListOf() }.add(Glyph(text, bytes))
            }
        }
        return groups.also { index = it }
    }

    fun candidates(context: Context, strokes: List<List<PointF>>): List<String> {
        val all = strokes.flatten()
        val left = all.minOf { it.x }; val right = all.maxOf { it.x }
        val top = all.minOf { it.y }; val bottom = all.maxOf { it.y }
        val scale = 250f / maxOf(right - left, bottom - top, 1f)
        val points = strokes.flatMap { sampleTrace(it, 6) }
        val shape = FloatArray(points.size * 2)
        points.forEachIndexed { i, p ->
            shape[2*i] = 127 + (p.x - (left + right)/2) * scale
            shape[2*i+1] = 127 + (p.y - (top + bottom)/2) * scale
        }
        return load(context)[strokes.size].orEmpty().map { glyph ->
            var error = 0f
            for (i in shape.indices) {
                val delta = shape[i] - (glyph.shape[i].toInt() and 255)
                error += delta * delta
            }
            glyph.text to error
        }.sortedBy { it.second }.take(12).map { it.first }
    }
}

internal class HandwritingPad(context: Context, private val insert: (String) -> Unit, back: () -> Unit) : LinearLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recognition: Job? = null
    private val strokes = mutableListOf<List<PointF>>()
    private val candidates = LinearLayout(context)
    private val colors = Settings.getValues().mColors
    private val zh = resources.configuration.locale.language == "zh"
    private fun dp(n: Int) = (resources.displayMetrics.density*n + .5f).toInt()
    private fun control(text: String, action: () -> Unit) = TextView(context).apply {
        this.text = text
        textSize = 17f
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        setTextColor(colors.get(ColorType.KEY_TEXT))
        isFocusable = true
        setOnClickListener { action() }
    }
    private val pad = object : View(context) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.get(ColorType.KEY_TEXT)
            strokeWidth = dp(3).toFloat()
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        var current = mutableListOf<PointF>()
        override fun onDraw(canvas: Canvas) {
            for (line in strokes + listOf(current)) {
                if (line.isEmpty()) continue
                path.reset()
                path.moveTo(line.first().x, line.first().y)
                for (p in line) path.lineTo(p.x, p.y)
                canvas.drawPath(path, ink)
                if (line.size == 1) canvas.drawPoint(line.first().x, line.first().y, ink)
            }
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { recognition?.cancel(); candidates.removeAllViews(); current.clear() }
                MotionEvent.ACTION_CANCEL -> { current.clear(); refresh(); invalidate(); return true }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
                else -> return true
            }
            for (i in 0 until event.historySize) current.add(PointF(event.getHistoricalX(i), event.getHistoricalY(i)))
            current.add(PointF(event.x, event.y))
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                strokes.add(current.toList())
                current.clear()
                refresh()
            }
            invalidate()
            return true
        }
    }
    init {
        orientation = VERTICAL
        addView(HorizontalScrollView(context).apply { addView(candidates) }, -1, dp(46))
        pad.setBackgroundColor(colors.get(ColorType.KEY_BACKGROUND))
        pad.contentDescription = if (zh) "中文手写区" else "Chinese handwriting area"
        addView(pad, LayoutParams(-1, 0, 1f))
        addView(LinearLayout(context).apply {
            addView(control(if (zh) "返回" else "Back", back))
            addView(control(if (zh) "撤一笔" else "Undo stroke") { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex); refresh(); pad.invalidate() })
            addView(control(if (zh) "清空" else "Clear") { clearInk() })
        }, -1, dp(42))
        refresh()
    }
    private fun clearInk() { strokes.clear(); pad.invalidate(); refresh() }
    private fun refresh() {
        recognition?.cancel()
        candidates.removeAllViews()
        if (strokes.isEmpty()) {
            candidates.addView(TextView(context).apply {
                text = if (zh) "请按笔顺写一个汉字" else "Write one Chinese character"
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, 0, 0)
                setTextColor(colors.get(ColorType.KEY_TEXT))
            }, -2, dp(46))
            return
        }
        val snapshot = strokes.toList()
        recognition = scope.launch {
            val words = withContext(Dispatchers.Default) { StrokeDictionary.candidates(context.applicationContext, snapshot) }
            for (word in words) candidates.addView(control(word) { insert(word); clearInk() }, -2, dp(46))
        }
    }
    override fun onDetachedFromWindow() { scope.cancel(); super.onDetachedFromWindow() }
}
