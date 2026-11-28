package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** 悬浮窗 / 播放器里用的矢量图标按钮，避免依赖图标字体 */
class IconButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Kind { PLAY, PAUSE, PREV, NEXT, MINIMIZE, CLOSE, MUSIC, OPEN, LOCK, UNLOCK, TIMER, REC }

    var kind: Kind = Kind.PLAY
        set(v) { field = v; invalidate() }

    var tint: Int = Color.WHITE
        set(v) { field = v; paint.color = v; invalidate() }

    /** 圆形底：0 表示不画 */
    var bubbleColor: Int = 0
        set(v) { field = v; invalidate() }

    var onClick: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var pressed = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val def = context.dpi(40f)
        setMeasuredDimension(resolveSize(def, widthMeasureSpec), resolveSize(def, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val s = minOf(width, height) / 2f
        if (bubbleColor != 0) {
            paint.style = Paint.Style.FILL
            paint.color = bubbleColor
            canvas.drawCircle(cx, cy, s - context.dp(1f), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = tint
        paint.alpha = if (pressed) 170 else 255

        val u = s * 0.42f
        canvas.save()
        canvas.translate(cx, cy)
        when (kind) {
            Kind.LOCK, Kind.UNLOCK -> {
                val bw = u * 1.6f
                val bh = u * 1.25f
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(RectF(-bw / 2f, -u * 0.1f, bw / 2f, -u * 0.1f + bh), u * 0.16f, u * 0.16f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = u * 0.16f
                val left = if (kind == Kind.UNLOCK) -bw * 0.18f else -bw * 0.3f
                canvas.drawArc(RectF(left, -u * 1.35f, left + bw * 0.6f, u * 0.15f), 180f, 180f, false, paint)
                paint.style = Paint.Style.FILL
            }

            Kind.REC -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = u * 0.16f
                canvas.drawCircle(0f, 0f, u * 0.95f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(0f, 0f, u * 0.5f, paint)
            }

            Kind.TIMER -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = u * 0.16f
                canvas.drawCircle(0f, 0f, u * 0.95f, paint)
                canvas.drawLine(0f, -u * 0.55f, 0f, 0f, paint)
                canvas.drawLine(0f, 0f, u * 0.45f, u * 0.25f, paint)
                paint.style = Paint.Style.FILL
            }

            Kind.PLAY -> {
                path.reset()
                path.moveTo(-u * 0.55f, -u)
                path.lineTo(u * 0.95f, 0f)
                path.lineTo(-u * 0.55f, u)
                path.close()
                canvas.drawPath(path, paint)
            }
            Kind.PAUSE -> {
                val bw = u * 0.34f
                val bh = u * 1.9f
                val rr = RectF(-bw - u * 0.18f, -bh / 2, -u * 0.18f, bh / 2)
                canvas.drawRoundRect(rr, bw / 2, bw / 2, paint)
                rr.set(u * 0.18f, -bh / 2, bw + u * 0.18f, bh / 2)
                canvas.drawRoundRect(rr, bw / 2, bw / 2, paint)
            }
            Kind.PREV, Kind.NEXT -> {
                val dir = if (kind == Kind.NEXT) 1f else -1f
                path.reset()
                path.moveTo(-dir * u * 0.9f, -u * 0.9f)
                path.lineTo(dir * u * 0.72f, 0f)
                path.lineTo(-dir * u * 0.9f, u * 0.9f)
                path.close()
                canvas.drawPath(path, paint)
                val barW = u * 0.24f
                val rr = RectF()
                // 竖条贴着箭头外侧，左右边界按 dir 计算，避免出现负宽度
                if (dir > 0) rr.set(u * 0.78f, -u * 0.95f, u * 0.78f + barW, u * 0.95f)
                else rr.set(-u * 0.78f - barW, -u * 0.95f, -u * 0.78f, u * 0.95f)
                canvas.drawRoundRect(rr, barW / 2, barW / 2, paint)
            }
            Kind.MINIMIZE -> {
                val rr = RectF(-u, -u * 0.12f, u, u * 0.12f)
                canvas.drawRoundRect(rr, u * 0.1f, u * 0.1f, paint)
            }
            Kind.CLOSE -> {
                canvas.save()
                canvas.rotate(45f)
                val rr = RectF(-u * 0.12f, -u * 0.9f, u * 0.12f, u * 0.9f)
                canvas.drawRoundRect(rr, u * 0.1f, u * 0.1f, paint)
                canvas.restore()
                canvas.save()
                canvas.rotate(-45f)
                val rr2 = RectF(-u * 0.12f, -u * 0.9f, u * 0.12f, u * 0.9f)
                canvas.drawRoundRect(rr2, u * 0.1f, u * 0.1f, paint)
                canvas.restore()
            }
            Kind.MUSIC -> {
                paint.strokeWidth = u * 0.16f
                paint.style = Paint.Style.STROKE
                canvas.drawLine(u * 0.35f, -u * 0.8f, u * 0.35f, u * 0.5f, paint)
                canvas.drawLine(u * 0.35f, -u * 0.8f, u, -u, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(u * 0.05f, u * 0.62f, u * 0.32f, paint)
                canvas.drawCircle(-u * 0.62f, u * 0.78f, u * 0.32f, paint)
            }
            Kind.OPEN -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = u * 0.16f
                val rr = RectF(-u * 0.85f, -u * 0.85f, u * 0.85f, u * 0.85f)
                canvas.drawRoundRect(rr, u * 0.2f, u * 0.2f, paint)
                canvas.drawLine(0f, -u * 0.4f, 0f, u * 0.4f, paint)
                canvas.drawLine(-u * 0.4f, 0f, u * 0.4f, 0f, paint)
                paint.style = Paint.Style.FILL
            }
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                isPressed = true
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                pressed = false
                isPressed = false
                invalidate()
                performClick()
                onClick?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                isPressed = false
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
