package com.example.gaindesk

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper

/** Mirrors the engine settings into a world-readable prefs file that the LSPosed hook reads in other apps. */
class App : Application() {
    @SuppressLint("WorldReadableFiles")
    override fun onCreate() {
        super.onCreate()
        val e = Shared.eng
        val sp = try {
            @Suppress("DEPRECATION")
            getSharedPreferences("cfg", Context.MODE_WORLD_READABLE).also { Shared.hookReady = true }
        } catch (x: SecurityException) {
            Shared.hookReady = false   // thrown when the module is not enabled in LSPosed
            getSharedPreferences("cfg", Context.MODE_PRIVATE)
        }
        val h = Handler(Looper.getMainLooper())
        val flush = Runnable {
            sp.edit()
                .putBoolean("enabled", e.hook).putFloat("gain", e.gain).putFloat("semis", e.semitones)
                .putBoolean("robot", e.robot).putBoolean("echo", e.echo)
                .putBoolean("limiter", e.limiter).putBoolean("muted", e.muted)
                .apply()
        }
        e.onChange = { h.removeCallbacks(flush); h.postDelayed(flush, 80) }
        flush.run()
    }
}
