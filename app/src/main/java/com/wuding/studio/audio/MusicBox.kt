package com.wuding.studio.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import com.wuding.studio.core.Prefs
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 全应用唯一的音乐控制器：
 *  - 播放 assets/music 里的内置曲目（用户把音乐丢进这个目录即可）
 *  - 支持从本地文件导入一首（文档选择器，无需存储权限）
 *  - 状态变化统一 dispatch 给首页播放条、悬浮窗、通知栏
 */
object MusicBox {

    data class Track(val title: String, val assetPath: String? = null, val uri: Uri? = null) {
        val playable: Boolean get() = assetPath != null || uri != null
    }

    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")

    private var appCtx: Context? = null
    private var player: MediaPlayer? = null

    val tracks = ArrayList<Track>()

    var index: Int = 0
        private set
    var playing: Boolean = false
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    val current: Track? get() = tracks.getOrNull(index)
    val hasMusic: Boolean get() = tracks.any { it.playable }

    val positionMs: Int get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    val durationMs: Int get() = runCatching { player?.duration ?: 0 }.getOrDefault(0)
    val ratio: Float
        get() {
            val d = durationMs
            return if (d > 0) (positionMs.toFloat() / d).coerceIn(0f, 1f) else 0f
        }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (tracks.isNotEmpty()) return

        val saved = Prefs.musicUri(ctx)
        if (!saved.isNullOrEmpty()) {
            val uri = runCatching { Uri.parse(saved) }.getOrNull()
            if (uri != null) tracks.add(Track(Prefs.musicName(ctx) ?: "导入的音乐", uri = uri))
        }
        scanAssets(ctx)
        if (tracks.isEmpty()) tracks.add(Track("还没有音乐"))
        dispatch()
    }

    private fun scanAssets(ctx: Context) {
        val names = runCatching { ctx.assets.list("music")?.toList() }.getOrNull() ?: return
        names.filter { it.contains('.') && audioExt.contains(it.substringAfterLast('.').lowercase()) }
            .sorted()
            .forEach { tracks.add(Track(it.substringBeforeLast('.'), assetPath = "music/$it")) }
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

    fun toggle(ctx: Context) {
        init(ctx)
        val p = player
        if (p == null) {
            val i = findPlayable(index, 1)
            if (i >= 0) open(i, true) else dispatch()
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
        init(ctx)
        val i = findPlayable((index + 1) % tracks.size.coerceAtLeast(1), 1)
        if (i >= 0) open(i, autoPlay) else dispatch()
    }

    fun prev(ctx: Context, autoPlay: Boolean = true) {
        init(ctx)
        val i = findPlayable((index - 1 + tracks.size) % tracks.size.coerceAtLeast(1), -1)
        if (i >= 0) open(i, autoPlay) else dispatch()
    }

    fun import(ctx: Context, uri: Uri, displayName: String?) {
        init(ctx)
        val title = displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "导入的音乐"
        val exist = tracks.indexOfFirst { it.uri == uri }
        val i = if (exist >= 0) exist else {
            tracks.add(Track(title, uri = uri))
            tracks.size - 1
        }
        Prefs.setMusicUri(ctx, uri.toString())
        Prefs.setMusicName(ctx, title)
        open(i, true)
    }

    private fun findPlayable(start: Int, dir: Int): Int {
        if (tracks.isEmpty()) return -1
        var i = if (start in tracks.indices) start else 0
        repeat(tracks.size) {
            if (tracks[i].playable) return i
            i = (i + dir + tracks.size) % tracks.size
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
        release()
        val t = tracks.getOrNull(i) ?: return
        index = i
        if (!t.playable) {
            dispatch()
            return
        }
        val mp = MediaPlayer()
        mp.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build())

        val ok = try {
            if (t.assetPath != null) {
                mp.setDataSource(assetFile(ctx, t.assetPath).absolutePath)
            } else if (t.uri != null) {
                mp.setDataSource(ctx, t.uri)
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

    /** assets 里读 MediaPlayer 需要真实文件路径，这里复制到 cache 后复用 */
    private fun assetFile(ctx: Context, path: String): File {
        val dir = File(ctx.cacheDir, "music").apply { mkdirs() }
        val out = File(dir, path.substringAfterLast('/'))
        if (!out.exists() || out.length() == 0L) {
            ctx.assets.open(path).use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return out
    }
}
