package com.yuhantey.ereaderstats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.SeekBar
import kotlin.math.max

/** Use the system slider for tapping, dragging, keyboard navigation and accessibility. */
class JournalChart(
    context: Context,
    private val values: DoubleArray,
    private val kind: Kind,
    private val labels: List<String>,
    private val onSelect: (Int) -> String
) : SeekBar(context) {
    enum class Kind { MONTH, HOUR, WEEK }

    private val d = resources.displayMetrics.density
    private val textSizePx = (resources.configuration.screenWidthDp * .028f).coerceIn(10f, 17f) * d
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        strokeWidth = 1.25f * d
        textSize = textSizePx
        textAlign = Paint.Align.CENTER
    }
    private val peak = values.indices.maxByOrNull { values[it] } ?: 0

    init {
        thumb = null
        progressDrawable = null
        background = null
        max = values.lastIndex
        keyProgressIncrement = 1
        progress = peak
        contentDescription = onSelect(peak)
        setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                contentDescription = onSelect(value)
                invalidate()
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = if (values.size == 1) 0 else w / (2 * values.size)
        setPadding(inset, 0, inset, 0)
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width.toFloat() / values.size
        val gap = slot * when {
            kind == Kind.HOUR -> .38f
            values.size == 1 -> .88f
            values.size < 6 -> .58f
            else -> .29f
        }
        val bottom = height - textSizePx * 1.8f
        val top = if (kind == Kind.HOUR) slot * 1.3f else 2 * d
        val maxValue = values[peak].coerceAtLeast(1e-9)
        for (i in values.indices) {
            val left = slot * i + gap / 2
            val right = slot * (i + 1) - gap / 2
            val bar = (values[i] / maxValue * (bottom - top)).toFloat()
            val y = bottom - if (bar > 0) max(d, bar) else 0f
            if (i == progress || kind == Kind.HOUR) {
                canvas.drawRect(left, y, right, bottom, ink)
                if (i == progress && (kind == Kind.HOUR || bar == 0f)) {
                    canvas.drawCircle(slot * (i + .5f), y - slot.coerceAtMost(10 * d) * .68f,
                        (slot * .29f).coerceIn(1.5f * d, 3 * d), ink)
                }
            } else if (bar > 0) {
                canvas.save()
                canvas.clipRect(left, y, right, bottom)
                var x = left - bar
                while (x < right) {
                    canvas.drawLine(x, bottom, x + bar, y, ink)
                    x += 4.2f * d
                }
                canvas.restore()
            }
        }
        ink.strokeWidth = d
        canvas.drawLine(0f, bottom, width.toFloat(), bottom, ink)
        ink.strokeWidth = 1.25f * d
        fun label(value: String, x: Float) {
            val half = ink.measureText(value) / 2
            canvas.drawText(value, x.coerceIn(half, max(half, width - half)), height - 4 * d, ink)
        }
        if (kind == Kind.HOUR) {
            val midnight = context.getString(R.string.chart_midnight)
            label(midnight, 0f)
            label(context.getString(R.string.chart_noon), width / 2f)
            label(midnight, width.toFloat())
        } else if (kind == Kind.WEEK || labels.first().length == 3) {
            labels.forEachIndexed { i, s -> label(s.take(1), slot * (i + .5f)) }
        } else {
            // Leave room for the year, even across a long all-time history.
            val count = (width / ink.measureText(" Dec 2026  ")).toInt().coerceIn(1, labels.size)
            repeat(count) {
                val i = if (count == 1) 0 else (it * labels.lastIndex / (count - 1))
                label(labels[i], slot * (i + .5f))
            }
        }
    }
}

/** One horizontal bar split into parts, each with its own black-and-white pattern. */
class ShareBarView(context: Context, private val parts: DoubleArray) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1f * density }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (16 * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val total = parts.sum()
        if (total <= 0) return
        var x = 0f
        val h = height.toFloat()
        parts.forEachIndexed { i, v ->
            val w = (v / total * width).toFloat()
            drawPattern(canvas, i, x, 0f, x + w, h)
            canvas.drawRect(x, 0f, x + w, h, line)
            x += w
        }
    }

    fun drawPattern(canvas: Canvas, i: Int, l: Float, t: Float, r: Float, b: Float) = pattern(canvas, i, l, t, r, b, fill, line, density)

    companion object {
        /** Patterns in order: solid, dots, diagonal, vertical lines, white. */
        fun pattern(canvas: Canvas, i: Int, l: Float, t: Float, r: Float, b: Float, fill: Paint, line: Paint, density: Float) {
            when (i % 5) {
                0 -> canvas.drawRect(l, t, r, b, fill)
                1 -> {
                    val step = 5 * density
                    var y = t + step / 2
                    while (y < b) { var x = l + step / 2; while (x < r) { canvas.drawCircle(x, y, 1.2f * density, fill); x += step }; y += step }
                }
                2 -> {
                    canvas.save(); canvas.clipRect(l, t, r, b)
                    var x = l - (b - t)
                    while (x < r) { canvas.drawLine(x, b, x + (b - t), t, line); x += 6 * density }
                    canvas.restore()
                }
                3 -> { var x = l + 3 * density; while (x < r) { canvas.drawLine(x, t, x, b, line); x += 5 * density } }
                else -> Unit
            }
        }
    }
}

/** Small legend square matching ShareBarView's patterns. */
class SwatchView(context: Context, private val index: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1.2f * density }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (12 * density).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(canvas: Canvas) {
        ShareBarView.pattern(canvas, index, 0f, 0f, width.toFloat(), height.toFloat(), fill, line, density)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), line)
    }
}
