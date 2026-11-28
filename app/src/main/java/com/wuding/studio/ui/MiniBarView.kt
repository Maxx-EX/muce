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
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * 悬浮迷你播放条：盘面 + 歌名 + 播放/下一首 + 细进度。
 * 自身处理手势：拖动交给宿主窗口，点按分区触发播放 / 切歌 / 展开。
 */
class MiniBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "Muce"
        set(v) { field = v; invalidate() }
    var artist: String = "选择一首歌开始"
        set(v) { field = v; invalidate() }
    var playing: Boolean = false
        set(v) { field = v; invalidate() }
    var progress: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    var onToggle: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onExpand: (() -> Unit)? = null
    var onLongPress: (() -> Unit)? = null
    var onTouchDown: (() -> Unit)? = null
    var onDrag: ((Float, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF8C9AB4.toInt() }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val progPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val playRect = RectF()
    private val nextRect = RectF()
    private val triangle = Path()
    private var discShader: Shader? = null
    private var progShader: Shader? = null
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        discShader = RadialGradient(
            -w * 0.12f, -h * 0.3f, h * 0.9f,
            intArrayOf(0xFF8CF6FF.toInt(), 0xFF56B9FF.toInt(), 0xFF7B5BFF.toInt(), 0xFF2A1B5E.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
        progShader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt()), null, Shader.TileMode.CLAMP)
        titlePaint.textSize = context.spPx(12.5f)
        artistPaint.textSize = context.spPx(9.5f)
        glyphPaint.textSize = h * 0.34f
    }

    override fun onDraw(canvas: Canvas) {
        if (rect.isEmpty) return
        val h = height.toFloat()
        val cy = h / 2f

        face.color = 0xE60A1220.toInt()
        canvas.drawRoundRect(rect, h / 2f, h / 2f, face)
        stroke.color = Color.argb(40, 150, 220, 255)
        stroke.strokeWidth = context.dp(0.9f)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, stroke)

        // 盘面
        val discR = h * 0.33f
        val discCx = context.dp(11f) + discR
        discPaint.shader = discShader
        canvas.drawCircle(discCx, cy, discR, discPaint)
        val fm = glyphPaint.fontMetrics
        val gw = glyphPaint.measureText("M")
        canvas.drawText("M", discCx - gw / 2f, cy - (fm.ascent + fm.descent) / 2f, glyphPaint)

        // 盘面外进度环
        stroke.color = 0x33FFFFFF
        stroke.strokeWidth = context.dp(1.2f)
        canvas.drawCircle(discCx, cy, discR + context.dp(2.5f), stroke)
        stroke.color = 0xFF9BE9FF.toInt()
        val ringRect = RectF(
            discCx - discR - context.dp(2.5f), cy - discR - context.dp(2.5f),
            discCx + discR + context.dp(2.5f), cy + discR + context.dp(2.5f)
        )
        canvas.drawArc(ringRect, -90f, 360f * progress, false, stroke)

        // 文本区
        val textLeft = discCx + discR + context.dp(10f)
        val playCx = width - context.dp(27f)
        val nextCx = playCx - context.dp(37f)
        val textRight = nextCx - context.dp(15f)
        val maxW = (textRight - textLeft).coerceAtLeast(context.dp(20f))
        val titleText = TextUtils.ellipsize(title, titlePaint, maxW, TextUtils.TruncateAt.END)
        val artistText = TextUtils.ellipsize(artist, artistPaint, maxW, TextUtils.TruncateAt.END)
        canvas.drawText(titleText, 0, titleText.length, textLeft, cy - context.dp(3f), titlePaint)
        canvas.drawText(artistText, 0, artistText.length, textLeft, cy + context.dp(11f), artistPaint)

        // 播放键
        playRect.set(playCx - context.dp(15f), cy - context.dp(15f), playCx + context.dp(15f), cy + context.dp(15f))
        face.color = 0x3356E1FF
        canvas.drawCircle(playCx, cy, context.dp(15f), face)
        iconPaint.style = Paint.Style.FILL
        if (playing) {
            val bw = context.dp(2.8f)
            val bh = context.dp(11f)
            canvas.drawRoundRect(RectF(playCx - bw - context.dp(3f), cy - bh / 2, playCx - context.dp(3f), cy + bh / 2), 2f, 2f, iconPaint)
            canvas.drawRoundRect(RectF(playCx + context.dp(3f), cy - bh / 2, playCx + context.dp(3f) + bw, cy + bh / 2), 2f, 2f, iconPaint)
        } else {
            triangle.reset()
            triangle.moveTo(playCx - context.dp(3f), cy - context.dp(6.5f))
            triangle.lineTo(playCx + context.dp(7f), cy)
            triangle.lineTo(playCx - context.dp(3f), cy + context.dp(6.5f))
            triangle.close()
            canvas.drawPath(triangle, iconPaint)
        }

        // 下一首
        nextRect.set(nextCx - context.dp(12f), cy - context.dp(12f), nextCx + context.dp(12f), cy + context.dp(12f))
        iconPaint.color = 0xCCD8E8FF.toInt()
        triangle.reset()
        triangle.moveTo(nextCx - context.dp(5f), cy - context.dp(6f))
        triangle.lineTo(nextCx + context.dp(4f), cy)
        triangle.lineTo(nextCx - context.dp(5f), cy + context.dp(6f))
        triangle.close()
        canvas.drawPath(triangle, iconPaint)
        canvas.drawRoundRect(RectF(nextCx + context.dp(4f), cy - context.dp(6f), nextCx + context.dp(6f), cy + context.dp(6f)), 1f, 1f, iconPaint)
        iconPaint.color = Color.WHITE

        // 底部进度
        if (progress > 0f) {
            progPaint.shader = progShader
            val trackLeft = discCx + discR + context.dp(10f)
            val trackRight = width - context.dp(14f)
            val bottom = h - context.dp(5f)
            canvas.drawRoundRect(
                RectF(trackLeft, bottom, trackLeft + (trackRight - trackLeft) * progress, bottom + context.dp(2f)),
                context.dp(1f), context.dp(1f), progPaint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                downTime = event.eventTime
                dragging = false
                onTouchDown?.invoke()
                alpha = 1f
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && (Math.hypot(dx.toDouble(), dy.toDouble()) > slop)) {
                    dragging = true
                }
                if (dragging) {
                    onDrag?.invoke(dx, dy)
                    downX = event.rawX
                    downY = event.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    onDragEnd?.invoke()
                } else {
                    val x = event.x
                    val y = event.y
                    val long = event.eventTime - downTime > ViewConfiguration.getLongPressTimeout()
                    when {
                        long -> onLongPress?.invoke()
                        playRect.contains(x, y) -> onToggle?.invoke()
                        nextRect.contains(x, y) -> onNext?.invoke()
                        else -> onExpand?.invoke()
                    }
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onDragEnd?.invoke()
                dragging = false
            }
        }
        return true
    }
}
