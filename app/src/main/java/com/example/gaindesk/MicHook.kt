package com.example.gaindesk

import android.media.AudioFormat
import android.media.AudioRecord
import android.os.SystemClock
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.WeakHashMap

class Snap(
    val enabled: Boolean, val gain: Float, val semis: Float,
    val robot: Boolean, val echo: Boolean, val limiter: Boolean, val muted: Boolean
)

/** LSPosed entry: runs inside each app you tick in the module scope and rewrites what AudioRecord.read() returns. */
class MicHook : IXposedHookLoadPackage {
    companion object {
        const val SELF = "com.example.gaindesk"
        @Volatile private var hooked = false
        private var xp: XSharedPreferences? = null
        @Volatile private var last = 0L
        @Volatile private var snap = Snap(true, 1f, 0f, false, false, true, false)
        private val states = WeakHashMap<AudioRecord, Dsp>()

        @Synchronized private fun cfg(): Snap {
            val now = SystemClock.uptimeMillis()
            if (now - last > 400) {
                last = now
                val p = xp ?: XSharedPreferences(SELF, "cfg").also { xp = it }
                p.reload()
                snap = Snap(
                    p.getBoolean("enabled", true), p.getFloat("gain", 1f), p.getFloat("semis", 0f),
                    p.getBoolean("robot", false), p.getBoolean("echo", false),
                    p.getBoolean("limiter", true), p.getBoolean("muted", false)
                )
            }
            return snap
        }

        private fun toS(y: Float): Short = (y.coerceIn(-1f, 1f) * 32767f).toInt().toShort()

        private fun process(p: XC_MethodHook.MethodHookParam) {
            val n = p.result as? Int ?: return
            if (n <= 0) return
            val rec = p.thisObject as? AudioRecord ?: return
            val c = cfg()
            if (!c.enabled) return
            val dsp = synchronized(states) { states.getOrPut(rec) { Dsp(rec.sampleRate.coerceAtLeast(8000)) } }
            val ch = rec.channelCount.coerceAtLeast(1)
            val g = if (c.muted) 0f else c.gain

            when (val a = p.args[0]) {
                is ShortArray -> {
                    val off = p.args[1] as Int
                    var i = 0
                    while (i + ch <= n) {
                        val s = toS(dsp.process(a[off + i] / 32768f * g, c.semis, c.robot, c.echo, c.limiter))
                        for (k in 0 until ch) a[off + i + k] = s
                        i += ch
                    }
                }
                is FloatArray -> {
                    val off = p.args[1] as Int
                    var i = 0
                    while (i + ch <= n) {
                        val y = dsp.process(a[off + i] * g, c.semis, c.robot, c.echo, c.limiter).coerceIn(-1f, 1f)
                        for (k in 0 until ch) a[off + i + k] = y
                        i += ch
                    }
                }
                is ByteArray -> {
                    if (rec.audioFormat != AudioFormat.ENCODING_PCM_16BIT) return
                    val off = p.args[1] as Int
                    val fb = 2 * ch
                    var i = 0
                    while (i + fb <= n) {
                        val lo = a[off + i].toInt() and 0xFF
                        val hi = a[off + i + 1].toInt()
                        val x = ((hi shl 8) or lo).toShort() / 32768f
                        val s = toS(dsp.process(x * g, c.semis, c.robot, c.echo, c.limiter)).toInt()
                        for (k in 0 until ch) {
                            a[off + i + 2 * k] = (s and 0xFF).toByte()
                            a[off + i + 2 * k + 1] = (s shr 8).toByte()
                        }
                        i += fb
                    }
                }
                is ByteBuffer -> {
                    if (rec.audioFormat != AudioFormat.ENCODING_PCM_16BIT) return
                    val b = a.duplicate().order(ByteOrder.nativeOrder())
                    val fb = 2 * ch
                    var i = 0
                    while (i + fb <= n) {
                        val x = b.getShort(i) / 32768f
                        val s = toS(dsp.process(x * g, c.semis, c.robot, c.echo, c.limiter))
                        for (k in 0 until ch) b.putShort(i + 2 * k, s)
                        i += fb
                    }
                }
            }
        }
    }

    override fun handleLoadPackage(lp: XC_LoadPackage.LoadPackageParam) {
        if (lp.packageName == SELF || hooked) return
        hooked = true
        XposedBridge.hookAllMethods(AudioRecord::class.java, "read", object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                try { process(p) } catch (t: Throwable) { XposedBridge.log(t) }
            }
        })
        XposedBridge.log("ZorosMic: mic hook active in ${lp.packageName}")
    }
}
