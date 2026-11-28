package com.wuding.studio.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * native 层（C / NDK）的 Kotlin 门面。
 * libwuding_core.so 由 app/src/main/cpp/wuding_core.c 编译而来。
 */
object WudingCore {

    var version: String = "native 未加载"
        private set
    var handshakeToken: Int = 0
        private set
    var handshakeOk: Boolean = false
        private set
    var abi: String = (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
        private set
    var loaded: Boolean = false
        private set

    val tokenHex: String
        get() = if (handshakeToken == 0) "--------" else String.format("%08X", handshakeToken)

    private external fun nativeVersion(): String
    private external fun nativeHandshake(pkg: String, sigHash: Int): Int
    private external fun nativeQuote(seed: Int): String
    private external fun nativeEase(from: Int, to: Int, t: Float): Float

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        try {
            System.loadLibrary("wuding_core")
            version = nativeVersion()
            handshakeToken = nativeHandshake(ctx.packageName, signatureHash(ctx))
            handshakeOk = handshakeToken != 0
            loaded = true
        } catch (t: Throwable) {
            version = "native 加载失败：${t.javaClass.simpleName}"
            handshakeOk = false
            loaded = false
        }
    }

    /** 每日一言交给 native 选句；native 挂了也有兜底 */
    fun quote(seed: Int): String = runCatching { nativeQuote(seed) }.getOrDefault("无定，而后有定。")

    /** 平滑缓动，t ∈ [0,1] */
    fun ease(from: Int, to: Int, t: Float): Float = runCatching {
        nativeEase(from, to, t)
    }.getOrDefault(from.toFloat() + (to - from) * t)

    /** 取本应用签名摘要的前 4 字节，作为 native 握手的输入 */
    @Suppress("DEPRECATION")
    private fun signatureHash(ctx: Context): Int {
        return try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES)
            val sig = info.signatures?.firstOrNull()?.toByteArray() ?: return 0
            val md = MessageDigest.getInstance("SHA-256")
            val d = md.digest(sig)
            var h = 0
            for (i in 0 until 4) h = (h shl 8) or (d[i].toInt() and 0xFF)
            h
        } catch (e: Exception) {
            0
        }
    }
}
