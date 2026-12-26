package com.devalexbyte.rawloom.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.devalexbyte.rawloom.gl.HistogramData

class HistogramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var data: HistogramData? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val fillPath = Path()
    private val linePath = Path()

    fun setHistogram(histogramData: HistogramData?) {
        data = histogramData
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val hist = data ?: return
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val w = (width - paddingLeft - paddingRight).toFloat()
        val h = (height - paddingTop - paddingBottom).toFloat()
        if (w <= 0f || h <= 0f) return

        drawChannel(canvas, hist.red, 0x40EF5350, 0xCCEF5350.toInt(), left, top, w, h)
        drawChannel(canvas, hist.green, 0x4066BB6A, 0xCC66BB6A.toInt(), left, top, w, h)
        drawChannel(canvas, hist.blue, 0x4042A5F5, 0xCC42A5F5.toInt(), left, top, w, h)
        drawChannel(canvas, hist.luma, 0x28FFFFFF, 0xAAFFFFFF.toInt(), left, top, w, h)
    }

    private fun drawChannel(
        canvas: Canvas,
        bins: FloatArray,
        fillColor: Int,
        strokeColor: Int,
        left: Float,
        top: Float,
        w: Float,
        h: Float
    ) {
        if (bins.isEmpty()) return
        val stepX = w / (bins.size - 1).coerceAtLeast(1)
        val bottom = top + h

        fillPath.reset()
        linePath.reset()
        fillPath.moveTo(left, bottom)

        bins.forEachIndexed { idx, v ->
            val x = left + idx * stepX
            val y = top + h * (1f - v.coerceIn(0f, 1f))
            fillPath.lineTo(x, y)
            if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }
        fillPath.lineTo(left + w, bottom)
        fillPath.close()

        fillPaint.color = fillColor
        strokePaint.color = strokeColor
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(linePath, strokePaint)
    }
}
