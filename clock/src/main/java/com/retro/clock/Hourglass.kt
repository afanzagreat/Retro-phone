package com.retro.clock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The timer as a black steel hourglass. Glowing sand drains over the whole time you set.
 * The sand leans as you tilt the phone; turn the phone upside down to turn the glass over and
 * start the timer again. Drag the glass up or down to set the minutes. Time left is engraved on the base.
 *
 * Art (see art/hourglass_art.py) is 700 x 1100 with the neck at 350,550; [halfWidth] must match it.
 */
class HourglassView(c: Context) : View(c), SensorEventListener {

    /** 0 = all sand on top, 1 = all run through. */
    var progress: () -> Float = { 0f }
    var flowing: () -> Boolean = { false }
    var label: () -> String = { "" }
    var onFlipRestart: (() -> Unit)? = null
    /** +1 / -1 steps while dragging the glass up or down (null = not draggable). */
    var onDrag: ((Int) -> Unit)? = null

    private val back = Look.bmp(c, R.drawable.hg_back)
    private val glass = Look.bmp(c, R.drawable.hg_glass)
    private val frame = Look.bmp(c, R.drawable.hg_frame)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private val sand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, CY - END, 0f, CY + END,
            intArrayOf(Color.rgb(255, 178, 80), Color.rgb(255, 128, 34), Color.rgb(226, 82, 14)),
            null, Shader.TileMode.CLAMP)
        setShadowLayer(18f, 0f, 0f, Color.argb(210, 255, 90, 10))
    }
    private val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(Look.bmp(c, R.drawable.sand_grain), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        alpha = 150
    }
    private val stream = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 150, 50)
        strokeWidth = 3.4f
        strokeCap = Paint.Cap.ROUND
        setShadowLayer(8f, 0f, 0f, Color.argb(220, 255, 90, 10))
    }
    private val speck = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 214, 150) }
    private val engrave = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val dst = RectF()
    private val path = Path()

    // the glass, as areas we can fill with sand
    private val widths = FloatArray(END.toInt() + 1) { halfWidth(it.toFloat()) }
    private val cum = FloatArray(widths.size).also { a -> for (i in 1 until a.size) a[i] = a[i - 1] + widths[i - 1] + widths[i] }
    private val total = cum.last()
    private val volume = total * FILL
    private val topBulb = bulbPath(-1)
    private val bottomBulb = bulbPath(1)

    // motion
    private var tilt = 0f
    private var tiltTarget = 0f
    private var flipAngle = 0f
    private var flipping = false
    private var upsideSince = 0L
    private var lastRestart = 0L

    private fun bulbPath(sign: Int): Path = Path().apply {
        moveTo(CX, CY)
        for (a in 0..END.toInt() step 3) lineTo(CX + widths[a], CY + sign * a)
        lineTo(CX, CY + sign * END)
        for (a in END.toInt() downTo 0 step 3) lineTo(CX - widths[a], CY + sign * a)
        close()
    }

    /** Area-based level: how far from the neck the sand reaches when it holds [vol]. */
    private fun levelFromNeck(vol: Float): Float {
        if (vol <= 0f) return 0f
        var i = 1
        while (i < cum.size && cum[i] < vol) i++
        if (i >= cum.size) return END
        val f = (vol - cum[i - 1]) / (cum[i] - cum[i - 1])
        return i - 1 + f
    }

    /** Level measured from the far end of the bulb (for the pile at the bottom). */
    private fun levelFromEnd(vol: Float): Float {
        val fromNeck = levelFromNeck(total - vol)
        return fromNeck
    }

    // ---------------- drawing ----------------

    override fun onDraw(canvas: Canvas) {
        val s = min(width / W, height / H)
        canvas.save()
        canvas.translate((width - W * s) / 2, (height - H * s) / 2)
        canvas.scale(s, s)

        val p = if (flipping) 1f else progress().coerceIn(0f, 1f)
        val flows = flowing() && !flipping && p > 0f && p < 1f

        tilt += (tiltTarget - tilt) * 0.18f
        canvas.save()
        canvas.rotate(flipAngle, CX, CY)
        canvas.drawBitmap(back, 0f, 0f, bmp)
        drawSand(canvas, p, (tilt - flipAngle).coerceIn(-50f, 50f), flows)
        canvas.drawBitmap(glass, 0f, 0f, bmp)
        canvas.drawBitmap(frame, 0f, 0f, bmp)
        canvas.restore()

        // time left, engraved on the base
        val text = label()
        engrave.fit(text, W - 190f, 50f)
        canvas.etched(text, CX, 1030f + engrave.textSize * 0.36f, engrave, if (flows) Look.GLOW else Look.LABEL)
        canvas.restore()

        if (flows || flipping || abs(tiltTarget - tilt) > 0.05f) postInvalidateOnAnimation()
    }

    private fun drawSand(canvas: Canvas, p: Float, tiltDeg: Float, flowing: Boolean) {
        val topVol = (1f - p) * volume
        val botVol = p * volume

        if (topVol > 1f) {
            val st = levelFromNeck(topVol)
            val ys = CY - st
            val dip = min(26f, st * 0.4f) * (if (flowing) 1f else 0.25f)
            canvas.save()
            canvas.clipPath(topBulb)
            canvas.rotate(tiltDeg, CX, ys)
            path.reset()
            path.moveTo(-2000f, ys)
            path.lineTo(CX - 95f, ys)
            path.quadTo(CX - 28f, ys, CX, ys + dip)
            path.quadTo(CX + 28f, ys, CX + 95f, ys)
            path.lineTo(3000f, ys)
            path.lineTo(3000f, ys + 1200f)
            path.lineTo(-2000f, ys + 1200f)
            path.close()
            canvas.drawPath(path, sand)
            canvas.drawPath(path, grain)
            canvas.restore()
        }

        var pileTop = CY + END
        if (botVol > 1f) {
            val level = levelFromEnd(botVol)          // distance from the neck to the pile's surface
            val yb = CY + level
            val mound = min(40f, (END - level) * 0.5f) * (if (flowing) 1f else 0.6f)
            val wb = widths[level.toInt().coerceIn(0, END.toInt())]
            pileTop = yb - mound / 2
            canvas.save()
            canvas.clipPath(bottomBulb)
            canvas.rotate(tiltDeg, CX, yb)
            path.reset()
            path.moveTo(-2000f, yb + mound / 2)
            path.lineTo(CX - wb, yb + mound / 2)
            path.quadTo(CX - wb * 0.2f, yb - mound / 2, CX, yb - mound / 2)
            path.quadTo(CX + wb * 0.2f, yb - mound / 2, CX + wb, yb + mound / 2)
            path.lineTo(3000f, yb + mound / 2)
            path.lineTo(3000f, yb + 1200f)
            path.lineTo(-2000f, yb + 1200f)
            path.close()
            canvas.drawPath(path, sand)
            canvas.drawPath(path, grain)
            canvas.restore()
        }

        // the falling thread of sand, bending with gravity, with grains running down it
        if (flowing && topVol > 1f) {
            val len = (pileTop - CY) / cos(Math.toRadians(tiltDeg.toDouble())).toFloat()
            canvas.save()
            canvas.clipPath(bottomBulb)
            canvas.rotate(tiltDeg, CX, CY)
            canvas.drawLine(CX, CY + 2f, CX, CY + len, stream)
            val t = (SystemClock.uptimeMillis() % 100_000L) / 1000f
            var k = 0
            while (k < 14) {
                val y = CY + ((t * 520f + k * 61f) % len)
                canvas.drawCircle(CX + sin(k * 1.7f + t * 9f) * 1.6f, y, 1.9f, speck)
                k++
            }
            canvas.restore()
        }
    }

    private fun turnOver() {
        if (flipping) return
        flipping = true
        Sfx.dial(context)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        ValueAnimator.ofFloat(0f, 180f).apply {
            duration = 750
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { flipAngle = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    flipAngle = 0f
                    flipping = false
                    invalidate()
                }
            })
            start()
        }
    }

    // ---------------- tilt and flip ----------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onDetachedFromWindow() {
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        super.onDetachedFromWindow()
    }

    override fun onSensorChanged(e: SensorEvent) {
        val ax = e.values[0]
        val ay = e.values[1]
        // gravity on screen (x right, y down) is (-ax, ay); keep the sand level with it
        val phi = Math.toDegrees(atan2(-ax.toDouble(), ay.toDouble())).toFloat()
        val target = (-phi).coerceIn(-38f, 38f)
        if (abs(target - tiltTarget) > 0.3f) {
            tiltTarget = target
            invalidate()
        }
        // phone held upside down for a moment: turn the glass over and start again
        val now = SystemClock.uptimeMillis()
        if (ay < -6.5f && sqrt(ax * ax + ay * ay) > 6f) {
            if (upsideSince == 0L) upsideSince = now
            if (now - upsideSince > 350 && now - lastRestart > 2500 && !flipping) {
                lastRestart = now
                upsideSince = 0L
                if (onFlipRestart != null) {
                    onFlipRestart?.invoke()
                    turnOver()
                }
            }
        } else {
            upsideSince = 0L
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------------- drag to set ----------------

    private var lastY = 0f
    private var acc = 0f

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        val cb = onDrag ?: return false
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                lastY = e.y; acc = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                acc += lastY - e.y
                lastY = e.y
                val step = context.dp(16f)
                while (abs(acc) >= step) {
                    val dir = if (acc > 0) 1 else -1
                    acc -= dir * step
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    Sfx.click(context)
                    cb(dir)
                    invalidate()
                }
            }
            android.view.MotionEvent.ACTION_UP -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    companion object {
        const val W = 700f
        const val H = 1100f
        const val CX = 350f
        const val CY = 550f
        const val END = 445f
        const val RX = 215f
        const val NECK = 9f
        const val FILL = 0.62f

        /** Same profile as art/hourglass_art.py: funnel out of the neck, round shoulder. */
        fun halfWidth(a: Float): Float {
            val t = (abs(a) / END).coerceIn(0f, 1f)
            val k = 0.6f
            val base = if (t < k) {
                RX * Math.pow(sin(PI / 2 * (t / k)), 1.7).toFloat()
            } else {
                val q = (t - k) / (1f - k)
                RX * sqrt((1f - q * q).coerceAtLeast(0f))
            }
            return sqrt(base * base + NECK * NECK)
        }
    }
}
