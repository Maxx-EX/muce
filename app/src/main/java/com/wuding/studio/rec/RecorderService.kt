package com.wuding.studio.rec

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import com.wuding.studio.HomeActivity
import com.wuding.studio.R
import com.wuding.studio.core.Prefs
import com.wuding.studio.floaty.FloatService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 屏幕录制：MediaProjection + MediaRecorder → 直接进相册 Movies/Muce。
 * 通知栏可随时停止；停止后写回 MediaStore，相册里立即可见。
 */
class RecorderService : Service() {

    companion object {
        const val CHANNEL_ID = "muce_rec"
        const val NOTI_ID = 2201
        const val ACTION_STOP = "com.wuding.studio.rec.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"

        @Volatile
        var recording: Boolean = false
            private set

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, RecorderService::class.java)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, RecorderService::class.java).setAction(ACTION_STOP)) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var pendingUri: Uri? = null
    private var pendingFd: ParcelFileDescriptor? = null
    private var outputFile: File? = null
    private var startedAt = 0L
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTI_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTI_ID, build())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRecording()
            return START_NOT_STICKY
        }
        if (!recording) {
            val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
            @Suppress("DEPRECATION")
            val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
            if (code == 0 || data == null) {
                toast("录屏授权失败")
                stopSelf()
                return START_NOT_STICKY
            }
            startRecording(code, data)
        }
        return START_NOT_STICKY
    }

    private fun startRecording(resultCode: Int, data: Intent) {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            toast("无法获取录屏权限，请重试")
            stopSelf()
            return
        }

        val dm = resources.displayMetrics
        val density = dm.densityDpi
        val width = (dm.widthPixels / 2) * 2
        val height = (dm.heightPixels / 2) * 2
        val name = "Muce_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date()) + ".mp4"

        val rec = MediaRecorder()
        try {
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(width, height)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate(8_000_000)

            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Muce")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                if (uri == null) throw IllegalStateException("insert failed")
                val pfd = contentResolver.openFileDescriptor(uri, "w")
                    ?: throw IllegalStateException("open fd failed")
                pendingUri = uri
                pendingFd = pfd
                rec.setOutputFile(pfd.fileDescriptor)
                prepareAndStart(rec, width, height, density)
            } else {
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Muce").apply { mkdirs() }
                val file = File(dir, name)
                outputFile = file
                rec.setOutputFile(file.absolutePath)
                prepareAndStart(rec, width, height, density)
            }
            recording = true
            RecorderBus.set(true)
            if (Prefs.recordHideFloat(this)) FloatService.hideForRecord(this)
            startedAt = System.currentTimeMillis()
            toast("开始录屏 · 停止请点通知栏")
            updateNotification()
        } catch (t: Throwable) {
            runCatching { rec.release() }
            recorder = null
            cleanupOutput(delete = true)
            projection?.stop()
            projection = null
            recording = false
            RecorderBus.set(false)
            FloatService.showAfterRecord(this)
            toast("录屏启动失败：${t.javaClass.simpleName}")
            stopSelf()
        }
    }

    private fun prepareAndStart(rec: MediaRecorder, width: Int, height: Int, density: Int) {
        rec.prepare()
        recorder = rec
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        virtualDisplay = projection?.createVirtualDisplay(
            "MuceRecorder", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            rec.surface, null, handler
        )
        rec.start()
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        var ok = true
        runCatching { recorder?.stop() }.onFailure { ok = false }
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { projection?.stop() }
        projection = null

        val duration = System.currentTimeMillis() - startedAt
        if (duration < 1000) {
            cleanupOutput(delete = true)
            toast("录制时间太短，已丢弃")
        } else {
            cleanupOutput(delete = false)
            toast(if (ok) "已保存到相册 · Movies/Muce" else "保存可能不完整，请到相册检查")
        }
        recording = false
        RecorderBus.set(false)
        FloatService.showAfterRecord(this)
        stopForeground(true)
        stopSelf()
    }

    /** Q+ 把 IS_PENDING 归零；旧版本触发媒体扫描 */
    private fun cleanupOutput(delete: Boolean) {
        runCatching { pendingFd?.close() }
        pendingFd = null
        val uri = pendingUri
        if (uri != null) {
            if (delete) {
                runCatching { contentResolver.delete(uri, null, null) }
            } else {
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                runCatching { contentResolver.update(uri, values, null, null) }
            }
            pendingUri = null
        }
        val file = outputFile
        if (file != null && file.exists()) {
            if (delete) {
                runCatching { file.delete() }
            } else {
                runCatching {
                    android.media.MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
                }
            }
            outputFile = null
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Muce · 录屏", NotificationManager.IMPORTANCE_LOW)
        ch.description = "屏幕录制中"
        nm.createNotificationChannel(ch)
    }

    private fun build(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)

        return b.setSmallIcon(R.drawable.ic_stat_muce)
            .setContentTitle("Muce · 正在录屏")
            .setContentText("点按通知栏「停止」结束并保存")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "停止录屏", stop).build())
            .build()
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTI_ID, build())
        }
    }

    private fun toast(s: String) {
        handler.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        if (recording && !stopping) {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { virtualDisplay?.release() }
            runCatching { projection?.stop() }
            cleanupOutput(delete = false)
            recording = false
            RecorderBus.set(false)
            FloatService.showAfterRecord(this)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
