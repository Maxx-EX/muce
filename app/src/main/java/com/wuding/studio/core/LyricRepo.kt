package com.wuding.studio.core

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * 歌词仓库：只认 .lrc 文本，按歌名 / 歌手模糊匹配。
 *
 * 查找顺序：
 *  1. 用户为某个歌名手动绑定的 .lrc
 *  2. APK 内置 assets/lrc（同名文件即自动跟随）
 *  3. 用户导入的「歌词文件夹」（SAF，递归一层到两层）
 *
 * 外置播放器（酷狗概念版等）拿到的是歌名，所以歌词也按歌名匹配；
 * 本地曲库则优先用 TrackRepo 里跟音频同目录的 .lrc。
 */
object LyricRepo {

    private val cache = ConcurrentHashMap<String, List<Lrc.Line>>()
    private var folderIndex: List<Pair<String, Uri>> = emptyList()
    private var assetIndex: List<String> = emptyList()
    private var loadedFolderUri: String? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val loading = ConcurrentHashMap<String, Boolean>()
    private val preparing = ConcurrentHashMap<String, Boolean>()
    private val triedAt = ConcurrentHashMap<String, Long>()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun normalize(s: String): String = TrackRepo.normalize(s)

    private fun keysOf(title: String, artist: String): List<String> {
        val t = normalize(title)
        val a = normalize(artist)
        val set = LinkedHashSet<String>()
        if (t.isNotEmpty()) set.add(t)
        if (a.isNotEmpty() && t.isNotEmpty()) set.add(t + a)
        if (a.isNotEmpty()) set.add(a)
        return set.toList()
    }

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun notifyListeners() {
        for (l in listeners) runCatching { l() }
    }

    fun isLoading(title: String, artist: String): Boolean {
        val key = keysOf(title, artist).joinToString("|")
        return key.isNotBlank() && loading[key] == true
    }

    /** 纯内存读：给 10Hz 刷新用，绝不做磁盘/网络 IO */
    fun cached(title: String, artist: String): List<Lrc.Line> {
        val keys = keysOf(title, artist)
        if (keys.isEmpty()) return emptyList()
        return cache[keys.joinToString("|")] ?: emptyList()
    }

    /**
     * 后台准备歌词：先找本机（绑定 / assets / 歌词夹），没有再去公开接口取。
     * 全部在 io 线程，主线程只拿到“已缓存”的结果，所以歌词窗不会因为扫文件夹而卡。
     */
    fun prepare(ctx: Context, title: String, artist: String) {
        val keys = keysOf(title, artist)
        if (keys.isEmpty()) return
        val cacheKey = keys.joinToString("|")
        if (cache[cacheKey]?.isNotEmpty() == true) return
        if (preparing.putIfAbsent(cacheKey, true) != null) return
        val app = ctx.applicationContext
        loading[cacheKey] = true
        io.execute {
            try {
                val local = findByPrefs(app, keys)
                    ?: findByAssets(app, keys)
                    ?: findByFolder(app, keys)
                val parsedLocal = local?.let { runCatching { Lrc.parse(it) }.getOrNull() } ?: emptyList()
                if (parsedLocal.isNotEmpty()) {
                    cache[cacheKey] = parsedLocal
                    main.post { notifyListeners() }
                    return@execute
                }
                val raw = runCatching { LyricNet.fetch(app, title, artist) }.getOrNull()
                val parsed = raw?.let { runCatching { Lrc.parse(it) }.getOrNull() } ?: emptyList()
                if (parsed.isNotEmpty()) {
                    cache[cacheKey] = parsed
                    main.post { notifyListeners() }
                }
            } finally {
                loading.remove(cacheKey)
                preparing.remove(cacheKey)
                triedAt[cacheKey] = System.currentTimeMillis()
            }
        }
    }

    @Deprecated("主线程不要用；请用 cached + prepare")
    fun ensure(ctx: Context, title: String, artist: String) = prepare(ctx, title, artist)

    fun invalidate() {
        cache.clear()
        folderIndex = emptyList()
        assetIndex = emptyList()
        loadedFolderUri = null
    }

    /** 给外部播放器用：只读内存缓存，没词由 prepare() 在后台补 */
    fun lines(ctx: Context, title: String, artist: String): List<Lrc.Line> = cached(title, artist)

    private fun findByPrefs(ctx: Context, keys: List<String>): String? {
        for (k in keys) {
            val uri = Prefs.lyricUri(ctx, k)?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: continue
            read(ctx, uri)?.let { if (it.isNotBlank()) return it }
        }
        return null
    }

    private fun findByAssets(ctx: Context, keys: List<String>): String? {
        if (assetIndex.isEmpty()) {
            assetIndex = runCatching { ctx.assets.list("lrc")?.toList() ?: emptyList() }.getOrDefault(emptyList())
        }
        val hit = assetIndex.firstOrNull { name ->
            name.endsWith(".lrc", true) && matches(keys, name.substringBeforeLast('.'))
        } ?: return null
        return runCatching { ctx.assets.open("lrc/$hit").bufferedReader().use { it.readText() } }.getOrNull()
    }

    private fun findByFolder(ctx: Context, keys: List<String>): String? {
        val folderUri = Prefs.lrcFolder(ctx) ?: return null
        if (folderUri != loadedFolderUri) {
            folderIndex = scanFolder(ctx, Uri.parse(folderUri))
            loadedFolderUri = folderUri
        }
        val hit = folderIndex.firstOrNull { (name, _) -> matches(keys, name.substringBeforeLast('.')) }
            ?: return null
        return read(ctx, hit.second)
    }

    fun scanFolderCount(ctx: Context): Int {
        val folderUri = Prefs.lrcFolder(ctx) ?: return 0
        if (folderUri != loadedFolderUri) {
            folderIndex = scanFolder(ctx, Uri.parse(folderUri))
            loadedFolderUri = folderUri
        }
        return folderIndex.size
    }

    fun setFolder(ctx: Context, tree: Uri) {
        Prefs.setLrcFolder(ctx, tree.toString())
        invalidate()
        folderIndex = try {
            scanFolder(ctx, tree)
        } catch (e: Exception) {
            emptyList()
        }
        loadedFolderUri = tree.toString()
        cache.clear()
    }

    fun bindForTitle(ctx: Context, title: String, uri: Uri) {
        Prefs.setLyricUri(ctx, normalize(title), uri.toString())
        cache.clear()
    }

    private fun matches(keys: List<String>, fileName: String): Boolean {
        val n = normalize(fileName)
        if (n.isEmpty()) return false
        return keys.any { k ->
            k.isNotEmpty() && (n.contains(k) || k.contains(n) || levenshteinClose(n, k))
        }
    }

    /** 允许标题多几个字（如「七月七日 (Live)」） */
    private fun levenshteinClose(a: String, b: String): Boolean {
        if (a.length < 3 || b.length < 3) return false
        val short = if (a.length <= b.length) a else b
        val long = if (a.length <= b.length) b else a
        if (long.length - short.length > 2) return false
        var diff = 0
        var i = 0
        var j = 0
        while (i < short.length && j < long.length) {
            if (short[i] != long[j]) {
                diff++
                if (diff > 2) return false
                if (short.length == long.length) i++
                j++
            } else {
                i++
                j++
            }
        }
        diff += (short.length - i) + (long.length - j)
        return diff <= 2
    }

    private fun read(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    }.getOrNull()

    private fun scanFolder(ctx: Context, tree: Uri): List<Pair<String, Uri>> {
        val out = ArrayList<Pair<String, Uri>>()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return out
        walk(ctx, tree, rootId, out, 0)
        return out
    }

    private fun walk(
        ctx: Context,
        tree: Uri,
        docId: String,
        out: MutableList<Pair<String, Uri>>,
        depth: Int
    ) {
        if (depth > 2) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cursor = runCatching {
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
                } else if (name.endsWith(".lrc", true) || mime.contains("text")) {
                    if (name.endsWith(".lrc", true)) {
                        out.add(name to DocumentsContract.buildDocumentUriUsingTree(tree, id))
                    }
                }
            }
        }
    }
}
