package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View

/** 计时器表盘：进度环 + 大号 mm:ss */
class CountdownView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var remainingMs: Long = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var totalMs: Long = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var running: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var finished: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.regular
        color = 0xFF8C9AB4.toInt()
        textAlign = Paint.Align.CENTER
    }
    private var shader: Shader? = null
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val r = minOf(w, h) / 2f - context.dp(6f)
        shader = SweepGradient(0f, 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt(), 0xFF5CF2C0.toInt(), 0xFF56E1FF.toInt()),
            floatArrayOf(0f, 0.4f, 0.75f, 1f))
        track.strokeWidth = context.dp(6f)
        arc.strokeWidth = context.dp(6f)
        timePaint.textSize = r * 0.42f
        labelPaint.textSize = r * 0.15f
        rect.set(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        track.color = 0x1FFFFFFF
        canvas.drawArc(rect, -90f, 360f, false, track)

        val fraction = if (totalMs > 0) (remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
        arc.shader = if (finished) LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(0xFFFF9E9E.toInt(), 0xFFFFD166.toInt()), null, Shader.TileMode.CLAMP) else shader
        if (fraction > 0f) canvas.drawArc(rect, -90f, 360f * fraction, false, arc)

        val total = (remainingMs / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val text = if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
        canvas.drawText(text, cx, cy + timePaint.textSize * 0.35f, timePaint)

        val label = when {
            finished -> "时间到"
            running -> "进行中"
            remainingMs > 0 && remainingMs < totalMs -> "已暂停"
            else -> "准备开始"
        }
        canvas.drawText(label, cx, cy + timePaint.textSize * 0.35f + labelPaint.textSize * 2.2f, labelPaint)
    }
}
