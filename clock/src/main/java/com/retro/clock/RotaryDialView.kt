package com.retro.clock

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The photoreal rotary dial. Built from pre-lit layers (see /art):
 * plate → hole shadows → chrome finger wheel (turns; lighting stays fixed) → hole rims → finger stop → centre card.
 * Put a finger in a hole, spin it to the stop and let go; the wheel winds back with a click per pulse.
 */
class RotaryDialView(context: Context) : View(context) {

    var onDigit: ((Char) -> Unit)? = null
    var onTouchStart: (() -> Unit)? = null

    private val plate = Look.bmp(context, R.drawable.dial_plate)
    private val wheel = Look.bmp(context, R.drawable.dial_wheel)
    private val chrome = Look.bmp(context, R.drawable.dial_chrome)
    private val holeShadow = Look.bmp(context, R.drawable.dial_hole_shadow)
    private val stop = Look.bmp(context, R.drawable.dial_stop)
    private val hub = Look.bmp(context, R.drawable.dial_hub)

    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val atop = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    private val rimMatrix = Matrix()
    private val rimShader = LinearGradient(
        -RH * 0.72f, -RH * 0.72f, RH * 0.72f, RH * 0.72f,
        intArrayOf(Color.rgb(40, 42, 46), Color.rgb(120, 124, 130), Color.rgb(246, 248, 252)),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
    )
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        shader = rimShader
    }
    private val rimEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        color = Color.argb(150, 0, 0, 0)
    }

    private var wheelAngle = 0f
    private var activeHole = -1
    private var lastTouchAngle = 0f
    private var lastTick = 0
    private var returning: ValueAnimator? = null

    private var scale = 1f
    private var offX = 0f
    private var offY = 0f

    init {
        contentDescription = "Rotary dial"
    }

    private fun digitFor(hole: Int): Char = if (hole == 9) '0' else ('1' + hole)
    private fun restAngle(hole: Int) = STOP - FIRST - STEP * hole
    private fun maxTurn(hole: Int) = FIRST + STEP * hole
    private fun rad(deg: Float) = Math.toRadians(deg.toDouble())

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        scale = min(w, h) / ART
        offX = (w - ART * scale) / 2f
        offY = (h - ART * scale) / 2f
    }

    override fun onDraw(canvas: Canvas) {
        if (scale <= 0f) return
        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(scale, scale)

        canvas.drawBitmap(plate, 0f, 0f, bmp)

        val hw = holeShadow.width / 2f
        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            canvas.drawBitmap(
                holeShadow,
                C + RRING * cos(a).toFloat() - hw,
                C + RRING * sin(a).toFloat() - hw, bmp
            )
        }

        val layer = canvas.saveLayer(0f, 0f, ART, ART, null)
        canvas.save()
        canvas.rotate(wheelAngle, C, C)
        canvas.drawBitmap(wheel, 0f, 0f, bmp)
        canvas.restore()
        canvas.drawBitmap(chrome, 0f, 0f, atop)
        canvas.restoreToCount(layer)

        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            val hx = C + RRING * cos(a).toFloat()
            val hy = C + RRING * sin(a).toFloat()
            rimMatrix.setTranslate(hx, hy)
            rimShader.setLocalMatrix(rimMatrix)
            canvas.drawCircle(hx, hy, RH - 3.5f, rim)
            canvas.drawCircle(hx, hy, RH + 0.5f, rimEdge)
        }

        canvas.drawBitmap(stop, 0f, 0f, bmp)
        canvas.drawBitmap(hub, 0f, 0f, bmp)
        canvas.restore()
    }

    private fun holeAt(ax: Float, ay: Float): Int {
        for (i in 0..9) {
            val a = rad(restAngle(i) + wheelAngle)
            val hx = RRING * cos(a).toFloat()
            val hy = RRING * sin(a).toFloat()
            if (hypot(ax - hx, ay - hy) <= RH * 1.3f) return i
        }
        return -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val ax = (e.x - offX) / scale - C
        val ay = (e.y - offY) / scale - C
        val angle = Math.toDegrees(atan2(ay.toDouble(), ax.toDouble())).toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (returning?.isRunning == true) return false
                activeHole = holeAt(ax, ay)
                if (activeHole < 0) return false
                onTouchStart?.invoke()
                lastTouchAngle = angle
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHole < 0) return false
                var d = angle - lastTouchAngle
                while (d > 180f) d -= 360f
                while (d < -180f) d += 360f
                val before = wheelAngle
                wheelAngle = (wheelAngle + d).coerceIn(0f, maxTurn(activeHole))
                if (before < maxTurn(activeHole) && wheelAngle >= maxTurn(activeHole)) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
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
        lastTick = (wheelAngle / STEP).toInt()
        returning = ValueAnimator.ofFloat(wheelAngle, 0f).apply {
            // a real dial returns at a steady ~10 pulses per second
            duration = (wheelAngle / 300f * 1000f).toLong().coerceAtLeast(120L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                wheelAngle = it.animatedValue as Float
                val tick = (wheelAngle / STEP).toInt()
                if (tick != lastTick) {
                    lastTick = tick
                    Sfx.dial(context)
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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

    companion object {
        const val ART = 1080f
        const val C = 540f
        const val RRING = 0.59f * 500f
        const val RH = 0.121f * 500f
        const val STOP = 60f
        const val FIRST = 35f
        const val STEP = 30f
    }
}
