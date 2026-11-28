package com.wuding.studio.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.wuding.studio.core.Prefs
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * 外部播放器接入层（只读 + 下发指令，不碰音频）。
 *
 * 性能约定：metadata / playbackState 只在回调里读一次并缓存，snapshot() 是纯内存读取；
 * 活跃会话扫描只在“还没连上”时做，连上后不再每帧 getActiveSessions()。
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

    data class QItem(val id: Long, val title: String, val artist: String)

    private var appCtx: Context? = null
    @Volatile private var controller: MediaController? = null
    @Volatile private var currentPkg: String? = null
    @Volatile private var meta: MediaMetadata? = null
    @Volatile private var state: PlaybackState? = null
    @Volatile private var art: Bitmap? = null
    private var anchorPos = 0
    private var anchorAt = 0L
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var scanning = false

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(s: PlaybackState?) {
            state = s
            anchorPos = (s?.position ?: 0L).toInt()
            anchorAt = SystemClock.elapsedRealtime()
            dispatch()
        }

        override fun onMetadataChanged(m: MediaMetadata?) {
            meta = m
            art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            dispatch()
        }

        override fun onSessionDestroyed() {
            runCatching { controller?.unregisterCallback(this) }
            controller = null
            currentPkg = null
            meta = null
            state = null
            art = null
            anchorPos = 0
            anchorAt = 0L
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
     * 只在未连接时扫描活跃会话：
     *  ① 用户指定的包仍在 → 保持
     *  ② 有正在播放的受支持会话 → 选它
     *  ③ 否则选最近活跃的那个
     */
    fun refresh(ctx: Context): Snap? {
        if (!canRead(ctx)) return null
        val existing = controller
        if (existing != null && existing.playbackState != null) return snapshot()
        val list = sessions(ctx)
        if (list.isEmpty()) {
            if (controller != null) disconnect()
            return null
        }
        val pinned = Prefs.externalPkg(ctx)?.let { pkg -> list.firstOrNull { it.packageName == pkg } }
        val playing = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val chosen = pinned ?: playing ?: list.maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
        chosen?.let { bind(it) }
        return snapshot()
    }

    /**
     * 后台枚举活跃会话，再回主线程注册回调。
     * 悬浮条每 100ms 刷新时只读缓存，不会因为 getActiveSessions 抖一下。
     */
    fun refreshAsync(ctx: Context) {
        if (!canRead(ctx) || scanning) return
        scanning = true
        val app = ctx.applicationContext
        io.execute {
            val list = runCatching { sessions(app) }.getOrDefault(emptyList())
            val pinned = Prefs.externalPkg(app)?.let { pkg -> list.firstOrNull { it.packageName == pkg } }
            val playing = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            val chosen = pinned ?: playing ?: list.maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
            main.post {
                try {
                    runCatching {
                        if (chosen != null) bind(chosen) else if (list.isEmpty() && controller != null) disconnect()
                    }
                    dispatch()
                } finally {
                    scanning = false
                }
            }
        }
    }

    private fun bind(c: MediaController) {
        if (controller?.sessionToken == c.sessionToken) {
            currentPkg = c.packageName
            return
        }
        runCatching { controller?.unregisterCallback(callback) }
        controller = c
        currentPkg = c.packageName
        val m = runCatching { c.metadata }.getOrNull()
        val st = runCatching { c.playbackState }.getOrNull()
        meta = m
        state = st
        anchorPos = (st?.position ?: 0L).toInt()
        anchorAt = SystemClock.elapsedRealtime()
        art = runCatching {
            m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        }.getOrNull()
        runCatching { c.registerCallback(callback, main) }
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
        meta = null
        state = null
        art = null
        anchorPos = 0
        anchorAt = 0L
        dispatch()
    }

    /** 纯内存快照，10Hz 调用也没有 binder 往返 */
    fun snapshot(): Snap? {
        val c = controller ?: return null
        val m = meta
        val st = state
        val pkg = currentPkg ?: c.packageName
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: "外部播放器"
        val artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            ?: labelOf(pkg)
        val duration = (m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).toInt()
        val playing = st?.state == PlaybackState.STATE_PLAYING
        var pos = anchorPos
        if (playing && anchorAt > 0L) {
            val delta = SystemClock.elapsedRealtime() - anchorAt
            if (delta in 0..6000) pos += delta.toInt()
        }
        if (duration > 0) pos = pos.coerceIn(0, duration)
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
        val actions = (state ?: c.playbackState)?.actions ?: 0L
        if (actions != 0L && actions and PlaybackState.ACTION_SKIP_TO_NEXT == 0L) return false
        runCatching { c.transportControls.skipToNext() }
        return true
    }

    fun skipPrev(): Boolean {
        val c = controller ?: return false
        val actions = (state ?: c.playbackState)?.actions ?: 0L
        if (actions != 0L && actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS == 0L) return false
        runCatching { c.transportControls.skipToPrevious() }
        return true
    }

    /** 播放列表：直接读 MediaSession 的 queue（对方公开才有） */
    fun queue(): List<QItem> {
        val c = controller ?: return emptyList()
        val q = runCatching { c.queue }.getOrNull() ?: return emptyList()
        return q.map { item ->
            val d = item.description
            val title = d?.title?.toString()?.takeIf { it.isNotBlank() } ?: "未知曲目"
            val artist = d?.subtitle?.toString()?.takeIf { it.isNotBlank() } ?: ""
            QItem(item.queueId, title, artist)
        }
    }

    fun currentQueueIndex(list: List<QItem>): Int {
        val st = state ?: return -1
        val active = st.activeQueueItemId
        if (active != -1L) {
            val idx = list.indexOfFirst { it.id == active }
            if (idx >= 0) return idx
        }
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return -1
        return list.indexOfFirst { it.title == title }
    }

    fun skipToQueue(id: Long): Boolean {
        val c = controller ?: return false
        if (id == -1L) return false
        return runCatching { c.transportControls.skipToQueueItem(id); true }.getOrDefault(false)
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
