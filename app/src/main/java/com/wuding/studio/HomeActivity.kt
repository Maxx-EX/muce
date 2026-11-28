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
import com.wuding.studio.audio.MusicBox
import com.wuding.studio.audio.MusicService
import com.wuding.studio.audio.Playback
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.LyricRepo
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.TrackRepo
import com.wuding.studio.core.WudingCore
import com.wuding.studio.floaty.FloatService
import com.wuding.studio.media.ExternalPlayer
import com.wuding.studio.rec.RecorderService
import com.wuding.studio.ui.CountdownView
import com.wuding.studio.ui.FeatureCard
import com.wuding.studio.ui.Fonts
import com.wuding.studio.ui.NowPlayingCard
import com.wuding.studio.ui.SongRowView
import com.wuding.studio.ui.dp
import com.wuding.studio.ui.dpi
import java.util.Locale

/** Muce 首页：播放卡 / 外部播放器 / 悬浮条 / 计时器 / 录屏 / 固定曲库 */
class HomeActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 1001
        private const val REQ_FOLDER = 1002
        private const val REQ_AUDIO = 1003
        private const val REQ_REC = 1005
        private const val REQ_NOTI = 1006
        private const val REQ_LRC_FOLDER = 1007
        private const val REQ_LYRIC_TITLE = 1008
    }

    private lateinit var nowPlaying: NowPlayingCard
    private lateinit var chip: TextView
    private lateinit var floatCard: FeatureCard
    private lateinit var timerCard: FeatureCard
    private lateinit var recCard: FeatureCard
    private lateinit var playlist: LinearLayout
    private lateinit var footer: TextView
    private lateinit var libraryHint: TextView
    private lateinit var extLetter: TextView
    private lateinit var extTitle: TextView
    private lateinit var extStatus: TextView
    private lateinit var extToggle: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val rows = ArrayList<SongRowView>()
    private var pendingBind = -1
    private var pendingLyricTitle = ""

    private val musicListener: () -> Unit = { handler.post { refresh() } }

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 600)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = 0xFF05070C.toInt()
        setContentView(R.layout.activity_home)

        WudingCore.load(this)
        MusicBox.init(this)
        ExternalPlayer.init(this)

        nowPlaying = findViewById(R.id.nowPlaying)
        chip = findViewById(R.id.chip)
        floatCard = findViewById(R.id.floatCard)
        timerCard = findViewById(R.id.timerCard)
        recCard = findViewById(R.id.recCard)
        playlist = findViewById(R.id.playlist)
        footer = findViewById(R.id.footer)
        libraryHint = findViewById(R.id.libraryHint)
        extLetter = findViewById(R.id.extLetter)
        extTitle = findViewById(R.id.extTitle)
        extStatus = findViewById(R.id.extStatus)
        extToggle = findViewById(R.id.extToggle)

        nowPlaying.onToggle = {
            Playback.toggle(this)
            refresh()
        }
        nowPlaying.onPrev = {
            Playback.prev(this)
            refresh()
        }
        nowPlaying.onNext = {
            Playback.next(this)
            refresh()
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

        findViewById<View>(R.id.importFolder).setOnClickListener { pickFolder() }
        findViewById<View>(R.id.lrcFolder).setOnClickListener { pickLrcFolder() }
        findViewById<View>(R.id.extRow).setOnClickListener { showExternalDialog() }
        extToggle.setOnClickListener { onExtToggle() }

        footer.text = "Muce · 音乐跟着你走     ·     版本 v2.1"

        buildRows()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        MusicBox.reload(this)
        MusicBox.addListener(musicListener)
        ExternalPlayer.addListener(musicListener)
        runCatching { ExternalPlayer.refresh(this) }
        handler.post(ticker)
        refresh()
    }

    override fun onPause() {
        super.onPause()
        MusicBox.removeListener(musicListener)
        ExternalPlayer.removeListener(musicListener)
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 刷新界面

    private fun buildRows() {
        playlist.removeAllViews()
        rows.clear()
        TrackRepo.songs.forEachIndexed { i, song ->
            val row = SongRowView(this)
            row.bind(i + 1, song.title, song.subtitle(), song.bound, false, false)
            row.onTap = { onSongTap(i) }
            row.onLongTap = { bindAudio(i) }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpi(64f)
            ).apply { topMargin = dpi(8f) }
            playlist.addView(row, lp)
            rows.add(row)
        }
    }

    private fun refresh() {
        val snap = Playback.snap(this)
        val pos = snap.positionMs
        val dur = snap.durationMs
        val progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f

        val boundCount = TrackRepo.songs.count { it.bound }
        chip.text = "曲库 $boundCount/${TrackRepo.songs.size}"
        libraryHint.text = if (boundCount == TrackRepo.songs.size) "全部就绪" else "长按曲目绑定音频"

        val lines = Playback.lines(this)
        val idx = Playback.lineIndex(lines, pos)
        val lyricText = when {
            !snap.bound -> "♪ 这首歌还没绑定音频，点一下去绑定"
            lines.isEmpty() -> "♪ ${snap.title} · 长按播放卡导入 .lrc 歌词"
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
                !snap.bound -> "· 待绑定音频"
                snap.playing -> "· ${snap.sourceLabel} · 正在播放"
                else -> "· ${snap.sourceLabel} · 已暂停"
            },
            bound = snap.bound
        )

        rows.forEachIndexed { i, row ->
            val s = TrackRepo.songs.getOrNull(i) ?: return@forEachIndexed
            row.bind(
                i + 1, s.title, s.subtitle(), s.bound,
                !snap.external && i == MusicBox.index,
                !snap.external && i == MusicBox.index && snap.playing
            )
        }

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

        recCard.value = if (RecorderService.recording) "录制中" else "未开始"
        recCard.hint = if (RecorderService.recording) "点按结束并保存" else "点按开始录制"

        refreshExternalRow(snap)
    }

    private fun refreshExternalRow(snap: Playback.Snap) {
        val canRead = ExternalPlayer.canRead(this)
        val follow = Prefs.externalOn(this)
        extLetter.text = if (snap.external) snap.appLetter else "♪"
        extTitle.text = if (snap.external) snap.sourceLabel else "外部播放器"
        extStatus.text = when {
            !canRead -> "点此开启通知使用权，即可跟随酷狗概念版"
            snap.external -> "${snap.title} · ${if (snap.playing) "播放中" else "已暂停"}"
            else -> "已授权 · 打开酷狗概念版等即可自动跟随"
        }
        extToggle.text = if (follow) "跟随中" else "已暂停跟随"
        extToggle.setTextColor(if (follow) 0xFFA9D8FF.toInt() else 0xFF7E8CA6.toInt())
    }

    // ------------------------------------------------------------------ 曲库

    private fun onSongTap(i: Int) {
        val song = TrackRepo.songs.getOrNull(i) ?: return
        if (!song.bound) {
            bindAudio(i)
            return
        }
        Playback.preferOwn()
        MusicBox.play(this, i)
        MusicService.start(this)
        Prefs.setLastIndex(this, i)
        refresh()
    }

    private fun bindAudio(i: Int) {
        pendingBind = i
        val song = TrackRepo.songs.getOrNull(i)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        toast("为「${song?.title ?: "曲目"}」选择音频文件")
        startActivityForResult(intent, REQ_AUDIO)
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_FOLDER)
    }

    private fun pickLrcFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_LRC_FOLDER)
    }

    private fun bindLyricForCurrent() {
        val snap = Playback.snap(this)
        pendingLyricTitle = snap.title
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        toast("为「${snap.title}」选择 .lrc 歌词")
        startActivityForResult(intent, REQ_LYRIC_TITLE)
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
        toast(if (now) "已开启跟随外部播放器" else "已暂停跟随，改用 Muce 曲库")
        refresh()
    }

    private fun openNotificationAccess() {
        toast("在列表里勾选「Muce」，酷狗概念版的歌就会自动接过来")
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
            text = "外部播放器"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Fonts.medium
        })
        box.addView(TextView(this).apply {
            text = "只读系统 MediaSession，音频仍在对方 App 里播放"
            setTextColor(0xFF7E8CA6.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setPadding(0, dpi(4f), 0, dpi(8f))
        })

        ExternalPlayer.targets.forEach { t ->
            val alive = ExternalPlayer.availability(this, t.pkg)
            val pinned = Prefs.externalPkg(this) == t.pkg
            val row = TextView(this).apply {
                text = "${t.label}${if (alive) " · 在线" else " · 未运行"}${if (pinned) "  ✓" else ""}"
                setTextColor(if (alive) Color.WHITE else 0xFF8C9AB4.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(10f), dpi(10f), dpi(10f), dpi(10f))
                setOnClickListener {
                    if (!alive) {
                        toast("${t.label} 现在没有在播放，先打开它放一首再来")
                        return@setOnClickListener
                    }
                    Prefs.setExternalOn(this@HomeActivity, true)
                    ExternalPlayer.connectPinned(this@HomeActivity, t.pkg)
                    toast("已锁定 ${t.label}，播放条会跟着它")
                    dialog.dismiss()
                    refresh()
                }
            }
            box.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpi(4f) })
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
            w.setLayout(dpi(300f), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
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
        dialog.setCanceledOnTouchOutside(true)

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
            letterSpacing = 0.08f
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
        val presetButtons = ArrayList<TextView>()
        listOf(5, 15, 25, 45).forEach { m ->
            val b = TextView(this).apply {
                text = "${m}分"
                setTextColor(0xFF7E8CA6.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0x1A56E1FF)
                    cornerRadius = dp(10f)
                    setStroke(dpi(0.8f), 0x4056E1FF)
                }
                setOnClickListener {
                    TimerBox.reset(m * 60_000L)
                    Prefs.setTimerPreset(this@HomeActivity, m * 60)
                    presetButtons.forEach { it.setTextColor(0xFF7E8CA6.toInt()) }
                    setTextColor(0xFF56E1FF.toInt())
                    syncDial(dial)
                    refresh()
                }
            }
            presetsRow.addView(b, LinearLayout.LayoutParams(dpi(58f), dpi(32f)).apply {
                marginStart = dpi(5f); marginEnd = dpi(5f)
            })
            presetButtons.add(b)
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
                if (dialog.isShowing) handler.postDelayed(this, 400) else dismissDialog(dialog)
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(sync) }
        dialog.show()
        syncDial(dial)
        handler.post(sync)
    }

    private fun dismissDialog(dialog: Dialog) {
        runCatching { if (dialog.isShowing) dialog.dismiss() }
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
        ).apply {
            cornerRadius = dp(21f)
        }
    }

    // ------------------------------------------------------------------ 录屏

    private fun toggleRecord() {
        if (RecorderService.recording) {
            RecorderService.stop(this)
            toast("正在保存到相册 · Movies/Muce")
            handler.postDelayed({ refresh() }, 800)
            return
        }
        askNotification()
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_REC)
    }

    private fun askNotification() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTI)
            }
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
            REQ_FOLDER -> {
                val uri = data?.data ?: return
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                TrackRepo.bindFolder(this, uri)
                MusicBox.reload(this)
                buildRows()
                refresh()
                val folder = TrackRepo.folderName(this) ?: "已选文件夹"
                toast("已接入「$folder」，自动匹配 ${TrackRepo.songs.count { it.bound }}/${TrackRepo.songs.size} 首")
            }
            REQ_LRC_FOLDER -> {
                val uri = data?.data ?: return
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                LyricRepo.setFolder(this, uri)
                val n = LyricRepo.scanFolderCount(this)
                toast("歌词夹已接入，找到 $n 个 .lrc；歌名对上会自动滚动")
                refresh()
            }
            REQ_AUDIO -> {
                val i = pendingBind
                val uri = data?.data
                if (i >= 0 && uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    TrackRepo.bind(this, TrackRepo.songs[i].id, uri)
                    MusicBox.reload(this)
                    refresh()
                    toast("已绑定「${TrackRepo.songs[i].title}」")
                }
                pendingBind = -1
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
                    RecorderService.start(this, resultCode, data)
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
