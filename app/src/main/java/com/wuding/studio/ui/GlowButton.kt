package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * 主操作按钮：外发光 + 青紫渐变圆角 + 主副标题 + 右侧箭头。
 * 按下有缩放和压暗反馈，抬起回调 onClick。
 */
class GlowButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "启动悬浮窗"
        set(v) { field = v; invalidate() }
    var subtitle: String = "无定 · 轻触即展开"
        set(v) { field = v; invalidate() }
    var enabledLook: Boolean = true
        set(v) { field = v; isEnabled = v; invalidate() }

    var onClick: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium; color = Color.WHITE; letterSpacing = 0.06f
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.regular; color = 0xCCEAF6FF.toInt(); letterSpacing = 0.03f
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.light; color = Color.WHITE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var shader: Shader? = null
    private var glowShader: Shader? = null
    private var downX = 0f
    private var downY = 0f
    private var pressed = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longRunnable = Runnable { onLongClick?.invoke() }

    private fun build() {
        if (width == 0 || height == 0) return
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(0xFF56E1FF.toInt(), 0xFF7C8CFF.toInt(), 0xFFB47CFF.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        glowShader = RadialGradient(
            width.toFloat() / 2f, height.toFloat() / 2f, width * 0.75f,
            intArrayOf(0x6656E1FF, 0x338B7CFF, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        titlePaint.textSize = context.spPx(17f)
        subPaint.textSize = context.spPx(11.5f)
        arrowPaint.textSize = context.spPx(24f)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        build()
    }

    override fun onDraw(canvas: Canvas) {
        if (rect.isEmpty) return
        val r = context.dp(22f)
        val scale = if (pressed) 0.985f else 1f
        canvas.save()
        canvas.scale(scale, scale, width / 2f, height / 2f)

        glowPaint.shader = glowShader
        glowPaint.alpha = if (enabledLook) 200 else 60
        canvas.drawRoundRect(rect, r, r, glowPaint)

        face.shader = shader
        face.alpha = if (enabledLook) 255 else 90
        canvas.drawRoundRect(rect, r, r, face)

        stroke.color = Color.argb(if (pressed) 120 else 70, 255, 255, 255)
        stroke.strokeWidth = context.dp(1f)
        canvas.drawRoundRect(rect, r, r, stroke)

        // 文本整体左对齐留白
        val left = context.dp(24f)
        canvas.drawText(title, left, height / 2f + context.dp(2f), titlePaint)
        canvas.drawText(subtitle, left, height / 2f + context.dp(24f), subPaint)

        arrowPaint.color = Color.argb(210, 255, 255, 255)
        canvas.drawText("›", width - context.dp(30f), height / 2f + context.dp(8f), arrowPaint)

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                downX = event.x
                downY = event.y
                postDelayed(longRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
                if (Build.VERSION.SDK_INT >= 21) animate().cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > slop) {
                    pressed = false
                    removeCallbacks(longRunnable)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longRunnable)
                val wasPressed = pressed
                pressed = false
                invalidate()
                if (wasPressed) {
                    performClick()
                    onClick?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRunnable)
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
