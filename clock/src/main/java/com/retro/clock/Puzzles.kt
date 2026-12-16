package com.retro.clock

import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import kotlin.math.min
import kotlin.random.Random

/** Shakes a view side to side: "wrong". */
fun View.shake() {
    ObjectAnimator.ofFloat(this, View.TRANSLATION_X, 0f, -24f, 20f, -14f, 8f, 0f).setDuration(360).start()
    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

/** Centered glowing nixie-style text, optionally in a dark recessed well. */
class GlowText(c: Context, sizeDp: Float, private val inWell: Boolean = false) : View(c) {
    var text: String = ""
        set(v) { field = v; invalidate() }
    private val p = glowPaint(c, sizeDp).apply { textAlign = Paint.Align.CENTER }
    private val base = c.dp(sizeDp)
    private val r = RectF()

    override fun onDraw(canvas: Canvas) {
        if (inWell) {
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.well(context, r, context.dp(10f))
        }
        val lines = text.split("\n")
        val maxLine = lines.maxByOrNull { it.length } ?: ""
        p.fit(maxLine, width * 0.9f, base)
        val lh = p.textSize * 1.25f
        var y = height / 2f - lh * (lines.size - 1) / 2f + p.textSize * 0.35f
        for (l in lines) { canvas.drawText(l, width / 2f, y, p); y += lh }
    }
}

/** A row of jewel lamps showing progress. */
class ProgressLamps(c: Context, private val count: Int) : View(c) {
    var lit = 0
        set(v) { field = v; invalidate() }
    private val on = Look.bmp(c, R.drawable.lamp_on)
    private val off = Look.bmp(c, R.drawable.lamp_off)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    override fun onDraw(canvas: Canvas) {
        val size = min(height.toFloat(), context.dp(40f))
        val gap = size * 0.25f
        val total = count * size + (count - 1) * gap
        var x = (width - total) / 2
        for (i in 0 until count) {
            r.set(x, (height - size) / 2, x + size, (height + size) / 2)
            canvas.drawBitmap(if (i < lit) on else off, null, r, bmp)
            x += size + gap
        }
    }
}

/** Chrome push buttons for typing answers: 1–9, ⌫, 0, OK. */
class ChromePad(c: Context, private val onKey: (String) -> Unit) : View(c) {
    private val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
    private var pressed = -1
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }

    private fun cell(i: Int): Triple<Float, Float, Float> {
        val cw = width / 3f
        val ch = height / 4f
        return Triple(cw * (i % 3 + 0.5f), ch * (i / 3 + 0.5f), min(cw, ch) * 0.40f)
    }

    override fun onDraw(canvas: Canvas) {
        for (i in keys.indices) {
            val (x, y, r) = cell(i)
            val down = i == pressed
            canvas.drawCircle(x + r * 0.06f, y + r * 0.12f, r * 1.04f, shadow)
            cap.shader = RadialGradient(x - r * 0.35f, y - r * 0.45f, r * 1.7f,
                if (down) intArrayOf(Color.rgb(150, 152, 158), Color.rgb(80, 82, 88), Color.rgb(30, 31, 34))
                else intArrayOf(Color.rgb(235, 236, 240), Color.rgb(130, 133, 140), Color.rgb(40, 42, 46)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r, cap)
            ring.strokeWidth = r * 0.07f
            ring.shader = LinearGradient(x - r, y - r, x + r, y + r, Color.argb(200, 255, 255, 255), Color.argb(200, 0, 0, 0), Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r * 0.97f, ring)
            text.textSize = if (keys[i].length > 1) r * 0.5f else r * 0.72f
            text.color = if (keys[i] == "OK") Color.rgb(170, 60, 10) else Color.rgb(28, 29, 32)
            canvas.drawText(keys[i], x, y + text.textSize * 0.36f, text)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = keys.indices.firstOrNull { i ->
                    val (x, y, r) = cell(i)
                    (e.x - x) * (e.x - x) + (e.y - y) * (e.y - y) < r * r * 1.5f
                } ?: -1
                if (pressed >= 0) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    Sfx.click(context)
                    onKey(keys[pressed])
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
                pressed = -1
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Base for the wake-up puzzles. */
abstract class Puzzle(c: Context) : LinearLayout(c) {
    var onSolved: (() -> Unit)? = null
    abstract val title: String
    protected val ticks = Handler(Looper.getMainLooper())
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    override fun onDetachedFromWindow() {
        ticks.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}

/** Three hard sums in a row. A wrong answer gives you a new sum. */
class MathPuzzle(c: Context, private val level: Int = 2) : Puzzle(c) {
    private val need = level + 1
    override val title = if (need == 1) "SOLVE THE SUM" else "SOLVE $need SUMS"
    private var done = 0
    private var answer = 0
    private var typed = ""
    private val lamps = ProgressLamps(c, need)
    private val problem = GlowText(c, 34f)
    private val entry = GlowText(c, 40f, inWell = true)

    init {
        addView(lamps, LayoutParams(-1, c.dpi(36)))
        addView(problem, LayoutParams(-1, c.dpi(70)).apply { topMargin = c.dpi(6) })
        addView(entry, LayoutParams(c.dpi(220), c.dpi(70)).apply { topMargin = c.dpi(4); bottomMargin = c.dpi(8) })
        addView(ChromePad(c) { key(it) }, LayoutParams(-1, 0, 1f))
        next()
    }

    private fun next() {
        val r = Random
        val (q, a) = if (level == 0) {
            val x = r.nextInt(12, 60); val y = r.nextInt(12, 40); "$x + $y" to x + y
        } else if (level == 1) {
            val x = r.nextInt(12, 30); val y = r.nextInt(3, 8); "$x \u00D7 $y" to x * y
        } else when (r.nextInt(4)) {
            0 -> { val x = r.nextInt(13, 50); val y = r.nextInt(6, 10); val z = r.nextInt(101, 500); "$x × $y + $z" to x * y + z }
            1 -> { val x = r.nextInt(13, 50); val y = r.nextInt(6, 10); val z = r.nextInt(11, 100); "$x × $y − $z" to x * y - z }
            2 -> { val x = r.nextInt(11, 61); val y = r.nextInt(11, 61); val z = r.nextInt(3, 10); "($x + $y) × $z" to (x + y) * z }
            else -> { val qn = r.nextInt(21, 100); val y = r.nextInt(3, 10); val z = r.nextInt(11, 100); "${qn * y} ÷ $y + $z" to qn + z }
        }
        problem.text = "$q ="
        answer = a
        typed = ""
        entry.text = "_"
    }

    private fun key(k: String) {
        when (k) {
            "⌫" -> typed = typed.dropLast(1)
            "OK" -> {
                if (typed.toIntOrNull() == answer) {
                    done++
                    lamps.lit = done
                    if (done >= need) { onSolved?.invoke(); return }
                    next()
                } else {
                    entry.shake()
                    next()
                }
                return
            }
            else -> if (typed.length < 6) typed += k
        }
        entry.text = typed.ifEmpty { "_" }
    }
}

/** Watch eight lamps light up in order, then repeat it. A mistake starts a new pattern. */
class MemoryPuzzle(c: Context, level: Int = 2) : Puzzle(c) {
    override val title = "REPEAT THE PATTERN"
    private val length = 4 + 2 * level
    private val info = GlowText(c, 22f)
    private val grid = LampGrid(c) { tapped(it) }
    private var seq = IntArray(0)
    private var pos = 0
    private var showing = false

    init {
        addView(info, LayoutParams(-1, c.dpi(56)))
        addView(grid, LayoutParams(-1, 0, 1f).apply { setMargins(c.dpi(8), c.dpi(8), c.dpi(8), c.dpi(8)) })
        ticks.postDelayed({ newRound() }, 600)
    }

    private fun newRound() {
        val s = IntArray(length)
        for (i in 0 until length) {
            var v: Int
            do { v = Random.nextInt(16) } while (i > 0 && v == s[i - 1])
            s[i] = v
        }
        seq = s
        pos = 0
        showing = true
        info.text = "WATCH THE LAMPS"
        for (i in 0 until length) {
            ticks.postDelayed({ grid.flash(seq[i], 420); Sfx.click(context) }, 500L + i * 620L)
        }
        ticks.postDelayed({ showing = false; info.text = "NOW REPEAT IT  ·  0/$length" }, 500L + length * 620L)
    }

    private fun tapped(i: Int) {
        if (showing) return
        grid.flash(i, 200)
        Sfx.click(context)
        if (i == seq[pos]) {
            pos++
            info.text = "NOW REPEAT IT  ·  $pos/$length"
            if (pos == length) { showing = true; ticks.postDelayed({ onSolved?.invoke() }, 300) }
        } else {
            showing = true
            info.text = "WRONG — NEW PATTERN"
            grid.shake()
            grid.blinkAll()
            ticks.postDelayed({ newRound() }, 1400)
        }
    }
}

class LampGrid(c: Context, private val onTap: (Int) -> Unit) : View(c) {
    private val on = Look.bmp(c, R.drawable.lamp_on)
    private val off = Look.bmp(c, R.drawable.lamp_off)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val lit = BooleanArray(16)
    private val ticks = Handler(Looper.getMainLooper())
    private val r = RectF()

    fun flash(i: Int, ms: Long) {
        lit[i] = true
        invalidate()
        ticks.postDelayed({ lit[i] = false; invalidate() }, ms)
    }

    fun blinkAll() {
        for (k in 0..3) ticks.postDelayed({ lit.fill(k % 2 == 0); invalidate() }, k * 220L)
    }

    private fun cell(): Float = min(width, height) / 4f

    override fun onDraw(canvas: Canvas) {
        val c = cell()
        val ox = (width - c * 4) / 2
        val oy = (height - c * 4) / 2
        for (i in 0 until 16) {
            val x = ox + (i % 4) * c
            val y = oy + (i / 4) * c
            r.set(x + c * 0.06f, y + c * 0.06f, x + c * 0.94f, y + c * 0.94f)
            canvas.drawBitmap(if (lit[i]) on else off, null, r, bmp)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val c = cell()
            val col = ((e.x - (width - c * 4) / 2) / c).toInt()
            val row = ((e.y - (height - c * 4) / 2) / c).toInt()
            if (col in 0..3 && row in 0..3) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                performClick()
                onTap(row * 4 + col)
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** The classic 8-tile slide puzzle, well shuffled. */
class SlidePuzzle(c: Context, level: Int = 2) : Puzzle(c) {
    override val title = "PUT 1–8 IN ORDER"
    private val info = GlowText(c, 20f)
    private val board = SlideBoard(c, listOf(14, 36, 90)[level.coerceIn(0, 2)], { moves -> info.text = "MOVES  $moves" }) { onSolved?.invoke() }

    init {
        info.text = "TAP A TILE NEXT TO THE GAP"
        addView(info, LayoutParams(-1, c.dpi(48)))
        addView(board, LayoutParams(-1, 0, 1f).apply { setMargins(c.dpi(8), c.dpi(8), c.dpi(8), c.dpi(8)) })
    }
}

class SlideBoard(c: Context, shuffles: Int, private val onMove: (Int) -> Unit, private val onDone: () -> Unit) : View(c) {
    private val tile = Look.bmp(c, R.drawable.slide_tile)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val tray = RectF()
    private val r = RectF()
    private val cells = IntArray(9) { (it + 1) % 9 }   // 1..8, 0 = gap
    private var moves = 0
    private var animTile = -1
    private var animFrom = 0
    private var animT = 1f
    private var finished = false

    init {
        var gap = 8
        var last = -1
        repeat(shuffles) {
            val options = neighbours(gap).filter { it != last }
            val pick = options[Random.nextInt(options.size)]
            cells[gap] = cells[pick]; cells[pick] = 0
            last = gap; gap = pick
        }
        if (solved()) { cells[gap] = cells[neighbours(gap)[0]]; cells[neighbours(gap)[0]] = 0 }
    }

    private fun neighbours(i: Int): List<Int> {
        val out = ArrayList<Int>(4)
        val x = i % 3
        val y = i / 3
        if (x > 0) out.add(i - 1)
        if (x < 2) out.add(i + 1)
        if (y > 0) out.add(i - 3)
        if (y < 2) out.add(i + 3)
        return out
    }

    private fun solved() = (0 until 8).all { cells[it] == it + 1 } && cells[8] == 0

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val ox = (width - size) / 2
        val oy = (height - size) / 2
        tray.set(ox, oy, ox + size, oy + size)
        canvas.well(context, tray, context.dp(12f))
        val pad = size * 0.03f
        val c = (size - 2 * pad) / 3
        for (i in 0 until 9) {
            val v = cells[i]
            if (v == 0) continue
            var x = ox + pad + (i % 3) * c
            var y = oy + pad + (i / 3) * c
            if (v == animTile && animT < 1f) {
                val fx = ox + pad + (animFrom % 3) * c
                val fy = oy + pad + (animFrom / 3) * c
                x = fx + (x - fx) * animT
                y = fy + (y - fy) * animT
            }
            r.set(x + c * 0.02f, y + c * 0.02f, x + c * 0.98f, y + c * 0.98f)
            canvas.drawBitmap(tile, null, r, bmp)
            num.textSize = c * 0.42f
            canvas.etched(v.toString(), r.centerX(), r.centerY() + num.textSize * 0.36f, num,
                if (finished) Look.GLOW else Look.LABEL)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN || finished) return true
        val size = min(width, height).toFloat()
        val pad = size * 0.03f
        val c = (size - 2 * pad) / 3
        val col = ((e.x - (width - size) / 2 - pad) / c).toInt()
        val row = ((e.y - (height - size) / 2 - pad) / c).toInt()
        if (col !in 0..2 || row !in 0..2) return true
        val i = row * 3 + col
        val gap = cells.indexOf(0)
        if (gap !in neighbours(i)) return true
        animTile = cells[i]
        animFrom = i
        cells[gap] = cells[i]
        cells[i] = 0
        moves++
        onMove(moves)
        Sfx.click(context)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 110
            addUpdateListener { animT = it.animatedValue as Float; invalidate() }
            start()
        }
        if (solved()) {
            finished = true
            Handler(Looper.getMainLooper()).postDelayed({ onDone() }, 450)
        }
        performClick()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Dial an 8-digit code on the rotary dial. One wrong digit and you get a new code. */
class DialCodePuzzle(c: Context, level: Int = 2) : Puzzle(c) {
    private val len = 4 + 2 * level.coerceIn(0, 2)
    override val title = "DIAL THE CODE"
    private val codeView = GlowText(c, 30f, inWell = true)
    private val typedView = GlowText(c, 24f)
    private var code = ""
    private var pos = 0

    init {
        addView(codeView, LayoutParams(-1, c.dpi(64)).apply { setMargins(c.dpi(12), 0, c.dpi(12), 0) })
        addView(typedView, LayoutParams(-1, c.dpi(44)))
        addView(RotaryDialView(c).apply { onDigit = { d -> digit(d) } }, LayoutParams(-1, 0, 1f))
        newCode()
    }

    private fun newCode() {
        code = (1..len).map { Random.nextInt(10) }.joinToString("")
        pos = 0
        codeView.text = code.toList().joinToString(" ")
        typedView.text = "_ ".repeat(len).trim()
    }

    private fun digit(d: Char) {
        if (d == code[pos]) {
            pos++
            typedView.text = (code.take(pos).toList() + List(len - pos) { '_' }).joinToString(" ")
            if (pos == code.length) ticks.postDelayed({ onSolved?.invoke() }, 300)
        } else {
            typedView.shake()
            ticks.postDelayed({ newCode() }, 350)
        }
    }
}


/** Hold for three seconds to switch the alarm off without solving the puzzle. */
class EmergencyHold(c: Context, private val onDone: () -> Unit) : View(c) {
    private var start = 0L
    private var held = false
    private var fired = false
    private val r = RectF()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 24, 27) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(150, 34, 20) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.rgb(90, 40, 30) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }

    init { contentDescription = "Emergency off: hold for three seconds" }

    private fun progress(): Float = if (!held) 0f else ((android.os.SystemClock.uptimeMillis() - start) / 3000f).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = h / 2
        r.set(0f, 0f, w, h)
        canvas.drawRoundRect(r, rad, rad, bg)
        val p = progress()
        if (p > 0f) {
            canvas.save()
            canvas.clipRect(0f, 0f, w * p, h)
            canvas.drawRoundRect(r, rad, rad, fill)
            canvas.restore()
        }
        edge.strokeWidth = context.dp(1.5f)
        canvas.drawRoundRect(r, rad, rad, edge)
        val label = when {
            fired -> "ALARM OFF"
            held -> "KEEP HOLDING\u2026  ${3 - (p * 3).toInt()}"
            else -> "EMERGENCY OFF  \u00B7  HOLD 3 SEC"
        }
        text.fit(label, w * 0.9f, context.dp(11f))
        canvas.etched(label, w / 2, h / 2 + text.textSize * 0.36f, text, if (held) Look.GLOW_SOFT else Look.LABEL_DIM)
        if (held && !fired) {
            if (p >= 1f) {
                fired = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDone()
            } else postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fired) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = true
                start = android.os.SystemClock.uptimeMillis()
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
