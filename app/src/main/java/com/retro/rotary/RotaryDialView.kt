package com.retro.rotary

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * A working rotary dial. Put a finger in a hole, spin it clockwise to the brass
 * finger stop and let go. The wheel winds back with a click per number and the
 * digit is dialled when it comes to rest, like the real thing.
 *
 * Angles are in degrees, measured clockwise from 3 o'clock (screen coordinates).
 */
class RotaryDialView(context: Context) : View(context) {

    var onDigit: ((Char) -> Unit)? = null

    private val stopAngle = 60f      // where the finger stop sits (about 4 o'clock)
    private val firstOffset = 35f    // distance from the stop back to hole "1"
    private val step = 30f           // spacing between holes

    private var wheelAngle = 0f
    private var activeHole = -1
    private var lastTouchAngle = 0f
    private var lastTick = 0
    private var returning: ValueAnimator? = null

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private var holeRing = 0f
    private var holeRadius = 0f

    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Retro.PAPER }
    private val plateRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Retro.BRASS
    }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Retro.BLACK; typeface = Retro.SERIF; textAlign = Paint.Align.CENTER
    }
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Retro.BLACK }
    private val holeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Retro.GREY
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Retro.CREAM }
    private val centerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Retro.RED
    }
    private val centerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Retro.BROWN; typeface = Retro.SERIF; textAlign = Paint.Align.CENTER
    }
    private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Retro.BRASS; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val wheelPath = Path()

    init {
        contentDescription = "Rotary dial"
        isHapticFeedbackEnabled = true
        isSoundEffectsEnabled = true
    }

    private fun digitFor(hole: Int): Char = if (hole == 9) '0' else ('1' + hole)
    private fun restAngle(hole: Int) = stopAngle - firstOffset - step * hole
    private fun maxTurn(hole: Int) = firstOffset + step * hole
    private fun rad(deg: Float) = Math.toRadians(deg.toDouble())

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cx = w / 2f
        cy = h / 2f
        radius = min(w, h) / 2f * 0.94f
        holeRing = radius * 0.70f
        holeRadius = radius * 0.15f
        digitPaint.textSize = holeRadius * 1.05f
        centerText.textSize = radius * 0.11f
        plateRim.strokeWidth = radius * 0.03f
        holeRim.strokeWidth = radius * 0.012f
        centerRing.strokeWidth = radius * 0.02f
        stopPaint.strokeWidth = radius * 0.06f
    }

    override fun onDraw(canvas: Canvas) {
        if (radius <= 0f) return

        // Fixed number plate, visible through the holes.
        canvas.drawCircle(cx, cy, radius, platePaint)
        canvas.drawCircle(cx, cy, radius, plateRim)
        for (i in 0..9) {
            val a = rad(restAngle(i))
            val x = cx + holeRing * cos(a).toFloat()
            val y = cy + holeRing * sin(a).toFloat()
            canvas.drawText(digitFor(i).toString(), x, y + digitPaint.textSize * 0.36f, digitPaint)
        }

        // Black finger wheel with ten holes cut out, turned by wheelAngle.
        wheelPath.reset()
        wheelPath.fillType = Path.FillType.EVEN_ODD
        wheelPath.addCircle(cx, cy, radius * 0.93f, Path.Direction.CW)
        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            wheelPath.addCircle(
                cx + holeRing * cos(a).toFloat(),
                cy + holeRing * sin(a).toFloat(),
                holeRadius, Path.Direction.CW
            )
        }
        wheelPath.addCircle(cx, cy, radius * 0.42f, Path.Direction.CW)
        canvas.drawPath(wheelPath, wheelPaint)
        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            canvas.drawCircle(
                cx + holeRing * cos(a).toFloat(),
                cy + holeRing * sin(a).toFloat(),
                holeRadius, holeRim
            )
        }

        // Centre card.
        canvas.drawCircle(cx, cy, radius * 0.40f, centerPaint)
        canvas.drawCircle(cx, cy, radius * 0.33f, centerRing)
        canvas.drawText("RETRO", cx, cy - centerText.textSize * 0.15f, centerText)
        canvas.drawText("PHONE", cx, cy + centerText.textSize * 1.05f, centerText)

        // Brass finger stop, just past where the hole lands.
        val sa = rad(stopAngle + 16f)
        val inner = holeRing - holeRadius * 0.4f
        val outer = radius * 1.0f
        canvas.drawLine(
            cx + inner * cos(sa).toFloat(), cy + inner * sin(sa).toFloat(),
            cx + outer * cos(sa).toFloat(), cy + outer * sin(sa).toFloat(),
            stopPaint
        )
    }

    private fun holeAt(x: Float, y: Float): Int {
        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            val hx = cx + holeRing * cos(a).toFloat()
            val hy = cy + holeRing * sin(a).toFloat()
            if (hypot(x - hx, y - hy) <= holeRadius * 1.35f) return i
        }
        return -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val angle = Math.toDegrees(atan2((e.y - cy).toDouble(), (e.x - cx).toDouble())).toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (returning?.isRunning == true) return false
                activeHole = holeAt(e.x, e.y)
                if (activeHole < 0) return false
                lastTouchAngle = angle
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHole < 0) return false
                var d = angle - lastTouchAngle
                while (d > 180f) d -= 360f
                while (d < -180f) d += 360f
                wheelAngle = (wheelAngle + d).coerceIn(0f, maxTurn(activeHole))
                lastTouchAngle = angle
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeHole < 0) return false
                val reachedStop = e.actionMasked == MotionEvent.ACTION_UP &&
                    wheelAngle >= maxTurn(activeHole) - 7f
                val digit = if (reachedStop) digitFor(activeHole) else null
                if (reachedStop) performClick()
                activeHole = -1
                windBack(digit)
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun windBack(digit: Char?) {
        if (wheelAngle <= 0f) {
            digit?.let { onDigit?.invoke(it) }
            return
        }
        lastTick = (wheelAngle / step).toInt()
        returning = ValueAnimator.ofFloat(wheelAngle, 0f).apply {
            duration = (wheelAngle / 300f * 1000f).toLong().coerceAtLeast(120L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                wheelAngle = it.animatedValue as Float
                val tick = (wheelAngle / step).toInt()
                if (tick != lastTick) {
                    lastTick = tick
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    playSoundEffect(SoundEffectConstants.CLICK)
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    wheelAngle = 0f
                    invalidate()
                    digit?.let { onDigit?.invoke(it) }
                }
            })
            start()
        }
    }
}
