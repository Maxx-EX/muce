package com.wuding.studio.rec

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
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
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 屏幕录制，三种声音模式：
 *  - MODE_SILENT   只录画面
 *  - MODE_MIC      录麦克风（你说的话）
 *  - MODE_INTERNAL 只录系统播放的声音（对方语音/音乐），不收外界环境声
 *
 * 内录：先用 MediaRecorder 录一条无声视频到缓存，同时用
 * PlaybackAudioRecorder 录一条 AAC 音轨，停止后用 MediaExtractor + MediaMuxer
 * 合并进相册里的一个 mp4。
 */
class RecorderService : Service() {

    companion object {
        const val CHANNEL_ID = "muce_rec"
        const val NOTI_ID = 2201
        const val ACTION_STOP = "com.wuding.studio.rec.STOP"

        const val MODE_SILENT = 0
        const val MODE_MIC = 1
        const val MODE_INTERNAL = 2

        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_MODE = "mode"

        @Volatile
        var recording: Boolean = false
            private set

        fun start(ctx: Context, resultCode: Int, data: Intent, mode: Int = MODE_SILENT) {
            val i = Intent(ctx, RecorderService::class.java)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
                .putExtra(EXTRA_MODE, mode)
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
    private var audioCapture: PlaybackAudioRecorder? = null
    private var pendingUri: Uri? = null
    private var pendingFd: ParcelFileDescriptor? = null
    private var outputFile: File? = null
    private var tempVideo: File? = null
    private var tempAudio: File? = null
    private var fileName = ""
    private var mode = MODE_SILENT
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
            mode = intent.getIntExtra(EXTRA_MODE, Prefs.recordAudioMode(this))
            startRecording(code, data)
        }
        return START_NOT_STICKY
    }

    private fun startRecording(resultCode: Int, data: Intent) {
        if (mode == MODE_INTERNAL && Build.VERSION.SDK_INT < 29) {
            toast("系统声音内录需要 Android 10 及以上")
            stopSelf()
            return
        }
        if (mode != MODE_SILENT &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            toast("没有录音权限，无法录声音")
            stopSelf()
            return
        }

        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            toast("无法获取录屏权限，请重试")
            stopSelf()
            return
        }
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                // 用户从系统状态栏点“停止共享”时，也把文件收尾保存
                if (recording && !stopping) stopRecording()
            }
        }, handler)

        val dm = resources.displayMetrics
        val density = dm.densityDpi
        val width = (dm.widthPixels / 2) * 2
        val height = (dm.heightPixels / 2) * 2
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        fileName = "Muce_$stamp.mp4"

        val rec = MediaRecorder()
        try {
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            if (mode == MODE_MIC) {
                rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(width, height)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate(8_000_000)
            if (mode == MODE_MIC) {
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioEncodingBitRate(128_000)
                rec.setAudioSamplingRate(44_100)
                rec.setAudioChannels(2)
            }

            if (mode == MODE_INTERNAL) {
                val v = File(cacheDir, "muce_v_$stamp.mp4")
                tempVideo = v
                tempAudio = File(cacheDir, "muce_a_$stamp.mp4")
                rec.setOutputFile(v.absolutePath)
            } else {
                if (!createSink(fileName)) throw IllegalStateException("创建相册文件失败")
                val fd = pendingFd
                if (fd != null) rec.setOutputFile(fd.fileDescriptor)
                else rec.setOutputFile(outputFile!!.absolutePath)
            }

            prepareAndStart(rec, width, height, density)

            if (mode == MODE_INTERNAL) {
                val audio = PlaybackAudioRecorder(this, projection!!, tempAudio!!)
                audioCapture = audio
                if (!audio.start()) {
                    throw IllegalStateException("系统声音捕获失败")
                }
            }

            recording = true
            RecorderBus.set(true)
            if (Prefs.recordHideFloat(this)) FloatService.hideForRecord(this)
            startedAt = System.currentTimeMillis()
            toast("开始录屏 · ${audioLabel()} · 停止请点通知栏")
            updateNotification()
        } catch (t: Throwable) {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { audioCapture?.stop() }
            audioCapture = null
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { projection?.stop() }
            projection = null
            cleanupOutput(delete = true)
            cleanupTemps()
            recording = false
            RecorderBus.set(false)
            FloatService.showAfterRecord(this)
            toast(
                when {
                    mode == MODE_INTERNAL && t.message?.contains("系统声音") == true ->
                        "系统内录启动失败，请确认授权时允许「共享音频」，或改用麦克风/无声音"
                    mode == MODE_MIC ->
                        "麦克风启动失败，请检查录音权限，或改用无声音"
                    else -> "录屏启动失败：${t.javaClass.simpleName}"
                }
            )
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

    /** 停止入口：内录要合并音视频，放到后台线程，避免卡主线程 */
    private fun stopRecording() {
        if (stopping) return
        stopping = true
        if (mode == MODE_INTERNAL) {
            Thread({ finishInternal() }, "muce-mux").start()
            return
        }
        finishSimple()
    }

    private fun finishSimple() {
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
        endRecording()
    }

    private fun finishInternal() {
        var videoOk = false
        runCatching { recorder?.stop() }.onSuccess { videoOk = true }
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        val audioOk = runCatching { audioCapture?.stop() }.getOrDefault(false)
        audioCapture = null
        runCatching { projection?.stop() }
        projection = null

        val duration = System.currentTimeMillis() - startedAt
        val video = tempVideo
        val audio = tempAudio
        if (duration < 1000 || !videoOk || video == null || !video.exists() || video.length() <= 0) {
            cleanupOutput(delete = true)
            cleanupTemps()
            toast(if (duration < 1000) "录制时间太短，已丢弃" else "录屏失败，没有可用视频")
            endRecording()
            return
        }

        val audioFile = if (audioOk == true && audio != null && audio.exists() && audio.length() > 0) audio else null
        val muxed = runCatching { muxInternal(video, audioFile) }.getOrDefault(false)
        if (muxed) {
            cleanupOutput(delete = false)
            if (audioFile != null) {
                toast("已保存 · 系统声音内录")
            } else {
                toast("已保存，但没有捕获到系统声音（该应用可能禁止内录）")
            }
        } else {
            cleanupOutput(delete = true)
            toast("内录保存失败，请重试")
        }
        cleanupTemps()
        endRecording()
    }

    private fun endRecording() {
        recording = false
        RecorderBus.set(false)
        FloatService.showAfterRecord(this)
        stopForeground(true)
        stopSelf()
    }

    // ------------------------------------------------------------------ 内录合并

    /**
     * 无声视频 + AAC 音轨 → 相册里的最终 mp4。
     * audio 为 null 时只写视频轨（至少不丢画面）。
     */
    private fun muxInternal(video: File, audio: File?): Boolean {
        var vex: MediaExtractor? = null
        var aex: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            if (!createSink(fileName)) return false
            vex = MediaExtractor().apply { setDataSource(video.absolutePath) }
            val vTrack = firstTrack(vex, "video/")
            if (vTrack < 0) return false

            var aTrack = -1
            if (audio != null) {
                aex = MediaExtractor().apply { setDataSource(audio.absolutePath) }
                aTrack = firstTrack(aex, "audio/")
            }

            muxer = if (pendingFd != null) {
                MediaMuxer(pendingFd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                MediaMuxer(outputFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }
            val vOut = muxer.addTrack(vex.getTrackFormat(vTrack))
            val aOut = if (aex != null && aTrack >= 0) {
                muxer.addTrack(aex.getTrackFormat(aTrack))
            } else -1

            muxer.start()
            started = true
            copyTrack(vex, vTrack, muxer, vOut)
            if (aex != null && aTrack >= 0) copyTrack(aex, aTrack, muxer, aOut)
            true
        } catch (_: Throwable) {
            false
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vex?.release() }
            runCatching { aex?.release() }
        }
    }

    private fun firstTrack(ex: MediaExtractor, prefix: String): Int {
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun copyTrack(ex: MediaExtractor, track: Int, muxer: MediaMuxer, outTrack: Int) {
        ex.selectTrack(track)
        val buf = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buf.clear()
            val size = ex.readSampleData(buf, 0)
            if (size < 0) break
            info.set(0, size, ex.sampleTime, ex.sampleFlags)
            buf.position(0)
            buf.limit(size)
            muxer.writeSampleData(outTrack, buf, info)
            ex.advance()
        }
        ex.unselectTrack(track)
    }

    // ------------------------------------------------------------------ 相册输出

    private fun createSink(name: String): Boolean {
        cleanupOutput(delete = true)
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Muce")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val pfd = runCatching { contentResolver.openFileDescriptor(uri, "w") }.getOrNull()
            if (pfd == null) {
                runCatching { contentResolver.delete(uri, null, null) }
                return false
            }
            pendingUri = uri
            pendingFd = pfd
        } else {
            val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Muce").apply { mkdirs() }
            outputFile = File(dir, name)
        }
        return true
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
                    android.media.MediaScannerConnection.scanFile(
                        this, arrayOf(file.absolutePath), arrayOf("video/mp4"), null
                    )
                }
            }
            outputFile = null
        }
    }

    private fun cleanupTemps() {
        tempVideo?.let { runCatching { it.delete() } }
        tempAudio?.let { runCatching { it.delete() } }
        tempVideo = null
        tempAudio = null
    }

    private fun audioLabel(): String = when (mode) {
        MODE_MIC -> "麦克风"
        MODE_INTERNAL -> "系统声音"
        else -> "无声音"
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
            .setContentText("${audioLabel()} · 点通知栏「停止」结束并保存")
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
            stopping = true
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { audioCapture?.stop() }
            audioCapture = null
            runCatching { virtualDisplay?.release() }
            runCatching { projection?.stop() }
            cleanupOutput(delete = true)
            cleanupTemps()
            recording = false
            RecorderBus.set(false)
            FloatService.showAfterRecord(this)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
