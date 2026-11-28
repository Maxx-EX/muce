package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

/**
 * 悬浮球本体：渐变实心圆 + 旋转细环 + 中央「无」。
 * 手势由 FloatService 统一处理，本视图只负责画。
 */
class BubbleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        color = Color.WHITE
    }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fillShader: Shader? = null
    private var ringShader: Shader? = null
    private val t0 = System.nanoTime()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val r = minOf(w, h) / 2f
        fillShader = RadialGradient(
            -r * 0.35f, -r * 0.4f, r * 1.5f,
            intArrayOf(0xFF7CF6FF.toInt(), 0xFF56B9FF.toInt(), 0xFF6B5BFF.toInt(), 0xFF241A55.toInt()),
            floatArrayOf(0f, 0.42f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        ringShader = SweepGradient(
            0f, 0f,
            intArrayOf(0x0056E1FF, 0xFF9BF0FF.toInt(), 0x0056E1FF, 0xFF8B7CFF.toInt(), 0x0056E1FF),
            floatArrayOf(0f, 0.3f, 0.5f, 0.8f, 1f)
        )
        ring.strokeWidth = context.dp(1.6f)
        glyph.textSize = r * 0.78f
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - context.dp(3f)
        val t = (System.nanoTime() - t0) / 1_000_000_000f
        val breathe = 0.5f + 0.5f * sin(t * 1.9f)

        fill.shader = fillShader
        canvas.drawCircle(cx, cy, r, fill)

        // 顶部高光
        highlight.color = Color.argb((70 + 30 * breathe).toInt(), 255, 255, 255)
        canvas.drawCircle(cx - r * 0.28f, cy - r * 0.32f, r * 0.30f, highlight)

        // 旋转外环
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(t * 55f)
        ring.shader = ringShader
        canvas.drawCircle(0f, 0f, r, ring)
        canvas.restore()

        // 内圈
        ring.shader = null
        ring.color = Color.argb(80, 220, 245, 255)
        ring.strokeWidth = context.dp(0.8f)
        canvas.drawCircle(cx, cy, r * 0.74f, ring)

        // 「无」
        val fm = glyph.fontMetrics
        val tw = glyph.measureText("无")
        glyph.color = Color.argb(240, 255, 255, 255)
        canvas.drawText("无", cx - tw / 2f, cy - (fm.ascent + fm.descent) / 2f, glyph)

        postInvalidateOnAnimation()
    }
}
