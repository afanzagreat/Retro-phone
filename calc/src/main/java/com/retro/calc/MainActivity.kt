package com.retro.calc

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var tape: Tape
    private lateinit var calc: Calc
    private lateinit var tapeView: TapeView
    private lateinit var led: LedDisplay
    private lateinit var keys: LinearLayout
    private lateinit var root: FrameLayout
    private var overlay: View? = null
    private var note: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var full = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        tape = Store.load(this)
        bindCalc(Calc(tape))
        full = Store.full(this)

        root = object : FrameLayout(this) {
            private val glow = Paint()
            init { setWillNotDraw(false) }
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                glow.shader = RadialGradient(w / 2f, h * 0.2f, h * 0.7f, Color.rgb(48, 50, 54), Color.rgb(16, 17, 19), Shader.TileMode.CLAMP)
            }
            override fun onDraw(canvas: Canvas) = canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        tapeView = TapeView(this).apply {
            onRowTap = { row -> tapRow(row) }
            onTear = { torn() }
        }
        col.addView(tapeView, LinearLayout.LayoutParams(-1, 0, 1f))

        val body = BodyLayout(this).apply { setPadding(dpi(14), dpi(26), dpi(14), dpi(10)) }
        col.addView(body, LinearLayout.LayoutParams(-1, -2))

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(BrandView(this), LinearLayout.LayoutParams(0, dpi(52), 1f))
        head.addView(ModeSwitch(this, full) { on -> full = on; Store.setFull(this, on); buildKeys() }, LinearLayout.LayoutParams(dpi(170), dpi(56)))
        body.addView(head, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dpi(6), 0, dpi(4), 0) })

        led = LedDisplay(this).apply {
            contentDescription = "Display: tap to copy"
            setOnClickListener { copyResult() }
        }
        body.addView(led, LinearLayout.LayoutParams(-1, dpi(94)).apply { setMargins(dpi(4), dpi(6), dpi(4), dpi(10)) })

        keys = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(keys, LinearLayout.LayoutParams(-1, -2))
        buildKeys()

        setContentView(root)
        tapeView.setRows(tape.rows(), printed = false)
        refresh()
    }

    private fun bindCalc(c: Calc) {
        calc = c
        calc.onPrint = {
            tapeView.setRows(tape.rows(), printed = true)
            Sfx.print(this)
            Store.save(this, tape)
            tips()
        }
    }

    /** One-time tips, the first times you finish a sum. */
    private fun tips() {
        val p = getSharedPreferences("calc", MODE_PRIVATE)
        val done = tape.sessions.count { it.closed }
        when {
            done >= 1 && !p.getBoolean("tip_edit", false) -> {
                p.edit().putBoolean("tip_edit", true).apply()
                handler.postDelayed({ showNote("TIP \u00B7 TAP ANY PRINTED LINE TO FIX IT", 3200L) }, 500)
            }
            done >= 2 && !p.getBoolean("tip_tear", false) -> {
                p.edit().putBoolean("tip_tear", true).apply()
                handler.postDelayed({ showNote("TIP \u00B7 PULL THE TAPE UP TO TEAR IT OFF", 3200L) }, 500)
            }
            done >= 3 && !p.getBoolean("tip_copy", false) -> {
                p.edit().putBoolean("tip_copy", true).apply()
                handler.postDelayed({ showNote("TIP \u00B7 TAP THE DISPLAY TO COPY \u00B7 HOLD C TO CLEAR", 3200L) }, 500)
            }
        }
    }

    private fun copyResult() {
        val (text, _) = calc.display()
        if (text == "Error") return
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Retro Calc", text))
        Sfx.thock(this)
        showNote("COPIED  $text")
    }

    // ---------------- keys ----------------

    private fun buildKeys() {
        keys.removeAllViews()
        val rows = mutableListOf<List<String>>()
        if (full) {
            rows.add(listOf("VAT+", "VAT−", "+%", "−%"))
            rows.add(listOf("SPLIT", "±", "TEAR", "TAPES"))
        }
        rows.add(listOf("C", "⌫", "%", "÷"))
        rows.add(listOf("7", "8", "9", "×"))
        rows.add(listOf("4", "5", "6", "−"))
        rows.add(listOf("1", "2", "3", "+"))
        rows.add(listOf("0", "00", ".", "="))
        val keyH = if (full) dpi(56) else dpi(68)
        for (r in rows) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                val kind = when {
                    k.length == 1 && k[0].isDigit() || k == "00" || k == "." -> RubberKey.Kind.DIGIT
                    k in setOf("+", "−", "×", "÷", "=", "%", "±") -> RubberKey.Kind.OP
                    k == "C" || k == "⌫" -> RubberKey.Kind.OP
                    else -> RubberKey.Kind.FN
                }
                val hold: (() -> Unit)? = if (k == "C") ({ calc.clearSum(); refresh(); showNote("SUM CLEARED") }) else null
                line.addView(RubberKey(this, k, kind, hold) { press(k) }, LinearLayout.LayoutParams(0, keyH, 1f))
            }
            keys.addView(line)
        }
    }

    private fun press(k: String) {
        when (k) {
            "+" -> calc.op(Op.ADD)
            "−" -> calc.op(Op.SUB)
            "×" -> calc.op(Op.MUL)
            "÷" -> calc.op(Op.DIV)
            "=" -> calc.equals()
            "C" -> calc.clear()
            "⌫" -> calc.back()
            "%" -> calc.percent()
            "±" -> calc.negate()
            "VAT+" -> calc.vat(true)
            "VAT−" -> calc.vat(false)
            "+%" -> calc.op(Op.PCT_ADD)
            "−%" -> calc.op(Op.PCT_SUB)
            "SPLIT" -> calc.op(Op.SPLIT)
            "TEAR" -> if (tapeView.rows.isNotEmpty()) tapeView.tear() else showNote("NOTHING PRINTED YET")
            "TAPES" -> showTapes()
            else -> calc.digit(k)
        }
        refresh()
    }

    private fun refresh() {
        val (text, money) = calc.display()
        val left = calc.editLabel() ?: calc.pendingSymbol()
        led.show(text, left, if (money) CURRENCY else "")
        tapeView.editRef = calc.edit
        tapeView.ghost = calc.ghostRows()
    }

    private fun tapRow(row: Row) {
        if (row.kind != Row.Kind.LINE) return
        calc.startEdit(row.session, row.line)
        refresh()
        showNote("TYPE NEW NUMBER, THEN =", 2200L)
    }

    // ---------------- tearing off & old tapes ----------------

    private fun torn() {
        Store.addHistory(this, tape.asText())
        tape.clearAll()
        bindCalc(Calc(tape))
        Store.save(this, tape)
        tapeView.setRows(emptyList(), printed = false)
        refresh()
        showNote("SAVED TO TAPES")
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "Share tape"))
    }

    /** A small glowing LED tag that drops in and is gone again in a moment. */
    private fun showNote(msg: String, ms: Long = 1300L) {
        note?.let { root.removeView(it) }
        val tag = TextView(this).apply {
            text = "\u25CF  $msg"
            textSize = 13f
            typeface = Look.dot(this@MainActivity)
            setTextColor(Look.LED_ON)
            setShadowLayer(dp(5f), 0f, 0f, Color.argb(220, 255, 40, 10))
            letterSpacing = 0.08f
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(20, 21, 24))
                cornerRadius = dp(20f)
                setStroke(dpi(1), Color.rgb(60, 62, 68))
            }
            elevation = dp(10f)
            setPadding(dpi(18), dpi(9), dpi(18), dpi(9))
        }
        note = tag
        root.addView(tag, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dpi(18) })
        tag.translationY = -dp(60f)
        tag.animate().translationY(0f).setDuration(120).start()
        handler.removeCallbacksAndMessages(NOTE)
        handler.postAtTime({ hideNote() }, NOTE, android.os.SystemClock.uptimeMillis() + ms)
    }

    private fun hideNote() {
        val n = note ?: return
        note = null
        n.animate().translationY(-dp(70f)).alpha(0f).setDuration(120).withEndAction { root.removeView(n) }.start()
    }

    private fun overlayShell(): Pair<FrameLayout, LinearLayout> {
        overlay?.let { root.removeView(it) }
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(235, 12, 12, 14))
            isClickable = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(22), dpi(22), dpi(22), dpi(22))
        }
        scrim.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay = scrim
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        return scrim to col
    }

    private fun bar(title: String, left: Pair<String, () -> Unit>, right: Pair<String, () -> Unit>?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dpi(14))
        }
        row.addView(dot("[${left.first}]", 15f, Color.rgb(170, 170, 178)).apply {
            setPadding(0, dpi(8), dpi(12), dpi(8)); setOnClickListener { left.second() }
        })
        row.addView(dot(title, 18f, Color.rgb(235, 235, 240)).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        if (right != null) {
            row.addView(dot("[${right.first}]", 15f, Look.LED_ON).apply {
                setPadding(dpi(12), dpi(8), 0, dpi(8)); setOnClickListener { right.second() }
            })
        } else {
            row.addView(View(this), LinearLayout.LayoutParams(dpi(60), 1))
        }
        return row
    }

    /** Old tapes: one slip each, showing only the date and the answers. */
    private fun showTapes() {
        val (scrim, col) = overlayShell()
        col.addView(bar("TAPES", "CLOSE" to { closeTapes() }, null))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val saved = Store.history(this)
        if (saved.isEmpty()) {
            list.addView(dot("No tapes yet.\n\nWhen a sum is done, drag the tape up or press TEAR.", 15f, Color.rgb(190, 190, 198)).apply {
                gravity = Gravity.CENTER; setPadding(0, dpi(60), 0, 0)
            })
        }
        val day = SimpleDateFormat("dd MMM", Locale.US)
        val time = SimpleDateFormat("HH:mm", Locale.US)
        for (s in saved) {
            val slip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = PaperBg(this@MainActivity, dp(4f))
                setPadding(dpi(16), dpi(12), dpi(16), dpi(12))
                setOnClickListener { showTape(s) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage("Throw this tape away?")
                        .setPositiveButton("Throw away") { _, _ -> Store.removeHistory(this@MainActivity, s.time); showTapes() }
                        .setNegativeButton("Keep", null)
                        .show()
                    true
                }
            }
            val date = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            date.addView(dot(day.format(Date(s.time)).uppercase(), 14f, Look.INK))
            date.addView(dot(time.format(Date(s.time)), 12f, Color.rgb(120, 112, 100)))
            slip.addView(date, LinearLayout.LayoutParams(dpi(78), -2))
            val totals = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
            val t = s.totals
            if (t.isEmpty()) totals.addView(dot("\u2014", 18f, Look.INK))
            t.takeLast(3).forEach { (label, amount) ->
                val line = if (label == "=") amount else "$label  $amount"
                totals.addView(dot(line, if (t.size == 1) 21f else 17f, if (amount.startsWith("-")) Look.RED_INK else Look.INK).apply {
                    gravity = Gravity.END; setSingleLine()
                })
            }
            if (t.size > 3) totals.addView(dot("+${t.size - 3} earlier", 11f, Color.rgb(120, 112, 100)).apply { gravity = Gravity.END })
            slip.addView(totals, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(slip, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(10) })
        }
        col.addView(ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(dot("tap to open \u00b7 hold to throw away", 12f, Color.rgb(120, 120, 128)).apply {
            gravity = Gravity.CENTER; setPadding(0, dpi(10), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(140).start()
    }

    /** One whole tape, with the only share button. */
    private fun showTape(s: Store.Saved) {
        val (_, col) = overlayShell()
        col.addView(bar(SimpleDateFormat("dd MMM  HH:mm", Locale.US).format(Date(s.time)).uppercase(),
            "BACK" to { showTapes() }, "SHARE" to { share(s.text) }))
        val body = s.text.lines().drop(2).joinToString("\n").trim()
        val slip = dot(body, 14f, Look.INK).apply {
            background = PaperBg(this@MainActivity, dp(4f))
            setPadding(dpi(18), dpi(16), dpi(18), dpi(18))
        }
        col.addView(ScrollView(this).apply { addView(slip); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun closeTapes() {
        val o = overlay ?: return
        overlay = null
        o.animate().alpha(0f).setDuration(120).withEndAction { root.removeView(o) }.start()
    }

    @Deprecated("Back closes the tapes first")
    override fun onBackPressed() {
        if (overlay != null) {
            closeTapes()
        } else if (calc.edit != null) {
            calc.clear()
            refresh()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        Store.save(this, tape)
        super.onPause()
    }

    private fun dot(text: String, size: Float, color: Int) = TextView(this).apply {
        this.text = text
        textSize = size
        typeface = Look.dot(this@MainActivity)
        setTextColor(color)
    }

    /** Engraved maker's name on the aluminium. */
    class BrandView(c: Context) : View(c) {
        private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c) }
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c) }
        override fun onDraw(canvas: Canvas) {
            big.textSize = height * 0.32f
            canvas.engraved("RETRO CALC", 0f, height * 0.52f, big, context.dp(0.7f))
            small.textSize = height * 0.17f
            canvas.engraved("RC-15  ELECTRONIC", 0f, height * 0.86f, small, context.dp(0.5f))
        }
    }

    companion object {
        private val NOTE = Any()
    }
}
