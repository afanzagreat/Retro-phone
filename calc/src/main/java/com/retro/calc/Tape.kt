package com.retro.calc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a printed line does to the running total. */
enum class Op { START, ADD, SUB, MUL, DIV, PCT_ADD, PCT_SUB, VAT_ADD, VAT_SUB, SPLIT }

class Line(var op: Op, var value: BigDecimal, var chained: Boolean = false)

/** One sum on the tape: lines until "=". */
class Session(val time: Long) {
    val lines = mutableListOf<Line>()
    var closed = false
    var total: BigDecimal? = null
    val after = mutableListOf<BigDecimal?>()
    val money: Boolean
        get() = lines.any { it.op in MONEY_OPS }
}

val MONEY_OPS = setOf(Op.VAT_ADD, Op.VAT_SUB, Op.PCT_ADD, Op.PCT_SUB, Op.SPLIT)
val VAT_RATE: BigDecimal = BigDecimal(15)
const val CURRENCY = "SAR"
private val MC = MathContext.DECIMAL64
private val HUNDRED = BigDecimal(100)

fun applyOp(a: BigDecimal, op: Op, v: BigDecimal): BigDecimal? = when (op) {
    Op.START -> v
    Op.ADD -> a.add(v, MC)
    Op.SUB -> a.subtract(v, MC)
    Op.MUL -> a.multiply(v, MC)
    Op.DIV -> if (v.signum() == 0) null else a.divide(v, MC)
    Op.PCT_ADD -> a.multiply(BigDecimal.ONE.add(v.divide(HUNDRED, MC), MC), MC)
    Op.PCT_SUB -> a.multiply(BigDecimal.ONE.subtract(v.divide(HUNDRED, MC), MC), MC)
    Op.VAT_ADD -> a.multiply(BigDecimal.ONE.add(v.divide(HUNDRED, MC), MC), MC)
    Op.VAT_SUB -> a.divide(BigDecimal.ONE.add(v.divide(HUNDRED, MC), MC), MC)
    Op.SPLIT -> if (v.signum() == 0) null else a.divide(v, MC)
}

/** A printed row of the tape. */
data class Row(
    val label: String,
    val amount: String,
    val red: Boolean,
    val kind: Kind,
    val session: Int = -1,
    val line: Int = -1
) {
    enum class Kind { HEADER, LINE, RULE, TOTAL, NOTE, GAP, GHOST }
}

object Fmt {
    private val sym = DecimalFormatSymbols(Locale.US)
    private val plain = DecimalFormat("#,##0.######", sym)
    private val money = DecimalFormat("#,##0.00", sym)

    fun amount(v: BigDecimal?, isMoney: Boolean): String {
        if (v == null) return "ERROR"
        return if (isMoney) money.format(v.setScale(2, RoundingMode.HALF_UP)) else plain.format(v)
    }

    fun pct(v: BigDecimal): String = v.stripTrailingZeros().toPlainString()

    /** At most 12 digits for the LED. */
    fun led(v: BigDecimal?, isMoney: Boolean): String {
        if (v == null) return "Error"
        var x = if (isMoney) v.setScale(2, RoundingMode.HALF_UP) else v.stripTrailingZeros()
        if (x.scale() < 0) x = x.setScale(0)
        val intDigits = x.precision() - x.scale()
        if (intDigits > 12) return "Error"
        val digits = x.toPlainString().count { it.isDigit() }
        if (digits > 12) {
            x = x.setScale((12 - maxOf(intDigits, 1)).coerceAtLeast(0), RoundingMode.HALF_UP)
            if (!isMoney) x = x.stripTrailingZeros()
            if (x.scale() < 0) x = x.setScale(0)
        }
        return x.toPlainString()
    }
}

class Tape {
    val sessions = mutableListOf<Session>()
    var started: Long = System.currentTimeMillis()

    fun open(): Session? = sessions.lastOrNull()?.takeIf { !it.closed }
    fun lastTotal(): BigDecimal? = sessions.lastOrNull { it.closed }?.total

    fun recompute() {
        var prev: BigDecimal? = null
        for (s in sessions) {
            s.after.clear()
            var acc: BigDecimal? = null
            for (l in s.lines) {
                if (l.op == Op.START) {
                    if (l.chained && prev != null) l.value = prev
                    acc = l.value
                } else {
                    acc = acc?.let { applyOp(it, l.op, l.value) }
                }
                s.after.add(acc)
            }
            s.total = acc
            if (s.closed) prev = s.total
        }
    }

    fun clearAll() {
        sessions.clear()
        started = System.currentTimeMillis()
    }

    fun rows(): List<Row> {
        val out = mutableListOf<Row>()
        if (sessions.isEmpty()) return out
        val df = SimpleDateFormat("dd-MM-yy  HH:mm", Locale.US)
        out.add(Row("RETRO CALC", df.format(Date(started)), false, Row.Kind.HEADER))
        out.add(Row("", "", false, Row.Kind.GAP))
        sessions.forEachIndexed { si, s ->
            val m = s.money
            var saved = BigDecimal.ZERO
            var beforeSplit: BigDecimal? = null
            s.lines.forEachIndexed { li, l ->
                val before = if (li == 0) null else s.after.getOrNull(li - 1)
                val after = s.after.getOrNull(li)
                val diff = if (before != null && after != null) after.subtract(before, MC) else null
                val row = when (l.op) {
                    Op.START -> Row(if (l.chained) "↳" else "", Fmt.amount(l.value, m), l.value.signum() < 0, Row.Kind.LINE, si, li)
                    Op.ADD -> Row("+", Fmt.amount(l.value, m), false, Row.Kind.LINE, si, li)
                    Op.SUB -> Row("−", Fmt.amount(l.value, m), true, Row.Kind.LINE, si, li)
                    Op.MUL -> Row("×", Fmt.amount(l.value, false), false, Row.Kind.LINE, si, li)
                    Op.DIV -> Row("÷", Fmt.amount(l.value, false), false, Row.Kind.LINE, si, li)
                    Op.PCT_ADD -> Row("+${Fmt.pct(l.value)}%", "+" + Fmt.amount(diff, true), false, Row.Kind.LINE, si, li)
                    Op.PCT_SUB -> {
                        diff?.let { saved = saved.add(it.negate(), MC) }
                        Row("−${Fmt.pct(l.value)}%", "−" + Fmt.amount(diff?.negate(), true), true, Row.Kind.LINE, si, li)
                    }
                    Op.VAT_ADD -> Row("VAT ${Fmt.pct(l.value)}%", "+" + Fmt.amount(diff, true), false, Row.Kind.LINE, si, li)
                    Op.VAT_SUB -> Row("VAT ${Fmt.pct(l.value)}% OUT", "−" + Fmt.amount(diff?.negate(), true), true, Row.Kind.LINE, si, li)
                    Op.SPLIT -> {
                        beforeSplit = before
                        Row("÷ ${Fmt.pct(l.value)} PEOPLE", "", false, Row.Kind.LINE, si, li)
                    }
                }
                out.add(row)
            }
            if (s.closed) {
                out.add(Row("", "", false, Row.Kind.RULE))
                val last = s.lines.lastOrNull()?.op
                val label = when (last) {
                    Op.SPLIT -> "EACH"
                    Op.VAT_SUB -> "BEFORE VAT"
                    Op.VAT_ADD -> "WITH VAT"
                    else -> "="
                }
                val cur = if (m) " $CURRENCY" else ""
                out.add(Row(label, Fmt.amount(s.total, m) + cur, (s.total?.signum() ?: 0) < 0, Row.Kind.TOTAL, si, -1))
                if (saved.signum() > 0) out.add(Row("YOU SAVE", Fmt.amount(saved, true) + cur, true, Row.Kind.NOTE))
                beforeSplit?.let { out.add(Row("TOTAL", Fmt.amount(it, true) + cur, false, Row.Kind.NOTE)) }
                out.add(Row("", "", false, Row.Kind.GAP))
            }
        }
        return out
    }

    fun asText(): String = rows().joinToString("\n") { r ->
        when (r.kind) {
            Row.Kind.RULE -> "----------------------------"
            Row.Kind.GAP, Row.Kind.GHOST -> ""
            else -> r.label.padEnd(12) + r.amount.padStart(16)
        }
    }
}

/** The keys' logic. Works like a printing adding machine: every committed number prints a line. */
class Calc(val tape: Tape) {
    var entry: String? = null
        private set
    var pending: Op? = null
        private set
    var edit: Pair<Int, Int>? = null
        private set
    private var editBuf = ""
    var onPrint: (() -> Unit)? = null

    private fun parse(s: String): BigDecimal? = s.trimEnd('.').let { if (it.isEmpty() || it == "-") null else it.toBigDecimalOrNull() }

    private fun typed(buf: String, d: String): String {
        val digits = buf.count { it.isDigit() }
        return when (d) {
            "." -> when {
                buf.isEmpty() || buf == "-" -> "${buf}0."
                buf.contains('.') -> buf
                else -> "$buf."
            }
            "00" -> if (buf.isEmpty() || buf == "0" || buf == "-" || digits >= 11) buf.ifEmpty { "0" } else buf + "00"
            else -> when {
                digits >= 12 -> buf
                buf == "0" -> d
                buf == "-0" -> "-$d"
                else -> buf + d
            }
        }
    }

    fun digit(d: String) {
        if (edit != null) { editBuf = typed(editBuf, d); return }
        entry = typed(entry ?: "", d)
    }

    private fun print() {
        tape.recompute()
        onPrint?.invoke()
    }

    /** Makes sure there's an open sum and the typed number is on it. */
    private fun commitEntry(): Session {
        val x = entry?.let { parse(it) }
        var s = tape.open()
        if (s == null) {
            val last = tape.lastTotal()
            s = Session(System.currentTimeMillis())
            s.lines.add(Line(Op.START, x ?: last ?: BigDecimal.ZERO, chained = x == null && last != null))
            tape.sessions.add(s)
        } else if (x != null) {
            val p = pending
            if (p != null) {
                s.lines.add(Line(p, x))
            } else {
                s.closed = true
                tape.recompute()
                s = Session(System.currentTimeMillis())
                s.lines.add(Line(Op.START, x))
                tape.sessions.add(s)
            }
        }
        entry = null
        pending = null
        return s
    }

    fun op(o: Op) {
        if (edit != null) return
        if (entry == null && tape.open() != null && pending != null) {
            pending = o           // changed your mind about the operator
            return
        }
        commitEntry()
        pending = o
        print()
    }

    fun equals() {
        if (edit != null) { commitEdit(); return }
        val s = tape.open()
        if (s == null && entry == null) return
        val x = entry?.let { parse(it) }
        val p = pending
        if (s != null && p != null && x == null) {
            // "200 + =" : drop the dangling operator
            pending = null
            s.closed = true
            print()
            return
        }
        commitEntry().closed = true
        print()
    }

    fun vat(add: Boolean) {
        if (edit != null) return
        val s = commitEntry()
        s.lines.add(Line(if (add) Op.VAT_ADD else Op.VAT_SUB, VAT_RATE))
        s.closed = true
        print()
    }

    fun percent() {
        if (edit != null) return
        val x = entry?.let { parse(it) } ?: return
        val s = tape.open()
        val p = pending
        if (s != null && p != null) {
            val line = when (p) {
                Op.ADD -> Line(Op.PCT_ADD, x)
                Op.SUB -> Line(Op.PCT_SUB, x)
                Op.MUL -> Line(Op.MUL, x.divide(HUNDRED, MC))
                Op.DIV -> Line(Op.DIV, x.divide(HUNDRED, MC))
                else -> Line(p, x)
            }
            s.lines.add(line)
            entry = null
            pending = null
            print()
        } else {
            entry = x.divide(HUNDRED, MC).stripTrailingZeros().toPlainString()
        }
    }

    fun negate() {
        if (edit != null) {
            editBuf = if (editBuf.startsWith("-")) editBuf.drop(1) else "-$editBuf"
            return
        }
        val e = entry ?: return
        entry = if (e.startsWith("-")) e.drop(1) else "-$e"
    }

    fun back() {
        if (edit != null) { editBuf = editBuf.dropLast(1); return }
        val e = entry
        if (e != null) {
            val n = e.dropLast(1)
            entry = if (n.isEmpty() || n == "-") null else n
        } else if (pending != null) {
            pending = null
        }
    }

    /** Pale, not-yet-printed lines: the number being typed and the total so far. */
    fun ghostRows(): List<Row> {
        if (edit != null) return emptyList()
        val s = tape.open() ?: return emptyList()
        val run = s.after.lastOrNull() ?: return emptyList()
        val p = pending
        val x = entry?.let { parse(it) }
        if (p != null && x != null) {
            val total = applyOp(run, p, x)
            val money = s.money || p in MONEY_OPS
            val label = when (p) {
                Op.ADD -> "+"
                Op.SUB -> "\u2212"
                Op.MUL -> "\u00D7"
                Op.DIV -> "\u00F7"
                Op.PCT_ADD -> "+${Fmt.pct(x)}%"
                Op.PCT_SUB -> "\u2212${Fmt.pct(x)}%"
                Op.SPLIT -> "\u00F7 ${Fmt.pct(x)} PEOPLE"
                else -> ""
            }
            val amount = if (p in MONEY_OPS) "" else Fmt.amount(x, s.money)
            return listOf(Row(label, amount, false, Row.Kind.GHOST), Row("SO FAR", Fmt.amount(total, money), false, Row.Kind.GHOST))
        }
        return listOf(Row("SO FAR", Fmt.amount(run, s.money), false, Row.Kind.GHOST))
    }

    /** Throws away the whole sum being worked on (not the printed ones). */
    fun clearSum() {
        edit = null
        entry = null
        pending = null
        tape.open()?.let { tape.sessions.remove(it); print() }
    }

    fun clear() {
        if (edit != null) { edit = null; return }
        if (entry != null) { entry = null; return }
        val s = tape.open()
        if (s != null) {
            tape.sessions.remove(s)
            pending = null
            print()
        }
    }

    fun startEdit(session: Int, line: Int) {
        val s = tape.sessions.getOrNull(session) ?: return
        if (line !in s.lines.indices) return
        edit = session to line
        editBuf = ""
    }

    private fun commitEdit() {
        val (si, li) = edit ?: return
        val v = parse(editBuf)
        if (v != null) {
            val l = tape.sessions[si].lines[li]
            l.value = v
            l.chained = false
        }
        edit = null
        print()
    }

    fun editLabel(): String? {
        val (si, li) = edit ?: return null
        val l = tape.sessions.getOrNull(si)?.lines?.getOrNull(li) ?: return null
        return when (l.op) {
            Op.PCT_ADD, Op.PCT_SUB, Op.VAT_ADD, Op.VAT_SUB -> "EDIT %"
            Op.SPLIT -> "EDIT PEOPLE"
            else -> "EDIT"
        }
    }

    /** What the red LEDs show, and whether it's money. */
    fun display(): Pair<String, Boolean> {
        edit?.let { (si, li) ->
            val l = tape.sessions[si].lines[li]
            return (editBuf.ifEmpty { Fmt.led(l.value, false) }) to false
        }
        entry?.let { return it to false }
        val s = tape.open()
        if (s != null) return Fmt.led(s.after.lastOrNull(), s.money) to s.money
        val last = tape.sessions.lastOrNull()
        if (last != null) return Fmt.led(last.total, last.money) to last.money
        return "0" to false
    }

    fun pendingSymbol(): String = when (pending) {
        Op.ADD -> "+"
        Op.SUB -> "−"
        Op.MUL -> "×"
        Op.DIV -> "÷"
        Op.PCT_ADD -> "+%"
        Op.PCT_SUB -> "−%"
        Op.SPLIT -> "SPLIT"
        else -> ""
    }
}
