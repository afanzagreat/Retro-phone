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
import android.graphics.drawable.BitmapDrawable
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

        led = LedDisplay(this)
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
        }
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
                line.addView(RubberKey(this, k, kind) { press(k) }, LinearLayout.LayoutParams(0, keyH, 1f))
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
            "TEAR" -> if (tapeView.rows.isNotEmpty()) tapeView.tear() else showNote("Nothing printed yet.", null)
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
    }

    private fun tapRow(row: Row) {
        if (row.kind != Row.Kind.LINE) return
        calc.startEdit(row.session, row.line)
        refresh()
        showNote("Type the new number, then = (C cancels)", null)
    }

    // ---------------- tearing off & old tapes ----------------

    private fun torn() {
        val text = tape.asText()
        Store.addHistory(this, text)
        tape.clearAll()
        bindCalc(Calc(tape))
        Store.save(this, tape)
        tapeView.setRows(emptyList(), printed = false)
        refresh()
        showNote("Saved to TAPES.", "SHARE" to { share(text) })
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "Share tape"))
    }

    private fun paperSlip(): BitmapDrawable = BitmapDrawable(resources, Look.bmp(this, R.drawable.paper)).apply {
        setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun showNote(msg: String, action: Pair<String, () -> Unit>?) {
        note?.let { root.removeView(it) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = paperSlip()
            elevation = dp(8f)
            setPadding(dpi(16), dpi(12), dpi(12), dpi(12))
        }
        box.addView(dot(msg, 14f, Look.INK), LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) {
            box.addView(dot("[${action.first}]", 15f, Look.RED_INK).apply {
                setPadding(dpi(12), dpi(4), dpi(4), dpi(4))
                setOnClickListener { action.second(); hideNote() }
            })
        }
        note = box
        root.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dpi(24), dpi(16), dpi(24), 0) })
        box.translationY = -dp(80f)
        box.animate().translationY(0f).setDuration(220).start()
        handler.removeCallbacksAndMessages(NOTE)
        handler.postAtTime({ hideNote() }, NOTE, android.os.SystemClock.uptimeMillis() + 4500)
    }

    private fun hideNote() {
        val n = note ?: return
        note = null
        n.animate().translationY(-dp(90f)).setDuration(200).withEndAction { root.removeView(n) }.start()
    }

    private fun showTapes() {
        overlay?.let { root.removeView(it) }
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(225, 10, 10, 12))
            isClickable = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(24), dpi(24), dpi(24), dpi(24))
        }
        val title = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        title.addView(dot("TORN-OFF TAPES", 20f, Color.rgb(230, 230, 235)), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(dot("[CLOSE]", 16f, Color.rgb(255, 104, 72)).apply {
            setPadding(dpi(10), dpi(8), dpi(4), dpi(8))
            setOnClickListener { closeTapes() }
        })
        col.addView(title)
        col.addView(dot("tap a tape to share it · hold to throw it away", 12f, Color.rgb(150, 150, 158)).apply {
            setPadding(0, dpi(4), 0, dpi(12))
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val saved = Store.history(this)
        if (saved.isEmpty()) {
            list.addView(dot("No tapes yet.\n\nWhen a sum is done, drag the tape up (or press TEAR) to tear it off. It lands here.", 15f, Color.rgb(200, 200, 206)))
        }
        val df = SimpleDateFormat("EEE dd MMM yyyy  HH:mm", Locale.US)
        for (s in saved) {
            val slip = dot(df.format(Date(s.time)).uppercase() + "\n\n" + s.text.lines().drop(2).joinToString("\n").trim(), 13f, Look.INK).apply {
                background = paperSlip()
                typeface = Look.dot(this@MainActivity)
                setPadding(dpi(16), dpi(14), dpi(16), dpi(16))
                rotation = if (saved.indexOf(s) % 2 == 0) -0.8f else 0.6f
                setOnClickListener { share(s.text) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage("Throw this tape away?")
                        .setPositiveButton("Throw away") { _, _ -> Store.removeHistory(this@MainActivity, s.time); showTapes() }
                        .setNegativeButton("Keep", null)
                        .show()
                    true
                }
            }
            list.addView(slip, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dpi(4), dpi(8), dpi(4), dpi(10)) })
        }
        val scroll = ScrollView(this).apply { addView(list) }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        scrim.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay = scrim
        scrim.alpha = 0f
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        scrim.animate().alpha(1f).setDuration(180).start()
    }

    private fun closeTapes() {
        val o = overlay ?: return
        overlay = null
        o.animate().alpha(0f).setDuration(160).withEndAction { root.removeView(o) }.start()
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
