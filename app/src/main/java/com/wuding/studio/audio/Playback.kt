package com.wuding.studio.audio

import android.content.Context
import com.wuding.studio.core.LyricRepo
import com.wuding.studio.core.Lrc
import com.wuding.studio.core.Prefs
import com.wuding.studio.media.ExternalPlayer

/**
 * 统一播放源：只跟随外部播放器（酷狗概念版 / 酷狗音乐 / 网易云 / QQ音乐）。
 *
 * Muce 自己不播放音频，也不维护曲库：它就是一层悬浮播放条 + 歌词窗。
 * 读系统 MediaSession 拿歌名 / 歌手 / 进度，控制指令原样下发。
 */
object Playback {

    data class Snap(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val positionMs: Int,
        val durationMs: Int,
        val sourceLabel: String,
        val external: Boolean,
        val bound: Boolean,
        val appLetter: String
    )

    private var lastScan = 0L

    /** 会话枚举在后台、绑定回主线程，避免 getActiveSessions 卡住 10Hz 悬浮条 */
    private fun scan(ctx: Context) {
        if (!Prefs.externalOn(ctx)) return
        val now = System.currentTimeMillis()
        val connected = ExternalPlayer.snapshot() != null
        if (now - lastScan < if (connected) 4000 else 2000) return
        lastScan = now
        ExternalPlayer.refreshAsync(ctx.applicationContext)
    }

    fun useExternal(ctx: Context): Boolean {
        if (!Prefs.externalOn(ctx)) return false
        scan(ctx)
        return ExternalPlayer.snapshot() != null
    }

    /** 只读缓存，不扫描、不做 IPC，适合每 100ms 调用 */
    fun peek(): Boolean = ExternalPlayer.snapshot() != null

    fun snap(ctx: Context): Snap {
        if (useExternal(ctx)) {
            val e = ExternalPlayer.snapshot()
            if (e != null) {
                return Snap(
                    title = e.title,
                    artist = e.artist,
                    playing = e.playing,
                    positionMs = e.positionMs,
                    durationMs = e.durationMs,
                    sourceLabel = e.label,
                    external = true,
                    bound = true,
                    appLetter = ExternalPlayer.target(e.pkg)?.letter ?: "♪"
                )
            }
        }
        return Snap(
            title = "未连接播放器",
            artist = "打开酷狗概念版 / 酷狗 / 网易云 / QQ音乐 播一首",
            playing = false,
            positionMs = 0,
            durationMs = 0,
            sourceLabel = "待连接",
            external = false,
            bound = false,
            appLetter = "♪"
        )
    }

    fun toggle(ctx: Context): Boolean {
        if (!useExternal(ctx)) return false
        ExternalPlayer.toggle()
        return true
    }

    fun next(ctx: Context): Boolean {
        if (!useExternal(ctx)) return false
        return ExternalPlayer.skipNext()
    }

    fun prev(ctx: Context): Boolean {
        if (!useExternal(ctx)) return false
        return ExternalPlayer.skipPrev()
    }

    fun seekTo(ctx: Context, ms: Int): Boolean {
        if (!useExternal(ctx)) return false
        ExternalPlayer.seekTo(ms)
        return true
    }

    /** 当前外部曲目对应的歌词（本机 .lrc 优先，缺词时后台补） */
    fun lines(ctx: Context): List<Lrc.Line> {
        val e = ExternalPlayer.snapshot() ?: return emptyList()
        val local = LyricRepo.cached(e.title, e.artist)
        LyricRepo.prepare(ctx, e.title, e.artist)
        return local
    }

    fun queue(): List<ExternalPlayer.QItem> = ExternalPlayer.queue()

    fun currentQueueIndex(list: List<ExternalPlayer.QItem>): Int = ExternalPlayer.currentQueueIndex(list)

    fun skipToQueue(id: Long): Boolean = ExternalPlayer.skipToQueue(id)

    fun lyricLoading(ctx: Context): Boolean {
        val e = ExternalPlayer.snapshot() ?: return false
        return LyricRepo.isLoading(e.title, e.artist)
    }

    fun lineIndex(lines: List<Lrc.Line>, posMs: Int): Int = Lrc.indexAt(lines, posMs)

    /** 当前行已经唱了多少（0..1），给逐字高亮用 */
    fun lineProgress(lines: List<Lrc.Line>, index: Int, posMs: Int): Float {
        if (index < 0 || index >= lines.size) return 0f
        val start = lines[index].timeMs
        val end = lines.getOrNull(index + 1)?.timeMs ?: (start + 5000)
        if (end <= start) return 0f
        return ((posMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
    }
}
