package com.wuding.studio.core

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * 曲库：10 首固定曲目槽位。
 * 音频不绑定死在某一个文件，而是按优先级解析：
 *   1. 用户手动绑定的文件（永久记住）
 *   2. assets/music 内置文件（随包分发）
 *   3. 用户导入的音乐文件夹（SAF 授权，永久记住）里按文件名匹配
 * 歌词同名 .lrc 自动跟随（文件夹 / assets / 手动绑定）。
 */
object TrackRepo {

    data class Song(
        val id: String,
        val title: String,
        val artist: String,
        val aliases: List<String>,
        val audioUri: Uri? = null,
        val assetPath: String? = null,
        val lrcUri: Uri? = null,
        val lrcAsset: String? = null,
        val source: String = "" // "本地绑定" / "内置" / "文件夹" / ""
    ) {
        val bound: Boolean get() = audioUri != null || assetPath != null
        fun subtitle(): String = if (artist.isBlank()) "未知艺人" else artist
    }

    private data class Def(
        val id: String,
        val title: String,
        val artist: String,
        val aliases: List<String>
    )

    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")

    private val defs = listOf(
        Def("0707", "七月七日", "", listOf("七月七日", "7月7日", "0707")),
        Def("dearjohn", "Dear John", "比莉 Billie", listOf("dearjohn", "比莉", "billie")),
        Def("247", "24/7", "", listOf("247", "24/7")),
        Def("river", "River Flows In You", "Yiruma", listOf("riverflowsinyou", "yiruma")),
        Def("onlyyou", "只对你有感觉", "飞轮海 / 田馥甄", listOf("只对你有感觉", "飞轮海", "田馥甄")),
        Def("redheels", "红色高跟鞋", "蔡健雅", listOf("红色高跟鞋", "蔡健雅")),
        Def("wasted", "Wasted (Nightcore)", "huken / Murkish", listOf("wasted", "huken", "murkish")),
        Def("bakamitai", "バカみたいに", "柿崎ユウタ", listOf("バカみたいに", "bakamitai", "柿崎")),
        Def("catchbreath", "Catch My Breath", "Kelly Clarkson", listOf("catchmybreath", "kellyclarkson")),
        Def("beyond", "海阔天空 / 灰色轨迹（尾奏）", "Beyond", listOf("海阔天空", "灰色轨迹", "beyond"))
    )

    val songs: MutableList<Song> = mutableListOf()

    private var folderIndex: List<Pair<String, Uri>> = emptyList()
    private var assetIndex: List<String> = emptyList()

    fun defCount(): Int = defs.size

    fun refresh(ctx: Context) {
        assetIndex = runCatching { ctx.assets.list("music")?.toList() ?: emptyList() }.getOrDefault(emptyList())
        folderIndex = runCatching { scanFolder(ctx) }.getOrDefault(emptyList())

        val rebuilt = defs.map { d ->
            val explicit = Prefs.bindUri(ctx, d.id)?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val lrcExplicit = Prefs.lrcUri(ctx, d.id)?.let { runCatching { Uri.parse(it) }.getOrNull() }

            val assetAudio = assetIndex.firstOrNull { it.hasAudioExt() && matches(d, it) }
            val assetLrc = assetAudio?.let { a ->
                assetIndex.firstOrNull { it.endsWith(".lrc", true) && base(it) == base(a) }
            }
            val folderAudio = folderIndex.firstOrNull { (name, _) -> name.hasAudioExt() && matches(d, name) }
            val folderLrc = folderAudio?.let { (name, _) ->
                folderIndex.firstOrNull { (n, _) -> n.endsWith(".lrc", true) && n.substringBeforeLast('.') == name.substringBeforeLast('.') }
            }

            when {
                explicit != null -> Song(
                    d.id, d.title, d.artist, d.aliases,
                    audioUri = explicit,
                    lrcUri = lrcExplicit,
                    lrcAsset = assetLrc,
                    source = "本地绑定"
                )
                assetAudio != null -> Song(
                    d.id, d.title, d.artist, d.aliases,
                    assetPath = "music/$assetAudio",
                    lrcAsset = assetLrc?.let { "music/$it" },
                    source = "内置"
                )
                folderAudio != null -> Song(
                    d.id, d.title, d.artist, d.aliases,
                    audioUri = folderAudio.second,
                    lrcUri = folderLrc?.second ?: lrcExplicit,
                    lrcAsset = assetLrc?.let { "music/$it" },
                    source = "文件夹"
                )
                else -> Song(
                    d.id, d.title, d.artist, d.aliases,
                    lrcUri = lrcExplicit,
                    lrcAsset = assetLrc?.let { "music/$it" },
                    source = ""
                )
            }
        }
        songs.clear()
        songs.addAll(rebuilt)
    }

    fun bind(ctx: Context, songId: String, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Prefs.setBindUri(ctx, songId, uri.toString())
        refresh(ctx)
    }

    fun bindLrc(ctx: Context, songId: String, uri: Uri) {
        Prefs.setLrcUri(ctx, songId, uri.toString())
        refresh(ctx)
    }

    fun bindFolder(ctx: Context, treeUri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        Prefs.setFolderUri(ctx, treeUri.toString())
        refresh(ctx)
    }

    fun folderName(ctx: Context): String? {
        val uri = Prefs.folderUri(ctx) ?: return null
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(Uri.parse(uri))
            docId.substringAfterLast(':').ifBlank { "音乐文件夹" }
        }.getOrNull()
    }

    /** 递归扫描用户导入的音乐文件夹 */
    private fun scanFolder(ctx: Context): List<Pair<String, Uri>> {
        val tree = Prefs.folderUri(ctx)?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return emptyList()
        val out = ArrayList<Pair<String, Uri>>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        walk(ctx, tree, rootId, out, 0)
        return out
    }

    private fun walk(ctx: Context, tree: Uri, docId: String, out: MutableList<Pair<String, Uri>>, depth: Int) {
        if (depth > 4) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cursor: Cursor = runCatching {
            ctx.contentResolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ), null, null, null
            )
        }.getOrNull() ?: return
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walk(ctx, tree, id, out, depth + 1)
                } else if (name.hasAudioExt() || name.endsWith(".lrc", true)) {
                    out.add(name to DocumentsContract.buildDocumentUriUsingTree(tree, id))
                }
            }
        }
    }

    private fun String.hasAudioExt(): Boolean =
        contains('.') && audioExt.contains(substringAfterLast('.').lowercase())

    private fun base(name: String): String = name.substringBeforeLast('.').lowercase()

    private fun matches(d: Def, fileName: String): Boolean {
        val n = normalize(fileName)
        return d.aliases.any { a ->
            val key = normalize(a)
            key.length >= 2 && n.contains(key)
        }
    }

    fun normalize(s: String): String = Regex("""[^\p{L}\p{N}]""").replace(s.lowercase(), "")

    fun missingCount(): Int = songs.count { !it.bound }

    fun lyricAssetsOrUri(ctx: Context, song: Song): String? {
        song.lrcUri?.let { uri ->
            runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
                .getOrNull()?.let { return it }
        }
        song.lrcAsset?.let { path ->
            runCatching { ctx.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()?.let { return it }
        }
        return null
    }

    fun assetAudioFile(ctx: Context, path: String): File {
        val dir = File(ctx.cacheDir, "music").apply { mkdirs() }
        val out = File(dir, path.substringAfterLast('/'))
        if (!out.exists() || out.length() == 0L) {
            ctx.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        return out
    }
}
