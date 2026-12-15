package com.retro.clock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A row of nixie tubes: four big digits with a neon colon, and optionally two small
 * tubes underneath (seconds). Digits cross-fade like real cathodes warming up.
 * Tubes can also be dragged up/down to set a number (see [onDrag]).
 */
class NixieDisplay(c: Context) : View(c) {
    private val back = Look.bmp(c, R.drawable.tube_back)
    private val front = Look.bmp(c, R.drawable.tube_front)
    private val neonBack = Look.bmp(c, R.drawable.neon_back)
    private val neonGlow = Look.bmp(c, R.drawable.neon_glow)
    private val digits = arrayOf(
        R.drawable.nixie_0, R.drawable.nixie_1, R.drawable.nixie_2, R.drawable.nixie_3, R.drawable.nixie_4,
        R.drawable.nixie_5, R.drawable.nixie_6, R.drawable.nixie_7, R.drawable.nixie_8, R.drawable.nixie_9
    ).map { Look.bmp(c, it) }

    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val add = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val dst = RectF()

    private val cur = CharArray(6) { ' ' }
    private val prev = CharArray(6) { ' ' }
    private val changed = LongArray(6)
    private var colon = true
    private var hasSmall = false

    /** Called with the big-tube pair (0 = left pair, 1 = right pair) and +1/-1 steps while dragging. */
    var onDrag: ((pair: Int, step: Int) -> Unit)? = null

    fun show(big: String, colonOn: Boolean, small: String? = null) {
        val now = SystemClock.uptimeMillis()
        val all = big.padEnd(4).take(4) + (small ?: "  ").padEnd(2).take(2)
        for (i in 0 until 6) {
            if (all[i] != cur[i]) {
                prev[i] = cur[i]
                cur[i] = all[i]
                changed[i] = now
            }
        }
        hasSmall = small != null
        colon = colonOn
        invalidate()
    }

    private var s = 1f
    private var x0 = 0f
    private var y0 = 0f

    private fun layout() {
        val gap = 14f
        val bigW = 4 * back.width + neonBack.width + 4 * gap
        val bigH = back.height.toFloat()
        val smallH = if (hasSmall) back.height * 0.52f + 20f else 0f
        s = min(width / (bigW + 20f), height / (bigH + smallH))
        x0 = (width - bigW * s) / 2
        y0 = (height - (bigH + smallH) * s) / 2
    }

    private fun tubeX(i: Int): Float {
        val gap = 14f
        val extra = if (i >= 2) neonBack.width + gap else 0f
        return x0 + (i * (back.width + gap) + extra) * s
    }

    override fun onDraw(canvas: Canvas) {
        layout()
        val now = SystemClock.uptimeMillis()
        var animating = false
        for (i in 0 until 4) animating = drawTube(canvas, tubeX(i), y0, s, i, now) || animating
        // neon colon
        val nx = tubeX(2) - (neonBack.width + 14f) * s
        dst.set(nx, y0, nx + neonBack.width * s, y0 + neonBack.height * s)
        canvas.drawBitmap(neonBack, null, dst, bmp)
        if (colon) { add.alpha = 255; canvas.drawBitmap(neonGlow, null, dst, add) }
        if (hasSmall) {
            val ss = s * 0.52f
            val sw = back.width * ss
            val sy = y0 + (back.height + 20f) * s
            val cx = width / 2f
            for (k in 0..1) {
                val sx = cx - sw - 6f * s + k * (sw + 12f * s)
                animating = drawTube(canvas, sx, sy, ss, 4 + k, now) || animating
            }
        }
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawTube(canvas: Canvas, x: Float, y: Float, sc: Float, i: Int, now: Long): Boolean {
        dst.set(x, y, x + back.width * sc, y + back.height * sc)
        canvas.drawBitmap(back, null, dst, bmp)
        val f = ((now - changed[i]) / 160f).coerceIn(0f, 1f)
        val p = prev[i]
        if (f < 1f && p in '0'..'9') {
            add.alpha = ((1f - f) * 255).toInt()
            canvas.drawBitmap(digits[p - '0'], null, dst, add)
        }
        val ch = cur[i]
        if (ch in '0'..'9') {
            add.alpha = (f * 255).toInt()
            canvas.drawBitmap(digits[ch - '0'], null, dst, add)
        }
        canvas.drawBitmap(front, null, dst, bmp)
        return f < 1f
    }

    // drag a pair of tubes up/down to change the number
    private var dragPair = -1
    private var lastY = 0f
    private var acc = 0f

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cb = onDrag ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                layout()
                dragPair = if (e.x < tubeX(2) - 7f * s) 0 else 1
                lastY = e.y
                acc = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                acc += lastY - e.y
                lastY = e.y
                val step = context.dp(18f)
                while (abs(acc) >= step) {
                    val dir = if (acc > 0) 1 else -1
                    acc -= dir * step
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    Sfx.click(context)
                    cb(dragPair, dir)
                }
            }
            MotionEvent.ACTION_UP -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Black chicken-head selector knob with etched positions around it. */
class SelectorKnob(c: Context, private val labels: List<String>, initial: Int, private val onSelect: (Int) -> Unit) : View(c) {
    private val knob = Look.bmp(c, R.drawable.knob)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.LABEL; strokeWidth = c.dp(2f) }
    private val dst = RectF()
    private var index = initial
    private var angle = angleFor(initial)

    private fun angleFor(i: Int): Float {
        val span = 135f
        return -span / 2 + span * i / (labels.size - 1)
    }

    private fun cx() = width / 2f
    private fun cy() = height * 0.64f
    private fun r() = min(width * 0.16f, height * 0.33f)

    fun select(i: Int, notify: Boolean = true) {
        if (i == index) return
        index = i
        Sfx.click(context)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        ValueAnimator.ofFloat(angle, angleFor(i)).apply {
            duration = 260
            interpolator = OvershootInterpolator(1.6f)
            addUpdateListener { angle = it.animatedValue as Float; invalidate() }
            start()
        }
        if (notify) onSelect(i)
    }

    override fun onDraw(canvas: Canvas) {
        val r = r()
        val cx = cx()
        val cy = cy()
        for ((i, l) in labels.withIndex()) {
            val a = Math.toRadians((angleFor(i) - 90f).toDouble())
            val tx = cx + (r * 1.12f) * cos(a).toFloat()
            val ty = cy + (r * 1.12f) * sin(a).toFloat()
            val ux = cx + (r * 1.28f) * cos(a).toFloat()
            val uy = cy + (r * 1.28f) * sin(a).toFloat()
            canvas.drawLine(tx, ty, ux, uy, tick)
            text.fit(l, width * 0.24f, context.dp(12f))
            val lx = cx + (r * 1.62f) * cos(a).toFloat()
            val ly = cy + (r * 1.55f) * sin(a).toFloat() + text.textSize * 0.35f
            canvas.etched(l, lx, ly, text, if (i == index) Look.GLOW else Look.LABEL)
        }
        val ks = r * 2f / knob.width * 1.25f
        canvas.save()
        canvas.rotate(angle, cx, cy)
        dst.set(cx - knob.width * ks / 2, cy - knob.height * ks / 2, cx + knob.width * ks / 2, cy + knob.height * ks / 2)
        canvas.drawBitmap(knob, null, dst, bmp)
        canvas.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val deg = Math.toDegrees(atan2((e.x - cx()).toDouble(), (cy() - e.y).toDouble())).toFloat()
            val span = 135f
            val i = (((deg + span / 2) / span) * (labels.size - 1)).roundToInt().coerceIn(0, labels.size - 1)
            select(i)
        }
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
