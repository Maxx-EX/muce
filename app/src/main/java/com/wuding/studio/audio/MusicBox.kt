package com.wuding.studio.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.wuding.studio.core.Lrc
import com.wuding.studio.core.Prefs
import com.wuding.studio.core.TrackRepo
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Muce 播放器：曲库固定 10 首，音频按 TrackRepo 解析出的绑定播放。
 * 状态同步给首页、悬浮播放条、通知栏。
 */
object MusicBox {

    private var appCtx: Context? = null
    private var player: MediaPlayer? = null
    private val lyricCache = HashMap<String, List<Lrc.Line>>()

    val songs: List<TrackRepo.Song> get() = TrackRepo.songs

    var index: Int = 0
        private set
    var playing: Boolean = false
        private set
    var lyrics: List<Lrc.Line> = emptyList()
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    val current: TrackRepo.Song? get() = songs.getOrNull(index)
    val availableCount: Int get() = songs.count { it.bound }

    val positionMs: Int get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    val durationMs: Int
        get() {
            val d = runCatching { player?.duration ?: 0 }.getOrDefault(0)
            return if (d > 0) d else 0
        }

    val ratio: Float
        get() {
            val d = durationMs
            return if (d > 0) (positionMs.toFloat() / d).coerceIn(0f, 1f) else 0f
        }

    fun lyricIndex(): Int = Lrc.indexAt(lyrics, positionMs)

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        TrackRepo.refresh(ctx)
        index = Prefs.lastIndex(ctx).coerceIn(0, (songs.size - 1).coerceAtLeast(0))
        loadLyrics()
        dispatch()
    }

    /** 绑定/换文件夹之后调用，刷新绑定关系 */
    fun reload(ctx: Context) {
        TrackRepo.refresh(ctx)
        if (index >= songs.size) index = 0
        loadLyrics()
        dispatch()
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

    private fun loadLyrics() {
        val ctx = appCtx ?: return
        val song = current ?: return
        lyrics = lyricCache.getOrPut(song.id) {
            val raw = TrackRepo.lyricAssetsOrUri(ctx, song) ?: return@getOrPut emptyList()
            Lrc.parse(raw)
        }
    }

    /** 点歌：未绑定时返回 false，由界面提示去绑定 */
    fun play(ctx: Context, i: Int, autoPlay: Boolean = true): Boolean {
        if (appCtx == null) init(ctx)
        val song = songs.getOrNull(i) ?: return false
        if (!song.bound) return false
        open(i, autoPlay)
        return true
    }

    fun toggle(ctx: Context) {
        if (appCtx == null) init(ctx)
        val p = player
        if (p == null) {
            val i = firstPlayable()
            if (i >= 0) open(i, true)
            else dispatch()
            return
        }
        if (p.isPlaying) {
            runCatching { p.pause() }
            playing = false
        } else {
            runCatching { p.start() }
            playing = true
        }
        dispatch()
    }

    fun next(ctx: Context, autoPlay: Boolean = true) {
        val i = nextPlayable(index, 1)
        if (i >= 0) open(i, autoPlay) else dispatch()
    }

    fun prev(ctx: Context, autoPlay: Boolean = true) {
        val i = nextPlayable(index, -1)
        if (i >= 0) open(i, autoPlay) else dispatch()
    }

    private fun firstPlayable(): Int = songs.indexOfFirst { it.bound }

    private fun nextPlayable(from: Int, dir: Int): Int {
        if (songs.isEmpty()) return -1
        var i = from
        repeat(songs.size) {
            i = (i + dir + songs.size) % songs.size
            if (songs[i].bound) return i
        }
        return -1
    }

    private fun release() {
        player?.let { runCatching { it.release() } }
        player = null
        playing = false
    }

    private fun open(i: Int, autoPlay: Boolean) {
        val ctx = appCtx ?: return
        val song = songs.getOrNull(i) ?: return
        if (!song.bound) return
        release()
        index = i
        Prefs.setLastIndex(ctx, i)
        loadLyrics()

        val mp = MediaPlayer()
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        val ok = try {
            when {
                song.assetPath != null -> mp.setDataSource(TrackRepo.assetAudioFile(ctx, song.assetPath).absolutePath)
                song.audioUri != null -> mp.setDataSource(ctx, song.audioUri)
                else -> false
            }
            mp.setOnCompletionListener { next(ctx, true) }
            mp.setOnErrorListener { _, _, _ ->
                playing = false
                dispatch()
                true
            }
            mp.prepare()
            true
        } catch (e: Exception) {
            false
        }

        if (!ok) {
            runCatching { mp.release() }
            playing = false
            dispatch()
            return
        }
        player = mp
        if (autoPlay) {
            runCatching { mp.start() }
            playing = true
        }
        dispatch()
    }

    /** 悬浮条关闭/退出前不用停播，保持音乐在后台 */
    fun seekTo(ms: Int) {
        runCatching { player?.seekTo(ms) }
        dispatch()
    }

    fun pauseIfPlaying() {
        if (playing) {
            runCatching { player?.pause() }
            playing = false
            dispatch()
        }
    }
}
