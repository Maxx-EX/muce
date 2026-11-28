package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** 曲库行：序号 / 歌名 / 艺人 / 绑定状态；点按播放，长按重新绑定 */
class SongRowView(context: Context) : View(context) {

    var index: Int = 0
    var title: String = ""
    var artist: String = ""
    var bound: Boolean = false
    var active: Boolean = false
    var playing: Boolean = false

    var onTap: (() -> Unit)? = null
    var onLongTap: (() -> Unit)? = null

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = 0xFF5C6B82.toInt() }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; color = Color.WHITE }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular; color = 0xFF7E8CA6.toInt() }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.regular }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val badgeRect = RectF()

    private val handler = Handler(Looper.getMainLooper())
    private var pressed = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPress = Runnable { if (pressed) { pressed = false; onLongTap?.invoke() } }

    private var phase = 0f
    private val bars: Runnable = object : Runnable {
        override fun run() {
            phase += 0.18f
            if (playing) {
                invalidate()
                handler.postDelayed(this, 60)
            }
        }
    }

    fun bind(i: Int, t: String, a: String, b: Boolean, act: Boolean, play: Boolean) {
        index = i
        title = t
        artist = a
        bound = b
        active = act
        playing = play
        if (play) {
            handler.removeCallbacks(bars)
            handler.post(bars)
        } else {
            handler.removeCallbacks(bars)
            phase = 0f
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        numPaint.textSize = context.spPx(10f)
        titlePaint.textSize = context.spPx(12.5f)
        artistPaint.textSize = context.spPx(9.5f)
        badgePaint.textSize = context.spPx(8.5f)
    }

    override fun onDraw(canvas: Canvas) {
        if (rect.isEmpty) return
        val h = height.toFloat()
        val scale = if (pressed) 0.985f else 1f
        canvas.save()
        canvas.scale(scale, scale, width / 2f, h / 2f)

        face.color = if (active) 0x2A56E1FF else 0x0CFFFFFF
        canvas.drawRoundRect(rect, context.dp(14f), context.dp(14f), face)
        stroke.color = if (active) 0x4D56E1FF else 0x0FFFFFFF
        stroke.strokeWidth = context.dp(0.8f)
        canvas.drawRoundRect(rect, context.dp(14f), context.dp(14f), stroke)

        if (active) {
            barPaint.color = 0xFF9BE9FF.toInt()
            canvas.drawRoundRect(RectF(0f, h * 0.22f, context.dp(3f), h * 0.78f), context.dp(2f), context.dp(2f), barPaint)
        }

        val pad = context.dp(14f)
        canvas.drawText(String.format("%02d", index + 1), pad, h / 2f + context.dp(4f), numPaint)

        val textLeft = pad + context.dp(26f)
        // 右侧徽标 + 播放指示
        val rightPad = if (playing) context.dp(40f) else context.dp(16f)
        val badgeW = context.dp(42f)
        val badgeRight = width - rightPad - context.dp(8f)
        badgeRect.set(badgeRight - badgeW, h / 2f - context.dp(9f), badgeRight, h / 2f + context.dp(9f))
        face.color = if (bound) 0x2A5CF2C0 else 0x14FFFFFF
        canvas.drawRoundRect(badgeRect, context.dp(9f), context.dp(9f), face)
        badgePaint.color = if (bound) 0xFF8BF3CE.toInt() else 0xFF8C9AB4.toInt()
        val badgeText = if (bound) "已绑定" else "未绑定"
        val bw = badgePaint.measureText(badgeText)
        canvas.drawText(badgeText, badgeRect.centerX() - bw / 2f, badgeRect.centerY() + context.dp(3f), badgePaint)

        val maxW = (badgeRect.left - textLeft - context.dp(10f)).coerceAtLeast(context.dp(40f))
        val t = TextUtils.ellipsize(title, titlePaint, maxW, TextUtils.TruncateAt.END)
        val a = TextUtils.ellipsize(artist.ifBlank { "未知艺人" }, artistPaint, maxW, TextUtils.TruncateAt.END)
        canvas.drawText(t, 0, t.length, textLeft, h / 2f - context.dp(2f), titlePaint)
        canvas.drawText(a, 0, a.length, textLeft, h / 2f + context.dp(12f), artistPaint)

        if (playing) {
            val bx = width - rightPad + context.dp(2f)
            barPaint.color = 0xFF9BE9FF.toInt()
            for (k in 0 until 3) {
                val bh = (context.dp(4f) + (kotlin.math.sin((phase + k * 0.6f).toDouble()) * 0.5 + 0.5) * context.dp(7f)).toFloat()
                canvas.drawRoundRect(
                    RectF(bx + k * context.dp(5f), h / 2f - bh / 2f, bx + k * context.dp(5f) + context.dp(2.6f), h / 2f + bh / 2f),
                    context.dp(1.3f), context.dp(1.3f), barPaint
                )
            }
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                invalidate()
                handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed && (Math.abs(event.x - width / 2f) > width || Math.abs(event.y - height / 2f) > height)) {
                    handler.removeCallbacks(longPress)
                    pressed = false
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                val was = pressed
                pressed = false
                invalidate()
                if (was) {
                    performClick()
                    onTap?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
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
