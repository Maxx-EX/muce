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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.wuding.studio.HomeActivity
import com.wuding.studio.R
import com.wuding.studio.audio.MusicBox
import com.wuding.studio.audio.MusicService
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.WudingCore
import com.wuding.studio.ui.BubbleView
import com.wuding.studio.ui.Fonts
import com.wuding.studio.ui.IconButton
import com.wuding.studio.ui.ProgressLine
import com.wuding.studio.ui.dp
import com.wuding.studio.ui.dpi
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 无定悬浮窗
 *  - 收起态：一颗可拖动的悬浮球（渐变 + 旋转环）
 *  - 展开态：圆角玻璃面板（每日一言 / 音乐控制 / 打开工作室 / 关闭）
 *  - 展开与收起用 native 缓动驱动 scale + alpha
 *  - 松手自动吸附屏幕左右边缘
 */
class FloatService : Service() {

    companion object {
        const val ACTION_START = "com.wuding.studio.float.START"
        const val ACTION_CLOSE = "com.wuding.studio.float.CLOSE"
        const val CHANNEL_ID = "wuding_float"
        const val NOTI_ID = 2002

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

        /** 首页调透明度，直接作用到正在运行的悬浮窗 */
        fun applyOpacity(ctx: Context, v: Float) {
            val s = instance ?: return
            val p = s.params ?: return
            p.alpha = v.coerceIn(0.4f, 1f)
            s.root?.let { r -> runCatching { s.wm.updateViewLayout(r, p) } }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var bubble: BubbleView? = null
    private var panel: LinearLayout? = null

    private var bubblePx = 0
    private var panelPx = 0
    private var screenW = 0
    private var screenH = 0
    private var expanded = false

    private var trackView: TextView? = null
    private var stateView: TextView? = null
    private var quoteView: TextView? = null
    private var progressView: ProgressLine? = null
    private var playBtn: IconButton? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var longPressFired = false
    private val slop by lazy { ViewConfiguration.get(this).scaledTouchSlop.toFloat() }

    private val longPressAction = Runnable {
        longPressFired = true
        bubble?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        MusicBox.toggle(this)
        MusicService.start(this)
        toast(if (MusicBox.playing) "播放" else "暂停")
    }

    private val musicListener: () -> Unit = { handler.post { refreshPanel() } }

    private val ticker = object : Runnable {
        override fun run() {
            val pv = progressView ?: return
            pv.progress = MusicBox.ratio
            stateView?.text = stateText()
            handler.postDelayed(this, 600)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        running = true
        createChannel()
        startForeground(NOTI_ID, buildNotification())

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        bubblePx = dpi(66f)
        panelPx = min(dpi(304f), screenW - dpi(28f))

        MusicBox.init(this)
        MusicBox.addListener(musicListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE) {
            closeAll()
            return START_NOT_STICKY
        }
        if (root == null) showBubble()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        MusicBox.removeListener(musicListener)
        stopTicker()
        root?.let { r -> runCatching { wm.removeView(r) } }
        root = null
        instance = null
        running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        panelPx = min(dpi(304f), screenW - dpi(28f))
        clampInto()
    }

    // ---------------------------------------------------------------- 构建视图

    private fun showBubble() {
        val p = windowParams(bubblePx, bubblePx)
        p.x = screenW - bubblePx - dpi(10f)
        p.y = (screenH / 2 - bubblePx / 2).coerceAtLeast(dpi(34f))
        p.alpha = Prefs.opacity(this)

        val ball = BubbleView(this).apply {
            setOnTouchListener { v, e -> handleTouch(v, e, true) }
            isClickable = true
            contentDescription = "无定悬浮球"
        }
        bubble = ball

        val pnl = buildPanel().apply { visibility = View.GONE }
        panel = pnl

        root = FrameLayout(this).apply {
            addView(pnl, FrameLayout.LayoutParams(panelPx, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(ball, FrameLayout.LayoutParams(bubblePx, bubblePx))
        }
        params = p
        runCatching { wm.addView(root, p) }.onFailure {
            toast("悬浮窗启动失败：${it.javaClass.simpleName}")
            closeAll()
        }
    }

    private fun windowParams(w: Int, h: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        return WindowManager.LayoutParams(
            w, h, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1f
        }
    }

    private fun buildPanel(): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(16f), dpi(13f), dpi(16f), dpi(14f))
            background = GradientDrawable().apply {
                cornerRadius = dp(24f)
                setColor(0xF20A1220.toInt())
                setStroke(dpi(1f), 0x4056E1FF)
            }
            elevation = dp(14f)
        }

        // 头部：品牌 + 收起 + 关闭（同时作为拖动把手）
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnTouchListener { v, e -> handleTouch(v, e, false) }
        }
        header.addView(tv("无定", 15f, Color.WHITE, true).apply { letterSpacing = 0.14f })
        header.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF5CF2C0.toInt())
            }
        }, LinearLayout.LayoutParams(dpi(5f), dpi(5f)).apply { marginStart = dpi(7f) })
        header.addView(tv("· 运行中", 10f, 0xFF8C9AB4.toInt()).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpi(4f)
            }
        })
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val minBtn = IconButton(this).apply {
            kind = IconButton.Kind.MINIMIZE
            tint = 0xFF9FB4CE.toInt()
            onClick = { collapse() }
        }
        header.addView(minBtn, LinearLayout.LayoutParams(dpi(32f), dpi(32f)))

        val closeBtn = IconButton(this).apply {
            kind = IconButton.Kind.CLOSE
            tint = 0xFF9FB4CE.toInt()
            onClick = { closeAll() }
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dpi(32f), dpi(32f)).apply { marginStart = dpi(2f) })

        p.addView(header, lp(w = LinearLayout.LayoutParams.MATCH_PARENT))

        quoteView = tv(WudingCore.quote(seed()), 11.5f, 0xFF7E8CA6.toInt()).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(dp(2f), 1f)
            setPadding(0, dpi(8f), 0, dpi(10f))
        }
        p.addView(quoteView)

        p.addView(divider(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(1f)))

        // 音乐区
        val musicRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(10f), 0, 0)
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        trackView = tv("无定 · 音乐", 13f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        stateView = tv("", 10f, 0xFF8C9AB4.toInt()).apply {
            setPadding(0, dpi(2f), 0, 0)
        }
        info.addView(trackView)
        info.addView(stateView)
        musicRow.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val prev = IconButton(this).apply {
            kind = IconButton.Kind.PREV
            tint = 0xFFB7C6DA.toInt()
            onClick = {
                MusicBox.prev(this@FloatService)
                MusicService.start(this@FloatService)
            }
        }
        val play = IconButton(this).apply {
            kind = IconButton.Kind.PLAY
            bubbleColor = 0x2E56E1FF
            onClick = {
                MusicBox.toggle(this@FloatService)
                MusicService.start(this@FloatService)
            }
        }
        playBtn = play
        val next = IconButton(this).apply {
            kind = IconButton.Kind.NEXT
            tint = 0xFFB7C6DA.toInt()
            onClick = {
                MusicBox.next(this@FloatService)
                MusicService.start(this@FloatService)
            }
        }
        musicRow.addView(prev, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
        musicRow.addView(play, LinearLayout.LayoutParams(dpi(40f), dpi(40f)).apply { marginStart = dpi(4f) })
        musicRow.addView(next, LinearLayout.LayoutParams(dpi(30f), dpi(30f)).apply { marginStart = dpi(4f) })
        p.addView(musicRow, lp())

        progressView = ProgressLine(this)
        p.addView(progressView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(2f)).apply { topMargin = dpi(10f) })

        // 底部：打开工作室
        val open = tv("打开工作室", 11f, 0xFFDCEBFF.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dpi(9f), 0, dpi(9f))
            background = GradientDrawable().apply {
                cornerRadius = dp(14f)
                setColor(0x1A56E1FF)
                setStroke(dpi(0.9f), 0x40FFFFFF)
            }
            setOnClickListener {
                startActivity(Intent(this@FloatService, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        p.addView(open, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(12f) })

        val hint = tv("拖动标题可移动 · 松手自动贴边", 9.5f, 0xFF5C6B82.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dpi(10f), 0, 0)
        }
        p.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        refreshPanel()
        return p
    }

    private fun divider(): View = View(this).apply {
        background = GradientDrawable().apply {
            setColor(0x14FFFFFF)
            cornerRadius = dp(1f)
        }
    }.also {
        it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(1f))
    }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            includeFontPadding = false
            typeface = if (bold) Fonts.medium else Fonts.regular
        }

    private fun lp(w: Int = LinearLayout.LayoutParams.WRAP_CONTENT, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(top.toFloat()) }

    // ---------------------------------------------------------------- 展开 / 收起

    private fun expand() {
        if (expanded) return
        val p = params ?: return
        expanded = true
        p.width = panelPx
        p.height = WindowManager.LayoutParams.WRAP_CONTENT
        if (p.x + panelPx > screenW) p.x = screenW - panelPx
        if (p.x < 0) p.x = 0
        root?.let { runCatching { wm.updateViewLayout(it, p) } }

        val ball = bubble
        ball?.animate()?.alpha(0f)?.scaleX(0.72f)?.scaleY(0.72f)?.setDuration(120)?.withEndAction {
            ball.visibility = View.GONE
        }?.start()

        val pnl = panel ?: return
        pnl.visibility = View.VISIBLE
        pnl.alpha = 0f
        pnl.scaleX = 0.86f
        pnl.scaleY = 0.86f
        pnl.pivotX = 0f
        pnl.pivotY = 0f
        animEase(260, block = { k ->
            pnl.alpha = k
            pnl.scaleX = 0.86f + 0.14f * k
            pnl.scaleY = 0.86f + 0.14f * k
        })
        refreshPanel()
        startTicker()
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        val pnl = panel
        val p = params
        if (pnl == null || p == null) return
        animEase(200, block = {
            pnl.alpha = 1f - it
            val s = 0.94f + 0.06f * (1f - it)
            pnl.scaleX = s
            pnl.scaleY = s
        }, end = {
            pnl.visibility = View.GONE
            p.width = bubblePx
            p.height = bubblePx
            clampInto()
            val ball = bubble ?: return@animEase
            ball.visibility = View.VISIBLE
            ball.alpha = 0f
            ball.scaleX = 0.72f
            ball.scaleY = 0.72f
            ball.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
        })
        stopTicker()
    }

    private fun closeAll() {
        stopTicker()
        expanded = false
        root?.let { r -> runCatching { wm.removeView(r) } }
        root = null
        instance = null
        running = false
        stopForeground(true)
        stopSelf()
    }

    private fun animEase(duration: Long, block: (Float) -> Unit, end: (() -> Unit)? = null) {
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = duration
        va.addUpdateListener {
            val raw = it.animatedValue as Float
            block(WudingCore.ease(0, 1000, raw) / 1000f)
        }
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) {
                end?.invoke()
            }
        })
        va.start()
    }

    private fun startTicker() {
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun stopTicker() {
        handler.removeCallbacks(ticker)
    }

    // ---------------------------------------------------------------- 刷新

    private fun stateText(): String = when {
        !MusicBox.hasMusic -> "还没有音乐 · 首页长按播放条导入"
        MusicBox.playing -> "正在播放 · 点按暂停"
        else -> "已暂停 · 点按播放"
    }

    private fun refreshPanel() {
        trackView?.text = MusicBox.current?.title ?: "无定 · 音乐"
        stateView?.text = stateText()
        playBtn?.kind = if (MusicBox.playing) IconButton.Kind.PAUSE else IconButton.Kind.PLAY
        progressView?.progress = MusicBox.ratio
    }

    private fun seed(): Int {
        return (System.currentTimeMillis() / 60_000L).toInt()
    }

    // ---------------------------------------------------------------- 手势

    private fun handleTouch(v: View, e: MotionEvent, tapAble: Boolean): Boolean {
        val p = params ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = e.rawX
                downRawY = e.rawY
                startX = p.x
                startY = p.y
                dragging = false
                longPressFired = false
                if (tapAble) {
                    v.postDelayed(longPressAction, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downRawX
                val dy = e.rawY - downRawY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                    dragging = true
                    v.removeCallbacks(longPressAction)
                }
                if (dragging) {
                    p.x = startX + dx.roundToInt()
                    p.y = startY + dy.roundToInt()
                    val w = if (expanded) panelPx else bubblePx
                    val h = root?.height?.takeIf { it > 0 } ?: if (expanded) panelPx else bubblePx
                    p.x = p.x.coerceIn(-(w / 2), screenW - w / 2)
                    p.y = p.y.coerceIn(dpi(26f), (screenH - h - dpi(8f)).coerceAtLeast(dpi(26f)))
                    root?.let { runCatching { wm.updateViewLayout(it, p) } }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.removeCallbacks(longPressAction)
                if (!dragging && tapAble && !longPressFired) {
                    expand()
                }
                if (dragging) snapToEdge()
                dragging = false
            }
        }
        return true
    }

    private fun snapToEdge() {
        val p = params ?: return
        val w = if (expanded) panelPx else bubblePx
        val target = if (p.x + w / 2f < screenW / 2f) 0 else screenW - w
        animInt(p.x, target) { value ->
            p.x = value
            root?.let { runCatching { wm.updateViewLayout(it, p) } }
        }
    }

    private fun animInt(from: Int, to: Int, block: (Int) -> Unit) {
        if (from == to) {
            block(to)
            return
        }
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = 220
        va.addUpdateListener {
            val raw = it.animatedValue as Float
            block(WudingCore.ease(from, to, raw).roundToInt())
        }
        va.start()
    }

    private fun clampInto() {
        val p = params ?: return
        val w = if (expanded) panelPx else bubblePx
        val h = root?.height?.takeIf { it > 0 } ?: bubblePx
        p.x = p.x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        p.y = p.y.coerceIn(dpi(26f), (screenH - h - dpi(8f)).coerceAtLeast(dpi(26f)))
        root?.let { runCatching { wm.updateViewLayout(it, p) } }
    }

    // ---------------------------------------------------------------- 通知

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "无定 · 悬浮窗", NotificationManager.IMPORTANCE_LOW)
        ch.description = "悬浮窗常驻提示"
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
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
        val b = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)

        return b.setSmallIcon(R.drawable.ic_stat_wuding)
            .setContentTitle("无定悬浮窗")
            .setContentText("运行中 · 点按悬浮球展开")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "关闭悬浮窗", close).build())
            .build()
    }

    private fun toast(s: String) {
        handler.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }
}
