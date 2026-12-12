package com.online4tech.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.nio.ByteOrder

data class RecState(val running: Boolean = false, val message: String = "")

/**
 * Records the phone screen (the in-app player with OSD overlay) as H.264 MP4 with AAC audio:
 * the player's playback audio (AudioPlaybackCapture, Android 10+) optionally mixed with the microphone.
 */
class ScreenRecorder(
    private val proj: MediaProjection,
    file: File,
    w0: Int, h0: Int,
    private val dpi: Int,
    private val useMic: Boolean,
    onProjectionStopped: () -> Unit
) {
    private val rate = 44100
    private val w: Int
    private val h: Int
    private val vCodec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private var aCodec: MediaCodec? = null
    private var playback: AudioRecord? = null
    private var mic: AudioRecord? = null
    private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var vd: VirtualDisplay? = null
    private val lock = Object()
    @Volatile private var running = true
    @Volatile private var muxStarted = false
    private var vTrack = -1
    private var aTrack = -1
    private var wantAudio = false
    private val baseUs = System.nanoTime() / 1000
    private var vThread: Thread? = null
    private var aThread: Thread? = null

    init {
        val scale = minOf(1f, 1920f / maxOf(w0, h0))
        w = (w0 * scale).toInt() and 1.inv()
        h = (h0 * scale).toInt() and 1.inv()

        val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 14_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // keep a constant frame rate even when the screen is static (menus)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 33_000L)
        }
        vCodec.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = vCodec.createInputSurface()
        vCodec.start()

        if (Build.VERSION.SDK_INT >= 29) {
            wantAudio = runCatching { setupAudio() }.getOrDefault(false)
        }

        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { onProjectionStopped() }
        }, Handler(Looper.getMainLooper()))
        vd = proj.createVirtualDisplay(
            "o4t-rec", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null
        )

        vThread = Thread { videoLoop() }.also { it.start() }
        if (wantAudio) aThread = Thread { audioLoop() }.also { it.start() }
    }

    private fun setupAudio(): Boolean {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(proj)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val pb = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(cfg)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(maxOf(min, 16384) * 2)
            .build()
        if (pb.state != AudioRecord.STATE_INITIALIZED) { pb.release(); return false }
        playback = pb
        if (useMic) {
            val mm = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            mic = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(mm, 8192) * 2)
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }
        val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        c.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        aCodec = c
        return true
    }

    private fun tryStart() {
        if (!muxStarted && vTrack >= 0 && (!wantAudio || aTrack >= 0)) {
            muxer.start(); muxStarted = true
        }
    }

    private fun videoLoop() {
        val info = MediaCodec.BufferInfo()
        var last = -1L
        var eos = false
        while (!eos) {
            val i = vCodec.dequeueOutputBuffer(info, 20_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) {
                    vTrack = muxer.addTrack(vCodec.outputFormat); tryStart()
                }
                i >= 0 -> {
                    val buf = vCodec.getOutputBuffer(i)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0) {
                        while (!muxStarted && running) Thread.sleep(5)
                        if (muxStarted) {
                            var pts = maxOf(0L, info.presentationTimeUs - baseUs)
                            if (pts <= last) pts = last + 1
                            last = pts
                            info.presentationTimeUs = pts
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            synchronized(lock) { muxer.writeSampleData(vTrack, buf, info) }
                        }
                    }
                    vCodec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                }
            }
        }
    }

    private fun audioLoop() {
        val codec = aCodec!!
        val pb = playback!!
        val m = mic
        val info = MediaCodec.BufferInfo()
        val sb = ShortArray(2048)
        val mb = ShortArray(1024)
        var frames = 0L
        var startUs = -1L
        var sentEos = false
        var eos = false
        var last = -1L
        pb.startRecording(); m?.startRecording()
        try {
            while (!eos) {
                if (!sentEos) {
                    val n = pb.read(sb, 0, sb.size)
                    if (n > 0) {
                        if (startUs < 0) startUs = System.nanoTime() / 1000 - baseUs
                        if (m != null) {
                            val got = m.read(mb, 0, n / 2)
                            for (k in 0 until got) {
                                sb[2 * k] = (sb[2 * k] + mb[k]).coerceIn(-32768, 32767).toShort()
                                sb[2 * k + 1] = (sb[2 * k + 1] + mb[k]).coerceIn(-32768, 32767).toShort()
                            }
                        }
                        val idx = codec.dequeueInputBuffer(10_000)
                        if (idx >= 0) {
                            val ib = codec.getInputBuffer(idx)!!
                            ib.clear()
                            ib.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(sb, 0, n)
                            val pts = startUs + frames * 1_000_000L / rate
                            frames += n / 2
                            codec.queueInputBuffer(idx, 0, n * 2, pts, 0)
                        }
                    }
                    if (!running) {
                        val idx = codec.dequeueInputBuffer(100_000)
                        if (idx >= 0) {
                            codec.queueInputBuffer(idx, 0, 0, maxOf(startUs, 0L) + frames * 1_000_000L / rate,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEos = true
                        }
                    }
                }
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, if (sentEos) 10_000 else 0)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized(lock) { aTrack = muxer.addTrack(codec.outputFormat); tryStart() }
                    } else if (o >= 0) {
                        val buf = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxStarted) {
                            var pts = maxOf(0L, info.presentationTimeUs)
                            if (pts <= last) pts = last + 1
                            last = pts
                            info.presentationTimeUs = pts
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            synchronized(lock) { muxer.writeSampleData(aTrack, buf, info) }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { eos = true; break }
                    }
                }
            }
        } finally {
            runCatching { pb.stop(); pb.release() }
            runCatching { m?.stop(); m?.release() }
        }
    }

    fun stop() {
        running = false
        runCatching { vCodec.signalEndOfInputStream() }
        runCatching { vThread?.join(5000) }
        runCatching { aThread?.join(5000) }
        runCatching { vd?.release() }
        runCatching { proj.stop() }
        runCatching { vCodec.stop(); vCodec.release() }
        runCatching { aCodec?.stop(); aCodec?.release() }
        runCatching { if (muxStarted) muxer.stop() }
        runCatching { muxer.release() }
    }
}

class RecorderService : Service() {
    companion object {
        const val ACTION_STOP = "com.online4tech.remote.STOP_REC"
        val state = MutableStateFlow(RecState())
    }

    private var rec: ScreenRecorder? = null
    private var file: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == ACTION_STOP) { finishRec(); return START_NOT_STICKY }
        if (rec != null) return START_NOT_STICKY
        startFg()
        @Suppress("DEPRECATION")
        val data = i?.getParcelableExtra<Intent>("data")
        if (i == null || data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mgr.getMediaProjection(i.getIntExtra("code", 0), data)
            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
            val f = File(dir, "O4T_screen_${System.currentTimeMillis()}.mp4")
            file = f
            rec = ScreenRecorder(
                proj, f, i.getIntExtra("w", 1920), i.getIntExtra("h", 1080), i.getIntExtra("dpi", 320),
                i.getBooleanExtra("mic", false)
            ) { finishRec() }
            state.value = RecState(true, "")
        } catch (e: Exception) {
            state.value = RecState(false, "فشل بدء التسجيل: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecorderService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "rec")
            .setContentTitle("Online4Tech — بيسجّل الشاشة")
            .setContentText("اضغط إيقاف لإنهاء التسجيل")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "إيقاف", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(7, n)
    }

    @Synchronized
    private fun finishRec() {
        val r = rec ?: run { stopSelf(); return }
        rec = null
        Thread {
            r.stop()
            val msg = file?.let { "اتحفظ: " + publish(it) } ?: ""
            state.value = RecState(false, msg)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }.start()
    }

    private fun publish(f: File): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val ok = runCatching {
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, f.name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Online4Tech")
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)!!
                contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
                f.delete()
            }.isSuccess
            if (ok) return "Movies/Online4Tech/${f.name}"
        }
        return f.absolutePath
    }

    override fun onDestroy() {
        rec?.let { r -> rec = null; Thread { r.stop() }.start() }
        super.onDestroy()
    }
}
