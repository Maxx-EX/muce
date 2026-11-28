package com.wuding.studio.rec

import java.util.concurrent.CopyOnWriteArrayList

/** 录屏状态总线：悬浮窗与首页共用，不靠广播 */
object RecorderBus {
    @Volatile
    var recording: Boolean = false
        private set

    private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    fun addListener(l: (Boolean) -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
        l(recording)
    }

    fun removeListener(l: (Boolean) -> Unit) {
        listeners.remove(l)
    }

    fun set(v: Boolean) {
        if (recording == v) return
        recording = v
        for (l in listeners) runCatching { l(v) }
    }
}
