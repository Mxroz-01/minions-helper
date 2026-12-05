package com.example.gaindesk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.log10

object Shared { val eng = VoiceEngine(); @Volatile var hookReady = false }

/** Floating mic bubble (like a game bar). Tap it to open the control panel over any app. */
class OverlayService : Service() {
    companion object {
        @Volatile var running = false
        const val CH = "zoro_mic"
        const val STOP = "com.example.gaindesk.STOP"
    }

    private val eng = Shared.eng
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private lateinit var panel: LinearLayout
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var startBtn: Button
    private lateinit var muteBtn: Button
    private lateinit var gainText: TextView
    private lateinit var level: ProgressBar
    private var panelShown = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun type() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun lp(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, type(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CH, "Zoro's mic overlay", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setContentTitle("Zoro's mic overlay is running")
            .setContentText("Tap the bubble to adjust your mic")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(Notification.Action.Builder(null, "Close overlay", stopPi).build())
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)

        running = true
        buildBubble()
        buildPanel()
        ui.post(tick)
    }

    private fun buildBubble() {
        bubble = TextView(this).apply {
            text = "MIC"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#FF6B7F")) }
        }
        bubbleLp = lp(dp(52), dp(52)).apply { x = dp(12); y = dp(180) }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        bubble.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = bubbleLp.x; sy = bubbleLp.y; tx = e.rawX; ty = e.rawY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) { bubbleLp.x = sx + dx; bubbleLp.y = sy + dy; wm.updateViewLayout(bubble, bubbleLp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) togglePanel()
            }
            true
        }
        wm.addView(bubble, bubbleLp)
    }

    private fun buildPanel() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.parseColor("#F00E1420")) }
        }
        fun tv(t: String, sp: Float = 14f, c: Int = Color.WHITE) =
            TextView(this).apply { text = t; textSize = sp; setTextColor(c) }

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("Zoro's mic", 16f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Button(this).apply { text = "Close overlay"; isAllCaps = false; textSize = 11f; setOnClickListener { stopSelf() } })
        panel.addView(head)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn = Button(this).apply {
            text = if (eng.isRunning) "Stop mic" else "Start mic"; isAllCaps = false
            setOnClickListener {
                if (eng.isRunning) eng.stop() else eng.start()
                text = if (eng.isRunning) "Stop mic" else "Start mic"
            }
        }
        muteBtn = Button(this).apply {
            text = if (eng.muted) "Unmute" else "Mute"; isAllCaps = false
            setOnClickListener { eng.muted = !eng.muted; text = if (eng.muted) "Unmute" else "Mute" }
        }
        row.addView(startBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(muteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(row)

        panel.addView(Button(this).apply {
            isAllCaps = false
            text = if (eng.hook) "Voice changer: ON" else "Voice changer: OFF"
            setOnClickListener { eng.hook = !eng.hook; text = if (eng.hook) "Voice changer: ON" else "Voice changer: OFF" }
        })

        val p0 = (eng.gain * 100).toInt()
        gainText = tv("Gain $p0%")
        panel.addView(gainText)
        panel.addView(SeekBar(this).apply {
            max = 400; progress = p0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    eng.gain = p / 100f
                    val db = if (p == 0) "silent" else "%.1f dB".format(20 * log10(p / 100f))
                    gainText.text = "Gain $p%  ($db)"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        panel.addView(level, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10)))

        val presets = listOf(
            Preset("Normal", 0f), Preset("Deep", -5f), Preset("Giant", -9f),
            Preset("Child", 4f), Preset("Chipmunk", 8f), Preset("Robot", 0f, robot = true), Preset("Echo", 0f, echo = true)
        )
        val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presets.forEach { p ->
            pr.addView(Button(this).apply {
                text = p.name; isAllCaps = false; textSize = 12f
                setOnClickListener { eng.semitones = p.semis; eng.robot = p.robot; eng.echo = p.echo }
            })
        }
        panel.addView(HorizontalScrollView(this).apply { addView(pr) })

        panelLp = lp(dp(290), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun togglePanel() {
        if (panelShown) { wm.removeView(panel); panelShown = false; return }
        panelLp.x = bubbleLp.x + dp(60)
        panelLp.y = bubbleLp.y
        startBtn.text = if (eng.isRunning) "Stop mic" else "Start mic"
        wm.addView(panel, panelLp)
        panelShown = true
    }

    private val tick = object : Runnable {
        override fun run() {
            if (panelShown) {
                val l = eng.level
                val db = if (l > 1e-5f) 20f * log10(l) else -100f
                level.progress = (((db + 60f) / 60f) * 100f).coerceIn(0f, 100f).toInt()
            }
            bubble.background.let { (it as GradientDrawable).setColor(
                Color.parseColor(if (eng.muted) "#8C9AB5" else if (eng.isRunning) "#3DDC84" else "#FF6B7F")) }
            ui.postDelayed(this, 80)
        }
    }

    override fun onDestroy() {
        running = false
        ui.removeCallbacks(tick)
        if (eng.isRunning) eng.stop()
        if (panelShown) wm.removeView(panel)
        wm.removeView(bubble)
        super.onDestroy()
    }
}
