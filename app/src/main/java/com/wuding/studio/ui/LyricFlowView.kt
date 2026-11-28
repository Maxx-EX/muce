package com.wuding.studio.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.wuding.studio.core.Lrc

/**
 * 会动的歌词：五行窗口。
 *  - 切行时整块歌词向上滑动（缓动 300ms），不是硬切
 *  - 当前行放大加粗 + 渐变高亮，前后行按距离淡出
 *  - 当前行按时间逐字变色（karaoke 效果），唱到哪里亮到哪里
 *  - 暂停时高亮呼吸变慢，播放时随进度流动
 */
class LyricFlowView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.regular
        textAlign = Paint.Align.CENTER
        color = 0xFF6B7A90.toInt()
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val karaokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.medium
        textAlign = Paint.Align.CENTER
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.regular
        textAlign = Paint.Align.CENTER
        color = 0xFF5C6B82.toInt()
    }

    private var lines: List<Lrc.Line> = emptyList()
    private var index = -1
    private var progress = 0f
    private var playing = false
    private var shift = 0f
    private var shiftAnim: ValueAnimator? = null
    private var breath = 0f
    private var breathDir = 1f

    fun setLyrics(newLines: List<Lrc.Line>) {
        if (lines.size == newLines.size && lines.firstOrNull()?.text == newLines.firstOrNull()?.text) {
            lines = newLines
            return
        }
        lines = newLines
        index = -1
        invalidate()
    }

    fun update(newIndex: Int, newProgress: Float, isPlaying: Boolean) {
        progress = newProgress.coerceIn(0f, 1f)
        playing = isPlaying
        if (newIndex != index) {
            val first = index < 0
            index = newIndex
            if (!first && newIndex >= 0) {
                shiftAnim?.cancel()
                shift = 1f
                shiftAnim = ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = 300
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        shift = it.animatedValue as Float
                        postInvalidateOnAnimation()
                    }
                    start()
                }
            }
        }
        if (playing) {
            breath += 0.05f
            if (breath > 1f) { breath = 1f; breathDir = -1f }
            if (breath < 0.35f) { breath = 0.35f; breathDir = 1f }
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        if (lines.isEmpty() || index < 0) {
            emptyPaint.textSize = context.spPx(11.5f)
            canvas.drawText("♪ 暂无歌词 · 可在首页导入 .lrc", cx, cy + context.dp(4f), emptyPaint)
            return
        }

        val lineH = context.dp(25f)
        val first = (index - 2).coerceAtLeast(0)
        val last = (index + 2).coerceAtMost(lines.size - 1)

        for (i in first..last) {
            val offset = (i - index).toFloat() + shift
            val y = cy + offset * lineH + context.dp(5f)
            if (y < -lineH || y > h + lineH) continue
            val distance = kotlin.math.abs(offset)
            val isActive = i == index

            when {
                isActive -> {
                    basePaint.textSize = context.spPx(14.5f)
                    basePaint.color = 0xFF25344A.toInt()
                    val text = lines[i].text
                    canvas.drawText(text, cx, y, basePaint)

                    karaokePaint.textSize = context.spPx(14.5f)
                    karaokePaint.shader = LinearGradient(
                        cx - w / 2f, y, cx + w / 2f, y,
                        intArrayOf(0xFF9BF1FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFB6A6FF.toInt()),
                        null, Shader.TileMode.CLAMP
                    )
                    karaokePaint.alpha = if (playing) 255 else 150

                    val textW = karaokePaint.measureText(text)
                    val played = progress * textW
                    canvas.save()
                    canvas.clipRect(cx - textW / 2f, y - context.dp(20f), cx - textW / 2f + played, y + context.dp(8f))
                    canvas.drawText(text, cx, y, karaokePaint)
                    canvas.restore()
                }
                distance < 1.6f -> {
                    basePaint.textSize = context.spPx(10.5f)
                    val a = (1f - distance / 1.6f).coerceIn(0f, 1f)
                    basePaint.color = Color.argb((60 + 120 * a).toInt(), 150, 170, 196)
                    canvas.drawText(lines[i].text, cx, y, basePaint)
                }
                else -> {
                    basePaint.textSize = context.spPx(9.5f)
                    basePaint.color = 0x335B6A80
                    canvas.drawText(lines[i].text, cx, y, basePaint)
                }
            }
        }
    }
}
