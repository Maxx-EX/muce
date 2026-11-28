package com.wuding.studio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import com.wuding.studio.audio.MusicBox
import com.wuding.studio.audio.MusicService
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.WudingCore
import com.wuding.studio.floaty.FloatService
import com.wuding.studio.ui.AuroraView
import com.wuding.studio.ui.FeatureCard
import com.wuding.studio.ui.GlowButton
import com.wuding.studio.ui.MiniPlayer
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 工作室首页：品牌区 / 每日一言 / 启动悬浮窗 / 功能卡 / 迷你播放条。
 */
class HomeActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 1001
        private const val REQ_NOTI = 1002
        private const val REQ_AUDIO = 1003
    }

    private lateinit var aurora: AuroraView
    private lateinit var quoteView: TextView
    private lateinit var launch: GlowButton
    private lateinit var themeCard: FeatureCard
    private lateinit var musicCard: FeatureCard
    private lateinit var opacityCard: FeatureCard
    private lateinit var aboutCard: FeatureCard
    private lateinit var mini: MiniPlayer
    private lateinit var footer: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var pendingFloat = false
    private var quoteSeed = 0

    private val musicListener: () -> Unit = { runOnUiThread { refreshMusic() } }

    private val progressTicker = object : Runnable {
        override fun run() {
            refreshMusic()
            if (MusicBox.playing) handler.postDelayed(this, 900)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        WudingCore.load(this)
        MusicBox.init(this)

        aurora = findViewById(R.id.aurora)
        quoteView = findViewById(R.id.quote)
        launch = findViewById(R.id.launch)
        themeCard = findViewById(R.id.themeCard)
        musicCard = findViewById(R.id.musicCard)
        opacityCard = findViewById(R.id.opacityCard)
        aboutCard = findViewById(R.id.aboutCard)
        mini = findViewById(R.id.mini)
        footer = findViewById(R.id.footer)
        val coreChip = findViewById<TextView>(R.id.coreChip)

        coreChip.text = if (WudingCore.handshakeOk) "核心 0x${WudingCore.tokenHex}" else "核心离线"
        coreChip.setTextColor(if (WudingCore.handshakeOk) 0xFF9BE9FF.toInt() else 0xFFFF9E9E.toInt())
        footer.text = "无定 v1.0.0 · ${WudingCore.version} · ${WudingCore.abi}"

        applyTheme()
        refreshQuote(false)
        refreshMusic()
        refreshLaunchButton()

        quoteView.setOnClickListener {
            refreshQuote(true)
        }

        launch.onClick = {
            if (FloatService.running) {
                toast("悬浮窗已在运行 · 长按可关闭")
            } else {
                startFloatFlow()
            }
        }
        launch.onLongClick = {
            if (FloatService.running) {
                FloatService.stop(this)
                handler.postDelayed({ refreshLaunchButton() }, 260)
                toast("已关闭悬浮窗")
            }
        }

        themeCard.onClick = { cycleTheme() }
        musicCard.onClick = { toggleMusic() }
        opacityCard.onClick = { cycleOpacity() }
        aboutCard.onClick = { showAbout() }

        mini.onClick = { toggleMusic() }
        mini.onLongClick = { pickMusic() }
    }

    override fun onResume() {
        super.onResume()
        MusicBox.addListener(musicListener)
        refreshMusic()
        refreshLaunchButton()
        refreshOpacityCard()
        handler.removeCallbacks(progressTicker)
        handler.post(progressTicker)
    }

    override fun onPause() {
        MusicBox.removeListener(musicListener)
        handler.removeCallbacks(progressTicker)
        super.onPause()
    }

    // ------------------------------------------------------------ 悬浮窗

    private fun startFloatFlow() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            pendingFloat = true
            AlertDialog.Builder(this)
                .setTitle("需要悬浮窗权限")
                .setMessage(getString(R.string.float_permission_hint))
                .setPositiveButton("去授权") { _, _ ->
                    runCatching {
                        startActivityForResult(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            ), REQ_OVERLAY
                        )
                    }.onFailure { toast("无法打开权限页面，请手动在设置中开启") }
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        launchFloat()
    }

    private fun launchFloat() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTI)
        }
        FloatService.start(this)
        handler.postDelayed({
            refreshLaunchButton()
            if (FloatService.running) toast("无定悬浮窗已启动")
        }, 300)
    }

    // ------------------------------------------------------------ 音乐

    private fun toggleMusic() {
        if (!MusicBox.hasMusic) {
            pickMusic()
            return
        }
        MusicBox.toggle(this)
        MusicService.start(this)
        refreshMusic()
    }

    private fun pickMusic() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { startActivityForResult(i, REQ_AUDIO) }
            .onFailure { toast("没有找到可用的文件选择器") }
    }

    private fun displayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull()
    }

    private fun refreshMusic() {
        val t = MusicBox.current
        mini.title = t?.title ?: "还没有音乐"
        mini.subtitle = when {
            !MusicBox.hasMusic -> "长按这里导入本地音频"
            MusicBox.playing -> "正在播放 · 点按暂停"
            else -> "已暂停 · 点按播放"
        }
        mini.playing = MusicBox.playing
        mini.progress = MusicBox.ratio
        musicCard.value = when {
            !MusicBox.hasMusic -> "未放入"
            MusicBox.playing -> "播放中"
            else -> "已暂停"
        }
        musicCard.hint = if (MusicBox.tracks.size > 1) "共 ${MusicBox.tracks.count { it.playable }} 首 · 长按导入" else "assets/music 或长按导入"
    }

    // ------------------------------------------------------------ 设置项

    private fun applyTheme() {
        val t = Prefs.theme(this)
        aurora.theme = t
        themeCard.value = if (t == AuroraView.THEME_INK) "深空" else "极光"
    }

    private fun cycleTheme() {
        val next = if (Prefs.theme(this) == AuroraView.THEME_INK) AuroraView.THEME_AURORA else AuroraView.THEME_INK
        Prefs.setTheme(this, next)
        applyTheme()
    }

    private fun refreshOpacityCard() {
        opacityCard.value = "${(Prefs.opacity(this) * 100).roundToInt()}%"
    }

    private fun cycleOpacity() {
        val steps = floatArrayOf(1f, 0.9f, 0.8f, 0.65f)
        val cur = Prefs.opacity(this)
        val next = steps.firstOrNull { it < cur - 0.001f } ?: steps[0]
        Prefs.setOpacity(this, next)
        FloatService.applyOpacity(this, next)
        refreshOpacityCard()
    }

    private fun refreshQuote(randomize: Boolean) {
        if (randomize) quoteSeed = Random.nextInt(1, 100_000)
        val seed = if (quoteSeed == 0) {
            Calendar.getInstance().get(Calendar.DAY_OF_YEAR) + Calendar.getInstance().get(Calendar.YEAR)
        } else quoteSeed
        quoteView.text = WudingCore.quote(seed)
    }

    private fun refreshLaunchButton() {
        if (FloatService.running) {
            launch.title = "悬浮窗运行中"
            launch.subtitle = "点按提示 · 长按可关闭"
        } else {
            launch.title = "启动悬浮窗"
            launch.subtitle = "无定 · 轻触即展开"
        }
    }

    private fun showAbout() {
        val msg = buildString {
            append("无定工作室 1.0.0\n\n")
            append("native：${WudingCore.version}\n")
            append("abi：${WudingCore.abi}\n")
            append("握手：${if (WudingCore.handshakeOk) "通过 0x${WudingCore.tokenHex}" else "未通过（兼容模式）"}\n")
            append("音乐：${MusicBox.tracks.count { it.playable }} 首可用\n\n")
            append("悬浮窗：点按展开、拖动贴边、面板内关闭。\n")
            append("音乐：把 mp3/m4a/wav 放进 assets/music，或在首页长按播放条导入本地文件。")
        }
        AlertDialog.Builder(this)
            .setTitle("关于无定")
            .setMessage(msg)
            .setPositiveButton("好", null)
            .show()
    }

    // ------------------------------------------------------------ 回调

    @Deprecated("framework Activity 的旧式回调，保留以兼容低版本")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_OVERLAY -> {
                val granted = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)
                if (granted && pendingFloat) launchFloat() else if (pendingFloat) toast("未获得悬浮窗权限")
                pendingFloat = false
            }
            REQ_AUDIO -> {
                if (resultCode != RESULT_OK) return
                val uri = data?.data ?: return
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                MusicBox.import(this, uri, displayName(uri))
                MusicService.start(this)
                refreshMusic()
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTI && grantResults.isNotEmpty() &&
            grantResults[0] != PackageManager.PERMISSION_GRANTED
        ) {
            toast("通知权限未开启，音乐控制条不会显示")
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
