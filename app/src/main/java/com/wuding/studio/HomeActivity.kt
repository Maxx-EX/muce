package com.wuding.studio

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.wuding.studio.audio.Playback
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.LyricRepo
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.WudingCore
import com.wuding.studio.floaty.FloatService
import com.wuding.studio.media.ExternalPlayer
import com.wuding.studio.rec.RecorderService
import com.wuding.studio.ui.CountdownView
import com.wuding.studio.ui.FeatureCard
import com.wuding.studio.ui.Fonts
import com.wuding.studio.ui.NowPlayingCard
import com.wuding.studio.ui.dp
import com.wuding.studio.ui.dpi
import java.util.Locale

/** Muce 首页：跟随外部播放器，只负责播放条 / 歌词 / 计时 / 录屏 */
class HomeActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 1001
        private const val REQ_REC = 1005
        private const val REQ_NOTI = 1006
        private const val REQ_LRC_FOLDER = 1007
        private const val REQ_LYRIC_TITLE = 1008
        private const val REQ_AUDIO = 1009
        const val ACTION_RECORD = "com.wuding.studio.RECORD_REQUEST"
    }

    private lateinit var nowPlaying: NowPlayingCard
    private lateinit var chip: TextView
    private lateinit var floatCard: FeatureCard
    private lateinit var timerCard: FeatureCard
    private lateinit var recCard: FeatureCard
    private lateinit var footer: TextView
    private lateinit var extLetter: TextView
    private lateinit var extTitle: TextView
    private lateinit var extStatus: TextView
    private lateinit var extToggle: TextView
    private lateinit var lrcStatus: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var pendingLyricTitle = ""
    private var pendingRecordMode = 0

    private val sourceListener: () -> Unit = { handler.post { refresh() } }
    private val timerListener: () -> Unit = { handler.post { refresh(); maybeTimerDone() } }
    private var timerDoneShown = false

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = 0xFF05070C.toInt()
        setContentView(R.layout.activity_home)

        WudingCore.load(this)
        ExternalPlayer.init(this)

        nowPlaying = findViewById(R.id.nowPlaying)
        chip = findViewById(R.id.chip)
        floatCard = findViewById(R.id.floatCard)
        timerCard = findViewById(R.id.timerCard)
        recCard = findViewById(R.id.recCard)
        footer = findViewById(R.id.footer)
        extLetter = findViewById(R.id.extLetter)
        extTitle = findViewById(R.id.extTitle)
        extStatus = findViewById(R.id.extStatus)
        extToggle = findViewById(R.id.extToggle)
        lrcStatus = findViewById(R.id.lrcStatus)

        nowPlaying.onToggle = {
            if (Playback.toggle(this)) refresh() else needPlayer()
        }
        nowPlaying.onPrev = {
            if (Playback.prev(this)) refresh() else needSkip("上一首")
        }
        nowPlaying.onNext = {
            if (Playback.next(this)) refresh() else needSkip("下一首")
        }
        nowPlaying.setOnLongClickListener {
            bindLyricForCurrent()
            true
        }

        floatCard.apply {
            title = "悬浮条"
            glyph = "▤"
            accent = 0xFF56E1FF.toInt()
            onClick = { toggleFloat() }
        }
        timerCard.apply {
            title = "计时器"
            glyph = "◷"
            accent = 0xFF8B7CFF.toInt()
            onClick = { showTimerDialog() }
        }
        recCard.apply {
            title = "录屏"
            glyph = "◉"
            accent = 0xFF5CF2C0.toInt()
            onClick = { toggleRecord() }
        }

        findViewById<View>(R.id.extRow).setOnClickListener { showExternalDialog() }
        findViewById<View>(R.id.extPick).setOnClickListener { showExternalDialog() }
        extToggle.setOnClickListener { onExtToggle() }
        findViewById<View>(R.id.lrcRow).setOnClickListener { pickLrcFolder() }
        findViewById<View>(R.id.lrcPick).setOnClickListener { pickLrcFolder() }

        footer.text = "Muce · 只跟随外部播放器     ·     版本 v2.4.1"

        findViewById<View>(R.id.settingsBtn).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        refresh()
        if (intent?.action == ACTION_RECORD) {
            handler.postDelayed({ if (!RecorderService.recording) toggleRecord() }, 260)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.action == ACTION_RECORD && !RecorderService.recording) {
            handler.postDelayed({ toggleRecord() }, 200)
        }
    }

    override fun onResume() {
        super.onResume()
        ExternalPlayer.addListener(sourceListener)
        LyricRepo.addListener(sourceListener)
        TimerBox.addListener(timerListener)
        runCatching { ExternalPlayer.refresh(this) }
        handler.post(ticker)
        refresh()
    }

    override fun onPause() {
        super.onPause()
        ExternalPlayer.removeListener(sourceListener)
        LyricRepo.removeListener(sourceListener)
        TimerBox.removeListener(timerListener)
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 刷新

    private fun refresh() {
        val snap = Playback.snap(this)
        val pos = snap.positionMs
        val dur = snap.durationMs
        val progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f

        val lines = Playback.lines(this)
        val idx = Playback.lineIndex(lines, pos - Prefs.lyricOffset(this))
        val lyricText = when {
            !snap.external -> "♪ 打开酷狗概念版等播放器，Muce 自动接上"
            lines.isEmpty() && Playback.lyricLoading(this) -> "♪ 歌词加载中…"
            lines.isEmpty() -> "♪ ${snap.title} · 暂无歌词，可长按播放卡绑定 .lrc"
            idx >= 0 -> lines[idx].text
            else -> lines.firstOrNull()?.text ?: "♪ ${snap.title}"
        }

        nowPlaying.bind(
            title = snap.title,
            artist = if (snap.external) "${snap.sourceLabel} · ${snap.artist}" else snap.artist,
            lyric = lyricText,
            playing = snap.playing,
            progressValue = progress,
            time = fmt(pos),
            total = fmt(dur),
            state = when {
                !snap.external -> "· 等待播放器"
                snap.playing -> "· ${snap.sourceLabel} · 正在播放"
                else -> "· ${snap.sourceLabel} · 已暂停"
            },
            bound = snap.external
        )

        chip.text = if (Prefs.externalOn(this)) "跟随中" else "已暂停"
        chip.setTextColor(
            if (Prefs.externalOn(this)) 0xFFA9D8FF.toInt() else 0xFF7E8CA6.toInt()
        )

        floatCard.value = if (FloatService.running) "运行中" else "未开启"
        floatCard.hint = if (FloatService.running) "点按关闭" else "点按开启"

        val left = TimerBox.remaining()
        timerCard.value = fmt((left / 1000).toInt())
        timerCard.hint = when {
            TimerBox.running -> "点按管理"
            TimerBox.finished -> "时间到"
            left != TimerBox.totalMs -> "已暂停"
            else -> "点按开始"
        }

        recCard.value = if (com.wuding.studio.rec.RecorderBus.recording) "录制中" else "未开始"
        val modeLabel = when (Prefs.recordAudioMode(this)) {
            1 -> "麦克风"
            2 -> "系统声音"
            else -> "无声音"
        }
        recCard.hint = if (com.wuding.studio.rec.RecorderBus.recording) {
            "点按结束并保存 · $modeLabel"
        } else {
            "点按开始录制 · $modeLabel"
        }

        refreshExternalRow(snap)
        refreshLrcRow()
        maybeTimerDone()
    }

    private fun refreshExternalRow(snap: Playback.Snap) {
        val canRead = ExternalPlayer.canRead(this)
        val follow = Prefs.externalOn(this)
        extLetter.text = if (snap.external) snap.appLetter else "♪"
        extTitle.text = if (snap.external) snap.sourceLabel else "音乐软件"
        extStatus.text = when {
            !canRead -> "点此授权通知使用权，即可跟随酷狗概念版"
            snap.external -> "${snap.title} · ${if (snap.playing) "播放中" else "已暂停"}"
            else -> "已授权 · 打开酷狗概念版等即可自动跟随"
        }
        extToggle.text = if (follow) "跟随中" else "已暂停"
        extToggle.setTextColor(if (follow) 0xFFA9D8FF.toInt() else 0xFF7E8CA6.toInt())
    }

    private fun refreshLrcRow() {
        val n = LyricRepo.scanFolderCount(this)
        lrcStatus.text = when {
            Playback.lyricLoading(this) -> "正在为当前歌获取歌词…"
            n > 0 -> "歌词夹 · 已接入 $n 个 .lrc"
            else -> "自动匹配 · 长按播放卡给当前歌绑 .lrc"
        }
    }

    // ------------------------------------------------------------------ 外部播放器

    private fun onExtToggle() {
        if (!ExternalPlayer.canRead(this)) {
            openNotificationAccess()
            return
        }
        val now = !Prefs.externalOn(this)
        Prefs.setExternalOn(this, now)
        if (now) runCatching { ExternalPlayer.refresh(this) }
        toast(if (now) "已开启跟随" else "已暂停跟随")
        refresh()
    }

    private fun openNotificationAccess() {
        toast("在列表里勾选「Muce」，之后打开音乐软件放歌就会自动接上")
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun showExternalDialog() {
        if (!ExternalPlayer.canRead(this)) {
            openNotificationAccess()
            return
        }
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(18f), dpi(18f), dpi(18f), dpi(14f))
            background = GradientDrawable().apply {
                setColor(0xF20B1422.toInt())
                cornerRadius = dp(24f)
                setStroke(dpi(1f), 0x3D8CE1FF)
            }
        }
        box.addView(TextView(this).apply {
            text = "手动选择音乐软件"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Fonts.medium
        })
        box.addView(TextView(this).apply {
            text = "点一下会先测试能不能读到它在放的歌，再锁定跟随"
            setTextColor(0xFF7E8CA6.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setPadding(0, dpi(4f), 0, dpi(8f))
        })

        ExternalPlayer.targets.forEach { t ->
            val pinned = Prefs.externalPkg(this) == t.pkg
            val name = TextView(this).apply {
                text = "${t.label}${if (pinned) "  ✓ 当前" else ""}"
                setTextColor(Color.WHITE)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Fonts.medium
            }
            val status = TextView(this).apply {
                text = if (ExternalPlayer.availability(this@HomeActivity, t.pkg))
                    "会话在线 · 点按测试并锁定" else "未运行 · 先打开它播一首"
                setTextColor(0xFF8C9AB4.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9f)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpi(10f), dpi(9f), dpi(10f), dpi(9f))
                background = GradientDrawable().apply {
                    setColor(if (pinned) 0x1F56E1FF else 0x0AFFFFFF)
                    cornerRadius = dp(12f)
                }
                setOnClickListener {
                    val probe = ExternalPlayer.probe(this@HomeActivity, t.pkg)
                    status.text = probe
                    if (probe.contains("没检测") || probe.contains("没有通知") || probe.contains("但没读到")) {
                        toast("${t.label}：$probe")
                    } else {
                        Prefs.setExternalOn(this@HomeActivity, true)
                        ExternalPlayer.connectPinned(this@HomeActivity, t.pkg)
                        toast("已锁定 ${t.label} · $probe")
                        refresh()
                    }
                }
            }
            row.addView(name)
            row.addView(status, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpi(2f) })
            box.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpi(5f) })
        }

        val auto = TextView(this).apply {
            text = if (Prefs.externalPkg(this@HomeActivity) == null) "自动选择  ✓" else "恢复自动选择"
            setTextColor(0xFFA9D8FF.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0x1A56E1FF)
                cornerRadius = dp(14f)
            }
            setPadding(dpi(10f), dpi(10f), dpi(10f), dpi(10f))
            setOnClickListener {
                Prefs.setExternalPkg(this@HomeActivity, null)
                Prefs.setExternalOn(this@HomeActivity, true)
                runCatching { ExternalPlayer.refresh(this@HomeActivity) }
                toast("已恢复自动选择")
                dialog.dismiss()
                refresh()
            }
        }
        box.addView(auto, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dpi(10f) })

        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(dpi(304f), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun needPlayer() {
        toast("还没有接上播放器：打开酷狗概念版等放一首，或先授权通知使用权")
        refresh()
    }

    private fun needSkip(what: String) {
        if (!Playback.useExternal(this)) needPlayer()
        else toast("这个播放器不支持$what，请在它自己的界面里切")
    }

    // ------------------------------------------------------------------ 歌词

    private fun pickLrcFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_LRC_FOLDER)
    }

    private fun bindLyricForCurrent() {
        val snap = Playback.snap(this)
        if (!snap.external) {
            needPlayer()
            return
        }
        pendingLyricTitle = snap.title
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        toast("为「${snap.title}」选择 .lrc 歌词")
        startActivityForResult(intent, REQ_LYRIC_TITLE)
    }

    // ------------------------------------------------------------------ 悬浮条

    private fun toggleFloat() {
        if (FloatService.running) {
            FloatService.stop(this)
            Prefs.setFloatOn(this, false)
            handler.postDelayed({ refresh() }, 260)
            return
        }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            toast(getString(R.string.float_permission_hint))
            startActivityForResult(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                REQ_OVERLAY
            )
            return
        }
        askNotification()
        FloatService.start(this)
        Prefs.setFloatOn(this, true)
        toast("Muce 播放条已常驻，点一下展开")
        handler.postDelayed({ refresh() }, 500)
    }

    // ------------------------------------------------------------------ 计时器

    private fun showTimerDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(22f), dpi(20f), dpi(22f), dpi(20f))
            background = GradientDrawable().apply {
                setColor(0xF20B1422.toInt())
                cornerRadius = dp(26f)
                setStroke(dpi(1f), 0x3D8CE1FF)
            }
        }

        content.addView(TextView(this).apply {
            text = "计时器"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.medium
        })

        val dial = CountdownView(this)
        content.addView(dial, LinearLayout.LayoutParams(dpi(196f), dpi(196f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dpi(16f)
        })

        val presetsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(5, 15, 25, 45).forEach { m ->
            val b = TextView(this).apply {
                text = "${m}分"
                setTextColor(0xFF8C9AB4.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0x1A56E1FF)
                    cornerRadius = dp(10f)
                }
                setOnClickListener {
                    TimerBox.reset(m * 60_000L)
                    Prefs.setTimerPreset(this@HomeActivity, m * 60)
                    syncDial(dial)
                    refresh()
                }
            }
            presetsRow.addView(b, LinearLayout.LayoutParams(dpi(58f), dpi(32f)).apply {
                marginStart = dpi(5f); marginEnd = dpi(5f)
            })
        }
        content.addView(presetsRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dpi(14f) })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val startBtn = pill("开始", true)
        val resetBtn = pill("重置", false)
        actions.addView(startBtn, LinearLayout.LayoutParams(dpi(112f), dpi(42f)).apply { marginEnd = dpi(10f) })
        actions.addView(resetBtn, LinearLayout.LayoutParams(dpi(112f), dpi(42f)))
        content.addView(actions, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dpi(16f) })

        startBtn.setOnClickListener {
            if (TimerBox.running) {
                TimerBox.pause()
                TimerService.stop(this)
            } else {
                if (TimerBox.remaining() <= 0L) TimerBox.clear()
                askNotification()
                TimerBox.start(this)
            }
            syncDial(dial)
            refresh()
        }
        resetBtn.setOnClickListener {
            TimerBox.clear()
            TimerService.stop(this)
            syncDial(dial)
            refresh()
        }

        dialog.setContentView(content)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.55f)
            w.setLayout(dpi(316f), WindowManager.LayoutParams.WRAP_CONTENT)
        }

        val sync = object : Runnable {
            override fun run() {
                syncDial(dial)
                startBtn.text = when {
                    TimerBox.running -> "暂停"
                    TimerBox.finished -> "再来一次"
                    else -> "开始"
                }
                if (dialog.isShowing) handler.postDelayed(this, 400)
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(sync) }
        dialog.show()
        syncDial(dial)
        handler.post(sync)
    }

    private fun maybeTimerDone() {
        if (FloatService.running) return
        if (TimerBox.finished && !timerDoneShown) {
            timerDoneShown = true
            showTimerDone()
        }
        if (!TimerBox.finished) timerDoneShown = false
    }

    private fun showTimerDone() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dpi(22f), dpi(20f), dpi(22f), dpi(18f))
            background = GradientDrawable().apply {
                setColor(0xF20B1422.toInt())
                cornerRadius = dp(24f)
                setStroke(dpi(1f), 0x3D8CE1FF)
            }
        }
        box.addView(TextView(this).apply {
            text = "计时结束"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.medium
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = "这一轮完成了，休息五分钟？"
            setTextColor(0xFF8C9AB4.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            setPadding(0, dpi(6f), 0, 0)
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val again = pill("再来 5 分钟", true).apply {
            setOnClickListener {
                TimerBox.reset(5 * 60_000L)
                TimerBox.start(this@HomeActivity)
                dialog.dismiss()
            }
        }
        val close = pill("完成", false).apply {
            setOnClickListener {
                TimerBox.clear()
                TimerService.stop(this@HomeActivity)
                dialog.dismiss()
            }
        }
        row.addView(again, LinearLayout.LayoutParams(dpi(108f), dpi(38f)).apply { marginEnd = dpi(8f) })
        row.addView(close, LinearLayout.LayoutParams(dpi(80f), dpi(38f)))
        box.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dpi(16f) })
        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.55f)
            w.setLayout(dpi(280f), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { timerDoneShown = TimerBox.finished }
        dialog.show()
    }

    private fun syncDial(dial: CountdownView) {
        dial.totalMs = TimerBox.totalMs
        dial.remainingMs = TimerBox.remaining()
        dial.running = TimerBox.running
        dial.finished = TimerBox.finished
    }

    private fun pill(text: String, primary: Boolean): TextView = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Fonts.medium
        setTextColor(if (primary) Color.WHITE else 0xFF8C9AB4.toInt())
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (primary) intArrayOf(0xFF56E1FF.toInt(), 0xFF6B8CFF.toInt())
            else intArrayOf(0x1AFFFFFF, 0x14FFFFFF)
        ).apply { cornerRadius = dp(21f) }
    }

    // ------------------------------------------------------------------ 录屏

    private fun toggleRecord() {
        if (com.wuding.studio.rec.RecorderBus.recording) {
            RecorderService.stop(this)
            toast("正在保存到相册 · Movies/Muce")
            handler.postDelayed({ refresh() }, 800)
            return
        }
        val mode = Prefs.recordAudioMode(this)
        pendingRecordMode = mode
        if (mode == 2 && Build.VERSION.SDK_INT < 29) {
            toast("系统声音内录需要 Android 10 及以上")
            return
        }
        if (mode != 0 &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        beginRecordProjection()
    }

    private fun beginRecordProjection() {
        askNotification()
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_REC)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_AUDIO) return
        val ok = grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (ok) {
            beginRecordProjection()
        } else {
            toast("没有录音权限，无法录声音；可在设置里改成无声音")
        }
    }

    private fun askNotification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTI)
        }
    }

    // ------------------------------------------------------------------ 结果回调

    @Deprecated("Activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_OVERLAY -> {
                if (Build.VERSION.SDK_INT >= 23 && Settings.canDrawOverlays(this)) {
                    FloatService.start(this)
                    Prefs.setFloatOn(this, true)
                    toast("Muce 播放条已常驻")
                }
                handler.postDelayed({ refresh() }, 600)
            }
            REQ_LRC_FOLDER -> {
                val uri = data?.data ?: return
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                LyricRepo.setFolder(this, uri)
                val n = LyricRepo.scanFolderCount(this)
                toast("歌词夹已接入，找到 $n 个 .lrc")
                refresh()
            }
            REQ_LYRIC_TITLE -> {
                val uri = data?.data
                if (uri != null && pendingLyricTitle.isNotBlank()) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    LyricRepo.bindForTitle(this, pendingLyricTitle, uri)
                    toast("已为「$pendingLyricTitle」绑定歌词")
                    refresh()
                }
                pendingLyricTitle = ""
            }
            REQ_REC -> {
                if (resultCode == RESULT_OK && data != null) {
                    RecorderService.start(this, resultCode, data, pendingRecordMode)
                    toast("开始录屏，通知栏可停止")
                    handler.postDelayed({ refresh() }, 900)
                } else {
                    toast("未授权录屏")
                }
            }
        }
    }

    // ------------------------------------------------------------------ 小工具

    private fun fmt(ms: Int): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
