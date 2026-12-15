package com.retro.clock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.min

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

object Look {
    val GLOW = Color.rgb(255, 122, 26)
    val GLOW_SOFT = Color.rgb(255, 190, 120)
    val LABEL = Color.rgb(214, 214, 218)
    val LABEL_DIM = Color.rgb(120, 122, 128)

    private var nixie: Typeface? = null
    private var brand: Typeface? = null
    private var legend: Typeface? = null
    fun nixie(c: Context) = nixie ?: c.resources.getFont(R.font.nixie).also { nixie = it }
    fun brand(c: Context) = brand ?: c.resources.getFont(R.font.michroma).also { brand = it }
    fun legend(c: Context) = legend ?: c.resources.getFont(R.font.barlow).also { legend = it }

    private val bitmaps = HashMap<Int, Bitmap>()
    fun bmp(c: Context, id: Int): Bitmap = bitmaps.getOrPut(id) {
        BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }
}

/** White-filled engraving, as on lab instruments: a cut that catches light on its lower edge. */
fun Canvas.etched(text: String, x: Float, y: Float, p: Paint, fill: Int = Look.LABEL) {
    val keep = p.color
    p.color = Color.argb(200, 0, 0, 0)
    drawText(text, x, y - p.textSize * 0.05f, p)
    p.color = Color.argb(60, 255, 255, 255)
    drawText(text, x, y + p.textSize * 0.06f, p)
    p.color = fill
    drawText(text, x, y, p)
    p.color = keep
}

fun Paint.fit(text: String, maxW: Float, start: Float) {
    textSize = start
    while (textSize > 6f && measureText(text) > maxW) textSize *= 0.94f
}

/** Glowing orange lettering, for small readouts. */
fun glowPaint(c: Context, sizeDp: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Look.nixie(c)
    textSize = c.dp(sizeDp)
    color = Look.GLOW_SOFT
    setShadowLayer(c.dp(6f), 0f, 0f, Color.argb(230, 255, 100, 10))
}

/** Black brushed steel with screws in the corners. */
open class BlackSteel(c: Context, private val screws: Boolean = true) : FrameLayout(c) {
    private val steel = Paint().apply {
        shader = BitmapShader(Look.bmp(c, R.drawable.black_steel), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val screw = Look.bmp(c, R.drawable.steel_screw)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

    init { setWillNotDraw(false) }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, steel)
        if (!screws) return
        val sz = context.dp(18f)
        val m = context.dp(10f)
        for ((x, y) in listOf(m to m, w - m - sz to m, m to h - m - sz, w - m - sz to h - m - sz)) {
            dst.set(x, y, x + sz, y + sz)
            canvas.drawBitmap(screw, null, dst, bmp)
        }
    }
}

/** Draws a recessed, darker well (for displays and puzzle areas) into a rect. */
fun Canvas.well(c: Context, r: RectF, radius: Float) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(6, 6, 7) }
    drawRoundRect(r, radius, radius, p)
    val lip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = c.dp(2f)
        shader = LinearGradient(r.left, r.top, r.left, r.bottom, Color.argb(220, 0, 0, 0), Color.argb(110, 255, 255, 255), Shader.TileMode.CLAMP)
    }
    drawRoundRect(r, radius, radius, lip)
}

/** A machined steel push button with an etched label. */
class SteelButton(c: Context, var label: String, private val accent: Boolean = false, private val onTap: () -> Unit) : View(c) {
    private var down = false
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(160, 0, 0, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val r = RectF()

    init { isClickable = true; contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = context.dp(8f)
        val off = if (down) context.dp(2f) else 0f
        r.set(context.dp(2f), context.dp(4f), w - context.dp(2f), h - context.dp(1f))
        canvas.drawRoundRect(r, rad, rad, shadow)
        r.set(context.dp(2f), context.dp(2f) + off, w - context.dp(2f), h - context.dp(4f) + off)
        face.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            if (down) intArrayOf(Color.rgb(36, 37, 40), Color.rgb(28, 29, 32)) else intArrayOf(Color.rgb(64, 66, 70), Color.rgb(30, 31, 34)),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, rad, rad, face)
        edge.strokeWidth = context.dp(1.2f)
        edge.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.argb(150, 255, 255, 255), Color.argb(150, 0, 0, 0), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, rad, rad, edge)
        text.fit(label, w * 0.84f, min(h * 0.32f, context.dp(15f)))
        canvas.etched(label, w / 2, r.centerY() + text.textSize * 0.36f, text, if (accent) Look.GLOW else Look.LABEL)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
            MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
            MotionEvent.ACTION_UP -> {
                down = false
                invalidate()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) {
                    Sfx.click(context)
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    performClick()
                    onTap()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Chrome bat-handle toggle. Up = on. */
class ToggleView(c: Context, private val label: String, initial: Boolean, private val onChange: (Boolean) -> Unit) : View(c) {
    var on = initial
        set(v) { field = v; invalidate() }
    private val up = Look.bmp(c, R.drawable.toggle_up)
    private val down = Look.bmp(c, R.drawable.toggle_down)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.brand(c); textAlign = Paint.Align.CENTER }
    private val dst = RectF()

    init {
        isClickable = true
        contentDescription = label
        setOnClickListener {
            on = !on
            Sfx.click(context)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onChange(on)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = if (label.isEmpty()) 0f else context.dp(16f)
        val b = if (on) up else down
        val s = min(w * 0.9f / b.width, (h - labelH) / b.height)
        val bw = b.width * s
        val bh = b.height * s
        dst.set((w - bw) / 2, (h - labelH - bh) / 2, (w + bw) / 2, (h - labelH + bh) / 2)
        canvas.drawBitmap(b, null, dst, bmp)
        if (label.isNotEmpty()) {
            text.fit(label, w, context.dp(10f))
            canvas.etched(label, w / 2, h - context.dp(3f), text)
        }
    }
}

/** Small sounds: a switch click and the nixie tick. Quiet on silent/vibrate. */
object Sfx {
    private var pool: SoundPool? = null
    private var click = 0
    private var dial = 0

    fun init(c: Context) {
        if (pool != null) return
        val sp = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        click = sp.load(c.applicationContext, R.raw.tick, 1)
        dial = sp.load(c.applicationContext, R.raw.dial_click, 1)
        pool = sp
    }

    private fun ok(c: Context) = c.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL
    fun click(c: Context) { if (ok(c)) pool?.play(click, 0.6f, 0.6f, 1, 0, 1f) }
    fun dial(c: Context) { if (ok(c)) pool?.play(dial, 0.5f, 0.5f, 1, 0, 1f) }
}
