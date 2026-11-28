package com.wuding.studio.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.Lrc

/**
 * 展开大窗：盘面 + 歌名 + 歌词（动效）/ 计时器两个页签 + 可拖动进度条 + 控制键。
 * 只做音乐与计时，不掺别的功能。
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
    var onSeek: ((Float) -> Unit)? = null
    var onLockToggle: (() -> Unit)? = null

    private val disc = DiscView(context)
    private val titleView = tv("Muce", 14.5f, Color.WHITE, true)
    private val artistView = tv("等待播放", 10f, 0xFF8C9AB4.toInt())
    private val stateView = tv("· 就绪", 9f, 0xFF8C9AB4.toInt())
    private val timeLeftView = tv("00:00", 9f, 0xFF8C9AB4.toInt())
    private val timeRightView = tv("00:00", 9f, 0xFF8C9AB4.toInt())

    private val lyric = LyricFlowView(context)

    private val timerPage = LinearLayout(context)
    private val dial = CountdownView(context)
    private val timerState = tv("计时器", 9.5f, 0xFF8C9AB4.toInt())
    private val timerStart = tv("开始", 10.5f, Color.WHITE, true)
    private val timerReset = tv("重置", 10.5f, 0xFF8C9AB4.toInt())
    private val presetViews = ArrayList<TextView>()

    private val progress = ProgressLine(context)
    private val seekArea = FrameLayout(context)
    private val playBtn = IconButton(context).apply { kind = IconButton.Kind.PLAY; bubbleColor = 0x3A56E1FF; tint = Color.WHITE }
    private val prevBtn = IconButton(context).apply { kind = IconButton.Kind.PREV; tint = 0xFFC6D6EA.toInt() }
    private val nextBtn = IconButton(context).apply { kind = IconButton.Kind.NEXT; tint = 0xFFC6D6EA.toInt() }
    private val lockBtn = IconButton(context).apply { kind = IconButton.Kind.UNLOCK; tint = 0xFF9FB4CE.toInt() }

    private val lyricTab = tv("歌词", 10f, Color.WHITE, true)
    private val timerTab = tv("计时", 10f, 0xFF8C9AB4.toInt())

    private var tab = 0
    private var locked = false
    private var seeking = false
    private var prog = 0f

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
        isClickable = true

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

        lockBtn.onClick = { onLockToggle?.invoke() }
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
        header.addView(lockBtn, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
        header.addView(minBtn, LinearLayout.LayoutParams(dpi(30f), dpi(30f)).apply { marginStart = dpi(2f) })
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

        // 歌词页
        addView(lyric, LinearLayout.LayoutParams(MATCH, dpi(124f)).apply { topMargin = dpi(6f) })

        // 计时页
        buildTimerPage()
        addView(timerPage, LinearLayout.LayoutParams(MATCH, dpi(124f)).apply { topMargin = dpi(6f) })

        // 进度条（可拖动 seek）
        seekArea.isClickable = true
        seekArea.addView(progress, FrameLayout.LayoutParams(MATCH, dpi(2f), Gravity.CENTER_VERTICAL))
        seekArea.setOnTouchListener { _, e ->
            val frac = (e.x / width.toFloat()).coerceIn(0f, 1f)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    seeking = true
                    prog = frac
                    progress.progress = frac
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    prog = frac
                    progress.progress = frac
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    seeking = false
                    onSeek?.invoke(frac)
                    true
                }
                else -> false
            }
        }
        addView(seekArea, LinearLayout.LayoutParams(MATCH, dpi(20f)).apply { topMargin = dpi(2f) })

        val timeRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        timeRow.addView(timeLeftView)
        timeRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        timeRow.addView(timeRightView)
        addView(timeRow, LinearLayout.LayoutParams(MATCH, WRAP))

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
        addView(ctrl, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(4f) })

        // 页签
        val tabs = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        styleTab(lyricTab, true)
        styleTab(timerTab, false)
        lyricTab.setOnClickListener { switchTab(0) }
        timerTab.setOnClickListener { switchTab(1) }
        tabs.addView(lyricTab, LinearLayout.LayoutParams(dpi(60f), dpi(26f)).apply { marginEnd = dpi(8f) })
        tabs.addView(timerTab, LinearLayout.LayoutParams(dpi(60f), dpi(26f)))
        addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(4f) })
    }

    private fun buildTimerPage() {
        timerPage.orientation = HORIZONTAL
        timerPage.gravity = Gravity.CENTER_VERTICAL

        dial.setOnClickListener {
            if (TimerBox.running) TimerBox.pause() else {
                if (TimerBox.remaining() <= 0L) TimerBox.clear()
                TimerBox.start(context)
            }
            refreshTimer()
        }
        timerPage.addView(dial, LinearLayout.LayoutParams(dpi(108f), dpi(108f)))

        val right = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        right.addView(timerState)

        val presets = LinearLayout(context).apply { orientation = HORIZONTAL }
        listOf(5, 15, 25, 45).forEach { m ->
            val b = tv("${m}′", 9.5f, 0xFF8C9AB4.toInt())
            b.gravity = Gravity.CENTER
            b.background = GradientDrawable().apply {
                setColor(0x14FFFFFF)
                cornerRadius = dp(9f)
            }
            b.setOnClickListener {
                TimerBox.reset(m * 60_000L)
                refreshTimer()
            }
            presets.addView(b, LinearLayout.LayoutParams(dpi(36f), dpi(24f)).apply { marginEnd = dpi(5f) })
            presetViews.add(b)
        }
        right.addView(presets, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(5f) })

        val btns = LinearLayout(context).apply { orientation = HORIZONTAL }
        stylePill(timerStart, true)
        stylePill(timerReset, false)
        timerStart.setOnClickListener {
            if (TimerBox.running) {
                TimerBox.pause()
                TimerService.stop(context)
            } else {
                if (TimerBox.remaining() <= 0L) TimerBox.clear()
                TimerBox.start(context)
            }
            refreshTimer()
        }
        timerReset.setOnClickListener {
            TimerBox.clear()
            TimerService.stop(context)
            refreshTimer()
        }
        btns.addView(timerStart, LinearLayout.LayoutParams(dpi(62f), dpi(28f)).apply { marginEnd = dpi(6f) })
        btns.addView(timerReset, LinearLayout.LayoutParams(dpi(48f), dpi(28f)))
        right.addView(btns, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(6f) })

        timerPage.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(10f) })
        timerPage.visibility = View.GONE
    }

    private fun stylePill(v: TextView, primary: Boolean) {
        v.gravity = Gravity.CENTER
        v.typeface = if (primary) Fonts.medium else Fonts.regular
        v.setTextColor(if (primary) Color.WHITE else 0xFF8C9AB4.toInt())
        v.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (primary) intArrayOf(0xFF56E1FF.toInt(), 0xFF6B8CFF.toInt())
            else intArrayOf(0x1AFFFFFF, 0x14FFFFFF)
        ).apply { cornerRadius = dp(14f) }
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
        lyric.visibility = if (t == 0) View.VISIBLE else View.GONE
        timerPage.visibility = if (t == 1) View.VISIBLE else View.GONE
        styleTab(lyricTab, t == 0)
        styleTab(timerTab, t == 1)
        if (t == 1) refreshTimer()
    }

    fun bind(
        title: String,
        artist: String,
        playing: Boolean,
        isBound: Boolean,
        progressValue: Float,
        time: String,
        duration: String,
        lines: List<Lrc.Line>,
        lineIndex: Int,
        lineProgress: Float,
        state: String,
        letter: String
    ) {
        titleView.text = title
        artistView.text = artist
        stateView.text = state
        disc.glyph = letter
        disc.spinning = playing
        disc.progress = progressValue
        if (!seeking) {
            prog = progressValue
            progress.progress = progressValue
        }
        timeLeftView.text = time
        timeRightView.text = duration
        playBtn.kind = if (playing) IconButton.Kind.PAUSE else IconButton.Kind.PLAY

        lyric.setLyrics(lines)
        lyric.update(lineIndex, lineProgress, playing)
        refreshTimer()
    }

    fun setLocked(value: Boolean) {
        locked = value
        lockBtn.kind = if (value) IconButton.Kind.LOCK else IconButton.Kind.UNLOCK
        lockBtn.tint = if (value) 0xFF56E1FF.toInt() else 0xFF9FB4CE.toInt()
        lockBtn.alpha = if (value) 1f else 0.75f
    }

    fun isLocked(): Boolean = locked

    fun refreshTimer() {
        dial.totalMs = TimerBox.totalMs
        dial.remainingMs = TimerBox.remaining()
        dial.running = TimerBox.running
        dial.finished = TimerBox.finished
        timerStart.text = when {
            TimerBox.running -> "暂停"
            TimerBox.finished -> "再来"
            else -> "开始"
        }
        timerState.text = when {
            TimerBox.finished -> "时间到 · 再来一轮"
            TimerBox.running -> "倒计时中"
            TimerBox.remaining() != TimerBox.totalMs -> "已暂停"
            else -> "计时器"
        }
        timerState.setTextColor(if (TimerBox.running) 0xFF5CF2C0.toInt() else 0xFF8C9AB4.toInt())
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
