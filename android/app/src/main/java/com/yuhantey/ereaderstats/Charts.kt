package com.yuhantey.ereaderstats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.max

/**
 * Bar chart drawn for e-ink: pure black and white, no grey.
 * The highlighted bar is solid black; the others are outlined and striped,
 * so the difference shows on any e-ink screen.
 */
class BarsView(
    context: Context,
    private val values: DoubleArray,
    private val labels: List<String>,
    private val highlight: Int = -1,
    private val stripeOthers: Boolean = false,
    private val heightDp: Int = 110
) : View(context) {

    private val density = resources.displayMetrics.density
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f * density; textAlign = Paint.Align.CENTER }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, ((heightDp + 20) * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val labelSpace = 18 * density
        val top = 4 * density
        val bottom = height - labelSpace
        val n = values.size
        val slot = width.toFloat() / n
        val gap = if (n > 16) 2 * density else slot * 0.22f
        val maxV = max(values.maxOrNull() ?: 0.0, 0.0001)
        for (i in 0 until n) {
            val h = ((values[i] / maxV) * (bottom - top)).toFloat()
            val left = i * slot + gap / 2
            val right = (i + 1) * slot - gap / 2
            val y = bottom - max(h, if (values[i] > 0) 2 * density else 0f)
            if (!stripeOthers || i == highlight) {
                canvas.drawRect(left, y, right, bottom, solid)
            } else if (values[i] > 0) {
                canvas.drawRect(left, y, right, bottom, line)
                var sy = bottom - 3 * density
                while (sy > y) { canvas.drawLine(left, sy, right, sy, line); sy -= 4 * density }
            }
        }
        canvas.drawLine(0f, bottom, width.toFloat(), bottom, line)
        val every = if (n > 16) max(1, n / 6) else 1
        for (i in 0 until n) {
            if (labels.size > i && labels[i].isNotEmpty() && (i % every == 0 || i == highlight)) {
                canvas.drawText(labels[i], i * slot + slot / 2, height - 4 * density, text)
            }
        }
    }
}

/** One horizontal bar split into parts, each with its own black-and-white pattern. */
class ShareBarView(context: Context, private val parts: DoubleArray) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1.5f * density }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (26 * density).toInt())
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
