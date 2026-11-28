package com.wuding.studio.rec

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.os.Build
import java.io.File
import kotlin.math.max

/**
 * 只录「系统正在播放的声音」，不碰麦克风、不收环境声。
 *
 * 原理：MediaProjection 授权的 AudioPlaybackCapture + AudioRecord 取 PCM，
 * 再用 MediaCodec 编 AAC，MediaMuxer 写一个只有音轨的 mp4。
 * RecorderService 会把这条音轨和无声视频合并成最终文件。
 */
@SuppressLint("MissingPermission")
class PlaybackAudioRecorder(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val output: File
) {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2
        private const val BIT_RATE = 128_000
        private const val TAG = "MuceAudioCap"
    }

    private var record: AudioRecord? = null
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var feedThread: Thread? = null
    private var drainThread: Thread? = null

    @Volatile private var running = false
    @Volatile private var muxStarted = false
    private var muxTrack = -1
    private var totalSamples = 0L
    private var failed = false

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        output.parentFile?.mkdirs()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()

        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .addMatchingUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .build()

        val min = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = max(min * 2, 8192)

        val rec = runCatching {
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize)
                .build()
        }.getOrNull()

        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec?.release() }
            return false
        }

        val mediaFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }

        val codec = runCatching {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        }.getOrNull()
        if (codec == null) {
            runCatching { rec.release() }
            return false
        }

        return runCatching {
            codec.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val mux = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            codec.start()
            rec.startRecording()
            record = rec
            encoder = codec
            muxer = mux
            running = true
            drainThread = Thread({ drainLoop() }, "muce-aac-drain").apply { start() }
            feedThread = Thread({ feedLoop() }, "muce-aac-feed").apply { start() }
            true
        }.getOrElse {
            failed = true
            runCatching { rec.release() }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { muxer?.release() }
            muxer = null
            false
        }
    }

    private fun feedLoop() {
        val rec = record ?: return
        val codec = encoder ?: return
        val data = ByteArray(4096)
        try {
            while (running) {
                val n = runCatching {
                    rec.read(data, 0, data.size, AudioRecord.READ_BLOCKING)
                }.getOrDefault(-1)
                if (n <= 0) {
                    if (!running) break
                    Thread.sleep(2)
                    continue
                }
                var offset = 0
                while (offset < n && running) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx < 0) {
                        Thread.sleep(2)
                        continue
                    }
                    val ib = codec.getInputBuffer(idx) ?: break
                    ib.clear()
                    val chunk = minOf(n - offset, ib.capacity())
                    ib.put(data, offset, chunk)
                    val pts = totalSamples * 1_000_000L / SAMPLE_RATE
                    codec.queueInputBuffer(idx, 0, chunk, pts, 0)
                    offset += chunk
                    totalSamples += chunk / 2 / CHANNELS
                }
            }
        } catch (_: Throwable) {
            failed = true
        } finally {
            queueEos(codec, totalSamples)
        }
    }

    private fun queueEos(codec: MediaCodec, samples: Long) {
        repeat(20) {
            runCatching {
                val idx = codec.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    codec.queueInputBuffer(
                        idx, 0, 0, samples * 1_000_000L / SAMPLE_RATE,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    return
                }
            }.onFailure { return }
            Thread.sleep(2)
        }
    }

    private fun drainLoop() {
        val codec = encoder ?: return
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val mux = muxer ?: continue
                        if (!muxStarted) {
                            muxTrack = mux.addTrack(codec.outputFormat)
                            mux.start()
                            muxStarted = true
                        }
                    }
                    idx >= 0 -> {
                        if (info.size > 0 && muxStarted) {
                            val ob = codec.getOutputBuffer(idx)
                            if (ob != null) {
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                muxer?.writeSampleData(muxTrack, ob, info)
                            }
                        }
                        codec.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } catch (_: Throwable) {
            failed = true
        }
    }

    /** 返回 true 表示音频轨写成功了 */
    fun stop(): Boolean {
        running = false
        runCatching { record?.stop() }
        feedThread?.join(1500)
        feedThread = null
        drainThread?.join(2500)
        drainThread = null

        val started = muxStarted
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { if (started) muxer?.stop() }
        runCatching { muxer?.release() }
        muxer = null
        runCatching { record?.release() }
        record = null

        return started && !failed && output.exists() && output.length() > 0
    }
}
