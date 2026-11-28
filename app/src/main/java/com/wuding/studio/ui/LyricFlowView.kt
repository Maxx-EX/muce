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
 *  - 切行整块上滑（缓动 220ms）
 *  - 当前行放大 + 渐变高亮，前后行按距离淡出
 *  - 当前行按时间逐字点亮（karaoke）
 *
 * 性能：字号 / 渐变 / 行高都在 onSizeChanged 里算好；onDraw 不 new 对象；
 * 只有歌词位置真的变了才重绘，播放时以 ~25fps 追字，不跟着 10Hz 数据源硬刷。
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
        color = 0xFF25344A.toInt()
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

    private var lineH = 24f
    private var yAdjust = 5f
    private var activeSize = 14.5f
    private var nearSize = 10.5f
    private var farSize = 9.5f
    private var emptySize = 11.5f
    private var shader: Shader? = null
    private var activeTextWidth = 0f
    private var emptyHint = "♪ 暂无歌词 · 可在首页导入 .lrc"

    fun setEmptyHint(text: String) {
        if (emptyHint == text) return
        emptyHint = text
        if (lines.isEmpty() || index < 0) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lineH = context.dp(24f)
        yAdjust = context.dp(4f)
        activeSize = context.spPx(14.5f)
        nearSize = context.spPx(10.5f)
        farSize = context.spPx(9.5f)
        emptySize = context.spPx(11.5f)
        shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFF9BF1FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFB6A6FF.toInt()),
            null, Shader.TileMode.CLAMP
        )
        activeTextWidth = if (index in lines.indices) {
            karaokePaint.textSize = activeSize
            karaokePaint.measureText(lines[index].text)
        } else 0f
        invalidate()
    }

    fun setLyrics(newLines: List<Lrc.Line>) {
        if (lines.size == newLines.size && lines.firstOrNull()?.text == newLines.firstOrNull()?.text) {
            lines = newLines
            return
        }
        lines = newLines
        index = -1
        activeTextWidth = 0f
        invalidate()
    }

    fun update(newIndex: Int, newProgress: Float, isPlaying: Boolean) {
        val p = newProgress.coerceIn(0f, 1f)
        val changed = newIndex != index || kotlin.math.abs(p - progress) > 0.001f || isPlaying != playing
        progress = p
        playing = isPlaying
        if (newIndex != index) {
            val first = index < 0
            index = newIndex
            activeTextWidth = if (index in lines.indices) {
                karaokePaint.textSize = activeSize
                karaokePaint.measureText(lines[index].text)
            } else 0f
            if (!first && newIndex >= 0) {
                shiftAnim?.cancel()
                shift = 1f
                shiftAnim = ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = 220
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        shift = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        }
        if (changed) invalidate()
        else if (playing) postInvalidateDelayed(38)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        if (lines.isEmpty() || index < 0) {
            emptyPaint.textSize = emptySize
            canvas.drawText(emptyHint, cx, cy + context.dp(4f), emptyPaint)
            return
        }

        val first = (index - 2).coerceAtLeast(0)
        val last = (index + 2).coerceAtMost(lines.size - 1)

        for (i in first..last) {
            val offset = (i - index).toFloat() + shift
            val y = cy + offset * lineH + yAdjust
            if (y < -lineH || y > h + lineH) continue
            val distance = kotlin.math.abs(offset)
            val line = lines[i]

            if (i == index) {
                activePaint.textSize = activeSize
                canvas.drawText(line.text, cx, y, activePaint)

                if (activeTextWidth > 0f) {
                    karaokePaint.textSize = activeSize
                    karaokePaint.shader = shader
                    karaokePaint.alpha = if (playing) 255 else 150
                    val played = progress * activeTextWidth
                    canvas.save()
                    canvas.translate(0f, y)
                    canvas.clipRect(
                        cx - activeTextWidth / 2f, -context.dp(20f),
                        cx - activeTextWidth / 2f + played, context.dp(8f)
                    )
                    canvas.drawText(line.text, cx, 0f, karaokePaint)
                    canvas.restore()
                }
            } else if (distance < 1.6f) {
                basePaint.textSize = nearSize
                val a = (1f - distance / 1.6f).coerceIn(0f, 1f)
                basePaint.color = Color.argb((60 + 120 * a).toInt(), 150, 170, 196)
                canvas.drawText(line.text, cx, y, basePaint)
            } else {
                basePaint.textSize = farSize
                basePaint.color = 0x335B6A80
                canvas.drawText(line.text, cx, y, basePaint)
            }
        }

        if (playing) postInvalidateDelayed(38)
    }
}
