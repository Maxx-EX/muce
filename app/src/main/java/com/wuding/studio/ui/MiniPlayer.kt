package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * 首页底部迷你播放条：点按播放/暂停，长按导入本地音乐。
 */
class MiniPlayer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "还没有音乐"
        set(v) { field = v; invalidate() }
    var subtitle: String = "长按导入本地音频"
        set(v) { field = v; invalidate() }
    var playing: Boolean = false
        set(v) { field = v; invalidate() }
    var progress: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    var onClick: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF8C9AB4.toInt() }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val progPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val playPath = Path()
    private var thumbShader: Shader? = null
    private var progShader: Shader? = null
    private var pressed = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPress = Runnable { onLongClick?.invoke() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        thumbShader = RadialGradient(
            w * 0.1f, h * 0.5f, h * 0.9f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt(), 0xFF36225E.toInt()),
            null, Shader.TileMode.CLAMP
        )
        progShader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt()), null, Shader.TileMode.CLAMP
        )
        titlePaint.textSize = context.spPx(13.5f)
        subPaint.textSize = context.spPx(10.5f)
        notePaint.textSize = context.spPx(16f)
    }

    override fun onDraw(canvas: Canvas) {
        if (rect.isEmpty) return
        val scale = if (pressed) 0.98f else 1f
        canvas.save()
        canvas.scale(scale, scale, width / 2f, height / 2f)

        face.color = 0xD20A1220.toInt()
        canvas.drawRoundRect(rect, context.dp(20f), context.dp(20f), face)
        stroke.color = Color.argb(30, 140, 210, 255)
        stroke.strokeWidth = context.dp(0.9f)
        canvas.drawRoundRect(rect, context.dp(20f), context.dp(20f), stroke)

        val cy = height / 2f
        val thumbR = context.dp(19f)
        val thumbCx = context.dp(18f) + thumbR
        thumbPaint.shader = thumbShader
        canvas.drawCircle(thumbCx, cy, thumbR, thumbPaint)
        val fm = notePaint.fontMetrics
        val nw = notePaint.measureText("♪")
        canvas.drawText("♪", thumbCx - nw / 2f, cy - (fm.ascent + fm.descent) / 2f, notePaint)

        val tx = thumbCx + thumbR + context.dp(12f)
        canvas.drawText(title, tx, cy - context.dp(3f), titlePaint)
        canvas.drawText(subtitle, tx, cy + context.dp(14f), subPaint)

        val icx = width - context.dp(30f)
        iconPaint.style = Paint.Style.FILL
        if (playing) {
            val bw = context.dp(3.2f)
            val bh = context.dp(13f)
            canvas.drawRoundRect(
                RectF(icx - bw - context.dp(4f), cy - bh / 2, icx - context.dp(4f), cy + bh / 2), 2f, 2f, iconPaint
            )
            canvas.drawRoundRect(
                RectF(icx + context.dp(4f), cy - bh / 2, icx + context.dp(4f) + bw, cy + bh / 2), 2f, 2f, iconPaint
            )
        } else {
            playPath.reset()
            playPath.moveTo(icx - context.dp(4f), cy - context.dp(8f))
            playPath.lineTo(icx + context.dp(9f), cy)
            playPath.lineTo(icx - context.dp(4f), cy + context.dp(8f))
            playPath.close()
            canvas.drawPath(playPath, iconPaint)
        }

        if (progress > 0f) {
            val r = context.dp(1.2f)
            progPaint.shader = progShader
            canvas.drawRoundRect(
                RectF(
                    context.dp(18f), height - context.dp(7f),
                    (width - context.dp(18f)) * progress, height - context.dp(4.5f)
                ), r, r, progPaint
            )
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                downX = event.x
                downY = event.y
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > slop) {
                    pressed = false
                    removeCallbacks(longPress)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val was = pressed
                pressed = false
                invalidate()
                if (was) {
                    performClick()
                    onClick?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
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
