package com.wuding.studio.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 展开大窗：盘面 + 歌名 + 歌词/歌单两个页签 + 进度 + 控制键。
 * 只做音乐，不掺别的功能。
 */
class PanelView(context: Context) : LinearLayout(context) {

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    }

    var onToggle: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onMinimize: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    var onSongClick: ((Int) -> Unit)? = null
    var onNeedBind: ((Int) -> Unit)? = null

    private val disc = DiscView(context)
    private val titleView = tv("Muce", 14.5f, Color.WHITE, true)
    private val artistView = tv("等待播放", 10f, 0xFF8C9AB4.toInt())
    private val stateView = tv("· 就绪", 9f, 0xFF8C9AB4.toInt())
    private val timeView = tv("00:00 / 00:00", 9f, 0xFF8C9AB4.toInt())

    private val lyricBlock = LinearLayout(context)
    private val lyricPrev = tv("", 10f, 0xFF66758C.toInt())
    private val lyricCur = tv("暂无歌词", 13.5f, Color.WHITE, true)
    private val lyricNext = tv("", 10f, 0xFF66758C.toInt())

    private val progress = ProgressLine(context)
    private val playBtn = IconButton(context).apply { kind = IconButton.Kind.PLAY; bubbleColor = 0x3A56E1FF; tint = Color.WHITE }
    private val prevBtn = IconButton(context).apply { kind = IconButton.Kind.PREV; tint = 0xFFC6D6EA.toInt() }
    private val nextBtn = IconButton(context).apply { kind = IconButton.Kind.NEXT; tint = 0xFFC6D6EA.toInt() }

    private val lyricTab = tv("歌词", 10f, Color.WHITE, true)
    private val listTab = tv("歌单", 10f, 0xFF8C9AB4.toInt())
    private val scroll = ScrollView(context)
    private val listBox = LinearLayout(context)
    private val rows = ArrayList<TextView>()

    private var tab = 0
    private var rowsState: List<Boolean> = emptyList()
    private var selected = 0

    init {
        orientation = VERTICAL
        setPadding(dpi(16f), dpi(13f), dpi(16f), dpi(14f))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            0xF2121A2A.toInt(), 0xF20A101C.toInt()
        )).apply {
            cornerRadius = dp(26f)
            setStroke(dpi(1f), 0x3D7CE1FF)
        }
        elevation = dp(18f)

        // 头部
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(tv("Muce", 13.5f, Color.WHITE, true).apply { letterSpacing = 0.16f })
        header.addView(View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF5CF2C0.toInt()) }
        }, LinearLayout.LayoutParams(dpi(5f), dpi(5f)).apply { marginStart = dpi(7f) })
        header.addView(stateView, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dpi(5f) })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        val minBtn = IconButton(context).apply {
            kind = IconButton.Kind.MINIMIZE
            tint = 0xFF9FB4CE.toInt()
            onClick = { onMinimize?.invoke() }
        }
        val closeBtn = IconButton(context).apply {
            kind = IconButton.Kind.CLOSE
            tint = 0xFF9FB4CE.toInt()
            onClick = { onClose?.invoke() }
        }
        header.addView(minBtn, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
        header.addView(closeBtn, LinearLayout.LayoutParams(dpi(30f), dpi(30f)).apply { marginStart = dpi(2f) })
        addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        // 盘面 + 歌名
        val infoRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        disc.glyph = "M"
        infoRow.addView(disc, LinearLayout.LayoutParams(dpi(54f), dpi(54f)))
        val info = LinearLayout(context).apply { orientation = VERTICAL }
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        artistView.maxLines = 1
        artistView.ellipsize = TextUtils.TruncateAt.END
        info.addView(titleView)
        info.addView(artistView, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(3f) })
        infoRow.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(12f) })
        addView(infoRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(12f) })

        // 歌词区
        lyricBlock.orientation = VERTICAL
        lyricBlock.gravity = Gravity.CENTER_VERTICAL
        lyricPrev.maxLines = 1
        lyricPrev.ellipsize = TextUtils.TruncateAt.END
        lyricCur.maxLines = 1
        lyricCur.ellipsize = TextUtils.TruncateAt.END
        lyricNext.maxLines = 1
        lyricNext.ellipsize = TextUtils.TruncateAt.END
        lyricBlock.addView(lyricPrev, LinearLayout.LayoutParams(MATCH, WRAP))
        lyricBlock.addView(lyricCur, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(5f) })
        lyricBlock.addView(lyricNext, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(5f) })
        addView(lyricBlock, LinearLayout.LayoutParams(MATCH, dpi(96f)).apply { topMargin = dpi(8f) })

        // 歌单
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        listBox.orientation = VERTICAL
        scroll.addView(listBox)
        scroll.visibility = View.GONE
        addView(scroll, LinearLayout.LayoutParams(MATCH, dpi(96f)).apply { topMargin = dpi(8f) })

        // 进度
        addView(progress, LinearLayout.LayoutParams(MATCH, dpi(2f)).apply { topMargin = dpi(10f) })
        val timeRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        timeRow.addView(timeView)
        timeRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        timeRow.addView(tv("拖动标题可移动", 8.5f, 0xFF5C6B82.toInt()))
        addView(timeRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(5f) })

        // 控制键
        val ctrl = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        prevBtn.onClick = { onPrev?.invoke() }
        playBtn.onClick = { onToggle?.invoke() }
        nextBtn.onClick = { onNext?.invoke() }
        ctrl.addView(prevBtn, LinearLayout.LayoutParams(dpi(38f), dpi(38f)))
        ctrl.addView(playBtn, LinearLayout.LayoutParams(dpi(50f), dpi(50f)).apply { marginStart = dpi(16f); marginEnd = dpi(16f) })
        ctrl.addView(nextBtn, LinearLayout.LayoutParams(dpi(38f), dpi(38f)))
        addView(ctrl, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(6f) })

        // 页签
        val tabs = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        styleTab(lyricTab, true)
        styleTab(listTab, false)
        lyricTab.setOnClickListener { switchTab(0) }
        listTab.setOnClickListener { switchTab(1) }
        tabs.addView(lyricTab, LinearLayout.LayoutParams(dpi(60f), dpi(26f)).apply { marginEnd = dpi(8f) })
        tabs.addView(listTab, LinearLayout.LayoutParams(dpi(60f), dpi(26f)))
        addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(6f) })
    }

    private fun styleTab(v: TextView, active: Boolean) {
        v.gravity = Gravity.CENTER
        v.background = GradientDrawable().apply {
            cornerRadius = dp(13f)
            setColor(if (active) 0x2E56E1FF else 0x0FFFFFFF)
            setStroke(dpi(0.8f), if (active) 0x5656E1FF else 0x1FFFFFFF)
        }
        v.setTextColor(if (active) Color.WHITE else 0xFF8C9AB4.toInt())
        v.typeface = if (active) Fonts.medium else Fonts.regular
    }

    private fun switchTab(t: Int) {
        if (tab == t) return
        tab = t
        lyricBlock.visibility = if (t == 0) View.VISIBLE else View.GONE
        scroll.visibility = if (t == 1) View.VISIBLE else View.GONE
        styleTab(lyricTab, t == 0)
        styleTab(listTab, t == 1)
    }

    fun bind(
        title: String,
        artist: String,
        playing: Boolean,
        isBound: Boolean,
        progressValue: Float,
        time: String,
        lyrics: List<String>,
        state: String,
        rowsBound: List<Boolean>,
        selectedIndex: Int
    ) {
        titleView.text = title
        artistView.text = artist
        stateView.text = state
        disc.spinning = playing
        disc.progress = progressValue
        progress.progress = progressValue
        timeView.text = time
        playBtn.kind = if (playing) IconButton.Kind.PAUSE else IconButton.Kind.PLAY

        val prev = lyrics.getOrNull(0) ?: ""
        val cur = lyrics.getOrNull(1) ?: if (isBound) "♪ 纯音乐 / 暂无歌词" else "尚未绑定音频"
        val next = lyrics.getOrNull(2) ?: ""
        lyricPrev.text = prev
        lyricCur.text = cur
        lyricNext.text = next

        if (rowsState != rowsBound || rows.isEmpty()) buildRows(rowsBound)
        highlight(selectedIndex)
    }

    private fun buildRows(bound: List<Boolean>) {
        rowsState = bound
        listBox.removeAllViews()
        rows.clear()
        for (i in bound.indices) {
            val row = tv("", 10.5f, 0xFFB9C9DD.toInt())
            row.maxLines = 1
            row.ellipsize = TextUtils.TruncateAt.END
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dpi(8f), 0, dpi(8f), 0)
            row.setOnClickListener { onSongClick?.invoke(i) }
            listBox.addView(row, LinearLayout.LayoutParams(MATCH, dpi(28f)))
            rows.add(row)
        }
    }

    fun updateRows(titles: List<String>, bound: List<Boolean>) {
        if (rows.size != titles.size) buildRows(bound)
        rowsState = bound
        for (i in rows.indices) {
            val mark = if (bound.getOrElse(i) { false }) "●" else "○"
            rows[i].text = String.format("%02d  %s  %s", i + 1, titles.getOrElse(i) { "" }, mark)
            rows[i].setTextColor(if (bound.getOrElse(i) { false }) 0xFFB9C9DD.toInt() else 0xFF66758C.toInt())
        }
    }

    private fun highlight(index: Int) {
        selected = index
        for (i in rows.indices) {
            val active = i == index
            rows[i].background = if (active) GradientDrawable().apply {
                cornerRadius = dp(8f)
                setColor(0x2456E1FF)
            } else null
            rows[i].typeface = if (active) Fonts.medium else Fonts.regular
            if (rows[i].text?.contains('●') == true) {
                rows[i].setTextColor(if (active) Color.WHITE else 0xFFB9C9DD.toInt())
            }
        }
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
}
