package com.retro.clock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
 * Four big nixie tubes. Tall spaces stack them 2 over 2 (hours over minutes, with the neon
 * colon lying between the rows); wide spaces put them in one row. Digits cross-fade like real
 * cathodes warming up. Tubes can be dragged up/down to set a number (see [onDrag]).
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

    private val cur = CharArray(4) { ' ' }
    private val prev = CharArray(4) { ' ' }
    private val changed = LongArray(4)
    private var colon = true

    /** Called with the pair (0 = hours/top or left, 1 = minutes/bottom or right) and +1/-1 steps while dragging. */
    var onDrag: ((pair: Int, step: Int) -> Unit)? = null

    @Suppress("UNUSED_PARAMETER")
    fun show(big: String, colonOn: Boolean, small: String? = null) {
        val now = SystemClock.uptimeMillis()
        val all = big.padEnd(4).take(4)
        for (i in 0 until 4) {
            if (all[i] != cur[i]) {
                prev[i] = cur[i]
                cur[i] = all[i]
                changed[i] = now
            }
        }
        colon = colonOn
        invalidate()
    }

    private val gap = 26f
    private val neonSpace = 110f
    private var stacked = true
    private var s = 1f
    private var x0 = 0f
    private var y0 = 0f

    private fun layout() {
        val tw = back.width.toFloat()
        val th = back.height.toFloat()
        val stackW = 2 * tw + gap
        val stackH = 2 * th + neonSpace
        val rowW = 4 * tw + 2 * gap + neonSpace
        val sStack = min(width / (stackW + 30f), height / stackH)
        val sRow = min(width / (rowW + 30f), height / th)
        stacked = sStack >= sRow
        s = if (stacked) sStack else sRow
        val w = (if (stacked) stackW else rowW) * s
        val h = (if (stacked) stackH else th) * s
        x0 = (width - w) / 2
        y0 = (height - h) / 2
    }

    private fun tubePos(i: Int): Pair<Float, Float> {
        val tw = back.width.toFloat()
        val th = back.height.toFloat()
        return if (stacked) {
            (x0 + (i % 2) * (tw + gap) * s) to (y0 + (i / 2) * (th + neonSpace) * s)
        } else {
            val off = i * tw + (if (i >= 1) gap else 0f) + (if (i >= 2) neonSpace else 0f) + (if (i >= 3) gap else 0f)
            (x0 + off * s) to y0
        }
    }

    override fun onDraw(canvas: Canvas) {
        layout()
        val now = SystemClock.uptimeMillis()
        var animating = false
        for (i in 0 until 4) {
            val (x, y) = tubePos(i)
            animating = drawTube(canvas, x, y, i, now) || animating
        }
        // neon colon: standing between the pairs, or lying between the rows
        canvas.save()
        val nw = neonBack.width * s
        val nh = neonBack.height * s
        if (stacked) {
            val cx = width / 2f
            val cy = y0 + (back.height + neonSpace / 2) * s
            canvas.rotate(90f, cx, cy)
            dst.set(cx - nw / 2, cy - nh / 2, cx + nw / 2, cy + nh / 2)
        } else {
            val (x2, _) = tubePos(2)
            val cx = x2 - neonSpace * s / 2
            val cy = y0 + back.height * s * 0.52f
            dst.set(cx - nw / 2, cy - nh / 2, cx + nw / 2, cy + nh / 2)
        }
        canvas.drawBitmap(neonBack, null, dst, bmp)
        if (colon) { add.alpha = 255; canvas.drawBitmap(neonGlow, null, dst, add) }
        canvas.restore()
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawTube(canvas: Canvas, x: Float, y: Float, i: Int, now: Long): Boolean {
        dst.set(x, y, x + back.width * s, y + back.height * s)
        canvas.drawBitmap(back, null, dst, bmp)
        val f = ((now - changed[i]) / 170f).coerceIn(0f, 1f)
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
                dragPair = if (stacked) (if (e.y < height / 2f) 0 else 1) else (if (e.x < width / 2f) 0 else 1)
                lastY = e.y
                acc = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                acc += lastY - e.y
                lastY = e.y
                val step = context.dp(16f)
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

/**
 * Black chicken-head selector knob on a chrome skirt. The positions are etched in a column
 * to its left, so the labels never collide; turn it (or tap a label) to switch modes.
 */
class SelectorKnob(c: Context, private val labels: List<String>, initial: Int, private val onSelect: (Int) -> Unit) : View(c) {
    private val knob = Look.bmp(c, R.drawable.knob)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.legend(c); textAlign = Paint.Align.RIGHT; letterSpacing = 0.08f }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.LABEL; strokeWidth = c.dp(2f); strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var index = initial
    private var angle = angleFor(initial)

    /** Pointer angle, clockwise from straight up: from upper-left to lower-left. */
    private fun angleFor(i: Int): Float = -45f - 95f * i / (labels.size - 1)

    private fun r() = min(height * 0.30f, width * 0.24f)
    private fun cx() = width - r() * 1.45f
    private fun cy() = height / 2f

    fun select(i: Int, notify: Boolean = true) {
        if (i == index) return
        index = i
        Sfx.click(context)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        ValueAnimator.ofFloat(angle, angleFor(i)).apply {
            duration = 280
            interpolator = OvershootInterpolator(1.4f)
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
            val a = Math.toRadians(angleFor(i).toDouble())
            val sx = sin(a).toFloat()
            val cy0 = -cos(a).toFloat()
            canvas.drawLine(cx + sx * r * 1.22f, cy + cy0 * r * 1.22f, cx + sx * r * 1.38f, cy + cy0 * r * 1.38f, tick)
            val on = i == index
            dot.color = if (on) Look.GLOW else Color.rgb(60, 40, 30)
            if (on) dot.setShadowLayer(context.dp(5f), 0f, 0f, Look.GLOW) else dot.clearShadowLayer()
            val lx = cx + sx * r * 1.55f
            val ly = cy + cy0 * r * 1.55f
            canvas.drawCircle(lx, ly, context.dp(3.2f), dot)
            text.fit(l, lx - context.dp(14f), context.dp(14f))
            canvas.etched(l, lx - context.dp(9f), ly + text.textSize * 0.36f, text, if (on) Look.GLOW else Look.LABEL)
        }
        val ks = r * 2.5f / knob.width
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
            val i = labels.indices.minByOrNull { abs(angleFor(it) - deg) } ?: index
            select(i)
        }
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
