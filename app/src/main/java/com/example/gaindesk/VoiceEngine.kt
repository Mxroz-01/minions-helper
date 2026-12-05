 package com.example.gaindesk

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Mic -> gain -> pitch shift -> robot/echo -> limiter -> speaker/headphones. */
class VoiceEngine {
    @Volatile var gain = 1f
        set(v) { field = v; onChange?.invoke() }
    @Volatile var semitones = 0f
        set(v) { field = v; onChange?.invoke() }
    @Volatile var robot = false
        set(v) { field = v; onChange?.invoke() }
    @Volatile var echo = false
        set(v) { field = v; onChange?.invoke() }
    @Volatile var muted = false
        set(v) { field = v; onChange?.invoke() }
    @Volatile var limiter = true
        set(v) { field = v; onChange?.invoke() }
    @Volatile var play = false
    @Volatile var hook = true
        set(v) { field = v; onChange?.invoke() }
    var onChange: (() -> Unit)? = null
    @Volatile var level = 0f
    @Volatile private var clipUntil = 0L
    @Volatile private var running = false
    private var thread: Thread? = null

    val isRunning get() = running
    fun clipRecently() = System.currentTimeMillis() < clipUntil

    fun start() {
        if (running) return
        running = true
        thread = Thread { loop() }.also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(800)
        thread = null
        level = 0f
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        val sr = 44100
        val frame = 512
        val inMin = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val outMin = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, sr,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            max(inMin, frame * 4)
        )
        val trackBuilder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(max(outMin, frame * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)

        // Low-latency performance mode is available from Android 8.0 (API 26).
        // Keep the default mode on Android 7.x (API 24-25).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = trackBuilder.build()

        // pitch shifter state: two crossfading delay taps
        val bufLen = 8192
        val w = 1800
        val ring = FloatArray(bufLen)
        var wp = 0
        var phase = 0f
        // echo state
        val echoLen = (0.28f * sr).toInt()
        val echoBuf = FloatArray(echoLen)
        var ep = 0
        // robot ring-mod state
        var osc = 0.0

        val inBuf = ShortArray(frame)
        val out = ShortArray(frame)

        rec.startRecording()
        track.play()

        while (running) {
            val n = rec.read(inBuf, 0, frame)
            if (n <= 0) continue
            val g = if (muted) 0f else gain
            val st = semitones
            val shifting = abs(st) >= 0.05f
            val rate = 2f.pow(st / 12f)
            val doRobot = robot
            val doEcho = echo
            val doLimit = limiter
            var sum = 0.0
            var pk = 0f

            for (i in 0 until n) {
                val x = inBuf[i] / 32768f * g
                val ax = abs(x)
                if (ax > pk) pk = ax
                sum += (x * x).toDouble()

                ring[wp] = x
                var y = x
                if (shifting) {
                    phase += (1f - rate) / w
                    phase -= floor(phase)
                    var acc = 0f
                    for (k in 0..1) {
                        val p = (phase + k * 0.5f) % 1f
                        var rp = wp - (p * w + 1f)
                        if (rp < 0f) rp += bufLen
                        val i0 = rp.toInt()
                        val f = rp - i0
                        val s = ring[i0 % bufLen] * (1f - f) + ring[(i0 + 1) % bufLen] * f
                        val win = sin(PI.toFloat() * p)
                        acc += s * win * win
                    }
                    y = acc
                }
                wp = (wp + 1) % bufLen

                var o = y
                if (doRobot) {
                    o = y * 0.15f + y * sin(osc).toFloat() * 1.6f
                    osc += 2.0 * PI * 70.0 / sr
                    if (osc > 2.0 * PI) osc -= 2.0 * PI
                }
                if (doEcho) {
                    val d = echoBuf[ep]
                    echoBuf[ep] = y + d * 0.35f
                    ep = (ep + 1) % echoLen
                    o += d * 0.55f
                }
                if (doLimit) {
                    val a = abs(o)
                    if (a > 0.8f) o = (if (o < 0) -1f else 1f) * (0.8f + 0.2f * tanh((a - 0.8f) / 0.2f))
                }
                out[i] = (o.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }

            level = sqrt(sum / n).toFloat()
            if (pk >= 0.99f) clipUntil = System.currentTimeMillis() + 1200
            track.setVolume(if (play) 1f else 0f)
            track.write(out, 0, n)
        }

        rec.stop(); rec.release()
        track.stop(); track.release()
    }
}
