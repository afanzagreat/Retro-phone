package com.retro.rotary

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

data class Card(val name: String, val numbers: List<String>)

/**
 * A rolodex of contact cards. Drag up or down to flip through; the cards behind lean back
 * and peek over the top, the one you just passed tips forward and drops away.
 * Tap the front card to use it, hold it for more. Touch the letters on the right to jump.
 */
class RolodexView(c: Context) : View(c) {

    var cards: List<Card> = emptyList()
        set(v) {
            field = v
            pos = 0f
            letters = v.mapIndexedNotNull { i, card ->
                val l = initial(card)
                if (i == 0 || initial(v[i - 1]) != l) l to i else null
            }
            invalidate()
        }
    var onPick: ((Card) -> Unit)? = null
    var onHold: ((Card) -> Unit)? = null

    private var letters: List<Pair<Char, Int>> = emptyList()
    private var pos = 0f
    private var anim: ValueAnimator? = null
    private var lastFlip = 0

    private val camera = Camera()
    private val m = Matrix()
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(Art.get(c, R.drawable.paper), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val tabPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(226, 211, 176) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = c.dp(1f); color = Color.argb(90, 90, 60, 20)
    }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val redRule = Paint().apply { color = Color.argb(150, 190, 45, 40); strokeWidth = c.dp(1.3f) }
    private val blueRule = Paint().apply { color = Color.argb(70, 60, 100, 170); strokeWidth = c.dp(1f) }
    private val nameText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.typewriter(c); color = Retro.INK }
    private val numText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.typewriter(c); color = Color.rgb(40, 50, 80) }
    private val tabText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.typewriter(c); color = Retro.RED_INK; textAlign = Paint.Align.CENTER
    }
    private val stripText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.deco(c); color = Retro.CREAM; textAlign = Paint.Align.CENTER
        setShadowLayer(c.dp(2f), 0f, c.dp(1f), Color.BLACK)
    }
    private val notch = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 30, 20, 15) }
    private val rodPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cardW = 0f
    private var cardH = 0f
    private var cardX = 0f
    private var frontTop = 0f
    private var stripX = 0f
    private val rect = RectF()

    private fun initial(card: Card): Char {
        val ch = card.name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: '#'
        return if (ch.isLetter()) ch else '#'
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val strip = context.dp(34f)
        stripX = w - strip / 2 - context.dp(4f)
        cardW = (w - strip - context.dp(28f))
        cardH = minOf(cardW * 0.62f, h * 0.42f)
        cardX = context.dp(14f)
        frontTop = h * 0.50f - cardH * 0.25f
        val rodY = frontTop + cardH + context.dp(8f)
        rodPaint.shader = LinearGradient(0f, rodY - context.dp(6f), 0f, rodY + context.dp(6f),
            intArrayOf(Color.rgb(250, 250, 252), Color.rgb(120, 124, 130), Color.rgb(40, 42, 46)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        basePaint.shader = LinearGradient(0f, rodY, 0f, rodY + context.dp(60f),
            intArrayOf(Color.rgb(40, 34, 30), Color.rgb(12, 10, 9)), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        if (cardW <= 0f) return
        val rodY = frontTop + cardH + context.dp(8f)

        // black bakelite base under the drum
        rect.set(cardX - context.dp(4f), rodY, cardX + cardW + context.dp(4f), rodY + context.dp(48f))
        canvas.drawRoundRect(rect, context.dp(14f), context.dp(14f), basePaint)

        if (cards.isEmpty()) {
            drawCard(canvas, Card("No contacts yet", listOf("Add some in your contacts app")), 0f, 0, false)
        } else {
            val first = maxOf(0, floor(pos).toInt() - 1)
            val last = minOf(cards.size - 1, floor(pos).toInt() + 5)
            for (i in last downTo first) {
                val rel = i - pos
                if (rel <= -1f || rel > 5.2f) continue
                drawCard(canvas, cards[i], rel, i, letters.any { it.second == i })
            }
        }

        // chrome rod and knobs
        canvas.drawRect(cardX - context.dp(10f), rodY - context.dp(6f), cardX + cardW + context.dp(10f), rodY + context.dp(6f), rodPaint)
        for (kx in floatArrayOf(cardX - context.dp(10f), cardX + cardW + context.dp(10f))) {
            val r = context.dp(20f)
            knobPaint.shader = RadialGradient(kx - r * 0.35f, rodY - r * 0.4f, r * 1.4f,
                intArrayOf(Color.rgb(90, 80, 74), Color.rgb(25, 20, 18), Color.rgb(5, 4, 4)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(kx, rodY, r, knobPaint)
        }

        // letter index
        if (letters.isNotEmpty()) {
            val top = context.dp(16f)
            val step = (height - 2 * top) / letters.size
            stripText.textSize = minOf(step * 0.8f, context.dp(17f))
            letters.forEachIndexed { k, (ch, _) ->
                canvas.drawText(ch.toString(), stripX, top + step * (k + 0.75f), stripText)
            }
        }
    }

    private fun drawCard(canvas: Canvas, card: Card, rel: Float, index: Int, tab: Boolean) {
        val pivotX = cardX + cardW / 2
        val pivotY = frontTop + cardH
        val tilt: Float
        var lift = 0f
        var alpha = 1f
        if (rel >= 0f) {
            tilt = minOf(rel * 14f, 72f)
            lift = rel * cardH * 0.17f
        } else {
            tilt = rel * 95f                // tips toward you and drops away
            alpha = 1f + rel
        }
        camera.save()
        camera.rotateX(tilt)
        camera.getMatrix(m)
        camera.restore()
        m.preTranslate(-pivotX, -pivotY)
        m.postTranslate(pivotX, pivotY - lift)

        canvas.save()
        canvas.concat(m)
        val sl = if (alpha < 1f) canvas.saveLayerAlpha(cardX - 50f, frontTop - 200f, cardX + cardW + 50f, frontTop + cardH + 50f, (alpha * 255).toInt()) else -1

        val r = context.dp(5f)
        // tab
        if (tab) {
            val tw = cardW * 0.16f
            val slot = (index * 7) % 5
            val tx = cardX + context.dp(10f) + slot * (cardW - tw - context.dp(20f)) / 4f
            rect.set(tx, frontTop - context.dp(20f), tx + tw, frontTop + r)
            canvas.drawRoundRect(rect, r, r, tabPaint)
            canvas.drawRoundRect(rect, r, r, outline)
            tabText.textSize = context.dp(15f)
            canvas.drawText(initial(card).toString(), tx + tw / 2, frontTop - context.dp(4f), tabText)
        }
        rect.set(cardX, frontTop, cardX + cardW, frontTop + cardH)
        canvas.drawRoundRect(rect, r, r, paper)
        canvas.drawRoundRect(rect, r, r, outline)

        val pad = context.dp(16f)
        val headY = frontTop + cardH * 0.30f
        canvas.drawLine(cardX + context.dp(6f), headY, cardX + cardW - context.dp(6f), headY, redRule)
        var ly = headY + cardH * 0.17f
        while (ly < frontTop + cardH - cardH * 0.12f) {
            canvas.drawLine(cardX + context.dp(6f), ly, cardX + cardW - context.dp(6f), ly, blueRule)
            ly += cardH * 0.17f
        }
        nameText.fitText(card.name.uppercase(), cardW - 2 * pad, cardH * 0.15f)
        canvas.drawText(card.name.uppercase(), cardX + pad, headY - cardH * 0.07f, nameText)
        numText.textSize = cardH * 0.11f
        card.numbers.take(3).forEachIndexed { k, n ->
            canvas.drawText(n, cardX + pad, headY + cardH * 0.17f * (k + 1) - cardH * 0.03f, numText)
        }
        // the slots the card hangs on the rod by
        for (sx in floatArrayOf(cardX + cardW * 0.32f, cardX + cardW * 0.68f)) {
            rect.set(sx - context.dp(14f), frontTop + cardH - context.dp(9f), sx + context.dp(14f), frontTop + cardH + context.dp(2f))
            canvas.drawRoundRect(rect, context.dp(6f), context.dp(6f), notch)
        }
        // cards further back sit in shadow
        if (rel > 0f) {
            shade.color = Color.argb((minOf(rel, 4f) * 38).toInt(), 20, 10, 0)
            rect.set(cardX, frontTop, cardX + cardW, frontTop + cardH)
            canvas.drawRoundRect(rect, r, r, shade)
        }
        if (sl >= 0) canvas.restoreToCount(sl)
        canvas.restore()
    }

    // ---------------- touch ----------------

    private var downY = 0f
    private var downX = 0f
    private var startPos = 0f
    private var moved = false
    private var inStrip = false
    private var vt: VelocityTracker? = null
    private val handler = Handler(Looper.getMainLooper())
    private var heldFired = false
    private val holdRunnable = Runnable {
        if (!moved && cards.isNotEmpty()) {
            heldFired = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onHold?.invoke(cards[pos.roundToInt().coerceIn(0, cards.size - 1)])
        }
    }

    private fun setPos(p: Float) {
        val max = (cards.size - 1).coerceAtLeast(0).toFloat()
        pos = when {
            p < 0f -> p * 0.3f
            p > max -> max + (p - max) * 0.3f
            else -> p
        }
        val f = floor(pos + 0.5f).toInt()
        if (f != lastFlip) {
            lastFlip = f
            Sounds.click(context)
        }
        invalidate()
    }

    private fun settle(target: Float, ms: Long = 380L) {
        anim?.cancel()
        val max = (cards.size - 1).coerceAtLeast(0).toFloat()
        val t = target.coerceIn(0f, max).roundToInt().toFloat()
        anim = ValueAnimator.ofFloat(pos, t).apply {
            duration = ms
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { setPos(it.animatedValue as Float) }
            start()
        }
    }

    private fun jumpToLetterAt(y: Float) {
        if (letters.isEmpty()) return
        val top = context.dp(16f)
        val step = (height - 2 * top) / letters.size
        val k = ((y - top) / step).toInt().coerceIn(0, letters.size - 1)
        settle(letters[k].second.toFloat(), 260L)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (cards.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anim?.cancel()
                downX = e.x; downY = e.y; startPos = pos; moved = false; heldFired = false
                inStrip = e.x > stripX - context.dp(22f)
                vt?.recycle()
                vt = VelocityTracker.obtain().also { it.addMovement(e) }
                parent?.requestDisallowInterceptTouchEvent(true)
                if (inStrip) jumpToLetterAt(e.y) else handler.postDelayed(holdRunnable, 550)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (inStrip) { jumpToLetterAt(e.y); return true }
                val dy = e.y - downY
                if (abs(dy) > context.dp(8f)) { moved = true; handler.removeCallbacks(holdRunnable) }
                if (moved) setPos(startPos - dy / (cardH * 0.45f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(holdRunnable)
                if (inStrip) return true
                val v = vt?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                vt?.recycle(); vt = null
                if (moved) {
                    settle(pos - v / (cardH * 0.45f) * 0.22f)
                } else if (!heldFired && e.actionMasked == MotionEvent.ACTION_UP &&
                    e.y in frontTop..(frontTop + cardH)) {
                    performClick()
                    onPick?.invoke(cards[pos.roundToInt().coerceIn(0, cards.size - 1)])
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
