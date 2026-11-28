package com.wuding.studio.core

import android.content.Context

/** 轻量配置：悬浮条透明度、主题、曲目绑定、歌词、文件夹 */
object Prefs {
    private const val NAME = "muce_prefs"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun opacity(ctx: Context): Float = sp(ctx).getFloat("float_opacity", 1f)
    fun setOpacity(ctx: Context, v: Float) = sp(ctx).edit().putFloat("float_opacity", v).apply()

    fun theme(ctx: Context): Int = sp(ctx).getInt("theme", 0)
    fun setTheme(ctx: Context, v: Int) = sp(ctx).edit().putInt("theme", v).apply()

    fun bindUri(ctx: Context, songId: String): String? = sp(ctx).getString("bind_$songId", null)
    fun setBindUri(ctx: Context, songId: String, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("bind_$songId") else putString("bind_$songId", v) }.apply()
    }

    fun lrcUri(ctx: Context, songId: String): String? = sp(ctx).getString("lrc_$songId", null)
    fun setLrcUri(ctx: Context, songId: String, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("lrc_$songId") else putString("lrc_$songId", v) }.apply()
    }

    fun folderUri(ctx: Context): String? = sp(ctx).getString("folder_uri", null)
    fun setFolderUri(ctx: Context, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("folder_uri") else putString("folder_uri", v) }.apply()
    }

    fun floatOn(ctx: Context): Boolean = sp(ctx).getBoolean("float_on", false)
    fun setFloatOn(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("float_on", v).apply()

    fun lastIndex(ctx: Context): Int = sp(ctx).getInt("last_index", 0)
    fun setLastIndex(ctx: Context, v: Int) = sp(ctx).edit().putInt("last_index", v).apply()

    /** 悬浮条位置锁定 */
    fun locked(ctx: Context): Boolean = sp(ctx).getBoolean("float_locked", false)
    fun setLocked(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("float_locked", v).apply()

    /** 是否跟随外部播放器（酷狗概念版等） */
    fun externalOn(ctx: Context): Boolean = sp(ctx).getBoolean("external_on", true)
    fun setExternalOn(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("external_on", v).apply()

    /** 用户指定的外部播放器包名 */
    fun externalPkg(ctx: Context): String? = sp(ctx).getString("external_pkg", null)
    fun setExternalPkg(ctx: Context, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("external_pkg") else putString("external_pkg", v) }.apply()
    }

    /** 歌词文件夹（SAF tree） */
    fun lrcFolder(ctx: Context): String? = sp(ctx).getString("lrc_folder", null)
    fun setLrcFolder(ctx: Context, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("lrc_folder") else putString("lrc_folder", v) }.apply()
    }

    /** 按歌名手动绑定的 .lrc */
    fun lyricUri(ctx: Context, key: String): String? = sp(ctx).getString("lyric_$key", null)
    fun setLyricUri(ctx: Context, key: String, v: String?) {
        sp(ctx).edit().apply { if (v == null) remove("lyric_$key") else putString("lyric_$key", v) }.apply()
    }

    /** 录制声音：0 无声音 / 1 麦克风 / 2 系统声音内录 */
    fun recordAudioMode(ctx: Context): Int = sp(ctx).getInt("record_audio_mode", 0)
    fun setRecordAudioMode(ctx: Context, v: Int) =
        sp(ctx).edit().putInt("record_audio_mode", v.coerceIn(0, 2)).apply()

    /** 录屏时把悬浮窗从画面里拿掉 */
    fun recordHideFloat(ctx: Context): Boolean = sp(ctx).getBoolean("record_hide_float", true)
    fun setRecordHideFloat(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("record_hide_float", v).apply()

    /** 计时一开始就把悬浮条切成倒计时样式 */
    fun timerAutoFloat(ctx: Context): Boolean = sp(ctx).getBoolean("timer_auto_float", true)
    fun setTimerAutoFloat(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("timer_auto_float", v).apply()

    /** 歌词整体延迟补偿（毫秒，正数=歌词晚一点） */
    fun lyricOffset(ctx: Context): Int = sp(ctx).getInt("lyric_offset", 0)
    fun setLyricOffset(ctx: Context, v: Int) = sp(ctx).edit().putInt("lyric_offset", v.coerceIn(-1500, 1500)).apply()

    /** 静置后是否自动半透明 */
    fun autoFade(ctx: Context): Boolean = sp(ctx).getBoolean("auto_fade", true)
    fun setAutoFade(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("auto_fade", v).apply()

    fun timerPreset(ctx: Context): Int = sp(ctx).getInt("timer_preset", 25 * 60)
    fun setTimerPreset(ctx: Context, seconds: Int) = sp(ctx).edit().putInt("timer_preset", seconds).apply()
}
