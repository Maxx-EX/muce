package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * 启动页徽标：呼吸光晕 + 旋转渐变环 + 轨道点 + 中央「M」。
 */
class EmblemView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        color = Color.WHITE
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()
    private var glowShader: Shader? = null
    private var sweep: Shader? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val def = context.dpi(150f)
        val ws = resolveSize(def, widthMeasureSpec)
        val hs = resolveSize(def, heightMeasureSpec)
        val side = minOf(ws, hs, def * 2)
        setMeasuredDimension(side, side)
    }

    private fun build() {
        val w = width.toFloat()
        if (w <= 0) return
        val colors = intArrayOf(
            0x0056E1FF, 0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt(), 0x005CF2C0, 0x0056E1FF
        )
        sweep = SweepGradient(0f, 0f, colors, floatArrayOf(0f, 0.25f, 0.55f, 0.8f, 1f))
        glowShader = RadialGradient(
            0f, 0f, w * 0.62f,
            intArrayOf(0x5556E1FF, 0x228B7CFF, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        ring.strokeWidth = context.dp(1.6f)
        dot.color = 0xFFFFFFFF.toInt()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        build()
        text.textSize = w * 0.36f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val t = (System.nanoTime() - t0) / 1_000_000_000f
        val cx = w / 2f
        val cy = h / 2f
        val breathe = 0.72f + 0.28f * sin(t * 1.7f)

        glow.shader = glowShader
        glow.alpha = (150 * breathe).toInt()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, w * 0.62f, glow)
        canvas.restore()

        val r = w * 0.40f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(t * 42f)
        ring.shader = sweep
        canvas.drawCircle(0f, 0f, r, ring)
        canvas.restore()

        // 内圈细线
        ring.shader = null
        ring.strokeWidth = context.dp(0.8f)
        ring.color = Color.argb(70, 180, 225, 255)
        canvas.drawCircle(cx, cy, r * 0.80f, ring)

        // 轨道点
        val ang = t * 1.25f
        val ox = cx + cos(ang) * r
        val oy = cy + sin(ang) * r
        canvas.drawCircle(ox, oy, context.dp(2.6f), dot)
        dot.color = Color.argb(90, 150, 230, 255)
        canvas.drawCircle(ox, oy, context.dp(6.5f), dot)
        dot.color = Color.WHITE

        // 中央「M」
        text.color = Color.argb((232 * breathe + 20).toInt().coerceIn(0, 255), 245, 250, 255)
        val fm = text.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        val glyph = "M"
        val tw = text.measureText(glyph)
        canvas.drawText(glyph, cx - tw / 2f, baseline, text)
        dot.color = Color.WHITE

        postInvalidateOnAnimation()
    }
}
