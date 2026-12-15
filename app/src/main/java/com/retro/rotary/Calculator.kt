package com.retro.rotary

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.math.BigDecimal
import java.math.MathContext

/** Adding-machine style calculator that prints a paper tape as you go. */
class Calculator {
    var entry = "0"
        private set
    val tape = ArrayList<String>()

    private var acc: BigDecimal? = null
    private var op: Char? = null
    private var fresh = true

    fun press(key: String) {
        when (key) {
            "C" -> { entry = "0"; acc = null; op = null; fresh = true; tape.clear() }
            "⌫" -> if (!fresh && entry != "Error") {
                entry = entry.dropLast(1)
                if (entry.isEmpty() || entry == "-") entry = "0"
            }
            "±" -> if (entry != "0" && entry != "Error") {
                entry = if (entry.startsWith("-")) entry.drop(1) else "-$entry"
            }
            "%" -> number()?.let { entry = fmt(it.divide(BigDecimal(100))); fresh = false }
            "+", "−", "×", "÷" -> operator(key[0])
            "=" -> equals()
            "." -> if (fresh || entry == "Error") {
                entry = "0."; fresh = false
            } else if (!entry.contains('.')) entry += "."
            else -> if (fresh || entry == "0" || entry == "Error") {
                entry = key; fresh = false
            } else if (entry.count { it.isDigit() } < 15) entry += key
        }
    }

    private fun number(): BigDecimal? = entry.toBigDecimalOrNull()

    private fun operator(o: Char) {
        val n = number() ?: return
        if (fresh && op != null && tape.isNotEmpty()) {
            op = o
            tape[tape.size - 1] = tape.last().dropLast(1) + o
            return
        }
        val a = acc
        val pending = op
        val base = if (a != null && pending != null) compute(a, pending, n) else n
        if (base == null) { error(); return }
        tape.add("${fmt(n)} $o")
        acc = base
        op = o
        entry = fmt(base)
        fresh = true
    }

    private fun equals() {
        val a = acc ?: return
        val o = op ?: return
        val n = number() ?: return
        val r = compute(a, o, n)
        if (r == null) { error(); return }
        tape.add("${fmt(n)} =")
        tape.add("────────")
        tape.add("${fmt(r)} ◆")
        entry = fmt(r)
        acc = null
        op = null
        fresh = true
    }

    private fun error() {
        entry = "Error"; acc = null; op = null; fresh = true
        tape.add("Error")
    }

    private fun compute(a: BigDecimal, o: Char, b: BigDecimal): BigDecimal? = when (o) {
        '+' -> a.add(b, MathContext.DECIMAL64)
        '−' -> a.subtract(b, MathContext.DECIMAL64)
        '×' -> a.multiply(b, MathContext.DECIMAL64)
        '÷' -> if (b.signum() == 0) null else a.divide(b, MathContext.DECIMAL64)
        else -> null
    }

    private fun fmt(v: BigDecimal): String {
        val r = v.round(MathContext(12)).stripTrailingZeros()
        return if (r.abs() >= BigDecimal("1E15")) r.toString() else r.toPlainString()
    }
}

fun Context.calculatorView(calc: Calculator): View {
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    val tapeText = label("", 15f, Retro.BROWN, Retro.MONO).apply {
        gravity = Gravity.END
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    val tapeScroll = ScrollView(this).apply {
        background = roundedBox(this@calculatorView, Retro.PAPER, 6)
        addView(tapeText)
    }
    col.addView(tapeScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    val display = label("0", 40f, Retro.CREAM, Retro.MONO).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setSingleLine()
        background = roundedBox(this@calculatorView, Retro.BLACK, 6)
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }
    col.addView(display, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(10); bottomMargin = dp(10)
    })

    fun refresh() {
        display.text = calc.entry
        tapeText.text = calc.tape.joinToString("\n")
        tapeScroll.post { tapeScroll.fullScroll(View.FOCUS_DOWN) }
    }

    val rows = listOf(
        listOf("C", "±", "%", "÷"),
        listOf("7", "8", "9", "×"),
        listOf("4", "5", "6", "−"),
        listOf("1", "2", "3", "+"),
        listOf("0", ".", "⌫", "=")
    )
    for (r in rows) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (k in r) {
            val (bg, fg) = when (k) {
                "=" -> Retro.RED to Retro.CREAM
                "C" -> Retro.BRASS to Retro.BLACK
                "+", "−", "×", "÷", "±", "%", "⌫" -> Retro.BROWN to Retro.CREAM
                else -> Retro.CREAM to Retro.BLACK
            }
            val b = retroButton(k, bg, fg) { calc.press(k); refresh() }
            b.textSize = 22f
            row.addView(b, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
                setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        col.addView(row)
    }
    refresh()
    return col
}
