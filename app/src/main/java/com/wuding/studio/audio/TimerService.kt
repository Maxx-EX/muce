package com.wuding.studio.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.wuding.studio.HomeActivity
import com.wuding.studio.R

/** 计时器前台服务：每秒推进 TimerBox，结束时震动并提示 */
class TimerService : Service() {

    companion object {
        const val CHANNEL_ID = "muce_timer"
        const val NOTI_ID = 2101
        const val ACTION_STOP = "com.wuding.studio.timer.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, TimerService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, TimerService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val done = TimerBox.tick()
            updateNotification()
            if (done) {
                vibrate()
            }
            if (TimerBox.running) {
                handler.postDelayed(this, 1000)
            } else {
                handler.postDelayed({ stopSelf() }, 1500)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTI_ID, build())
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            TimerBox.clear()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun vibrate() {
        runCatching {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 220, 120, 220, 120, 420), -1))
            } else {
                @Suppress("DEPRECATION") v.vibrate(longArrayOf(0, 220, 120, 220, 120, 420), -1)
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Muce · 计时器", NotificationManager.IMPORTANCE_LOW)
        ch.description = "倒计时与结束提醒"
        nm.createNotificationChannel(ch)
    }

    private fun format(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun build(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, TimerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)

        val left = format(TimerBox.remaining())
        return b.setSmallIcon(R.drawable.ic_stat_muce)
            .setContentTitle(if (TimerBox.finished) "Muce · 计时结束" else "Muce · 计时器")
            .setContentText(if (TimerBox.finished) "时间到，休息一下" else "剩余 $left")
            .setContentIntent(open)
            .setOngoing(TimerBox.running)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "结束计时", stop).build())
            .build()
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTI_ID, build())
        }
    }
}
