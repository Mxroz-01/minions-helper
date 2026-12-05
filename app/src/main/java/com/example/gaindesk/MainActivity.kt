package com.example.gaindesk

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.log10

class Preset(val name: String, val semis: Float, val robot: Boolean = false, val echo: Boolean = false)

class MainActivity : Activity() {
    private val eng = Shared.eng
    private val ui = Handler(Looper.getMainLooper())
    private val muted = Color.parseColor("#8C9AB5")
    private val accent = Color.parseColor("#FF6B7F")

    private lateinit var startBtn: Button
    private lateinit var muteBtn: Button
    private lateinit var overlayBtn: Button
    private lateinit var gainText: TextView
    private lateinit var levelText: TextView
    private lateinit var clipText: TextView
    private lateinit var pitchText: TextView
    private lateinit var level: ProgressBar
    private lateinit var pitchBar: SeekBar

    private val presets = listOf(
        Preset("Normal", 0f), Preset("Deep", -5f), Preset("Giant", -9f),
        Preset("Child", 4f), Preset("Chipmunk", 8f), Preset("Robot", 0f, robot = true),
        Preset("Echo", 0f, echo = true)
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String, sp: Float = 15f, c: Int = Color.WHITE) =
        TextView(this).apply { text = t; textSize = sp; setTextColor(c); setPadding(0, dp(10), 0, dp(4)) }

    private fun SeekBar.onChange(f: (Int) -> Unit) {
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = f(p)
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(Color.parseColor("#0E1420"))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(label("Gain desk", 28f))
        root.addView(label("Boost or cut your mic, then change your voice live.", 14f, muted))

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn = Button(this).apply { text = "Start microphone"; setOnClickListener { onStartTapped() } }
        muteBtn = Button(this).apply {
            text = "Mute"
            setOnClickListener {
                eng.muted = !eng.muted
                text = if (eng.muted) "Unmute" else "Mute"
            }
        }
        top.addView(startBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(muteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top)
        overlayBtn = Button(this).apply { isAllCaps = false; setOnClickListener { onOverlayTapped() } }
        root.addView(overlayBtn)

        // gain
        gainText = label("Gain 100%  (0.0 dB)", 22f)
        root.addView(gainText)
        root.addView(SeekBar(this).apply {
            max = 400; progress = 100
            onChange { p ->
                eng.gain = p / 100f
                val db = if (p == 0) "silent" else "%.1f dB".format(20 * log10(p / 100f))
                gainText.text = "Gain $p%  ($db)"
            }
        })

        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        root.addView(level, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(14)))
        levelText = label("Input -inf dB", 13f, muted)
        clipText = label("Level ok", 13f, muted)
        root.addView(levelText); root.addView(clipText)

        // voice presets
        root.addView(label("Voice", 18f))
        presets.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { p ->
                row.addView(Button(this).apply {
                    text = p.name; isAllCaps = false
                    setOnClickListener {
                        eng.semitones = p.semis; eng.robot = p.robot; eng.echo = p.echo
                        pitchBar.progress = ((p.semis * 2) + 24).toInt()
                        eng.robot = p.robot; eng.echo = p.echo
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            root.addView(row)
        }
        pitchText = label("Pitch 0 semitones", 15f)
        root.addView(pitchText)
        pitchBar = SeekBar(this).apply {
            max = 48; progress = 24
            onChange { p ->
                val s = (p - 24) / 2f
                eng.semitones = s
                pitchText.text = "Pitch %+.1f semitones".format(s)
            }
        }
        root.addView(pitchBar)

        // options
        root.addView(label("Output", 18f))
        root.addView(CheckBox(this).apply {
            text = "Play processed voice (use headphones)"
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, on -> eng.play = on }
        })
        root.addView(CheckBox(this).apply {
            text = "Limiter (stops distortion at high gain)"
            setTextColor(Color.WHITE); isChecked = true
            setOnCheckedChangeListener { _, on -> eng.limiter = on }
        })
        root.addView(CheckBox(this).apply {
            text = "Apply voice changer to other apps (LSPosed)"
            setTextColor(Color.WHITE); isChecked = true
            setOnCheckedChangeListener { _, on -> eng.hook = on }
        })
        root.addView(label(
            if (Shared.hookReady) "LSPosed module: active. In LSPosed, tick Discord / your game in this module's scope, then force-stop and reopen them."
            else "LSPosed module: NOT active. Enable Zoro's mic in LSPosed, then reopen this app.",
            12f, if (Shared.hookReady) Color.parseColor("#3DDC84") else Color.parseColor("#FF4D4D")
        ))
        root.addView(label(
            "\"Start microphone\" only lets you hear yourself. The voice changer for other apps works through the LSPosed hook, whether or not it is running.",
            12f, muted
        ))

        ui.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val l = eng.level
            val db = if (l > 1e-5f) 20f * log10(l) else -100f
            level.progress = (((db + 60f) / 60f) * 100f).coerceIn(0f, 100f).toInt()
            levelText.text = if (db > -99f) "Input %.0f dB".format(db) else "Input -inf dB"
            val hot = eng.clipRecently()
            clipText.text = if (hot) "Clipping, lower the gain" else "Level ok"
            clipText.setTextColor(if (hot) Color.parseColor("#FF4D4D") else muted)
            ui.postDelayed(this, 50)
        }
    }

    private fun onStartTapped() {
        if (eng.isRunning) { stopAudio(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startAudio()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    private fun onOverlayTapped() {
        if (OverlayService.running) { stopService(Intent(this, OverlayService::class.java)); refreshButtons(); return }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then tap again.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val perms = if (Build.VERSION.SDK_INT >= 33)
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
            requestPermissions(perms, 2)
            return
        }
        launchOverlay()
    }

    private fun launchOverlay() {
        val serviceIntent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        overlayBtn.postDelayed({ refreshButtons() }, 300)
        Toast.makeText(this, "Overlay started. Open your game and tap the MIC bubble.", Toast.LENGTH_LONG).show()
    }

    private fun refreshButtons() {
        overlayBtn.text = if (OverlayService.running) "Stop floating overlay" else "Start floating overlay"
        startBtn.text = if (eng.isRunning) "Stop microphone" else "Start microphone"
    }

    override fun onResume() { super.onResume(); refreshButtons() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == 2) {
            if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) launchOverlay()
            else Toast.makeText(this, "Microphone permission is needed.", Toast.LENGTH_LONG).show()
            return
        }
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) startAudio()
        else Toast.makeText(this, "Microphone permission is needed. Allow it in Settings > Apps > Gain Desk.", Toast.LENGTH_LONG).show()
    }

    private fun startAudio() { eng.start(); startBtn.text = "Stop microphone" }
    private fun stopAudio() { eng.stop(); startBtn.text = "Start microphone" }

    // Android silences the mic for apps in the background, so stop cleanly.
    override fun onStop() { super.onStop(); if (eng.isRunning && !OverlayService.running) stopAudio() }
    override fun onDestroy() { ui.removeCallbacks(tick); if (eng.isRunning && !OverlayService.running) eng.stop(); super.onDestroy() }
}
