package com.retro.rotary

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The red phone with its handset on the cradle. Lift the handset to answer. */
class PhoneStageView(c: Context) : View(c) {
    var onLift: (() -> Unit)? = null

    private val body = Art.get(c, R.drawable.phone_body)
    private val handset = Art.get(c, R.drawable.handset)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var s = 1f
    private var bodyL = 0f
    private var bodyT = 0f
    private var lift = 0f
    private var slide = 0f
    private var dragging = false
    private var done = false
    private var downX = 0f
    private var downY = 0f
    private var vt: VelocityTracker? = null
    private var anim: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        s = min(w * 0.98f / body.width, h / (body.height + 300f))
        bodyL = (w - body.width * s) / 2
        bodyT = h - body.height * s
    }

    private fun handsetRect(out: RectF) {
        val hx = bodyL + 40f * s + slide
        val hy = bodyT + 90f * s + lift
        out.set(hx, hy, hx + handset.width * s, hy + handset.height * s)
    }

    override fun onDraw(canvas: Canvas) {
        dst.set(bodyL, bodyT, bodyL + body.width * s, bodyT + body.height * s)
        canvas.drawBitmap(body, null, dst, paint)

        var ang = slide * 0.02f + (lift / height.coerceAtLeast(1)) * 14f
        var jx = 0f
        if (Ringer.ringing && !dragging && !done && lift == 0f) {
            val phase = (SystemClock.uptimeMillis() - Ringer.startedAt) % 6000L
            if (phase < 2000L) {
                val t = phase / 1000.0
                ang += (sin(t * 2 * PI * 16) * 0.9).toFloat()
                jx = (sin(t * 2 * PI * 8) * context.dp(1.2f)).toFloat()
            }
            postInvalidateOnAnimation()
        }
        handsetRect(dst)
        dst.offset(jx, 0f)
        canvas.save()
        canvas.rotate(ang, dst.centerX(), dst.centerY())
        canvas.drawBitmap(handset, null, dst, paint)
        canvas.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handsetRect(dst)
                dst.inset(-context.dp(24f), -context.dp(30f))
                if (!dst.contains(e.x, e.y)) return false
                anim?.cancel()
                dragging = true
                downX = e.x - slide / 0.3f
                downY = e.y - lift
                vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(e) }
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dy = e.y - downY
                lift = if (dy < 0) dy else dy * 0.05f
                slide = (e.x - downX) * 0.3f
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.addMovement(e)
                val v = vt?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                vt?.recycle(); vt = null
                dragging = false
                val up = e.actionMasked == MotionEvent.ACTION_UP
                if (up && (-lift > height * 0.18f || (-lift > context.dp(30f) && v < -context.dp(1000f)))) liftOff()
                else dropBack()
            }
        }
        return true
    }

    private fun liftOff() {
        done = true
        val start = lift
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = AccelerateInterpolator()
            addUpdateListener {
                lift = start + (-height.toFloat() - start) * (it.animatedValue as Float)
                invalidate()
            }
            start()
        }
        performClick()
        onLift?.invoke()
    }

    private fun dropBack() {
        val l0 = lift
        val s0 = slide
        anim = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 340
            interpolator = OvershootInterpolator(0.8f)
            addUpdateListener {
                val f = it.animatedValue as Float
                lift = l0 * f
                slide = s0 * f
                invalidate()
            }
            start()
        }
        Sounds.click(context)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

/** Brushed steel with a screw in each corner. */
class SteelPanel(c: Context) : FrameLayout(c) {
    private val steel = tilePaint(c, R.drawable.steel)
    private val screw = Art.get(c, R.drawable.steel_screw)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val maker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER; textSize = c.dp(13f); letterSpacing = 0.3f
    }
    private val dst = RectF()

    init { setWillNotDraw(false) }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, steel)
        val e = context.dp(3f)
        edge.strokeWidth = e
        edge.color = Color.argb(140, 255, 255, 255)
        canvas.drawLine(0f, e / 2, w, e / 2, edge)
        canvas.drawLine(e / 2, 0f, e / 2, h, edge)
        edge.color = Color.argb(140, 0, 0, 0)
        canvas.drawLine(0f, h - e / 2, w, h - e / 2, edge)
        canvas.drawLine(w - e / 2, 0f, w - e / 2, h, edge)
        val sz = context.dp(22f)
        val m = context.dp(12f)
        for ((x, y) in listOf(m to m, w - m - sz to m, m to h - m - sz, w - m - sz to h - m - sz)) {
            dst.set(x, y, x + sz, y + sz)
            canvas.drawBitmap(screw, null, dst, bmp)
        }
        canvas.engraved("RETRO  TELEPHONE  CO.", w / 2, context.dp(30f), maker,
            Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, context.dp(0.8f))
    }
}

/** A recessed glass window with glowing amber lettering. */
class DisplayWindow(c: Context) : View(c) {
    var line1 = ""
        set(v) { field = v; invalidate() }
    var line2 = ""
        set(v) { field = v; invalidate() }
    var line3 = ""
        set(v) { field = v; invalidate() }

    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.deco(c); color = Retro.AMBER; textAlign = Paint.Align.CENTER
        setShadowLayer(c.dp(9f), 0f, 0f, Color.argb(200, 255, 140, 30))
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.typewriter(c); color = Color.rgb(255, 200, 120); textAlign = Paint.Align.CENTER
        setShadowLayer(c.dp(6f), 0f, 0f, Color.argb(170, 255, 140, 30))
    }
    private val r = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glass.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(14, 9, 5), Color.rgb(34, 22, 12), Shader.TileMode.CLAMP)
        gloss.shader = LinearGradient(0f, 0f, w * 0.6f, h.toFloat(), Color.argb(34, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        inner.shader = LinearGradient(0f, 0f, 0f, h * 0.35f, Color.argb(200, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = context.dp(12f)
        val b = context.dp(3f)
        r.set(b, b, w - b, h - b)
        canvas.drawRoundRect(r, rad, rad, glass)
        val usable = w * 0.86f
        big.fitText(line1, usable, h * 0.28f)
        canvas.drawText(line1, w / 2, h * 0.42f, big)
        small.fitText(line2, usable, h * 0.15f)
        canvas.drawText(line2, w / 2, h * 0.63f, small)
        small.fitText(line3, usable, h * 0.15f)
        canvas.drawText(line3, w / 2, h * 0.84f, small)
        canvas.drawRoundRect(r, rad, rad, inner)
        canvas.drawRoundRect(r, rad, rad, gloss)
        // recess: dark lip top-left, lit lip bottom-right
        bevel.strokeWidth = b
        bevel.shader = LinearGradient(0f, 0f, w, h, Color.argb(200, 0, 0, 0), Color.argb(220, 255, 255, 255), Shader.TileMode.CLAMP)
        r.set(b / 2, b / 2, w - b / 2, h - b / 2)
        canvas.drawRoundRect(r, rad + b / 2, rad + b / 2, bevel)
    }
}

/** A chrome bat-handle toggle with engraved labels. Up = on. */
class ToggleSwitchView(c: Context, private val label: String, private val onChange: (Boolean) -> Unit) : View(c) {
    var on = false
        set(v) { field = v; invalidate() }
    private val up = Art.get(c, R.drawable.toggle_up)
    private val down = Art.get(c, R.drawable.toggle_down)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER }
    private val tiny = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.typewriter(c); textAlign = Paint.Align.CENTER }
    private val dst = RectF()

    init {
        isClickable = true
        contentDescription = label
        setOnClickListener {
            on = !on
            Sounds.click(context)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onChange(on)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 1.45f).toInt().coerceAtMost(context.dpi(210)))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = context.dp(0.8f)
        title.fitText(label, w * 0.9f, context.dp(16f))
        canvas.engraved(label, w / 2, context.dp(18f), title, Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, d)
        tiny.textSize = context.dp(11f)
        canvas.engraved("ON", w / 2, context.dp(38f), tiny, Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, d * 0.7f)
        canvas.engraved("OFF", w / 2, h - context.dp(6f), tiny, Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, d * 0.7f)
        val b = if (on) up else down
        val avail = h - context.dp(64f)
        val sc = min(w * 0.8f / b.width, avail / b.height)
        val bw = b.width * sc
        val bh = b.height * sc
        val top = context.dp(42f) + (avail - bh) / 2
        dst.set((w - bw) / 2, top, (w + bw) / 2, top + bh)
        canvas.drawBitmap(b, null, dst, bmp)
    }
}

/** Twelve chrome push buttons, for phone menus. */
class KeypadView(c: Context, private val onKey: (Char) -> Unit) : View(c) {
    private val keys = "123456789*0#"
    private var pressed = -1
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 0, 0, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER }

    private fun cell(i: Int): Triple<Float, Float, Float> {
        val cw = width / 3f
        val ch = height / 4f
        val rad = min(cw, ch) * 0.36f
        return Triple(cw * (i % 3 + 0.5f), ch * (i / 3 + 0.5f), rad)
    }

    override fun onDraw(canvas: Canvas) {
        for (i in keys.indices) {
            val (x, y, r) = cell(i)
            val down = i == pressed
            canvas.drawCircle(x + r * 0.08f, y + r * 0.14f, r * 1.04f, shadow)
            cap.shader = RadialGradient(x - r * 0.35f, y - r * 0.45f, r * 1.6f,
                if (down) intArrayOf(Color.rgb(190, 194, 200), Color.rgb(110, 114, 120), Color.rgb(50, 52, 56))
                else intArrayOf(Color.rgb(255, 255, 255), Color.rgb(170, 174, 180), Color.rgb(70, 72, 76)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r, cap)
            ring.strokeWidth = r * 0.08f
            ring.shader = LinearGradient(x - r, y - r, x + r, y + r, Color.argb(220, 255, 255, 255), Color.argb(200, 30, 30, 30), Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r * 0.96f, ring)
            text.textSize = r * 0.9f
            canvas.engraved(keys[i].toString(), x, y + r * 0.32f, text, Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, context.dp(0.7f))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = keys.indices.firstOrNull { i ->
                    val (x, y, r) = cell(i)
                    val dx = e.x - x
                    val dy = e.y - y
                    sqrt(dx * dx + dy * dy) < r * 1.2f
                } ?: -1
                if (pressed >= 0) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onKey(keys[pressed])
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressed >= 0 && e.actionMasked == MotionEvent.ACTION_UP) performClick()
                pressed = -1
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

/** A perforated speaker grille, to fill the panel when the keys are away. */
class GrilleView(c: Context) : View(c) {
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(18, 19, 21) }
    private val lip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val R = min(width, height) * 0.42f
        val step = context.dp(11f)
        val hr = context.dp(2.6f)
        var row = 0
        var y = cy - R
        while (y <= cy + R) {
            var x = cx - R + if (row % 2 == 1) step / 2 else 0f
            while (x <= cx + R) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy < (R - step * 0.6f) * (R - step * 0.6f)) {
                    canvas.drawCircle(x + hr * 0.25f, y + hr * 0.25f, hr, lip)
                    canvas.drawCircle(x, y, hr, hole)
                }
                x += step
            }
            y += step * 0.87f
            row++
        }
        ring.strokeWidth = context.dp(5f)
        ring.shader = LinearGradient(cx - R, cy - R, cx + R, cy + R, Color.rgb(250, 250, 252), Color.rgb(60, 62, 66), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, R, ring)
    }
}

/** The big red hang-up button. */
class RedButtonView(c: Context, private val label: String, private val onTap: () -> Unit) : View(c) {
    private val up = Art.get(c, R.drawable.red_button)
    private val down = Art.get(c, R.drawable.red_button_down)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER }
    private var pressed = false
    private val dst = RectF()

    init { contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = context.dp(26f)
        val size = min(w, h - labelH)
        dst.set((w - size) / 2, 0f, (w + size) / 2, size)
        canvas.drawBitmap(if (pressed) down else up, null, dst, bmp)
        text.textSize = context.dp(15f)
        canvas.engraved(label, w / 2, h - context.dp(6f), text, Retro.STEEL_FILL, Retro.STEEL_LIGHT, Retro.STEEL_DARK, context.dp(0.8f))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = true; invalidate(); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
            MotionEvent.ACTION_CANCEL -> { pressed = false; invalidate() }
            MotionEvent.ACTION_UP -> {
                pressed = false
                invalidate()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) {
                    Sounds.click(context)
                    performClick()
                    onTap()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
