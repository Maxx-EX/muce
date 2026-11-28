package com.wuding.studio.core

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 网络歌词兜底：本机没有 .lrc 时，按「歌名 + 歌手」到公开歌词接口取一份，缓存到应用私有目录。
 *
 * 只做“按歌名取词”，不下载音频、不碰版权音频；取到的文本仅缓存在本机供显示。
 * 接口不可用时静默失败，界面继续显示「暂无歌词」，不会卡住播放。
 */
object LyricNet {

    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

    fun fetch(ctx: Context, title: String, artist: String): String? {
        val key = TrackRepo.normalize(title) + "_" + TrackRepo.normalize(artist)
        if (key.isBlank()) return null
        val cached = cacheFile(ctx, key)
        if (cached.exists() && cached.length() > 0) {
            return runCatching { cached.readText() }.getOrNull()
        }
        val id = searchSongId(title, artist) ?: return null
        val lrc = lyricById(id) ?: return null
        runCatching {
            cached.parentFile?.mkdirs()
            cached.writeText(lrc)
        }
        return lrc
    }

    private fun cacheFile(ctx: Context, key: String): File {
        val dir = File(ctx.cacheDir, "lyrics").apply { mkdirs() }
        return File(dir, key.take(48) + ".lrc")
    }

    private fun searchSongId(title: String, artist: String): Long? {
        val kw = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val body = get("https://music.163.com/api/search/get/web?s=$kw&type=1&limit=8&offset=0")
            ?: get("https://music.163.com/api/search/get?s=$kw&type=1&limit=8&offset=0")
            ?: return null
        return runCatching {
            val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return null
            bestMatch(songs, title, artist)
        }.getOrNull()
    }

    /** 搜索结果里挑最像的：歌名匹配优先，其次歌手匹配 */
    private fun bestMatch(songs: org.json.JSONArray, title: String, artist: String): Long? {
        if (songs.length() == 0) return null
        val t = TrackRepo.normalize(title)
        val a = TrackRepo.normalize(artist)
        var bestId: Long? = null
        var bestScore = -1
        for (i in 0 until songs.length()) {
            val o = songs.optJSONObject(i) ?: continue
            val name = TrackRepo.normalize(o.optString("name"))
            val singers = o.optJSONArray("artists")?.let { arr ->
                (0 until arr.length()).joinToString("") { idx ->
                    TrackRepo.normalize(arr.optJSONObject(idx)?.optString("name").orEmpty())
                }
            }.orEmpty()
            var score = 0
            when {
                name == t -> score += 6
                name.contains(t) || t.contains(name) -> score += 4
            }
            if (singers.isNotEmpty() && a.isNotEmpty()) {
                if (singers.contains(a) || a.contains(singers)) score += 4
            }
            if (score > bestScore) {
                bestScore = score
                bestId = o.optLong("id")
            }
        }
        return bestId
    }

    private fun lyricById(id: Long): String? {
        val body = get("https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1") ?: return null
        return runCatching {
            val lrc = JSONObject(body).optJSONObject("lrc")?.optString("lyric").orEmpty()
            if (lrc.isBlank() || lrc.contains("no lyric", true)) null else lrc
        }.getOrNull()
    }

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", "https://music.163.com/")
                setRequestProperty("Cookie", "os=pc")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
