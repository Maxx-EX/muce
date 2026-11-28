package com.wuding.studio.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.wuding.studio.HomeActivity
import com.wuding.studio.R

/** 音乐前台服务：把播放状态挂到通知栏，播放器本体在 MusicBox */
class MusicService : Service() {

    companion object {
        const val CHANNEL_ID = "muce_music"
        const val NOTI_ID = 2001
        const val ACTION_TOGGLE = "com.muce.music.TOGGLE"
        const val ACTION_NEXT = "com.muce.music.NEXT"
        const val ACTION_PREV = "com.muce.music.PREV"

        fun start(ctx: Context) {
            val i = Intent(ctx, MusicService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private val listener: () -> Unit = { updateNotification() }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        MusicBox.init(this)
        MusicBox.addListener(listener)
        startForeground(NOTI_ID, build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> MusicBox.toggle(this)
            ACTION_NEXT -> MusicBox.next(this)
            ACTION_PREV -> MusicBox.prev(this)
        }
        updateNotification()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        MusicBox.removeListener(listener)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Muce · 音乐", NotificationManager.IMPORTANCE_LOW)
        ch.description = "播放状态与快捷控制"
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun build(): Notification {
        val track = MusicBox.current
        val title = track?.title ?: "Muce"
        val sub = when {
            track == null -> "从曲库选一首开始"
            !track.bound -> "这首歌还没绑定音频"
            MusicBox.playing -> "正在播放 · ${track.subtitle()}"
            else -> "已暂停 · ${track.subtitle()}"
        }

        val builder = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = PendingIntent.getService(
            this, 1,
            Intent(this, MusicService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prev = PendingIntent.getService(
            this, 2,
            Intent(this, MusicService::class.java).setAction(ACTION_PREV),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val next = PendingIntent.getService(
            this, 3,
            Intent(this, MusicService::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return builder
            .setSmallIcon(R.drawable.ic_stat_muce)
            .setContentTitle(title)
            .setContentText(sub)
            .setContentIntent(open)
            .setOngoing(MusicBox.playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "上一首", prev).build())
            .addAction(
                Notification.Action.Builder(null, if (MusicBox.playing) "暂停" else "播放", toggle).build()
            )
            .addAction(Notification.Action.Builder(null, "下一首", next).build())
            .build()
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTI_ID, build())
        }
    }
}
