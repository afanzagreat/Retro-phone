package com.retro.clock

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: BlackSteel
    private lateinit var tubes: NixieDisplay
    private lateinit var hourglass: HourglassView
    private lateinit var subline: EtchLine
    private lateinit var content: FrameLayout
    private lateinit var extra: FrameLayout
    private lateinit var setupBox: FrameLayout
    private lateinit var knob: SelectorKnob
    private var mode = CLOCK
    private val handler = Handler(Looper.getMainLooper())
    private var editor: View? = null
    private var editing: Alarm? = null
    private var editTubes: NixieDisplay? = null
    private var editSong: EtchLine? = null
    private var runToggle: ToggleView? = null
    private var laps: LinearLayout? = null

    private val tick = object : Runnable {
        override fun run() {
            updateDisplay()
            handler.postDelayed(this, if (mode == STOPWATCH && Stopwatch.running) 33L else 200L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        root = BlackSteel(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(14), dpi(22), dpi(14), dpi(12))
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        col.addView(EtchLine(this, 11f, dim = true).apply { text = "RETRO CHRONOMETER  \u00B7  NX-4" }, LinearLayout.LayoutParams(-1, dpi(22)))

        val well = WellFrame(this)
        tubes = NixieDisplay(this)
        well.addView(tubes, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(6), dpi(10), dpi(6), dpi(10)) })
        hourglass = HourglassView(this).apply {
            progress = {
                val set = Alarms.timerSet(this@MainActivity).toFloat()
                if (set <= 0f) 0f else 1f - timerLeft() / set
            }
            flowing = { Alarms.timerEnd(this@MainActivity) > 0 }
            label = {
                val s = (timerLeft() + 999) / 1000
                "%02d:%02d".format((s / 60).coerceAtMost(99), s % 60)
            }
            onFlipRestart = {
                Alarms.resetTimer(this@MainActivity)
                Alarms.startTimer(this@MainActivity)
                if (mode == TIMER) show(TIMER)
            }
            onDrag = { step ->
                if (Alarms.timerEnd(this@MainActivity) == 0L) {
                    val mins = (Alarms.timerSet(this@MainActivity) / 60_000 + step).coerceIn(1, 99)
                    Alarms.setTimerLength(this@MainActivity, mins * 60_000L)
                    updateDisplay()
                }
            }
            visibility = View.GONE
        }
        well.addView(hourglass, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(6), dpi(8), dpi(6), dpi(8)) })
        col.addView(well, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dpi(6) })

        subline = EtchLine(this, 13f)
        col.addView(subline, LinearLayout.LayoutParams(-1, dpi(30)).apply { topMargin = dpi(4) })

        extra = FrameLayout(this)
        col.addView(extra, LinearLayout.LayoutParams(-1, 0, 0f))

        setupBox = FrameLayout(this)
        col.addView(setupBox, LinearLayout.LayoutParams(-1, -2))

        val deck = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        knob = SelectorKnob(this, listOf("CLOCK", "ALARMS", "TIMER", "STOPWATCH"), mode) { show(it) }
        deck.addView(knob, LinearLayout.LayoutParams(0, dpi(156), 1f))
        content = FrameLayout(this)
        deck.addView(content, LinearLayout.LayoutParams(0, dpi(156), 1f).apply { leftMargin = dpi(8) })
        col.addView(deck, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(4) })
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        Alarms.schedule(this)
        show(CLOCK)
    }

    override fun onResume() {
        super.onResume()
        if (editor == null) show(mode)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (editor == null) show(mode)
    }

    // ---------------- modes ----------------

    private fun show(m: Int) {
        mode = m
        knob.select(m, notify = false)
        content.removeAllViews()
        extra.removeAllViews()
        runToggle = null
        laps = null
        tubes.onDrag = null
        tubes.visibility = if (m == TIMER) View.GONE else View.VISIBLE
        hourglass.visibility = if (m == TIMER) View.VISIBLE else View.GONE
        val v = when (m) {
            CLOCK -> clockPane()
            ALARMS -> alarmsPane()
            TIMER -> timerPane()
            else -> stopwatchPane()
        }
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
        setExtraWeight(if (extra.childCount > 0) 0.85f else 0f)
        setupBox.removeAllViews()
        setupButton()?.let { setupBox.addView(it, FrameLayout.LayoutParams(-1, dpi(42)).apply { topMargin = dpi(4) }) }
        updateDisplay()
    }

    private fun setExtraWeight(w: Float) {
        val lp = extra.layoutParams as LinearLayout.LayoutParams
        if (lp.weight != w) { lp.weight = w; lp.topMargin = if (w > 0) dpi(6) else 0; extra.layoutParams = lp }
    }

    private fun updateDisplay() {
        val cal = Calendar.getInstance()
        when (mode) {
            CLOCK -> {
                tubes.show(hhmm(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)), cal.get(Calendar.MILLISECOND) < 500)
                subline.text = SimpleDateFormat("EEE  d MMM yyyy", Locale.US).format(Date()).uppercase() +
                    "   \u00B7   :%02d".format(cal.get(Calendar.SECOND))
            }
            ALARMS -> {
                val next = Alarms.next(this)
                if (next == null) {
                    tubes.show("    ", false)
                    subline.text = "NO ALARMS SET"
                } else {
                    tubes.show(hhmm(next.first.hour, next.first.minute), true)
                    val mins = (next.second - System.currentTimeMillis()) / 60_000 + 1
                    subline.text = "NEXT ALARM IN ${mins / 60}H ${mins % 60}M"
                }
            }
            TIMER -> {
                val end = Alarms.timerEnd(this)
                val left = if (end > 0) (end - System.currentTimeMillis()).coerceAtLeast(0) else Alarms.timerLeft(this).takeIf { it > 0 } ?: Alarms.timerSet(this)
                val s = (left + 999) / 1000
                tubes.show("%02d%02d".format((s / 60).coerceAtMost(99), s % 60), true)
                subline.text = when {
                    end > 0 -> "RUNNING  \u00B7  TURN PHONE OVER TO RESTART"
                    left < Alarms.timerSet(this) -> "PAUSED"
                    else -> "DRAG THE GLASS UP OR DOWN TO SET"
                }
                runToggle?.let { if (it.on != (end > 0)) it.on = end > 0 }
                hourglass.invalidate()
            }
            STOPWATCH -> {
                val t = Stopwatch.elapsed()
                val cs = (t / 10) % 100
                val sec = (t / 1000) % 60
                val min = (t / 60_000) % 100
                tubes.show("%02d%02d".format(min, sec), true)
                subline.text = "%02d:%02d.%02d".format(min, sec, cs) + "   \u00B7   " +
                    (if (Stopwatch.running) "RUNNING" else if (t > 0) "STOPPED" else "READY")
            }
        }
    }

    /** Time left on the timer, running or not. */
    private fun timerLeft(): Long {
        val end = Alarms.timerEnd(this)
        return if (end > 0) (end - System.currentTimeMillis()).coerceAtLeast(0)
        else Alarms.timerLeft(this).takeIf { it > 0 } ?: Alarms.timerSet(this)
    }

    private fun hhmm(h: Int, m: Int): String {
        val hh = if (Alarms.use24h(this)) h else ((h + 11) % 12) + 1
        val txt = "%02d%02d".format(hh, m)
        return if (!Alarms.use24h(this) && hh < 10) " " + txt.drop(1) else txt
    }

    // ---------------- clock ----------------

    private fun clockPane(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(ToggleView(this, "24 HOUR", Alarms.use24h(this)) { Alarms.set24h(this, it); updateDisplay() },
            LinearLayout.LayoutParams(0, dpi(140), 1f))
        val next = Alarms.next(this)
        val lampBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        lampBox.addView(ProgressLamps(this, 1).apply { lit = if (next != null) 1 else 0 }, LinearLayout.LayoutParams(-1, dpi(50)))
        lampBox.addView(EtchLine(this, 9f).apply { text = if (next != null) "ALARM ON" else "NO ALARM" }, LinearLayout.LayoutParams(-1, dpi(20)))
        row.addView(lampBox, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    /** One small button that walks through whatever setup is still missing. */
    private fun setupButton(): View? {
        val fixes = mutableListOf<() -> Unit>()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            fixes.add { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        }
        if (Build.VERSION.SDK_INT >= 34 && getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == false) {
            fixes.add { startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) }
        }
        if (getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == false) {
            fixes.add {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }
        if (fixes.isEmpty()) return null
        return SteelButton(this, "\u26A0  FINISH ALARM SETUP  (${fixes.size} LEFT)", accent = true) { fixes.first()() }
    }

    // ---------------- alarms ----------------

    private fun alarmsPane(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        val all = Alarms.all(this)
        for (a in all) list.addView(AlarmRow(this, a), LinearLayout.LayoutParams(-1, dpi(80)).apply { bottomMargin = dpi(8) })
        if (all.isNotEmpty()) extra.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        col.addView(SteelButton(this, "+  ADD ALARM", accent = true) {
            openEditor(Alarm(Alarms.newId(this)), isNew = true)
        }, LinearLayout.LayoutParams(-1, dpi(52)))
        col.addView(EtchLine(this, 9f, dim = true).apply {
            text = if (all.isEmpty()) "NO ALARMS YET" else "TAP TO EDIT  \u00B7  HOLD TO DELETE"
        }, LinearLayout.LayoutParams(-1, dpi(24)).apply { topMargin = dpi(6) })
        return col
    }

    private fun daysText(d: Int): String = when (d) {
        0 -> "ONCE"
        0b1111111 -> "EVERY DAY"
        0b0011111 -> "WEEKDAYS"
        0b1100000 -> "WEEKENDS"
        else -> listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").filterIndexed { i, _ -> ((d shr i) and 1) == 1 }.joinToString(" ")
    }

    /** One alarm: glowing time, days and sound on the left, on/off toggle on the right. */
    inner class AlarmRow(c: Context, private val a: Alarm) : FrameLayout(c) {
        private val big = glowPaint(c, 34f)
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textSize = c.dp(10f) }
        private val r = RectF()

        init {
            setWillNotDraw(false)
            addView(ToggleView(c, "", a.enabled) { on -> a.enabled = on; Alarms.put(c, a); invalidate(); updateDisplay() },
                LayoutParams(c.dpi(64), -1, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = c.dpi(6) })
            setOnClickListener { openEditor(a.copy(), isNew = false) }
            setOnLongClickListener {
                AlertDialog.Builder(this@MainActivity).setMessage("Delete this alarm?")
                    .setPositiveButton("Delete") { _, _ -> Alarms.delete(this@MainActivity, a.id); show(ALARMS) }
                    .setNegativeButton("Keep", null).show()
                true
            }
        }

        override fun onDraw(canvas: Canvas) {
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.well(context, r, context.dp(10f))
            val h = if (Alarms.use24h(context)) a.hour else ((a.hour + 11) % 12) + 1
            val t = "%02d:%02d".format(h, a.minute) + if (Alarms.use24h(context)) "" else if (a.hour < 12) " AM" else " PM"
            big.alpha = if (a.enabled) 255 else 80
            canvas.drawText(t, context.dp(16f), height * 0.56f, big)
            val info = daysText(a.days) + "  ·  " + (if (a.sound == Sound.SONG) (a.songName ?: "MY SONG").uppercase().take(18) else a.sound.label)
            small.fit(info, width - context.dp(100f), context.dp(10f))
            canvas.etched(info, context.dp(16f), height * 0.84f, small, if (a.enabled) Look.LABEL else Look.LABEL_DIM)
        }
    }

    private fun openEditor(a: Alarm, isNew: Boolean) {
        editing = a
        val panel = BlackSteel(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(18), dpi(34), dpi(18), dpi(18))
        }
        panel.addView(col, FrameLayout.LayoutParams(-1, -1))
        panel.isClickable = true
        col.addView(EtchLine(this, 15f).apply { text = if (isNew) "NEW ALARM" else "SET ALARM" }, LinearLayout.LayoutParams(-1, dpi(28)))

        val well = WellFrame(this)
        val t = NixieDisplay(this)
        editTubes = t
        well.addView(t, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(8), dpi(8), dpi(8), dpi(8)) })
        t.onDrag = { pair, step ->
            if (pair == 0) a.hour = (a.hour + step + 24) % 24 else a.minute = (a.minute + step + 60) % 60
            t.show("%02d%02d".format(a.hour, a.minute), true)
        }
        t.show("%02d%02d".format(a.hour, a.minute), true)
        col.addView(well, LinearLayout.LayoutParams(-1, (resources.displayMetrics.widthPixels * 0.48f).toInt()).apply { topMargin = dpi(8) })
        col.addView(EtchLine(this, 10f, dim = true).apply { text = "24-HOUR  ·  DRAG THE TUBES UP OR DOWN" }, LinearLayout.LayoutParams(-1, dpi(24)))

        col.addView(EtchLine(this, 11f).apply { text = "REPEAT" }, LinearLayout.LayoutParams(-1, dpi(24)).apply { topMargin = dpi(8) })
        val days = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, d ->
            days.addView(LampButton(this, d, ((a.days shr i) and 1) == 1) { on ->
                a.days = if (on) a.days or (1 shl i) else a.days and (1 shl i).inv()
            }, LinearLayout.LayoutParams(0, dpi(62), 1f))
        }
        col.addView(days)

        col.addView(EtchLine(this, 11f).apply { text = "SOUND" }, LinearLayout.LayoutParams(-1, dpi(24)).apply { topMargin = dpi(8) })
        val sounds = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val buttons = mutableListOf<LampButton>()
        Sound.values().forEach { s ->
            val b = LampButton(this, s.label, a.sound == s, radio = true) { _ ->
                a.sound = s
                buttons.forEachIndexed { k, btn -> btn.on = Sound.values()[k] == s }
                if (s == Sound.SONG) pickSong()
                editSong?.text = songLine(a)
            }
            buttons.add(b)
            sounds.addView(b, LinearLayout.LayoutParams(0, dpi(66), 1f))
        }
        col.addView(sounds)
        editSong = EtchLine(this, 10f, dim = true).apply { text = songLine(a) }
        col.addView(editSong, LinearLayout.LayoutParams(-1, dpi(22)))

        col.addView(EtchLine(this, 11f).apply { text = "PUZZLE" }, LinearLayout.LayoutParams(-1, dpi(24)).apply { topMargin = dpi(6) })
        val levels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val levelButtons = mutableListOf<LampButton>()
        listOf("EASY", "MEDIUM", "HARD").forEachIndexed { i, l ->
            val b = LampButton(this, l, a.level == i, radio = true) { _ ->
                a.level = i
                levelButtons.forEachIndexed { k, btn -> btn.on = k == i }
            }
            levelButtons.add(b)
            levels.addView(b, LinearLayout.LayoutParams(0, dpi(62), 1f))
        }
        col.addView(levels)

        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        col.addView(EtchLine(this, 10f).apply { text = "A RANDOM HARD PUZZLE STOPS IT  ·  NO SNOOZE" }, LinearLayout.LayoutParams(-1, dpi(26)))
        val buttonsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttonsRow.addView(SteelButton(this, "CANCEL") { closeEditor() }, LinearLayout.LayoutParams(0, dpi(54), 1f).apply { rightMargin = dpi(6) })
        buttonsRow.addView(SteelButton(this, "TEST") {
            if (a.sound == Sound.SONG && a.songUri == null) a.sound = Sound.BELL
            Alarms.put(this, a.copy(enabled = a.enabled || isNew))
            RingService.test(this, a.id)
        }, LinearLayout.LayoutParams(0, dpi(54), 1f).apply { rightMargin = dpi(6) })
        if (!isNew) buttonsRow.addView(SteelButton(this, "DELETE") { Alarms.delete(this, a.id); closeEditor() },
            LinearLayout.LayoutParams(0, dpi(54), 1f).apply { rightMargin = dpi(6) })
        buttonsRow.addView(SteelButton(this, "SAVE", accent = true) {
            if (a.sound == Sound.SONG && a.songUri == null) a.sound = Sound.BELL
            a.enabled = true
            Alarms.put(this, a)
            closeEditor()
        }, LinearLayout.LayoutParams(0, dpi(54), 1.3f))
        col.addView(buttonsRow)

        editor = panel
        panel.alpha = 0f
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        panel.animate().alpha(1f).setDuration(150).start()
    }

    private fun songLine(a: Alarm) = when (a.sound) {
        Sound.SONG -> "♫  " + (a.songName ?: "TAP MY SONG TO PICK A FILE").uppercase()
        Sound.RISING -> "STARTS SOFT, GETS LOUDER"
        Sound.BELL -> "LOUD TWIN-BELL ALARM CLOCK"
    }

    private fun pickSong() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
        try { startActivityForResult(i, REQ_SONG) } catch (e: Exception) { }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val a = editing ?: return
        if (requestCode != REQ_SONG) return
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            a.songUri = uri.toString()
            a.songName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
            } ?: "My song"
        }
        editSong?.text = songLine(a)
    }

    private fun closeEditor() {
        val e = editor ?: return
        editor = null
        editing = null
        editTubes = null
        editSong = null
        e.animate().alpha(0f).setDuration(130).withEndAction { root.removeView(e) }.start()
        show(ALARMS)
    }

    // ---------------- timer ----------------

    private fun timerPane(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in listOf(1, 5, 10, 25)) {
            presets.addView(SteelButton(this, "$m\u2032") {
                Alarms.pauseTimer(this)
                Alarms.setTimerLength(this, m * 60_000L)
                updateDisplay()
            }, LinearLayout.LayoutParams(0, dpi(40), 1f).apply { setMargins(dpi(2), 0, dpi(2), 0) })
        }
        col.addView(presets)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val run = ToggleView(this, "RUN", Alarms.timerEnd(this) > 0) { on ->
            if (on) Alarms.startTimer(this) else Alarms.pauseTimer(this)
            updateDisplay()
        }
        runToggle = run
        row.addView(run, LinearLayout.LayoutParams(0, dpi(110), 1f))
        row.addView(SteelButton(this, "RESET") { Alarms.resetTimer(this); updateDisplay() }, LinearLayout.LayoutParams(0, dpi(46), 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(4) })
        return col
    }

    // ---------------- stopwatch ----------------

    private fun stopwatchPane(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(ToggleView(this, "RUN", Stopwatch.running) { on ->
            if (on) Stopwatch.start() else Stopwatch.stop()
            handler.removeCallbacks(tick); handler.post(tick)
        }, LinearLayout.LayoutParams(0, dpi(140), 1f))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        buttons.addView(SteelButton(this, "LAP") {
            if (Stopwatch.running) { Stopwatch.lap(); show(STOPWATCH) }
        }, LinearLayout.LayoutParams(-1, dpi(48)))
        buttons.addView(SteelButton(this, "RESET") {
            if (!Stopwatch.running) { Stopwatch.reset(); show(STOPWATCH) }
        }, LinearLayout.LayoutParams(-1, dpi(48)).apply { topMargin = dpi(10) })
        row.addView(buttons, LinearLayout.LayoutParams(0, -2, 1.1f))
        if (Stopwatch.laps.isNotEmpty()) {
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            laps = list
            val scroll = ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }
            extra.addView(WellFrame(this).apply { addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(6), dpi(6), dpi(6), dpi(6)) }) },
                FrameLayout.LayoutParams(-1, -1))
            fillLaps()
        }
        return row
    }

    private fun fillLaps() {
        val list = laps ?: return
        list.removeAllViews()
        Stopwatch.laps.withIndex().reversed().forEach { (i, t) ->
            val prev = if (i > 0) Stopwatch.laps[i - 1] else 0L
            list.addView(GlowText(this, 17f).apply { text = "LAP ${i + 1}    ${fmt(t)}    +${fmt(t - prev)}" }, LinearLayout.LayoutParams(-1, dpi(32)))
        }
    }

    private fun fmt(ms: Long) = "%02d:%02d.%02d".format(ms / 60_000, (ms / 1000) % 60, (ms / 10) % 100)

    @Deprecated("Back closes the editor first")
    override fun onBackPressed() {
        if (editor != null) closeEditor() else super.onBackPressed()
    }

    // ---------------- small views ----------------

    /** One line of etched text that can change. */
    class EtchLine(c: Context, sizeSp: Float, private val dim: Boolean = false) : View(c) {
        var text = ""
            set(v) { if (v != field) { field = v; invalidate() } }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
        private val base = sizeSp * c.resources.displayMetrics.scaledDensity
        override fun onDraw(canvas: Canvas) {
            p.fit(text, width * 0.96f, base)
            canvas.etched(text, width / 2f, height / 2f + p.textSize * 0.36f, p, if (dim) Look.LABEL_DIM else Look.LABEL)
        }
    }

    /** A recessed dark window for the tubes. */
    class WellFrame(c: Context) : FrameLayout(c) {
        private val r = RectF()
        init { setWillNotDraw(false) }
        override fun onDraw(canvas: Canvas) {
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.well(context, r, context.dp(14f))
        }
    }

    /** A jewel lamp you press: on/off (or one-of-several when radio). */
    class LampButton(c: Context, private val label: String, initial: Boolean, private val radio: Boolean = false, private val onChange: (Boolean) -> Unit) : View(c) {
        var on = initial
            set(v) { field = v; invalidate() }
        private val lampOn = Look.bmp(c, R.drawable.lamp_on)
        private val lampOff = Look.bmp(c, R.drawable.lamp_off)
        private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
        private val r = RectF()

        init {
            isClickable = true
            contentDescription = label
            setOnClickListener {
                if (!(radio && on)) on = !on || radio
                Sfx.click(context)
                onChange(on)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val size = minOf(width.toFloat(), height - context.dp(18f))
            r.set((width - size) / 2, 0f, (width + size) / 2, size)
            canvas.drawBitmap(if (on) lampOn else lampOff, null, r, bmp)
            text.fit(label, width * 0.95f, context.dp(10f))
            canvas.etched(label, width / 2f, height - context.dp(4f), text, if (on) Look.GLOW else Look.LABEL)
        }
    }

    companion object {
        const val CLOCK = 0
        const val ALARMS = 1
        const val TIMER = 2
        const val STOPWATCH = 3
        private const val REQ_SONG = 5
    }
}

/** Keeps running while the app is in the background. */
object Stopwatch {
    var running = false
        private set
    private var startedAt = 0L
    private var acc = 0L
    val laps = mutableListOf<Long>()

    fun elapsed(): Long = acc + if (running) SystemClock.elapsedRealtime() - startedAt else 0L
    fun start() { if (!running) { startedAt = SystemClock.elapsedRealtime(); running = true } }
    fun stop() { if (running) { acc = elapsed(); running = false } }
    fun lap() { laps.add(elapsed()) }
    fun reset() { acc = 0L; laps.clear() }
}
