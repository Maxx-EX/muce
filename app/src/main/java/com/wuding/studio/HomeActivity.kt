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
import com.wuding.studio.audio.TimerBox
import com.wuding.studio.audio.TimerService
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.TrackRepo
import com.wuding.studio.core.WudingCore
import com.wuding.studio.floaty.FloatService
import com.wuding.studio.rec.RecorderService
import com.wuding.studio.ui.CountdownView
import com.wuding.studio.ui.FeatureCard
import com.wuding.studio.ui.Fonts
import com.wuding.studio.ui.NowPlayingCard
import com.wuding.studio.ui.SongRowView
import com.wuding.studio.ui.dp
import com.wuding.studio.ui.dpi
import java.util.Locale

/** Muce 首页：播放卡 / 悬浮条 / 计时器 / 录屏 / 固定曲库 */
class HomeActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 1001
        private const val REQ_FOLDER = 1002
        private const val REQ_AUDIO = 1003
        private const val REQ_LRC = 1004
        private const val REQ_REC = 1005
        private const val REQ_NOTI = 1006
    }

    private lateinit var nowPlaying: NowPlayingCard
    private lateinit var chip: TextView
    private lateinit var floatCard: FeatureCard
    private lateinit var timerCard: FeatureCard
    private lateinit var recCard: FeatureCard
    private lateinit var playlist: LinearLayout
    private lateinit var footer: TextView
    private lateinit var libraryHint: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val rows = ArrayList<SongRowView>()
    private var pendingBind = -1
    private var pendingLrc = -1
    private var lastKey = ""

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

        nowPlaying = findViewById(R.id.nowPlaying)
        chip = findViewById(R.id.chip)
        floatCard = findViewById(R.id.floatCard)
        timerCard = findViewById(R.id.timerCard)
        recCard = findViewById(R.id.recCard)
        playlist = findViewById(R.id.playlist)
        footer = findViewById(R.id.footer)
        libraryHint = findViewById(R.id.libraryHint)

        nowPlaying.onToggle = {
            MusicBox.toggle(this)
            MusicService.start(this)
            refresh()
        }
        nowPlaying.onPrev = {
            MusicBox.prev(this)
            MusicService.start(this)
            refresh()
        }
        nowPlaying.onNext = {
            MusicBox.next(this)
            MusicService.start(this)
            refresh()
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

        footer.text = "Muce · 音乐跟着你走     ·     版本 v2.0"

        buildRows()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        MusicBox.reload(this)
        MusicBox.addListener(musicListener)
        handler.post(ticker)
        refresh()
    }

    override fun onPause() {
        super.onPause()
        MusicBox.removeListener(musicListener)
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
        val song = MusicBox.current
        val playing = MusicBox.playing
        val pos = MusicBox.positionMs
        val dur = MusicBox.durationMs
        val progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f

        val boundCount = TrackRepo.songs.count { it.bound }
        chip.text = "曲库 $boundCount/${TrackRepo.songs.size}"
        libraryHint.text = if (boundCount == TrackRepo.songs.size) "全部就绪" else "长按曲目绑定音频"

        val lyric = when {
            song == null -> "♪ 从曲库选一首开始"
            !song.bound -> "♪ 这首歌还没绑定音频，点一下去绑定"
            MusicBox.lyrics.isEmpty() -> "♪ " + song.title
            else -> {
                val i = MusicBox.lyricIndex()
                if (i >= 0) MusicBox.lyrics[i].text else MusicBox.lyrics.first().text
            }
        }

        nowPlaying.bind(
            title = song?.title ?: "Muce",
            artist = song?.subtitle() ?: "把想听的歌留在手边",
            lyric = lyric,
            playing = playing,
            progressValue = progress,
            time = fmt(pos),
            total = fmt(dur),
            state = when {
                song == null -> "· 曲库待选择"
                !song.bound -> "· 待绑定音频"
                playing -> "· 正在播放"
                else -> "· 已暂停"
            },
            bound = song?.bound == true
        )

        rows.forEachIndexed { i, row ->
            val s = TrackRepo.songs.getOrNull(i) ?: return@forEachIndexed
            row.bind(i + 1, s.title, s.subtitle(), s.bound, i == MusicBox.index, i == MusicBox.index && playing)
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
    }

    // ------------------------------------------------------------------ 曲库

    private fun onSongTap(i: Int) {
        val song = TrackRepo.songs.getOrNull(i) ?: return
        if (!song.bound) {
            bindAudio(i)
            return
        }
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
        handler.postDelayed({
            if (FloatService.running) floatCard.value = "运行中"
        }, 500)
        toast("Muce 播放条已常驻，点一下展开")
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

        val head = TextView(this).apply {
            text = "计时器"
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.medium
            letterSpacing = 0.08f
        }
        content.addView(head)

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
                setTextColor(0xFFA9D8FF.toInt())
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

        dial.setOnClickListener { dialog.dismiss() }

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
                startBtn.text = if (TimerBox.running) "暂停" else if (TimerBox.finished) "再来一次" else "开始"
                if (dialog.isShowing) handler.postDelayed(this, 400)
            }
        }
        dialog.setOnDismissListener { handler.removeCallbacks(sync) }
        dialog.show()
        syncDial(dial)
        handler.post(sync)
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
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                TrackRepo.bindFolder(this, uri)
                MusicBox.reload(this)
                buildRows()
                refresh()
                val folder = TrackRepo.folderName(this) ?: "已选文件夹"
                toast("已接入「$folder」，自动匹配 ${TrackRepo.songs.count { it.bound }}/${TrackRepo.songs.size} 首")
            }
            REQ_AUDIO -> {
                val i = pendingBind
                val uri = data?.data
                if (i >= 0 && uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    TrackRepo.bind(this, TrackRepo.songs[i].id, uri)
                    MusicBox.reload(this)
                    refresh()
                    toast("已绑定「${TrackRepo.songs[i].title}」")
                }
                pendingBind = -1
            }
            REQ_LRC -> {
                val i = pendingLrc
                val uri = data?.data
                if (i >= 0 && uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    TrackRepo.bindLrc(this, TrackRepo.songs[i].id, uri)
                    MusicBox.reload(this)
                    refresh()
                    toast("已绑定歌词")
                }
                pendingLrc = -1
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
