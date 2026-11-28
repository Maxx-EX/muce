package com.wuding.studio.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** 首页主播放卡：盘面 + 歌名 + 当前歌词 + 进度 + 控制键 */
class NowPlayingCard @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onToggle: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null

    private val disc = DiscView(context)
    private val titleView = tv("Muce", 17f, Color.WHITE, true)
    private val artistView = tv("从曲库选一首开始", 10.5f, 0xFF8C9AB4.toInt())
    private val stateView = tv("", 9.5f, 0xFF5CF2C0.toInt())
    private val lyricView = tv("♪ 让音乐跟着你走", 12f, 0xFFB9E9FF.toInt())
    private val timeView = tv("00:00", 9f, 0xFF8C9AB4.toInt())
    private val totalView = tv("00:00", 9f, 0xFF8C9AB4.toInt())
    private val progress = ProgressLine(context)
    private val playBtn = IconButton(context).apply { kind = IconButton.Kind.PLAY; bubbleColor = 0x4A56E1FF }
    private val prevBtn = IconButton(context).apply { kind = IconButton.Kind.PREV; tint = 0xFFC6D6EA.toInt() }
    private val nextBtn = IconButton(context).apply { kind = IconButton.Kind.NEXT; tint = 0xFFC6D6EA.toInt() }

    init {
        orientation = VERTICAL
        setPadding(dpi(18f), dpi(16f), dpi(18f), dpi(14f))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            0xE8121B2C.toInt(), 0xE60A111C.toInt()
        )).apply {
            cornerRadius = dp(24f)
            setStroke(dpi(1f), 0x3D8CE1FF)
        }
        elevation = dp(10f)

        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        disc.glyph = "M"
        top.addView(disc, LinearLayout.LayoutParams(dpi(78f), dpi(78f)))
        val info = LinearLayout(context).apply { orientation = VERTICAL }
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        artistView.maxLines = 1
        artistView.ellipsize = TextUtils.TruncateAt.END
        info.addView(titleView)
        info.addView(artistView, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(4f) })
        info.addView(stateView, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(6f) })
        top.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(14f) })
        addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        lyricView.maxLines = 1
        lyricView.ellipsize = TextUtils.TruncateAt.END
        addView(lyricView, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(12f) })

        addView(progress, LinearLayout.LayoutParams(MATCH, dpi(2.5f)).apply { topMargin = dpi(12f) })
        val timeRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        timeRow.addView(timeView)
        timeRow.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f))
        timeRow.addView(totalView)
        addView(timeRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(5f) })

        val ctrl = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        prevBtn.onClick = { onPrev?.invoke() }
        playBtn.onClick = { onToggle?.invoke() }
        nextBtn.onClick = { onNext?.invoke() }
        ctrl.addView(prevBtn, LinearLayout.LayoutParams(dpi(40f), dpi(40f)))
        ctrl.addView(playBtn, LinearLayout.LayoutParams(dpi(54f), dpi(54f)).apply { marginStart = dpi(18f); marginEnd = dpi(18f) })
        ctrl.addView(nextBtn, LinearLayout.LayoutParams(dpi(40f), dpi(40f)))
        addView(ctrl, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(8f) })
    }

    fun bind(title: String, artist: String, lyric: String, playing: Boolean, progressValue: Float, time: String, total: String, state: String, bound: Boolean) {
        titleView.text = title
        artistView.text = artist
        stateView.text = state
        stateView.setTextColor(if (bound) 0xFF5CF2C0.toInt() else 0xFF8C9AB4.toInt())
        lyricView.text = lyric
        disc.spinning = playing
        disc.progress = progressValue
        progress.progress = progressValue
        timeView.text = time
        totalView.text = total
        playBtn.kind = if (playing) IconButton.Kind.PAUSE else IconButton.Kind.PLAY
    }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            includeFontPadding = false
            typeface = if (bold) Fonts.medium else Fonts.regular
        }

    private fun dpi(v: Float): Int = context.dpi(v)
    private fun dp(v: Float): Float = context.dp(v)

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    }
}
