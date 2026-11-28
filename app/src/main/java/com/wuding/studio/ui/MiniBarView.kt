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
 * 定时模式会整条切换成「大号倒计时」，计时中仍然可以暂停/继续、点开大窗。
 * 长按 10 秒锁定（条边框会画一圈进度），锁上之后拖动/点击都解不开，只能再长按 10 秒。
 */
class MiniBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var title: String = "Muce"
        set(v) { if (field != v) { field = v; invalidate() } }
    var artist: String = "选择一首歌开始"
        set(v) { if (field != v) { field = v; invalidate() } }
    var playing: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var progress: Float = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (field != c) { field = c; invalidate() }
        }

    /** 倒计时模式：整条变成计时器 */
    var timerMode: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var timerText: String = "25:00"
        set(v) { if (field != v) { field = v; invalidate() } }
    var timerRunning: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var timerFinished: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var timerFraction: Float = 1f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (field != c) { field = c; invalidate() }
        }

    /** 0..1 的长按进度，锁环 */
    var holdProgress: Float = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (field != c) { field = c; invalidate() }
        }

    var locked: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    var onToggle: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onExpand: (() -> Unit)? = null
    var onTimerToggle: (() -> Unit)? = null
    var onHoldStart: (() -> Unit)? = null
    var onHoldCancel: (() -> Unit)? = null
    var onTouchDown: (() -> Unit)? = null
    var onDrag: ((Float, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF8C9AB4.toInt() }
    private val timerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val timerLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF8C9AB4.toInt() }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val progPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val ringRect = RectF()
    private val playRect = RectF()
    private val nextRect = RectF()
    private val triangle = Path()
    private var discShader: Shader? = null
    private var progShader: Shader? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        ringRect.set(context.dp(2f), context.dp(2f), w - context.dp(2f), h - context.dp(2f))
        discShader = RadialGradient(
            -w * 0.12f, -h * 0.3f, h * 0.9f,
            intArrayOf(0xFF8CF6FF.toInt(), 0xFF56B9FF.toInt(), 0xFF7B5BFF.toInt(), 0xFF2A1B5E.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
        progShader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt()), null, Shader.TileMode.CLAMP)
        titlePaint.textSize = context.spPx(12.5f)
        artistPaint.textSize = context.spPx(9.5f)
        timerPaint.textSize = context.spPx(21f)
        timerLabelPaint.textSize = context.spPx(9f)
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

        val discR = h * 0.33f
        val discCx = context.dp(11f) + discR
        discPaint.shader = discShader
        canvas.drawCircle(discCx, cy, discR, discPaint)
        val glyph = if (timerMode) "⏱" else "M"
        val fm = glyphPaint.fontMetrics
        val gw = glyphPaint.measureText(glyph)
        canvas.drawText(glyph, discCx - gw / 2f, cy - (fm.ascent + fm.descent) / 2f, glyphPaint)

        stroke.color = 0x33FFFFFF
        stroke.strokeWidth = context.dp(1.2f)
        canvas.drawCircle(discCx, cy, discR + context.dp(2.5f), stroke)
        stroke.color = 0xFF9BE9FF.toInt()
        val arcRect = RectF(
            discCx - discR - context.dp(2.5f), cy - discR - context.dp(2.5f),
            discCx + discR + context.dp(2.5f), cy + discR + context.dp(2.5f)
        )
        val frac = if (timerMode) timerFraction else progress
        canvas.drawArc(arcRect, -90f, 360f * frac, false, stroke)

        val textLeft = discCx + discR + context.dp(10f)
        val playCx = width - context.dp(27f)
        val nextCx = playCx - context.dp(37f)
        val textRight = if (timerMode) playCx - context.dp(16f) else nextCx - context.dp(15f)
        val maxW = (textRight - textLeft).coerceAtLeast(context.dp(20f))

        if (timerMode) {
            val label = when {
                locked -> "已锁定 · 长按 10 秒解锁"
                timerFinished -> "时间到 · 点开收尾"
                timerRunning -> "专注计时中"
                else -> "已暂停"
            }
            canvas.drawText(timerText, textLeft, cy + context.dp(1f), timerPaint)
            val labelText = TextUtils.ellipsize(label, timerLabelPaint, maxW, TextUtils.TruncateAt.END)
            canvas.drawText(labelText, 0, labelText.length, textLeft, cy + context.dp(15f), timerLabelPaint)
        } else {
            val titleText = TextUtils.ellipsize(title, titlePaint, maxW, TextUtils.TruncateAt.END)
            val artistText = TextUtils.ellipsize(artist, artistPaint, maxW, TextUtils.TruncateAt.END)
            canvas.drawText(titleText, 0, titleText.length, textLeft, cy - context.dp(3f), titlePaint)
            canvas.drawText(artistText, 0, artistText.length, textLeft, cy + context.dp(11f), artistPaint)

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
        }

        // 播放 / 暂停（计时模式下是暂停/继续计时）
        playRect.set(playCx - context.dp(15f), cy - context.dp(15f), playCx + context.dp(15f), cy + context.dp(15f))
        face.color = 0x3356E1FF
        canvas.drawCircle(playCx, cy, context.dp(15f), face)
        iconPaint.style = Paint.Style.FILL
        val showPause = if (timerMode) timerRunning else playing
        if (showPause) {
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

        // 底部进度
        if (!timerMode && progress > 0f) {
            progPaint.shader = progShader
            val trackLeft = discCx + discR + context.dp(10f)
            val trackRight = width - context.dp(14f)
            val bottom = h - context.dp(5f)
            canvas.drawRoundRect(
                RectF(trackLeft, bottom, trackLeft + (trackRight - trackLeft) * progress, bottom + context.dp(2f)),
                context.dp(1f), context.dp(1f), progPaint
            )
        }

        // 已锁定的小锁标记
        if (locked && holdProgress <= 0f) {
            val lx = width - context.dp(13f)
            val ly = context.dp(8f)
            iconPaint.style = Paint.Style.FILL
            iconPaint.color = 0xFF9BE9FF.toInt()
            canvas.drawRoundRect(RectF(lx - context.dp(3f), ly, lx + context.dp(3f), ly + context.dp(5f)), 1.5f, 1.5f, iconPaint)
            stroke.color = 0xFF9BE9FF.toInt()
            stroke.strokeWidth = context.dp(1.1f)
            canvas.drawArc(RectF(lx - context.dp(2.2f), ly - context.dp(3.6f), lx + context.dp(2.2f), ly + context.dp(1.2f)), 180f, 180f, false, stroke)
            iconPaint.color = Color.WHITE
        }

        // 长按锁环
        if (holdProgress > 0f) {
            stroke.color = 0xFF56E1FF.toInt()
            stroke.strokeWidth = context.dp(2f)
            canvas.drawRoundRect(ringRect, h / 2f, h / 2f, stroke)
            stroke.color = 0xFFB9F4FF.toInt()
            stroke.strokeWidth = context.dp(2f)
            canvas.drawArc(ringRect, -90f, 360f * holdProgress, false, stroke)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                onTouchDown?.invoke()
                onHoldStart?.invoke()
                alpha = 1f
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && (Math.hypot(dx.toDouble(), dy.toDouble()) > slop)) {
                    dragging = true
                    onHoldCancel?.invoke()
                    holdProgress = 0f
                }
                if (dragging && !locked) {
                    onDrag?.invoke(dx, dy)
                    downX = event.rawX
                    downY = event.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                val held = holdProgress >= 0.999f
                onHoldCancel?.invoke()
                holdProgress = 0f
                if (dragging) {
                    onDragEnd?.invoke()
                } else if (!held) {
                    val x = event.x
                    val y = event.y
                    when {
                        playRect.contains(x, y) ->
                            if (timerMode) onTimerToggle?.invoke() else onToggle?.invoke()
                        !timerMode && nextRect.contains(x, y) -> onNext?.invoke()
                        else -> onExpand?.invoke()
                    }
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                onHoldCancel?.invoke()
                holdProgress = 0f
                if (dragging) onDragEnd?.invoke()
                dragging = false
            }
        }
        return true
    }
}
