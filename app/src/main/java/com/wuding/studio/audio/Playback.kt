package com.wuding.studio.audio

import android.content.Context
import com.wuding.studio.core.LyricRepo
import com.wuding.studio.core.Lrc
import com.wuding.studio.core.Prefs
import com.wuding.studio.media.ExternalPlayer

/**
 * 统一播放源：Muce 自己的曲库 与 外部播放器（酷狗概念版 / 酷狗 / 网易云 / QQ音乐）二选一。
 *
 * 优先级：
 *  外部正在播 → 显示外部
 *  自己正在播 → 显示自己
 *  都暂停时 → 跟随最近接入的外部会话（没有则显示自己的曲库）
 *
 * 悬浮条、大窗、首页播放卡、歌词全部读这里，所以三个界面永远一致，也不关心歌是谁在放。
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
    private var ownUntil = 0L

    private fun scan(ctx: Context) {
        if (!Prefs.externalOn(ctx)) return
        val now = System.currentTimeMillis()
        if (now - lastScan < 1500) return
        lastScan = now
        runCatching { ExternalPlayer.refresh(ctx) }
    }

    /** 用户在曲库里点了自己的一首，短时间优先自己的播放器 */
    fun preferOwn() {
        ownUntil = System.currentTimeMillis() + 10 * 60_000L
        // 用户点了自己的歌，就把外部播放器按暂停，避免两首歌同时响
        if (runCatching { ExternalPlayer.snapshot()?.playing }.getOrNull() == true) {
            runCatching { ExternalPlayer.toggle() }
        }
    }

    fun useExternal(ctx: Context): Boolean {
        if (!Prefs.externalOn(ctx)) return false
        if (System.currentTimeMillis() < ownUntil && MusicBox.playing) return false
        scan(ctx)
        val ext = ExternalPlayer.snapshot() ?: return false
        if (ext.playing) {
            if (MusicBox.playing) MusicBox.pauseIfPlaying()
            return true
        }
        if (MusicBox.playing) return false
        return ExternalPlayer.isConnected()
    }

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
        val song = MusicBox.current
        return Snap(
            title = song?.title ?: "Muce",
            artist = song?.subtitle() ?: "把想听的歌留在手边",
            playing = MusicBox.playing,
            positionMs = MusicBox.positionMs,
            durationMs = MusicBox.durationMs,
            sourceLabel = "Muce 曲库",
            external = false,
            bound = song?.bound == true,
            appLetter = "M"
        )
    }

    fun toggle(ctx: Context) {
        if (useExternal(ctx)) ExternalPlayer.toggle()
        else {
            MusicBox.toggle(ctx)
            MusicService.start(ctx)
        }
    }

    fun next(ctx: Context) {
        if (useExternal(ctx)) ExternalPlayer.next()
        else {
            MusicBox.next(ctx)
            MusicService.start(ctx)
        }
    }

    fun prev(ctx: Context) {
        if (useExternal(ctx)) ExternalPlayer.prev()
        else {
            MusicBox.prev(ctx)
            MusicService.start(ctx)
        }
    }

    fun seekTo(ctx: Context, ms: Int) {
        if (useExternal(ctx)) ExternalPlayer.seekTo(ms)
        else MusicBox.seekTo(ms)
    }

    /** 当前播放源对应的歌词 */
    fun lines(ctx: Context): List<Lrc.Line> {
        return if (useExternal(ctx)) {
            val e = ExternalPlayer.snapshot()
            if (e == null) emptyList() else LyricRepo.lines(ctx, e.title, e.artist)
        } else {
            MusicBox.lyrics
        }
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
