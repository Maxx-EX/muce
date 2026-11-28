package com.wuding.studio.audio

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** 计时器状态机（前台服务负责倒计时与提醒，界面只管展示） */
object TimerBox {

    private const val DEFAULT = 25 * 60 * 1000L

    var totalMs: Long = DEFAULT
        private set
    private var remainingMs: Long = DEFAULT
    private var endAt: Long = 0L
    var running: Boolean = false
        private set
    var finished: Boolean = false
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun dispatch() {
        for (l in listeners) runCatching { l() }
    }

    fun remaining(): Long {
        return if (running) (endAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L) else remainingMs
    }

    fun progress(): Float {
        if (totalMs <= 0) return 0f
        return (remaining().toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    }

    fun start(ctx: Context) {
        if (running) return
        if (remainingMs <= 0) remainingMs = totalMs
        endAt = SystemClock.elapsedRealtime() + remainingMs
        running = true
        finished = false
        TimerService.start(ctx)
        dispatch()
    }

    fun pause() {
        if (!running) return
        remainingMs = remaining()
        running = false
        dispatch()
    }

    fun reset(ms: Long) {
        running = false
        finished = false
        totalMs = ms
        remainingMs = ms
        dispatch()
    }

    fun clear() {
        running = false
        finished = false
        remainingMs = totalMs
        dispatch()
    }

    /** 由前台服务每秒调用 */
    fun tick(): Boolean {
        if (!running) return false
        val left = remaining()
        if (left <= 0) {
            remainingMs = 0
            running = false
            finished = true
            dispatch()
            return true
        }
        dispatch()
        return false
    }
}
