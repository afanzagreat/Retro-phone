package com.retro.clock

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * The ringing screen. For an alarm: a random hard puzzle, no snooze, no way back out,
 * and the volume buttons do nothing. For a timer: one STOP button.
 */
class RingActivity : Activity() {

    private lateinit var tubes: NixieDisplay
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    private val tick = object : Runnable {
        override fun run() {
            val cal = Calendar.getInstance()
            val h = cal.get(Calendar.HOUR_OF_DAY).let { if (Alarms.use24h(this@RingActivity)) it else ((it + 11) % 12) + 1 }
            tubes.show("%02d%02d".format(h, cal.get(Calendar.MINUTE)), cal.get(Calendar.SECOND) % 2 == 0)
            if (!done && !RingService.ringing) finish()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Sfx.init(this)

        val timer = intent.getBooleanExtra("timer", false) || RingService.isTimer
        val root = BlackSteel(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dpi(18), dpi(34), dpi(18), dpi(24))
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        tubes = NixieDisplay(this)
        col.addView(tubes, LinearLayout.LayoutParams(-1, dpi(130)))

        if (timer) {
            col.addView(Label(this, "TIME'S UP", 26f), LinearLayout.LayoutParams(-1, dpi(80)))
            col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            col.addView(SteelButton(this, "STOP", accent = true) { finishRinging() }, LinearLayout.LayoutParams(-1, dpi(84)))
        } else {
            val level = Alarms.get(this, RingService.currentId)?.level ?: 1
            val puzzle: Puzzle = when (Random.nextInt(4)) {
                0 -> MathPuzzle(this, level)
                1 -> MemoryPuzzle(this, level)
                2 -> SlidePuzzle(this, level)
                else -> DialCodePuzzle(this, level)
            }
            col.addView(Label(this, "WAKE UP  ·  ${puzzle.title}", 15f), LinearLayout.LayoutParams(-1, dpi(44)).apply { topMargin = dpi(8) })
            col.addView(Label(this, "no snooze · solve it to stop the alarm", 10f, dim = true), LinearLayout.LayoutParams(-1, dpi(22)))
            puzzle.onSolved = { finishRinging() }
            col.addView(puzzle, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dpi(10) })
            col.addView(EmergencyHold(this) { finishRinging() }, LinearLayout.LayoutParams(-1, dpi(44)).apply { topMargin = dpi(12) })
        }
        setContentView(root)
    }

    private fun finishRinging() {
        if (done) return
        done = true
        RingService.stop(this)
        val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..11 -> "GOOD MORNING"
            in 12..17 -> "GOOD AFTERNOON"
            else -> "GOOD EVENING"
        }
        val root = BlackSteel(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dpi(18), dpi(18), dpi(18), dpi(18))
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        tubes = NixieDisplay(this)
        col.addView(tubes, LinearLayout.LayoutParams(-1, dpi(150)))
        if (!RingService.isTimer) {
            col.addView(GlowText(this, 26f).apply { text = greeting }, LinearLayout.LayoutParams(-1, dpi(70)))
            col.addView(Label(this, SimpleDateFormat("EEEE  d MMMM", Locale.US).format(Date()).uppercase(), 14f), LinearLayout.LayoutParams(-1, dpi(40)))
        }
        setContentView(root)
        handler.postDelayed({ finish() }, if (RingService.isTimer) 300 else 2600)
    }

    override fun onStart() {
        super.onStart()
        handler.post(tick)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        super.onStop()
    }

    // The volume buttons can't silence it.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (!done && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE)) return true
        return super.onKeyDown(keyCode, event)
    }

    // And Back can't skip the puzzle.
    @Deprecated("Back is disabled while ringing")
    override fun onBackPressed() {
        if (done) super.onBackPressed()
    }

    /** Etched text on the steel. */
    class Label(c: Context, private val text: String, sizeSp: Float, private val dim: Boolean = false) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Look.brand(c); textAlign = Paint.Align.CENTER
            textSize = sizeSp * c.resources.displayMetrics.scaledDensity
        }
        private val base = p.textSize
        override fun onDraw(canvas: Canvas) {
            p.fit(text, width * 0.95f, base)
            canvas.etched(text, width / 2f, height / 2f + p.textSize * 0.36f, p, if (dim) Look.LABEL_DIM else Look.LABEL)
        }
    }
}
