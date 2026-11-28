package com.wuding.studio.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import com.wuding.studio.core.Prefs
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 外部播放器接入层。
 *
 * 不碰音频文件、不破解：只走系统公开的 MediaSession。
 * 酷狗概念版 / 酷狗音乐 / 网易云音乐 / QQ音乐 都会把「当前曲目 + 播放状态」挂在 MediaSession 上，
 * 用户授予「通知使用权」后，Muce 就能读到歌名 / 歌手 / 进度 / 封面，并下发播放、暂停、上下一首、seek。
 * 音频仍然是对方 App 自己在播，切歌、耗电、版权都归它管，Muce 只做播放条与歌词层。
 */
object ExternalPlayer {

    data class Target(val pkg: String, val label: String, val letter: String, val accent: Int)

    val targets = listOf(
        Target("com.kugou.android.lite", "酷狗概念版", "K", 0xFF56E1FF.toInt()),
        Target("com.kugou.android", "酷狗音乐", "K", 0xFF8B7CFF.toInt()),
        Target("com.netease.cloudmusic", "网易云音乐", "N", 0xFF5CF2C0.toInt()),
        Target("com.tencent.qqmusic", "QQ音乐", "Q", 0xFF6BE58A.toInt())
    )

    data class Snap(
        val pkg: String,
        val label: String,
        val title: String,
        val artist: String,
        val playing: Boolean,
        val positionMs: Int,
        val durationMs: Int,
        val art: Bitmap?
    )

    private var appCtx: Context? = null
    private var controller: MediaController? = null
    private var currentPkg: String? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = dispatch()
        override fun onMetadataChanged(metadata: MediaMetadata?) = dispatch()
        override fun onSessionDestroyed() {
            runCatching { controller?.unregisterCallback(this) }
            controller = null
            currentPkg = null
            dispatch()
        }
    }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun dispatch() {
        for (l in listeners) runCatching { l() }
    }

    /** 是否已授予「通知使用权」（读 MediaSession 的前提） */
    fun canRead(ctx: Context): Boolean {
        val flat = runCatching {
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        }.getOrNull() ?: return false
        return flat.split(':').any {
            runCatching { ComponentName.unflattenFromString(it)?.packageName }.getOrNull() == ctx.packageName
        }
    }

    fun sessions(ctx: Context): List<MediaController> {
        if (!canRead(ctx)) return emptyList()
        return runCatching {
            val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return emptyList()
            msm.getActiveSessions(ComponentName(ctx, MuceListener::class.java))
                .filter { c -> targets.any { it.pkg == c.packageName } }
        }.getOrDefault(emptyList())
    }

    fun find(ctx: Context, pkg: String): MediaController? =
        sessions(ctx).firstOrNull { it.packageName == pkg }

    fun isConnected(): Boolean = controller != null

    fun connectedPkg(): String? = currentPkg

    fun labelOf(pkg: String?): String =
        targets.firstOrNull { it.pkg == pkg }?.label ?: "外部播放器"

    fun target(pkg: String?): Target? = targets.firstOrNull { it.pkg == pkg }

    /**
     * 扫描活跃会话并自动选中：
     * ① 用户指定的包仍在 → 保持
     * ② 有正在播放的受支持会话 → 选它
     * ③ 否则选最近活跃的那个
     */
    fun refresh(ctx: Context): Snap? {
        if (!canRead(ctx)) return null
        val list = sessions(ctx)
        if (list.isEmpty()) {
            if (controller != null) {
                runCatching { controller?.unregisterCallback(callback) }
                controller = null
                currentPkg = null
                dispatch()
            }
            return null
        }
        val pinned = Prefs.externalPkg(ctx)?.let { pkg -> list.firstOrNull { it.packageName == pkg } }
        val playing = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val chosen = pinned ?: playing ?: list.maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
        chosen?.let { bind(it) }
        return snapshot()
    }

    private fun bind(c: MediaController) {
        if (controller?.sessionToken == c.sessionToken) {
            currentPkg = c.packageName
            return
        }
        runCatching { controller?.unregisterCallback(callback) }
        controller = c
        currentPkg = c.packageName
        runCatching { c.registerCallback(callback) }
        dispatch()
    }

    fun connectPinned(ctx: Context, pkg: String) {
        Prefs.setExternalPkg(ctx, pkg)
        find(ctx, pkg)?.let { bind(it) }
        dispatch()
    }

    fun disconnect() {
        runCatching { controller?.unregisterCallback(callback) }
        controller = null
        currentPkg = null
        dispatch()
    }

    fun snapshot(): Snap? {
        val c = controller ?: return null
        val meta = c.metadata
        val state = c.playbackState
        val pkg = currentPkg ?: c.packageName
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: "外部播放器"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            ?: labelOf(pkg)
        val duration = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).toInt()
        val playing = state?.state == PlaybackState.STATE_PLAYING
        var pos = (state?.position ?: 0L).toInt()
        if (playing && state != null) {
            val delta = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
            if (delta in 0..3000) pos += delta.toInt()
        }
        if (duration > 0) pos = pos.coerceIn(0, duration)
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        return Snap(pkg, labelOf(pkg), title, artist, playing, pos, duration, art)
    }

    fun toggle() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    /** 下一首：支持才下发，不支持返回 false 让界面给提示 */
    fun skipNext(): Boolean {
        val c = controller ?: return false
        val actions = c.playbackState?.actions ?: 0L
        if (actions != 0L && actions and PlaybackState.ACTION_SKIP_TO_NEXT == 0L) return false
        runCatching { c.transportControls.skipToNext() }
        return true
    }

    fun skipPrev(): Boolean {
        val c = controller ?: return false
        val actions = c.playbackState?.actions ?: 0L
        if (actions != 0L && actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS == 0L) return false
        runCatching { c.transportControls.skipToPrevious() }
        return true
    }

    /** 手动选择时的连通性测试：返回一句人话，不做副作用 */
    fun probe(ctx: Context, pkg: String): String {
        if (!canRead(ctx)) return "还没有通知使用权"
        val c = find(ctx, pkg) ?: return "没检测到会话，先在这个 App 里播一首"
        val meta = c.metadata ?: return "检测到会话，但没读到歌名"
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: "未知歌曲"
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "未知歌手"
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        return "$title · $artist · ${if (playing) "播放中" else "已暂停"}"
    }

    fun seekTo(ms: Int) {
        runCatching { controller?.transportControls?.seekTo(ms.toLong()) }
    }

    fun availability(ctx: Context, pkg: String): Boolean = find(ctx, pkg) != null
}
