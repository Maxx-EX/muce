package com.wuding.studio.floaty

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.wuding.studio.HomeActivity
import com.wuding.studio.R
import com.wuding.studio.audio.Playback
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.WudingCore
import com.wuding.studio.rec.RecorderBus
import com.wuding.studio.rec.RecordRequestActivity
import com.wuding.studio.rec.RecorderService
import com.wuding.studio.ui.MiniBarView
import com.wuding.studio.ui.PanelView
import com.wuding.studio.ui.TimerDoneView
import com.wuding.studio.ui.dpi
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Muce 悬浮播放条
 *  收起 = 迷你条 / 计时模式下是大号倒计时
 *  展开 = 歌词 · 歌单 · 计时 三页大窗
 *  长按 10 秒锁定或解锁；锁定后拖不动、点不开，只能再长按 10 秒
 */
class FloatService : Service() {

    companion object {
        const val ACTION_START = "com.muce.float.START"
        const val ACTION_CLOSE = "com.muce.float.CLOSE"
        const val CHANNEL_ID = "muce_float"
        const val NOTI_ID = 2002
        private const val LOCK_HOLD_MS = 10_000L

        @Volatile
        var running: Boolean = false
            private set

        @Volatile
        private var instance: FloatService? = null

        fun start(ctx: Context) {
            val i = Intent(ctx, FloatService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FloatService::class.java))
        }

        fun applyOpacity(ctx: Context, v: Float) {
            val s = instance ?: return
            s.maxAlpha = v.coerceIn(0.4f, 1f)
            s.restoreAlpha()
        }

        /** 录屏开始时把悬浮窗整个从 WindowManager 里摘掉，画面里就不会有它 */
        fun hideForRecord(ctx: Context) {
            instance?.hideForRecordInternal()
        }

        fun showAfterRecord(ctx: Context) {
            instance?.showAfterRecordInternal()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var bar: MiniBarView? = null
    private var panel: PanelView? = null
    private var doneView: TimerDoneView? = null
    private var doneParams: WindowManager.LayoutParams? = null

    private var barW = 0
    private var barH = 0
    private var panelW = 0
    private var panelH = 0
    private var screenW = 0
    private var screenH = 0
    private var expanded = false
    private var maxAlpha = 1f
    private var locked = false
    private var lastNotiKey = ""
    private var recordHidden = false

    private var dragStartX = 0
    private var dragStartY = 0
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private val slop by lazy { ViewConfiguration.get(this).scaledTouchSlop.toFloat() }

    private var holdRunning = false
    private var holdOnPanel = false
    private var holdFrom = 0L
    private var lastTimerRunning = false
    private var timerDoneShown = false
    private var lastQueueAt = 0L

    private val fadeOut = Runnable { if (Prefs.autoFade(this)) animateAlpha(maxAlpha * 0.58f, 420) }

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            val fast = expanded || timerFloatActive()
            handler.postDelayed(this, if (fast) 100L else 250L)
        }
    }

    private val holdTick = object : Runnable {
        override fun run() {
            if (!holdRunning) return
            val p = ((SystemClock.uptimeMillis() - holdFrom).toFloat() / LOCK_HOLD_MS).coerceIn(0f, 1f)
            if (holdOnPanel) panel?.setHoldProgress(p) else bar?.holdProgress = p
            if (p >= 1f) {
                holdRunning = false
                root?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                toggleLock()
                // 进度先停在 1，等手指抬起再由 onHoldCancel 清掉，避免抬手被当成点击
                return
            }
            handler.postDelayed(this, 40)
        }
    }

    private val musicListener: () -> Unit = { handler.post { refresh() } }
    private val lyricListener: () -> Unit = { handler.post { refresh() } }
    private val timerListener: () -> Unit = {
        handler.post {
            refresh()
            if (TimerBox.running && !lastTimerRunning) {
                if (expanded) panel?.showTimerTab()
            }
            lastTimerRunning = TimerBox.running
            if (TimerBox.finished && !timerDoneShown && root != null) showTimerDone()
            if (TimerBox.running) {
                dismissTimerDone()
                timerDoneShown = false
            }
            if (!TimerBox.finished) timerDoneShown = false
        }
    }
    private val recListener: (Boolean) -> Unit = { on ->
        handler.post {
            panel?.setRecording(on)
            if (on) scheduleFade()
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        running = true
        maxAlpha = Prefs.opacity(this)
        createChannel()
        startForeground(NOTI_ID, buildNotification())

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        barW = dpi(232f)
        barH = dpi(64f)
        panelW = min(dpi(316f), screenW - dpi(20f))
        panelH = min(dpi(402f), screenH - dpi(120f))
        locked = Prefs.locked(this)
        lastTimerRunning = TimerBox.running

        com.wuding.studio.media.ExternalPlayer.init(this)
        com.wuding.studio.media.ExternalPlayer.addListener(musicListener)
        com.wuding.studio.core.LyricRepo.addListener(lyricListener)
        TimerBox.addListener(timerListener)
        RecorderBus.addListener(recListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE) {
            closeAll()
            return START_NOT_STICKY
        }
        if (root == null && !recordHidden) showBar()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(fadeOut)
        handler.removeCallbacks(holdTick)
        root?.let { r -> runCatching { wm.removeView(r) } }
        doneView?.let { d -> runCatching { wm.removeView(d) } }
        root = null
        doneView = null
        instance = null
        running = false
        com.wuding.studio.media.ExternalPlayer.removeListener(musicListener)
        com.wuding.studio.core.LyricRepo.removeListener(lyricListener)
        TimerBox.removeListener(timerListener)
        RecorderBus.removeListener(recListener)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 从最近任务划掉后，如果用户还开着悬浮条，尝试把前台服务拉回来 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Prefs.floatOn(this) && android.provider.Settings.canDrawOverlays(this)) {
            runCatching {
                val i = Intent(this, FloatService::class.java).setAction(ACTION_START)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        panelW = min(dpi(316f), screenW - dpi(20f))
        panelH = min(dpi(402f), screenH - dpi(120f))
        if (!expanded) clampBar()
    }

    // ------------------------------------------------------------------ 构建

    private fun showBar() {
        val p = windowParams(barW, barH)
        p.x = (screenW - barW) / 2
        p.y = screenH - barH - dpi(120f)
        p.alpha = maxAlpha

        val mini = MiniBarView(this).apply {
            locked = this@FloatService.locked
            onTouchDown = {
                handler.removeCallbacks(fadeOut)
                restoreAlpha()
            }
            onDrag = { dx, dy -> moveBy(dx, dy) }
            onDragEnd = { snapToEdge() }
            onExpand = { expand() }
            onToggle = {
                Playback.toggle(this@FloatService)
                scheduleFade()
                refresh()
            }
            onNext = {
                if (!Playback.useExternal(this@FloatService)) toast("先在音乐软件里播放一首")
                else if (!Playback.next(this@FloatService)) toast("这个播放器不支持下一首")
                scheduleFade()
                refresh()
            }
            onTimerToggle = {
                if (TimerBox.running) {
                    TimerBox.pause()
                    TimerService.stop(this@FloatService)
                } else {
                    if (TimerBox.remaining() <= 0L) TimerBox.clear()
                    TimerBox.start(this@FloatService)
                }
                refresh()
            }
            onHoldStart = { startHold(false) }
            onHoldCancel = { cancelHold() }
        }
        bar = mini

        val big = PanelView(this).apply {
            onToggle = {
                Playback.toggle(this@FloatService)
                scheduleFade()
                refresh()
            }
            onPrev = {
                if (!Playback.useExternal(this@FloatService)) toast("先在音乐软件里播放一首")
                else if (!Playback.prev(this@FloatService)) toast("这个播放器不支持上一首")
                scheduleFade()
                refresh()
            }
            onNext = {
                if (!Playback.useExternal(this@FloatService)) toast("先在音乐软件里播放一首")
                else if (!Playback.next(this@FloatService)) toast("这个播放器不支持下一首")
                scheduleFade()
                refresh()
            }
            onMinimize = { collapse() }
            onClose = { closeAll() }
            onSeek = { fraction -> seekTo(fraction) }
            onRecord = { toggleRecord() }
            onLockHint = {
                toast(if (locked) "已锁定：按住 10 秒才能解锁" else "按住 10 秒锁定位置")
            }
            onQueuePick = { id ->
                if (!Playback.skipToQueue(id)) toast("这个播放器不让跳播列表里的歌")
                scheduleFade()
                handler.postDelayed({ refresh() }, 500)
            }
            visibility = View.GONE
            isClickable = true
            setOnTouchListener { v, e -> panelTouch(v, e) }
            setLocked(this@FloatService.locked)
            setRecording(RecorderBus.recording)
        }
        panel = big

        root = FrameLayout(this).apply {
            addView(big, FrameLayout.LayoutParams(panelW, panelH))
            addView(mini, FrameLayout.LayoutParams(barW, barH))
        }
        params = p
        runCatching { wm.addView(root, p) }.onFailure {
            toast("悬浮条启动失败：${it.javaClass.simpleName}")
            closeAll()
        }
        refresh()
        startTicker()
        scheduleFade()
        if (TimerBox.finished) handler.postDelayed({ if (root != null) showTimerDone() }, 300)
    }

    private fun windowParams(w: Int, h: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        return WindowManager.LayoutParams(
            w, h, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = maxAlpha
        }
    }

    // ------------------------------------------------------------------ 展开 / 收起

    private fun expand() {
        if (expanded) return
        expanded = true
        val p = params ?: return
        val big = panel ?: return
        val mini = bar ?: return
        handler.removeCallbacks(fadeOut)
        restoreAlpha()

        val targetX = if (p.x + barW / 2 < screenW / 2f) 0 else screenW - panelW
        val targetY = (p.y + barH - panelH).coerceIn(dpi(26f), (screenH - panelH - dpi(8f)).coerceAtLeast(dpi(26f)))

        big.visibility = View.VISIBLE
        big.alpha = 0f
        big.scaleX = 0.9f
        big.scaleY = 0.9f
        big.pivotX = 0f
        big.pivotY = 1f

        mini.animate().alpha(0f).setDuration(140).withEndAction { mini.visibility = View.GONE }.start()

        animateWindow(targetX, targetY, panelW, panelH, 300) {
            p.x = targetX
            p.y = targetY
            p.width = panelW
            p.height = panelH
            safeUpdate()
        }
        animEase(260, block = { k ->
            big.alpha = k
            big.scaleX = 0.9f + 0.1f * k
            big.scaleY = 0.9f + 0.1f * k
        })
        refresh()
        if (TimerBox.running) panel?.showTimerTab()
        startTicker()
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        val p = params ?: return
        val big = panel ?: return
        val mini = bar ?: return
        val targetX = if (p.x + panelW / 2 < screenW / 2f) 0 else screenW - barW
        val targetY = (p.y + panelH - barH).coerceIn(dpi(26f), (screenH - barH - dpi(8f)).coerceAtLeast(dpi(26f)))

        animEase(180, block = { k ->
            big.alpha = 1f - k
            val s = 1f - 0.08f * k
            big.scaleX = s
            big.scaleY = s
        }, end = {
            big.visibility = View.GONE
            mini.visibility = View.VISIBLE
            mini.alpha = 0f
            mini.animate().alpha(1f).setDuration(180).start()
        })

        animateWindow(targetX, targetY, barW, barH, 280) {
            p.x = targetX
            p.y = targetY
            p.width = barW
            p.height = barH
            safeUpdate()
        }
        startTicker()
        scheduleFade()
    }

    private fun animateWindow(toX: Int, toY: Int, toW: Int, toH: Int, duration: Long, end: () -> Unit) {
        val p = params ?: return
        val fromX = p.x
        val fromY = p.y
        val fromW = p.width
        val fromH = p.height
        if (fromX == toX && fromY == toY && fromW == toW && fromH == toH) {
            end()
            return
        }
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = duration
        va.addUpdateListener {
            val k = WudingCore.ease(0, 1000, it.animatedValue as Float) / 1000f
            p.x = (fromX + (toX - fromX) * k).roundToInt()
            p.y = (fromY + (toY - fromY) * k).roundToInt()
            p.width = (fromW + (toW - fromW) * k).roundToInt()
            p.height = (fromH + (toH - fromH) * k).roundToInt()
            safeUpdate()
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) {
                end()
            }
        })
        va.start()
    }

    private fun animEase(duration: Long, block: (Float) -> Unit, end: (() -> Unit)? = null) {
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = duration
        va.addUpdateListener {
            block(WudingCore.ease(0, 1000, it.animatedValue as Float) / 1000f)
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) {
                end?.invoke()
            }
        })
        va.start()
    }

    private fun closeAll() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(fadeOut)
        root?.let { r -> runCatching { wm.removeView(r) } }
        doneView?.let { d -> runCatching { wm.removeView(d) } }
        root = null
        doneView = null
        instance = null
        running = false
        Prefs.setFloatOn(this, false)
        stopForeground(true)
        stopSelf()
    }

    // ------------------------------------------------------------------ 刷新

    private fun startTicker() {
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun refresh() {
        if (recordHidden || root == null) return
        val snap = Playback.snap(this)
        val pos = snap.positionMs
        val dur = snap.durationMs
        val progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f

        val lines = Playback.lines(this)
        val lineIndex = Playback.lineIndex(lines, pos - Prefs.lyricOffset(this))
        val currentLyric = if (lines.isNotEmpty() && lineIndex >= 0) lines[lineIndex].text else ""
        val timerText = if (TimerBox.running || TimerBox.finished) fmt((TimerBox.remaining() / 1000).toInt()) else ""
        val timerMode = timerFloatActive()

        bar?.apply {
            this.timerMode = timerMode
            this.timerText = timerText.ifBlank { "25:00" }
            timerFinished = TimerBox.finished
            timerRunning = TimerBox.running
            timerFraction = TimerBox.progress()
            locked = this@FloatService.locked
            if (!timerMode) {
                title = snap.title
                val base = currentLyric.ifBlank { snap.artist }
                val prefix = buildString {
                    if (locked) append("\uD83D\uDD12 ")
                    if (timerText.isNotEmpty()) append("⏱ ").append(timerText).append(" · ")
                }
                artist = prefix + base
                playing = snap.playing
                this.progress = progress
            }
        }

        if (expanded) {
            val big = panel
            if (big != null) {
                val lineProgress = Playback.lineProgress(lines, lineIndex, pos - Prefs.lyricOffset(this))
                val state = when {
                    !snap.bound -> "· 待绑定"
                    snap.playing -> "· ${snap.sourceLabel} · 播放中"
                    else -> "· ${snap.sourceLabel} · 已暂停"
                }
                big.bind(
                    title = snap.title,
                    artist = snap.artist,
                    playing = snap.playing,
                    isBound = snap.bound,
                    progressValue = progress,
                    time = fmt(pos),
                    duration = fmt(dur),
                    lines = lines,
                    lineIndex = lineIndex,
                    lineProgress = lineProgress,
                    state = state,
                    letter = snap.appLetter
                )
                big.setLocked(locked)
                big.setRecording(RecorderBus.recording)
                big.setLyricHint(
                    when {
                        lines.isNotEmpty() -> ""
                        Playback.lyricLoading(this) -> "♪ 歌词加载中…"
                        else -> "♪ 暂无歌词 · 可在首页长按播放卡绑定 .lrc"
                    }
                )

                val now = SystemClock.uptimeMillis()
                if (snap.bound && now - lastQueueAt > 1500) {
                    lastQueueAt = now
                    val q = Playback.queue().take(60)
                    if (q.isNotEmpty()) big.setQueue(q, Playback.currentQueueIndex(q))
                }
            }
        }

        updateTrackNotification(snap)
    }

    private fun timerFloatActive(): Boolean =
        Prefs.timerAutoFloat(this) && (TimerBox.running || TimerBox.finished)

    private fun updateTrackNotification(snap: Playback.Snap) {
        val key = "${snap.title}|${snap.playing}|${snap.sourceLabel}"
        if (key == lastNotiKey) return
        lastNotiKey = key
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTI_ID, buildNotification(snap))
        }
    }

    private fun fmt(ms: Int): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val m = total / 60
        val s = total % 60
        return String.format("%02d:%02d", m, s)
    }

    private fun seekTo(fraction: Float) {
        val dur = Playback.snap(this).durationMs
        if (dur <= 0) return
        Playback.seekTo(this, (fraction * dur).toInt().coerceIn(0, dur))
        handler.postDelayed({ refresh() }, 250)
    }

    // ------------------------------------------------------------------ 锁定：长按 10 秒

    private fun startHold(onPanel: Boolean) {
        if (holdRunning) return
        holdRunning = true
        holdOnPanel = onPanel
        holdFrom = SystemClock.uptimeMillis()
        handler.post(holdTick)
    }

    private fun cancelHold() {
        holdRunning = false
        handler.removeCallbacks(holdTick)
        bar?.holdProgress = 0f
        panel?.setHoldProgress(0f)
    }

    private fun toggleLock() {
        locked = !locked
        Prefs.setLocked(this, locked)
        bar?.locked = locked
        panel?.setLocked(locked)
        if (locked) {
            handler.removeCallbacks(fadeOut)
            restoreAlpha()
        } else {
            scheduleFade()
        }
        toast(if (locked) "已锁定：拖拽和点击都解不开，长按 10 秒才行" else "已解锁")
    }

    private fun openHome() {
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ 计时结束弹窗

    private fun showTimerDone() {
        if (doneView != null) return
        val v = TimerDoneView(this).apply {
            onSnooze = {
                dismissTimerDone()
                TimerBox.reset(5 * 60_000L)
                TimerBox.start(this@FloatService)
                refresh()
            }
            onDismiss = {
                dismissTimerDone()
                TimerBox.clear()
                TimerService.stop(this@FloatService)
                refresh()
            }
        }
        val p = WindowManager.LayoutParams(
            dpi(280f), WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            alpha = 1f
        }
        doneParams = p
        doneView = v
        runCatching { wm.addView(v, p) }.onFailure { doneView = null }
        timerDoneShown = true
    }

    private fun dismissTimerDone() {
        doneView?.let { d -> runCatching { wm.removeView(d) } }
        doneView = null
        doneParams = null
    }

    // ------------------------------------------------------------------ 录屏

    private fun toggleRecord() {
        if (RecorderBus.recording) {
            RecorderService.stop(this)
            toast("正在保存到相册")
            return
        }
        val i = Intent(this, RecordRequestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        startActivity(i)
    }

    private fun hideForRecordInternal() {
        if (root == null) return
        recordHidden = true
        cancelHold()
        handler.removeCallbacks(ticker)
        runCatching { wm.removeView(root) }
        dismissTimerDone()
    }

    private fun showAfterRecordInternal() {
        if (!recordHidden) return
        recordHidden = false
        val r = root ?: return
        val p = params ?: return
        runCatching { wm.addView(r, p) }
        startTicker()
        scheduleFade()
        refresh()
    }

    // ------------------------------------------------------------------ 拖动 / 吸附

    private fun moveBy(dx: Float, dy: Float) {
        if (locked) return
        val p = params ?: return
        dragging = true
        p.x = (p.x + dx).roundToInt()
        p.y = (p.y + dy).roundToInt()
        clampBar()
        safeUpdate()
    }

    private fun clampBar() {
        val p = params ?: return
        val w = if (expanded) panelW else barW
        val h = if (expanded) panelH else barH
        p.x = p.x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        p.y = p.y.coerceIn(dpi(26f), (screenH - h - dpi(8f)).coerceAtLeast(dpi(26f)))
    }

    private fun snapToEdge() {
        if (locked) return
        val p = params ?: return
        val w = if (expanded) panelW else barW
        val targetX = if (p.x + w / 2f < screenW / 2f) 0 else screenW - w
        animateWindow(targetX, p.y, w, if (expanded) panelH else barH, 220) {
            p.x = targetX
            safeUpdate()
        }
        dragging = false
        scheduleFade()
    }

    private fun safeUpdate() {
        root?.let { r -> runCatching { wm.updateViewLayout(r, params) } }
    }

    private fun panelTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = e.rawX
                downRawY = e.rawY
                dragStartX = params?.x ?: 0
                dragStartY = params?.y ?: 0
                dragging = false
                handler.removeCallbacks(fadeOut)
                restoreAlpha()
                startHold(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = params ?: return false
                val dx = e.rawX - downRawX
                val dy = e.rawY - downRawY
                if (!dragging && (abs(dx) > slop * 2 || abs(dy) > slop * 2)) {
                    dragging = true
                    cancelHold()
                }
                if (dragging && !locked) {
                    p.x = (dragStartX + dx).roundToInt()
                    p.y = (dragStartY + dy).roundToInt()
                    clampBar()
                    safeUpdate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelHold()
                if (dragging) snapToEdge()
                dragging = false
                scheduleFade()
            }
        }
        return dragging
    }

    // ------------------------------------------------------------------ 淡出

    private fun scheduleFade() {
        handler.removeCallbacks(fadeOut)
        if (expanded || locked || !Prefs.autoFade(this)) return
        handler.postDelayed(fadeOut, 6000)
    }

    private fun animateAlpha(target: Float, duration: Long) {
        val p = params ?: return
        val from = p.alpha
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = duration
        va.addUpdateListener {
            p.alpha = from + (target - from) * (it.animatedValue as Float)
            safeUpdate()
        }
        va.start()
    }

    private fun restoreAlpha() {
        animateAlpha(maxAlpha, 240)
    }

    // ------------------------------------------------------------------ 通知

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "Muce · 播放条", NotificationManager.IMPORTANCE_LOW)
        ch.description = "悬浮播放条常驻提示"
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(snap: Playback.Snap? = null): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val close = PendingIntent.getService(
            this, 1,
            Intent(this, FloatService::class.java).setAction(ACTION_CLOSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)

        val title = snap?.takeIf { it.external }?.title ?: "Muce 悬浮播放条"
        val sub = snap?.takeIf { it.external }?.let {
            "${it.sourceLabel} · ${if (it.playing) "播放中" else "已暂停"} · 点按展开"
        } ?: "点按展开歌词与计时"

        return b.setSmallIcon(R.drawable.ic_stat_muce)
            .setContentTitle(title)
            .setContentText(sub)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "关闭播放条", close).build())
            .build()
    }

    private fun toast(s: String) {
        handler.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }
}
