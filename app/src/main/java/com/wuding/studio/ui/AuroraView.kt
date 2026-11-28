package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 极光背景：底色渐变 + 两团缓慢漂移的光雾 + 细网格 + 星尘。
 * 纯 Canvas 绘制，不依赖任何第三方库，掉帧风险低（30fps 节流）。
 */
class AuroraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val THEME_AURORA = 0
        const val THEME_INK = 1
    }

    var theme: Int = THEME_AURORA
        set(v) {
            field = v
            rebuildShaders()
            invalidate()
        }

    /** 整体亮度，0.4~1.0，首页背景用 0.55，启动页用 1.0 */
    var glow: Float = 1f
        set(v) {
            field = v
            invalidate()
        }

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var w = 0
    private var h = 0
    private var baseShader: Shader? = null
    private var blobShaderA: Shader? = null
    private var blobShaderB: Shader? = null
    private var blobShaderC: Shader? = null

    private val t0 = System.nanoTime()
    private var lastFrame = 0L
    private val dust = Array(28) { Dust() }

    private class Dust {
        var x = Random.nextFloat()
        var y = Random.nextFloat()
        var r = 0.6f + Random.nextFloat() * 1.8f
        var speed = 0.004f + Random.nextFloat() * 0.018f
        var phase = Random.nextFloat() * 6.28f
    }

    private fun colors(): IntArray = when (theme) {
        THEME_INK -> intArrayOf(0xFF6E7BFF.toInt(), 0xFFB55CFF.toInt(), 0xFF3FD8C8.toInt())
        else -> intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt(), 0xFF5CF2C0.toInt())
    }

    override fun onSizeChanged(width: Int, height: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(width, height, oldw, oldh)
        w = width
        h = height
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (w <= 0 || h <= 0) return
        val c = colors()
        baseShader = LinearGradient(
            0f, 0f, w * 0.35f, h.toFloat(),
            intArrayOf(
                0xFF05070C.toInt(),
                0xFF070C16.toInt(),
                0xFF04060B.toInt()
            ), null, Shader.TileMode.CLAMP
        )

        val a = Color.argb((90 * glow).toInt(), Color.red(c[0]), Color.green(c[0]), Color.blue(c[0]))
        val b = Color.argb((78 * glow).toInt(), Color.red(c[1]), Color.green(c[1]), Color.blue(c[1]))
        val cc = Color.argb((55 * glow).toInt(), Color.red(c[2]), Color.green(c[2]), Color.blue(c[2]))

        val r1 = maxOf(w, h) * 0.62f
        val r2 = maxOf(w, h) * 0.52f
        val r3 = maxOf(w, h) * 0.42f
        blobShaderA = RadialGradient(0f, 0f, r1, intArrayOf(a, Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blobShaderB = RadialGradient(0f, 0f, r2, intArrayOf(b, Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blobShaderC = RadialGradient(0f, 0f, r3, intArrayOf(cc, Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)

        linePaint.color = Color.argb(18, 120, 190, 255)
        linePaint.strokeWidth = context.dp(0.7f)
        dustPaint.color = Color.argb(210, 210, 245, 255)
    }

    override fun onDraw(canvas: Canvas) {
        if (w == 0 || h == 0) return
        val now = System.nanoTime()
        val t = (now - t0) / 1_000_000_000f

        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), basePaint.apply { shader = baseShader })

        val c = colors()
        canvas.save()
        canvas.translate(
            w * 0.30f + sin(t * 0.23f) * w * 0.10f,
            h * 0.22f + cos(t * 0.19f) * h * 0.06f
        )
        blobPaint.shader = blobShaderA
        canvas.drawCircle(0f, 0f, maxOf(w, h) * 0.62f, blobPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(
            w * 0.88f + cos(t * 0.17f) * w * 0.08f,
            h * 0.63f + sin(t * 0.26f) * h * 0.07f
        )
        blobPaint.shader = blobShaderB
        canvas.drawCircle(0f, 0f, maxOf(w, h) * 0.52f, blobPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(
            w * 0.12f + sin(t * 0.33f) * w * 0.05f,
            h * 0.92f + cos(t * 0.21f) * h * 0.04f
        )
        blobPaint.shader = blobShaderC
        canvas.drawCircle(0f, 0f, maxOf(w, h) * 0.42f, blobPaint)
        canvas.restore()

        // 细网格
        val step = context.dp(52f)
        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h.toFloat(), linePaint)
            x += step
        }
        var y = 0f
        while (y <= h) {
            canvas.drawLine(0f, y, w.toFloat(), y, linePaint)
            y += step
        }

        // 星尘缓慢上升
        for (d in dust) {
            d.y -= d.speed * 0.01f
            if (d.y < -0.02f) {
                d.y = 1.02f
                d.x = Random.nextFloat()
            }
            val px = d.x * w + sin(t * 0.5f + d.phase) * context.dp(6f)
            val py = d.y * h
            val alpha = (120 + 100 * sin(t * 0.8f + d.phase)).toInt().coerceIn(20, 220)
            dustPaint.color = Color.argb(alpha, Color.red(c[0]), Color.green(c[0]), Color.blue(c[0]))
            canvas.drawCircle(px, py, context.dp(d.r), dustPaint)
        }

        // 顶部压暗，保证标题清晰
        basePaint.shader = null
        basePaint.color = Color.argb(80, 0, 0, 0)
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.16f, basePaint)

        if (now - lastFrame > 33_000_000L) {
            lastFrame = now
            postInvalidateOnAnimation()
        }
    }
}
