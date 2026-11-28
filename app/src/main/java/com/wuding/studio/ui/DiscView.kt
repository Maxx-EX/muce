package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

/**
 * 专辑盘：渐变盘面 + 进度环 + 中央字标。
 * 播放时盘面缓慢旋转，暂停时静止。
 */
class DiscView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var spinning: Boolean = true
        set(v) { if (field != v) { field = v; invalidate() } }

    var progress: Float = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (field != c) { field = c; invalidate() }
        }

    var glyph: String = "M"
        set(v) { if (field != v) { field = v; invalidate() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        color = Color.WHITE
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = RectF()
    private var faceShader: Shader? = null
    private var ringShader: Shader? = null
    private var glowShader: Shader? = null
    private var angle = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val r = minOf(w, h) / 2f
        faceShader = SweepGradient(
            0f, 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt(), 0xFF2A1B5E.toInt(), 0xFF5CF2C0.toInt(), 0xFF56E1FF.toInt()),
            floatArrayOf(0f, 0.32f, 0.56f, 0.8f, 1f)
        )
        ringShader = LinearGradient(-r, r, r, -r, intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt()), null, Shader.TileMode.CLAMP)
        glowShader = RadialGradient(0f, 0f, r * 1.45f,
            intArrayOf(0x5556E1FF, Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        ring.strokeWidth = context.dp(2f)
        glyphPaint.textSize = r * 0.7f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f - context.dp(4f)
        if (spinning) angle += 0.55f

        glow.shader = glowShader
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, r * 1.45f, glow)

        canvas.save()
        canvas.rotate(angle)
        fill.shader = faceShader
        canvas.drawCircle(0f, 0f, r, fill)
        canvas.restore()

        // 中心暗盘 + 字标
        inner.color = 0xE6050A12.toInt()
        canvas.drawCircle(0f, 0f, r * 0.56f, inner)
        val fm = glyphPaint.fontMetrics
        val tw = glyphPaint.measureText(glyph)
        canvas.drawText(glyph, -tw / 2f, -(fm.ascent + fm.descent) / 2f, glyphPaint)

        // 进度环
        ring.shader = null
        ring.color = 0x33FFFFFF
        arc.set(-r, -r, r, r)
        canvas.drawArc(arc, -90f, 360f, false, ring)
        ring.shader = ringShader
        canvas.drawArc(arc, -90f, 360f * progress, false, ring)
        canvas.restore()

        if (spinning) postInvalidateOnAnimation()
    }
}
