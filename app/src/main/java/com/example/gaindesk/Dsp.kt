package com.example.gaindesk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** Per-sample voice effect chain: pitch shift -> robot/echo -> limiter. One instance per audio stream. */
class Dsp(private val sr: Int) {
    private val w = (0.041f * sr).toInt().coerceAtLeast(256)
    private val bufLen = w * 4
    private val ring = FloatArray(bufLen)
    private var wp = 0
    private var phase = 0f
    private val echoBuf = FloatArray((0.28f * sr).toInt().coerceAtLeast(1))
    private var ep = 0
    private var osc = 0.0

    fun process(x: Float, st: Float, robot: Boolean, echo: Boolean, limit: Boolean): Float {
        ring[wp] = x
        var y = x
        if (abs(st) >= 0.05f) {
            val rate = 2f.pow(st / 12f)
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
        if (robot) {
            o = y * 0.15f + y * sin(osc).toFloat() * 1.6f
            osc += 2.0 * PI * 70.0 / sr
            if (osc > 2.0 * PI) osc -= 2.0 * PI
        }
        if (echo) {
            val d = echoBuf[ep]
            echoBuf[ep] = y + d * 0.35f
            ep = (ep + 1) % echoBuf.size
            o += d * 0.55f
        }
        if (limit) {
            val a = abs(o)
            if (a > 0.8f) o = (if (o < 0) -1f else 1f) * (0.8f + 0.2f * tanh((a - 0.8f) / 0.2f))
        }
        return o
    }
}
