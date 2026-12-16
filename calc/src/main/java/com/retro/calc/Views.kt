package com.retro.calc

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

object Look {
    val LED_ON = Color.rgb(255, 58, 34)
    val LED_OFF = Color.rgb(46, 7, 5)
    val INK = Color.rgb(43, 37, 53)
    val RED_INK = Color.rgb(179, 38, 30)
    val ENGRAVE_FILL = Color.rgb(70, 74, 80)
    val ENGRAVE_LIGHT = Color.argb(230, 255, 255, 255)
    val ENGRAVE_DARK = Color.argb(150, 20, 22, 26)

    private var dot: Typeface? = null
    private var brand: Typeface? = null
    private var legend: Typeface? = null
    fun dot(c: Context) = dot ?: c.resources.getFont(R.font.dotgothic).also { dot = it }
    private var printer: Typeface? = null
    /** Dot-matrix printer lettering for the tape. */
    fun printer(c: Context) = printer ?: c.resources.getFont(R.font.doto).also { printer = it }
    fun brand(c: Context) = brand ?: c.resources.getFont(R.font.michroma).also { brand = it }
    fun legend(c: Context) = legend ?: c.resources.getFont(R.font.barlow).also { legend = it }

    private val bitmaps = HashMap<Int, Bitmap>()
    fun bmp(c: Context, id: Int): Bitmap = bitmaps.getOrPut(id) {
        BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }
}

fun Canvas.engraved(text: String, x: Float, y: Float, p: Paint, depth: Float) {
    val keep = p.color
    p.color = Look.ENGRAVE_LIGHT; drawText(text, x + depth, y + depth, p)
    p.color = Look.ENGRAVE_DARK; drawText(text, x - depth * 0.6f, y - depth * 0.6f, p)
    p.color = Look.ENGRAVE_FILL; drawText(text, x, y, p)
    p.color = keep
}

fun Paint.fit(text: String, maxW: Float, start: Float) {
    textSize = start
    while (textSize > 6f && measureText(text) > maxW) textSize *= 0.94f
}

// ------------------------------------------------------------------ body

/** Brushed aluminium face with a black edge and the printer slot along the top. */
class BodyLayout(c: Context) : LinearLayout(c) {
    private val alu = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(Look.bmp(c, R.drawable.aluminium), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 21, 23) }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(8, 8, 9) }
    private val slotLip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 255, 255, 255) }
    private val r = RectF()
    val slotTop: Float get() = context.dp(10f)

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = context.dp(30f)
        val e = context.dp(5f)
        r.set(0f, 0f, w, h + rad)
        canvas.drawRoundRect(r, rad, rad, edge)
        r.set(e, e, w - e, h + rad)
        canvas.drawRoundRect(r, rad - e, rad - e, alu)
        shine.strokeWidth = context.dp(1.5f)
        shine.shader = LinearGradient(0f, 0f, 0f, h * 0.4f, Color.argb(200, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        r.set(e + 1, e + 1, w - e - 1, h + rad)
        canvas.drawRoundRect(r, rad - e, rad - e, shine)
        // printer slot
        val sw = min(w * 0.76f, context.dp(320f)) + context.dp(14f)
        r.set((w - sw) / 2, slotTop, (w + sw) / 2, slotTop + context.dp(9f))
        canvas.drawRoundRect(r, context.dp(4.5f), context.dp(4.5f), slot)
        r.set((w - sw) / 2 + context.dp(4f), slotTop + context.dp(9f), (w + sw) / 2 - context.dp(4f), slotTop + context.dp(10.5f))
        canvas.drawRect(r, slotLip)
    }
}

// ------------------------------------------------------------------ red LED display

class LedDisplay(c: Context) : View(c) {
    private var text = "0"
    private var left = ""
    private var right = ""
    private val cells = 12

    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(6, 6, 7) }
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.LED_ON }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.LED_OFF }
    private val lens = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(70, 0, 0, 0) }
    private val tiny = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Look.dot(c); color = Look.LED_ON
        setShadowLayer(c.dp(4f), 0f, 0f, Color.argb(200, 255, 40, 10))
    }
    private val path = Path()
    private val r = RectF()

    fun show(t: String, l: String, rt: String) {
        if (t == text && l == left && rt == right) return
        text = t; left = l; right = rt
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glass.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(34, 4, 3), Color.rgb(14, 1, 1), Shader.TileMode.CLAMP)
        gloss.shader = LinearGradient(0f, 0f, w * 0.5f, h.toFloat(), Color.argb(38, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        on.setShadowLayer(context.dp(5f), 0f, 0f, Color.argb(220, 255, 30, 0))
    }

    /** Segment masks: a b c d e f g (bit 0..6). */
    private fun mask(ch: Char): Int = when (ch) {
        '0' -> 0b0111111; '1' -> 0b0000110; '2' -> 0b1011011; '3' -> 0b1001111
        '4' -> 0b1100110; '5' -> 0b1101101; '6' -> 0b1111101; '7' -> 0b0000111
        '8' -> 0b1111111; '9' -> 0b1101111; '-' -> 0b1000000; 'E' -> 0b1111001
        'r' -> 0b1010000; 'o' -> 0b1011100; else -> 0
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = context.dp(10f)
        r.set(0f, 0f, w, h)
        canvas.drawRoundRect(r, rad, rad, bezel)
        val b = context.dp(6f)
        r.set(b, b, w - b, h - b)
        canvas.drawRoundRect(r, rad - 3, rad - 3, glass)

        // lay the characters out right-aligned in 12 cells; a '.' belongs to the digit before it
        val chars = ArrayList<Pair<Char, Boolean>>()
        for (ch in text) {
            if (ch == '.') {
                if (chars.isEmpty()) chars.add('0' to true) else chars[chars.size - 1] = chars.last().first to true
            } else chars.add(ch to false)
        }
        while (chars.size > cells) chars.removeAt(0)
        val pad = context.dp(14f)
        val cw = (w - 2 * pad) / cells
        val dh = h * 0.46f
        val dw = min(cw * 0.6f, dh * 0.55f)
        val top = h * 0.36f
        val t = dw * 0.2f
        for (i in 0 until cells) {
            val idx = i - (cells - chars.size)
            val (ch, dp) = if (idx >= 0) chars[idx] else (' ' to false)
            val cx = pad + cw * i + (cw - dw) / 2
            // bubble lens
            r.set(pad + cw * i + cw * 0.06f, top - dh * 0.22f, pad + cw * (i + 1) - cw * 0.06f, top + dh * 1.22f)
            lens.shader = RadialGradient(r.centerX() - r.width() * 0.2f, r.top + r.height() * 0.22f, r.width() * 0.9f,
                Color.argb(46, 255, 200, 190), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawOval(r, lens)
            canvas.drawOval(r, lensRim)
            canvas.save()
            canvas.translate(cx, top)
            canvas.skew(-0.12f, 0f)
            canvas.translate(dh * 0.12f, 0f)
            val m = mask(ch)
            for (s in 0..6) seg(canvas, s, dw, dh, t, if (m and (1 shl s) != 0) on else off)
            canvas.drawCircle(dw + t * 1.1f - dh * 0.12f, dh, t * 0.55f, if (dp) on else off)
            canvas.restore()
        }
        tiny.textSize = h * 0.14f
        tiny.textAlign = Paint.Align.LEFT
        canvas.drawText(left, pad, h * 0.26f, tiny)
        tiny.textAlign = Paint.Align.RIGHT
        canvas.drawText(right, w - pad, h * 0.26f, tiny)
        r.set(b, b, w - b, h - b)
        canvas.drawRoundRect(r, rad - 3, rad - 3, gloss)
    }

    private fun seg(c: Canvas, s: Int, w: Float, h: Float, t: Float, p: Paint) {
        val g = t * 0.18f
        val half = h / 2
        when (s) {
            0 -> hseg(c, g, w - g, 0f, t, p)
            1 -> vseg(c, w, g, half - g, t, p)
            2 -> vseg(c, w, half + g, h - g, t, p)
            3 -> hseg(c, g, w - g, h, t, p)
            4 -> vseg(c, 0f, half + g, h - g, t, p)
            5 -> vseg(c, 0f, g, half - g, t, p)
            6 -> hseg(c, g, w - g, half, t, p)
        }
    }

    private fun hseg(c: Canvas, x0: Float, x1: Float, y: Float, t: Float, p: Paint) {
        val k = t / 2
        path.reset()
        path.moveTo(x0, y); path.lineTo(x0 + k, y - k); path.lineTo(x1 - k, y - k)
        path.lineTo(x1, y); path.lineTo(x1 - k, y + k); path.lineTo(x0 + k, y + k); path.close()
        c.drawPath(path, p)
    }

    private fun vseg(c: Canvas, x: Float, y0: Float, y1: Float, t: Float, p: Paint) {
        val k = t / 2
        path.reset()
        path.moveTo(x, y0); path.lineTo(x + k, y0 + k); path.lineTo(x + k, y1 - k)
        path.lineTo(x, y1); path.lineTo(x - k, y1 - k); path.lineTo(x - k, y0 + k); path.close()
        c.drawPath(path, p)
    }
}

// ------------------------------------------------------------------ rubber keys

class RubberKey(c: Context, private val label: String, private val kind: Kind, private val onLong: (() -> Unit)? = null, private val onPress: () -> Unit) : View(c) {
    private val holdRun = Runnable { onLong?.let { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); it() } }
    enum class Kind { DIGIT, OP, FN }

    private val up = Look.bmp(c, R.drawable.rubber_key)
    private val down = Look.bmp(c, R.drawable.rubber_key_down)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Look.legend(c)
        textAlign = Paint.Align.CENTER
        color = if (kind == Kind.FN) Color.rgb(255, 104, 72) else Color.rgb(232, 232, 236)
    }
    private var pressed = false
    private val dst = RectF()

    init { contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val s = min(width / up.width.toFloat(), height / up.height.toFloat())
        val bw = up.width * s
        val bh = up.height * s
        dst.set((width - bw) / 2, (height - bh) / 2, (width + bw) / 2, (height + bh) / 2)
        canvas.drawBitmap(if (pressed) down else up, null, dst, bmp)
        val face = bh * 0.74f
        val size = when (kind) {
            Kind.DIGIT -> face * 0.46f
            Kind.OP -> face * 0.52f
            Kind.FN -> face * 0.30f
        }
        text.fit(label, bw * 0.62f, size)
        val cy = dst.top + bh * (if (pressed) 0.47f else 0.445f)
        canvas.drawText(label, dst.centerX(), cy + text.textSize * 0.36f, text)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                invalidate()
                animate().cancel()
                animate().scaleX(1.035f).scaleY(0.93f).setDuration(55).setInterpolator(DecelerateInterpolator()).start()
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                Sfx.thock(context)
                performClick()
                onPress()
                if (onLong != null) postDelayed(holdRun, 550)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdRun)
                pressed = false
                invalidate()
                animate().cancel()
                animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(3.2f)).start()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

// ------------------------------------------------------------------ SIMPLE / FULL slide switch

class ModeSwitch(c: Context, initial: Boolean, private val onChange: (Boolean) -> Unit) : View(c) {
    private var full = initial
    private var knob = if (initial) 1f else 0f
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(16, 16, 18) }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ridge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 0, 0, 0); strokeWidth = 2f }
    private val r = RectF()

    init {
        isClickable = true
        contentDescription = "Simple or full mode"
        setOnClickListener {
            full = !full
            Sfx.thock(context)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            ValueAnimator.ofFloat(knob, if (full) 1f else 0f).apply {
                duration = 160
                addUpdateListener { knob = it.animatedValue as Float; invalidate() }
                start()
            }
            onChange(full)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val tw = w * 0.36f
        val th = h * 0.36f
        val tx = (w - tw) / 2
        val ty = h * 0.18f
        label.fit("SIMPLE", tx - context.dp(10f), h * 0.22f)
        canvas.engraved("SIMPLE", tx / 2, ty + th * 0.8f, label, context.dp(0.6f))
        canvas.engraved("FULL", w - tx / 2, ty + th * 0.8f, label, context.dp(0.6f))
        r.set(tx, ty, tx + tw, ty + th)
        canvas.drawRoundRect(r, th / 2, th / 2, track)
        val kw = tw * 0.5f
        val kx = tx + (tw - kw) * knob
        r.set(kx, ty - th * 0.12f, kx + kw, ty + th * 1.12f)
        knobPaint.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(Color.rgb(250, 250, 252), Color.rgb(170, 174, 180), Color.rgb(90, 92, 96)), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, th * 0.3f, th * 0.3f, knobPaint)
        for (k in 1..3) {
            val x = r.left + r.width() * k / 4f
            canvas.drawLine(x, r.top + th * 0.25f, x, r.bottom - th * 0.25f, ridge)
        }
        val sub = if (full) "VAT \u00b7 % \u00b7 SPLIT \u00b7 TAPES" else "EVERYDAY SUMS"
        label.fit(sub, w - context.dp(4f), h * 0.16f)
        canvas.engraved(sub, w / 2, h * 0.92f, label, context.dp(0.5f))
    }
}

// ------------------------------------------------------------------ the printed paper tape

class TapeView(c: Context) : View(c) {
    var rows: List<Row> = emptyList()
        private set
    var editRef: Pair<Int, Int>? = null
        set(v) { field = v; invalidate() }
    var ghost: List<Row> = emptyList()
        set(g) { if (g != field) { field = g; invalidate() } }
    var onRowTap: ((Row) -> Unit)? = null
    var onTear: (() -> Unit)? = null

    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(Look.bmp(c, R.drawable.paper), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.printer(c) }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.argb(150, 43, 37, 53); strokeWidth = c.dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(c.dp(4f), c.dp(3f)), 0f)
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 220, 60) }
    private val edgeShade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slotShade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Look.dot(c); color = Color.argb(120, 220, 220, 225); textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val r = RectF()

    private var scroll = 0f     // paper pulled back down to read older lines
    private var pull = 0f       // paper pulled up, ready to tear
    private var feed = 0f       // freshly printed paper still coming out
    private var flyAway = 0f
    private var anim: ValueAnimator? = null

    private val rowH get() = context.dp(27f)
    private fun hOf(k: Row.Kind) = when (k) { Row.Kind.GAP -> rowH * 0.6f; Row.Kind.RULE -> rowH * 0.55f; else -> rowH }
    private val tornEdge get() = context.dp(16f)
    private fun stripW() = min(width * 0.76f, context.dp(320f))
    private fun contentH() = (rows + ghost).sumOf { hOf(it.kind).toDouble() }.toFloat() + tornEdge + context.dp(10f)

    fun setRows(newRows: List<Row>, printed: Boolean) {
        val before = contentH()
        rows = newRows
        val grew = contentH() - before
        if (printed && grew > 0f) {
            anim?.cancel()
            scroll = 0f
            feed = grew
            anim = ValueAnimator.ofFloat(grew, 0f).apply {
                duration = 300
                interpolator = DecelerateInterpolator()
                addUpdateListener { feed = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        slotShade.shader = LinearGradient(0f, h - context.dp(18f), 0f, h.toFloat(), Color.TRANSPARENT, Color.argb(150, 0, 0, 0), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = stripW()
        val x0 = (w - sw) / 2
        val x1 = x0 + sw
        if (rows.isEmpty() && ghost.isEmpty()) {
            hint.textSize = context.dp(13f)
            canvas.drawText("the tape prints here", w / 2, h * 0.5f, hint)
            r.set(x0, h - context.dp(22f), x1, h + 2f)
            canvas.drawRect(r, paper)
            canvas.drawRect(r, slotShade)
            return
        }
        val total = contentH()
        val bottom = h + feed + scroll - pull * 0.9f - flyAway
        val top = bottom - total

        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        if (flyAway > 0f) canvas.rotate(-flyAway / h * 8f, w / 2, bottom)
        // paper with a torn top edge
        path.reset()
        path.moveTo(x0, bottom + 4f)
        path.lineTo(x0, top + tornEdge * 0.5f)
        val teeth = 18
        for (k in 0..teeth) {
            val x = x0 + sw * k / teeth
            path.lineTo(x, top + if (k % 2 == 0) tornEdge * 0.25f else tornEdge * 0.75f)
        }
        path.lineTo(x1, bottom + 4f)
        path.close()
        canvas.drawPath(path, paper)
        edgeShade.shader = LinearGradient(x0, 0f, x1, 0f,
            intArrayOf(Color.argb(60, 0, 0, 0), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(70, 0, 0, 0)),
            floatArrayOf(0f, 0.08f, 0.92f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(path, edgeShade)

        var y = top + tornEdge + context.dp(4f)
        val pad = context.dp(14f)
        for (row in rows + ghost) {
            val rh = hOf(row.kind)
            if (y + rh > -rh && y < h + rh) {
                val ed = editRef
                if (ed != null && row.kind == Row.Kind.LINE && row.session == ed.first && row.line == ed.second) {
                    r.set(x0 + pad * 0.5f, y + rh * 0.1f, x1 - pad * 0.5f, y + rh * 0.95f)
                    canvas.drawRect(r, marker)
                }
                val base = y + rh * 0.72f
                when (row.kind) {
                    Row.Kind.RULE -> canvas.drawLine(x0 + pad, y + rh * 0.5f, x1 - pad, y + rh * 0.5f, rule)
                    Row.Kind.GAP -> {}
                    else -> {
                        ink.textSize = if (row.kind == Row.Kind.HEADER) context.dp(12.5f) else context.dp(17f)
                        ink.color = if (row.red) Look.RED_INK else Look.INK
                        ink.alpha = when (row.kind) { Row.Kind.TOTAL -> 255; Row.Kind.GHOST -> 105; else -> 225 }
                        ink.isFakeBoldText = row.kind == Row.Kind.TOTAL
                        ink.textAlign = Paint.Align.LEFT
                        canvas.drawText(row.label, x0 + pad, base, ink)
                        ink.textAlign = Paint.Align.RIGHT
                        ink.fit(row.amount, sw * 0.62f, ink.textSize)
                        canvas.drawText(row.amount, x1 - pad, base, ink)
                    }
                }
            }
            y += rh
        }
        canvas.drawRect(x0, h - context.dp(18f), x1, h, slotShade)
        canvas.restore()

        if (pull > context.dp(20f) && flyAway == 0f) {
            hint.textSize = context.dp(12f)
            hint.color = if (pull > tearAt()) Color.rgb(255, 120, 90) else Color.argb(170, 230, 230, 235)
            canvas.drawText(if (pull > tearAt()) "let go to tear off" else "pull up to tear off", w / 2, h - context.dp(4f), hint)
        }
    }

    private fun tearAt() = context.dp(110f)

    fun tear() {
        anim?.cancel()
        Sfx.tear(context)
        anim = ValueAnimator.ofFloat(0f, height.toFloat() * 1.6f).apply {
            duration = 190
            interpolator = AccelerateInterpolator(1.4f)
            addUpdateListener { flyAway = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    flyAway = 0f; pull = 0f; scroll = 0f
                    onTear?.invoke()
                }
            })
            start()
        }
    }

    // ---- touch: drag down to read back, drag up to tear, tap a line to fix it
    private var downY = 0f
    private var lastY = 0f
    private var moved = false
    private var vt: VelocityTracker? = null

    private fun maxScroll() = max(0f, contentH() - height + context.dp(30f))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (rows.isEmpty() || flyAway > 0f) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anim?.cancel(); feed = 0f
                downY = e.y; lastY = e.y; moved = false
                vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(e) }
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val d = e.y - lastY
                lastY = e.y
                if (abs(e.y - downY) > context.dp(6f)) moved = true
                if (d < 0 && scroll <= 0f) {
                    pull += -d
                } else if (pull > 0f) {
                    pull = max(0f, pull - d)
                } else {
                    scroll = (scroll + d).coerceIn(0f, maxScroll())
                }
                if (pull > 0f) scroll = 0f
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.recycle(); vt = null
                if (pull > tearAt() && e.actionMasked == MotionEvent.ACTION_UP) {
                    tear()
                } else if (pull > 0f) {
                    val p0 = pull
                    anim = ValueAnimator.ofFloat(p0, 0f).apply {
                        duration = 260; interpolator = OvershootInterpolator(1f)
                        addUpdateListener { pull = it.animatedValue as Float; invalidate() }
                        start()
                    }
                } else if (!moved && e.actionMasked == MotionEvent.ACTION_UP) {
                    rowAt(e.y)?.let { performClick(); onRowTap?.invoke(it) }
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun rowAt(py: Float): Row? {
        val bottom = height + scroll
        var y = bottom - contentH() + tornEdge + context.dp(4f)
        for (row in rows) {
            val rh = hOf(row.kind)
            if (py >= y && py < y + rh) return row
            y += rh
        }
        return null
    }
}


/** Tiled paper that takes whatever size the view is. */
class PaperBg(c: Context, private val radius: Float = 0f) : android.graphics.drawable.Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(Look.bmp(c, R.drawable.paper), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val r = RectF()
    override fun draw(canvas: Canvas) {
        r.set(bounds)
        canvas.drawRoundRect(r, radius, radius, p)
    }
    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Required override")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
