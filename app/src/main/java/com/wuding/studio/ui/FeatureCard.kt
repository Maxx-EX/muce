package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 首页功能卡：左侧光点图标 + 标题 + 当前值 + 说明。
 * 点按有轻微缩放反馈。
 */
class FeatureCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "功能"
        set(v) { field = v; invalidate() }
    var value: String = ""
        set(v) { field = v; invalidate() }
    var hint: String = ""
        set(v) { field = v; invalidate() }
    var glyph: String = "◇"
        set(v) { field = v; invalidate() }
    var accent: Int = 0xFF56E1FF.toInt()
        set(v) { field = v; iconShader = null; invalidate() }

    var onClick: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF7E8CA6.toInt() }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var iconShader: Shader? = null
    private val rect = RectF()
    private var pressed = false

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        iconShader = RadialGradient(
            w * 0.12f, h * 0.5f, w * 0.55f,
            intArrayOf(alpha(accent, 70), alpha(accent, 0)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        titlePaint.textSize = context.spPx(14.5f)
        valuePaint.textSize = context.spPx(12.5f)
        hintPaint.textSize = context.spPx(10.5f)
        glyphPaint.textSize = context.spPx(15f)
    }

    private fun alpha(color: Int, a: Int): Int = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))

    override fun onDraw(canvas: Canvas) {
        if (rect.isEmpty) return
        val scale = if (pressed) 0.96f else 1f
        canvas.save()
        canvas.scale(scale, scale, width / 2f, height / 2f)

        iconPaint.shader = iconShader
        canvas.drawRoundRect(rect, context.dp(18f), context.dp(18f), iconPaint)

        face.color = 0xC40A1220.toInt()
        canvas.drawRoundRect(rect, context.dp(18f), context.dp(18f), face)

        stroke.color = Color.argb(38, 120, 210, 255)
        stroke.strokeWidth = context.dp(0.9f)
        canvas.drawRoundRect(rect, context.dp(18f), context.dp(18f), stroke)

        val pad = context.dp(14f)
        // 图标圆
        val cx = pad + context.dp(14f)
        val cy = pad + context.dp(15f)
        face.color = alpha(accent, 34)
        canvas.drawCircle(cx, cy, context.dp(14f), face)
        val gw = glyphPaint.measureText(glyph)
        val fm = glyphPaint.fontMetrics
        canvas.drawText(glyph, cx - gw / 2f, cy - (fm.ascent + fm.descent) / 2f, glyphPaint)

        // 右侧：标题 / 值 / 说明
        val tx = cx + context.dp(14f) + context.dp(10f)
        canvas.drawText(title, tx, pad + context.dp(20f), titlePaint)

        valuePaint.color = accent
        canvas.drawText(value, tx, pad + context.dp(38f), valuePaint)

        canvas.drawText(hint, tx, pad + context.dp(54f), hintPaint)

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                pressed = false
                invalidate()
                performClick()
                onClick?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
