package com.wuding.studio.core

import android.content.Context

/** 轻量配置：悬浮窗透明度、主题、导入的音乐 */
object Prefs {
    private const val NAME = "wuding_prefs"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun opacity(ctx: Context): Float = sp(ctx).getFloat("float_opacity", 1f)
    fun setOpacity(ctx: Context, v: Float) = sp(ctx).edit().putFloat("float_opacity", v).apply()

    fun theme(ctx: Context): Int = sp(ctx).getInt("theme", 0)
    fun setTheme(ctx: Context, v: Int) = sp(ctx).edit().putInt("theme", v).apply()

    fun musicUri(ctx: Context): String? = sp(ctx).getString("music_uri", null)
    fun setMusicUri(ctx: Context, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("music_uri") else putString("music_uri", v) }.apply()
    }

    fun musicName(ctx: Context): String? = sp(ctx).getString("music_name", null)
    fun setMusicName(ctx: Context, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("music_name") else putString("music_name", v) }.apply()
    }
}
