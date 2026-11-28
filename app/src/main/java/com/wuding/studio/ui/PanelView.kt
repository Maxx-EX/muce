package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.Lrc
import com.wuding.studio.media.ExternalPlayer.QItem

/**
 * 展开大窗：歌名 + 歌词 / 歌单 / 计时 三个页签 + 可拖动进度 + 控制键。
 * 头部有录屏、收起、关闭；锁状态只做指示，不能点一下解锁（要长按 10 秒）。
 */
class PanelView(context: Context) : LinearLayout(context) {

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        const val TAB_LYRIC = 0
        const val TAB_QUEUE = 1
        const val TAB_TIMER = 2
    }

    var onToggle: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onMinimize: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    var onSeek: ((Float) -> Unit)? = null
    var onQueuePick: ((Long) -> Unit)? = null
    var onRecord: (() -> Unit)? = null
    var onLockHint: (() -> Unit)? = null

    private val disc = DiscView(context)
    private val titleView = tv("Muce", 14.5f, Color.WHITE, true)
    private val artistView = tv("等待播放", 10f, 0xFF8C9AB4.toInt())
    private val stateView = tv("· 就绪", 9f, 0xFF8C9AB4.toInt())
    private val timeLeftView = tv("00:00", 9f, 0xFF8C9AB4.toInt())
    private val timeRightView = tv("00:00", 9f, 0xFF8C9AB4.toInt())

    private val lyric = LyricFlowView(context)

    private val queuePage = ScrollView(context).apply {
        isFillViewport = true
        scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
    }
    private val queueList = LinearLayout(context).apply { orientation = VERTICAL }
    private val queueRows = ArrayList<TextView>()
    private var queueSig = ""

    private val timerPage = LinearLayout(context)
    private val dial = CountdownView(context)
    private val timerState = tv("计时器", 9.5f, 0xFF8C9AB4.toInt())
    private val timerStart = tv("开始", 10.5f, Color.WHITE, true)
    private val timerReset = tv("重置", 10.5f, 0xFF8C9AB4.toInt())

    private val progress = ProgressLine(context)
    private val seekArea = FrameLayout(context)
    private val playBtn = IconButton(context).apply { kind = IconButton.Kind.PLAY; bubbleColor = 0x3A56E1FF; tint = Color.WHITE }
    private val prevBtn = IconButton(context).apply { kind = IconButton.Kind.PREV; tint = 0xFFC6D6EA.toInt() }
    private val nextBtn = IconButton(context).apply { kind = IconButton.Kind.NEXT; tint = 0xFFC6D6EA.toInt() }

    private val lyricTab = tv("歌词", 10f, Color.WHITE, true)
    private val queueTab = tv("歌单", 10f, 0xFF8C9AB4.toInt())
    private val timerTab = tv("计时", 10f, 0xFF8C9AB4.toInt())

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val borderRect = RectF()

    private var tab = TAB_LYRIC
    private var locked = false
    private var seeking = false
    private var prog = 0f
    private var holdProgress = 0f
    private var recording = false

    private var lastTitle = ""
    private var lastArtist = ""
    private var lastState = ""
    private var lastTime = ""
    private var lastDuration = ""
    private var lastLetter = ""
    private var lastPlaying: Boolean? = null
    private var lastTimerLabel = ""
    private var lastTimerState = ""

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

        val lock = IconButton(context).apply {
            tag = "lock"
            kind = IconButton.Kind.LOCK
            tint = 0xFF9FB4CE.toInt()
            alpha = 0.7f
            onClick = { onLockHint?.invoke() }
        }
        val rec = IconButton(context).apply {
            tag = "rec"
            kind = IconButton.Kind.REC
            tint = 0xFF9FB4CE.toInt()
            onClick = { onRecord?.invoke() }
        }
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
        header.addView(lock, LinearLayout.LayoutParams(dpi(26f), dpi(26f)))
        header.addView(rec, LinearLayout.LayoutParams(dpi(28f), dpi(28f)).apply { marginStart = dpi(2f) })
        header.addView(minBtn, LinearLayout.LayoutParams(dpi(28f), dpi(28f)).apply { marginStart = dpi(2f) })
        header.addView(closeBtn, LinearLayout.LayoutParams(dpi(28f), dpi(28f)).apply { marginStart = dpi(2f) })
        addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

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

        addView(lyric, LinearLayout.LayoutParams(MATCH, dpi(124f)).apply { topMargin = dpi(6f) })

        queueList.addView(tv("播放器没有公开播放列表，能读到队列时会出现在这里", 9.5f, 0xFF5C6B82.toInt()).apply {
            setPadding(dpi(6f), dpi(8f), dpi(6f), dpi(8f))
        })
        queuePage.addView(queueList, FrameLayout.LayoutParams(MATCH, WRAP))
        addView(queuePage, LinearLayout.LayoutParams(MATCH, dpi(124f)).apply { topMargin = dpi(6f) })
        queuePage.visibility = View.GONE

        buildTimerPage()
        addView(timerPage, LinearLayout.LayoutParams(MATCH, dpi(124f)).apply { topMargin = dpi(6f) })
        timerPage.visibility = View.GONE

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

        addView(View(context), LinearLayout.LayoutParams(MATCH, 0, 1f))

        val tabs = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        styleTab(lyricTab, true)
        styleTab(queueTab, false)
        styleTab(timerTab, false)
        lyricTab.setOnClickListener { switchTab(TAB_LYRIC) }
        queueTab.setOnClickListener { switchTab(TAB_QUEUE) }
        timerTab.setOnClickListener { switchTab(TAB_TIMER) }
        tabs.addView(lyricTab, LinearLayout.LayoutParams(dpi(50f), dpi(26f)).apply { marginEnd = dpi(6f) })
        tabs.addView(queueTab, LinearLayout.LayoutParams(dpi(50f), dpi(26f)).apply { marginEnd = dpi(6f) })
        tabs.addView(timerTab, LinearLayout.LayoutParams(dpi(50f), dpi(26f)))
        addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(4f) })
    }

    private fun buildTimerPage() {
        timerPage.orientation = HORIZONTAL
        timerPage.gravity = Gravity.CENTER_VERTICAL

        dial.setOnClickListener { toggleTimer() }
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
            b.background = GradientDrawable().apply { setColor(0x14FFFFFF); cornerRadius = dp(9f) }
            b.setOnClickListener {
                TimerBox.reset(m * 60_000L)
                refreshTimer(true)
            }
            presets.addView(b, LinearLayout.LayoutParams(dpi(36f), dpi(24f)).apply { marginEnd = dpi(5f) })
        }
        right.addView(presets, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(5f) })

        val btns = LinearLayout(context).apply { orientation = HORIZONTAL }
        stylePill(timerStart, true)
        stylePill(timerReset, false)
        timerStart.setOnClickListener { toggleTimer() }
        timerReset.setOnClickListener {
            TimerBox.clear()
            TimerService.stop(context)
            refreshTimer(true)
        }
        btns.addView(timerStart, LinearLayout.LayoutParams(dpi(62f), dpi(28f)).apply { marginEnd = dpi(6f) })
        btns.addView(timerReset, LinearLayout.LayoutParams(dpi(48f), dpi(28f)))
        right.addView(btns, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(6f) })

        timerPage.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(10f) })
    }

    private fun toggleTimer() {
        if (TimerBox.running) {
            TimerBox.pause()
            TimerService.stop(context)
        } else {
            if (TimerBox.remaining() <= 0L) TimerBox.clear()
            TimerBox.start(context)
        }
        refreshTimer(true)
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
        lyric.visibility = if (t == TAB_LYRIC) View.VISIBLE else View.GONE
        queuePage.visibility = if (t == TAB_QUEUE) View.VISIBLE else View.GONE
        timerPage.visibility = if (t == TAB_TIMER) View.VISIBLE else View.GONE
        styleTab(lyricTab, t == TAB_LYRIC)
        styleTab(queueTab, t == TAB_QUEUE)
        styleTab(timerTab, t == TAB_TIMER)
        if (t == TAB_TIMER) refreshTimer(true)
    }

    /** 计时开始时自动翻到计时页，并让悬浮条进入倒计时样式 */
    fun showTimerTab() {
        switchTab(TAB_TIMER)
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
        if (title != lastTitle) { titleView.text = title; lastTitle = title }
        if (artist != lastArtist) { artistView.text = artist; lastArtist = artist }
        if (state != lastState) { stateView.text = state; lastState = state }
        if (letter != lastLetter) { disc.glyph = letter; lastLetter = letter }
        disc.spinning = playing
        disc.progress = progressValue
        if (!seeking) {
            prog = progressValue
            progress.progress = progressValue
        }
        if (time != lastTime) { timeLeftView.text = time; lastTime = time }
        if (duration != lastDuration) { timeRightView.text = duration; lastDuration = duration }
        if (lastPlaying != playing) {
            playBtn.kind = if (playing) IconButton.Kind.PAUSE else IconButton.Kind.PLAY
            lastPlaying = playing
        }

        lyric.setLyrics(lines)
        if (tab == TAB_LYRIC) lyric.update(lineIndex, lineProgress, playing)
        refreshTimer(false)
    }

    fun setQueue(items: List<QItem>, current: Int) {
        val sig = items.joinToString("|") { "${it.id}:${it.title}" } + "#$current"
        if (sig == queueSig) return
        val onlyCurrentChanged = queueRows.size == items.size && queueSig.substringBefore('#') == sig.substringBefore('#')
        queueSig = sig
        if (!onlyCurrentChanged) {
            queueList.removeAllViews()
            queueRows.clear()
            items.forEachIndexed { i, item ->
                val row = tv("${"%02d".format(i + 1)}  ${item.title}", 10.5f, Color.WHITE)
                row.maxLines = 1
                row.ellipsize = TextUtils.TruncateAt.END
                row.setPadding(dpi(8f), dpi(7f), dpi(8f), dpi(7f))
                row.setOnClickListener { onQueuePick?.invoke(item.id) }
                queueList.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
                queueRows.add(row)
            }
        }
        queueRows.forEachIndexed { i, row ->
            val active = i == current
            row.setTextColor(if (active) 0xFF9BF1FF.toInt() else 0xFFB9C6D8.toInt())
            row.typeface = if (active) Fonts.medium else Fonts.regular
            row.background = if (active) GradientDrawable().apply {
                cornerRadius = dp(8f)
                setColor(0x1F56E1FF)
            } else null
        }
    }

    fun setLyricHint(text: String) {
        lyric.setEmptyHint(text)
    }

    fun setRecording(value: Boolean) {
        if (recording == value) return
        recording = value
        // 重新拿一次 header 里的 rec 按钮引用不方便，这里存到 tag
        findViewWithTag<IconButton>("rec")?.let {
            it.tint = if (value) 0xFFFF5C6E.toInt() else 0xFF9FB4CE.toInt()
            it.alpha = if (value) 1f else 0.8f
        }
    }

    fun setLocked(value: Boolean) {
        if (locked == value) return
        locked = value
        findViewWithTag<IconButton>("lock")?.let {
            it.kind = if (value) IconButton.Kind.LOCK else IconButton.Kind.UNLOCK
            it.tint = if (value) 0xFF56E1FF.toInt() else 0xFF9FB4CE.toInt()
            it.alpha = if (value) 1f else 0.65f
        }
    }

    fun setHoldProgress(value: Float) {
        val c = value.coerceIn(0f, 1f)
        if (holdProgress == c) return
        holdProgress = c
        invalidate()
    }

    fun isLocked(): Boolean = locked

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (holdProgress > 0f) {
            val w = width.toFloat()
            val h = height.toFloat()
            borderRect.set(dpi(3f).toFloat(), dpi(3f).toFloat(), w - dpi(3f).toFloat(), h - dpi(3f).toFloat())
            val r = dp(24f)
            borderPaint.color = 0x6656E1FF
            borderPaint.strokeWidth = dp(2f)
            canvas.drawRoundRect(borderRect, r, r, borderPaint)
            borderPaint.color = 0xFF8CEBFF.toInt()
            borderPaint.strokeWidth = dp(3f)
            // 沿圆角矩形画进度不方便，用底部一条进度线更直观
            val inset = dpi(6f).toFloat()
            canvas.drawRoundRect(
                RectF(inset, h - dpi(4f).toFloat(), inset + (w - inset * 2) * holdProgress, h - dpi(1f).toFloat()),
                dp(2f), dp(2f), borderPaint
            )
        }
    }

    fun refreshTimer(force: Boolean) {
        dial.totalMs = TimerBox.totalMs
        dial.remainingMs = TimerBox.remaining()
        dial.running = TimerBox.running
        dial.finished = TimerBox.finished
        val label = when {
            TimerBox.running -> "暂停"
            TimerBox.finished -> "再来"
            else -> "开始"
        }
        if (force || label != lastTimerLabel) {
            timerStart.text = label
            lastTimerLabel = label
        }
        val state = when {
            TimerBox.finished -> "时间到 · 再来一轮"
            TimerBox.running -> "倒计时中"
            TimerBox.remaining() != TimerBox.totalMs -> "已暂停"
            else -> "计时器"
        }
        if (force || state != lastTimerState) {
            timerState.text = state
            timerState.setTextColor(if (TimerBox.running) 0xFF5CF2C0.toInt() else 0xFF8C9AB4.toInt())
            lastTimerState = state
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
