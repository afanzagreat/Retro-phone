package com.retro.rotary

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.min

/** Ink, brass and paper colours. */
object Retro {
    val INK = Color.parseColor("#2A2420")
    val RED_INK = Color.parseColor("#9E1F1A")
    val CREAM = Color.parseColor("#F3E9D2")
    val BRASS_FILL = Color.parseColor("#3B2A10")
    val BRASS_LIGHT = Color.parseColor("#B3FFF1C4")
    val BRASS_DARK = Color.parseColor("#E0201405")
    val STEEL_FILL = Color.parseColor("#33373C")
    val STEEL_LIGHT = Color.parseColor("#D9FFFFFF")
    val STEEL_DARK = Color.parseColor("#B3101214")
    val AMBER = Color.parseColor("#FFB347")
}

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.has(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** The two typefaces: art-deco display and typewriter. */
object Fonts {
    private var deco: Typeface? = null
    private var type: Typeface? = null
    fun deco(c: Context): Typeface = deco ?: c.resources.getFont(R.font.limelight).also { deco = it }
    fun typewriter(c: Context): Typeface = type ?: c.resources.getFont(R.font.special_elite).also { type = it }
}

/** Loads each picture once and keeps it. */
object Art {
    private val cache = HashMap<Int, Bitmap>()
    fun get(c: Context, id: Int): Bitmap = cache.getOrPut(id) {
        BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }
}

object Prefs {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun dialTone(c: Context) = p(c).getBoolean("dial_tone", true)
    fun setDialTone(c: Context, on: Boolean) = p(c).edit().putBoolean("dial_tone", on).apply()
    fun sounds(c: Context) = p(c).getBoolean("sounds", true)
    fun setSounds(c: Context, on: Boolean) = p(c).edit().putBoolean("sounds", on).apply()
    fun bell(c: Context) = p(c).getBoolean("bell", true)
    fun setBell(c: Context, on: Boolean) = p(c).edit().putBoolean("bell", on).apply()
}

/** Dial clicks and the dial tone. Quiet when the phone is on silent or vibrate. */
object Sounds {
    private var pool: SoundPool? = null
    private var click = 0
    private var tone = 0
    private var toneStream = 0

    fun init(c: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attrs).build()
        click = sp.load(c.applicationContext, R.raw.dial_click, 1)
        tone = sp.load(c.applicationContext, R.raw.dial_tone, 1)
        pool = sp
    }

    private fun allowed(c: Context): Boolean {
        if (!Prefs.sounds(c)) return false
        val am = c.getSystemService(AudioManager::class.java) ?: return true
        return am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    fun click(c: Context) {
        if (!allowed(c)) return
        pool?.play(click, 0.55f, 0.55f, 1, 0, 0.96f + (Math.random() * 0.08).toFloat())
    }

    fun startDialTone(c: Context) {
        if (!allowed(c) || !Prefs.dialTone(c) || toneStream != 0) return
        toneStream = pool?.play(tone, 0.32f, 0.32f, 2, -1, 1f) ?: 0
    }

    fun stopDialTone() {
        if (toneStream != 0) pool?.stop(toneStream)
        toneStream = 0
    }
}

/** Looks numbers up in the phone's contacts. */
object PhoneBook {
    private var cacheKey: String? = null
    private var cacheValue: String? = null

    fun nameFor(c: Context, number: String?): String? {
        if (number.isNullOrBlank()) return null
        if (!c.has(Manifest.permission.READ_CONTACTS)) return null
        if (number == cacheKey) return cacheValue
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val name = try {
            c.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) {
            null
        }
        cacheKey = number
        cacheValue = name
        return name
    }
}

fun Call.number(): String? = details?.handle?.schemeSpecificPart

/** Draws text as if cut into metal: lit lower-right wall, shadowed upper-left wall, dark floor. */
fun Canvas.engraved(text: String, x: Float, y: Float, p: Paint, fill: Int, light: Int, dark: Int, depth: Float) {
    val keep = p.color
    p.color = light
    drawText(text, x + depth, y + depth, p)
    p.color = dark
    drawText(text, x - depth * 0.7f, y - depth * 0.7f, p)
    p.color = fill
    drawText(text, x, y, p)
    p.color = keep
}

/** Shrinks the paint's text size until the text fits the width. */
fun Paint.fitText(text: String, maxWidth: Float, startSize: Float) {
    textSize = startSize
    while (textSize > 8f && measureText(text) > maxWidth) textSize *= 0.94f
}

/** A layout with the 1950s wallpaper behind it and a soft vignette. */
open class WallpaperLayout(c: Context) : FrameLayout(c) {
    private val vignette = Paint()

    init {
        background = BitmapDrawable(resources, Art.get(c, R.drawable.wallpaper)).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            vignette.shader = RadialGradient(
                w / 2f, h * 0.45f, maxOf(w, h) * 0.75f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(150, 0, 0, 0)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignette)
    }
}

/** A sheet of paper with a soft shadow, baked once per size. */
class PaperDrawable(private val c: Context, private val margin: Boolean = false, private val cornerDp: Float = 3f) : Drawable() {
    private var cache: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val inset: Int get() = c.dpi(10)

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        cache = null
    }

    private fun bake(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val ins = inset.toFloat()
        val r = c.dp(cornerDp)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 0, 0, 0)
            maskFilter = BlurMaskFilter(c.dp(7f), BlurMaskFilter.Blur.NORMAL)
        }
        cv.drawRoundRect(RectF(ins + c.dp(2f), ins + c.dp(5f), w - ins + c.dp(2f), h - ins + c.dp(5f)), r, r, shadow)
        val sheet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(Art.get(c, R.drawable.paper), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        cv.drawRoundRect(RectF(ins, ins, w - ins, h - ins), r, r, sheet)
        // aged edges
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = c.dp(6f)
            color = Color.argb(28, 120, 80, 20)
            maskFilter = BlurMaskFilter(c.dp(4f), BlurMaskFilter.Blur.NORMAL)
        }
        cv.drawRoundRect(RectF(ins, ins, w - ins, h - ins), r, r, edge)
        if (margin) {
            val line = Paint().apply { color = Color.argb(120, 190, 50, 40); strokeWidth = c.dp(1.2f) }
            val x = ins + c.dp(44f)
            cv.drawLine(x, ins, x, h - ins, line)
        }
        return bmp
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val bmp = cache ?: bake(b.width(), b.height()).also { cache = it }
        canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Required override")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Engraved brass name plate: shows the number being dialled (or a caller). */
class BrassPlateView(c: Context) : View(c) {
    var main: String = ""
        set(v) { field = v; invalidate() }
    var sub: String = ""
        set(v) { field = v; invalidate() }
    var hint: String = ""
        set(v) { field = v; invalidate() }

    private val bmp = Art.get(c, R.drawable.brass_plate)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.typewriter(c); textAlign = Paint.Align.CENTER }
    private val dst = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * bmp.height / bmp.width.toFloat()).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(bmp, null, dst, bmpPaint)
        val h = height.toFloat()
        val w = width.toFloat()
        val usable = w * 0.80f
        val depth = context.dp(1.1f)
        if (main.isEmpty()) {
            small.fitText(hint, usable, h * 0.20f)
            canvas.engraved(hint, w / 2, h * 0.56f, small, Color.argb(150, 59, 42, 16), Retro.BRASS_LIGHT, Color.argb(110, 32, 20, 5), depth * 0.7f)
            return
        }
        val hasSub = sub.isNotEmpty()
        big.fitText(main, usable, h * (if (hasSub) 0.34f else 0.42f))
        val y = if (hasSub) h * 0.50f else h * 0.64f
        canvas.engraved(main, w / 2, y, big, Retro.BRASS_FILL, Retro.BRASS_LIGHT, Retro.BRASS_DARK, depth)
        if (hasSub) {
            small.fitText(sub, usable, h * 0.17f)
            canvas.engraved(sub, w / 2, h * 0.76f, small, Retro.BRASS_FILL, Retro.BRASS_LIGHT, Retro.BRASS_DARK, depth * 0.7f)
        }
    }
}

/** A chunky brass push button with an engraved label. */
class BrassButton(c: Context, private val label: String, private val onTap: () -> Unit) : View(c) {
    var selectedLook = false
        set(v) { field = v; invalidate() }
    private var down = false
    private val up = Art.get(c, R.drawable.brass_button)
    private val pressed = Art.get(c, R.drawable.brass_button_down)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); textAlign = Paint.Align.CENTER }
    private val dst = RectF()

    init {
        isClickable = true
        contentDescription = label
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * up.height / up.width.toFloat()).toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
            MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
            MotionEvent.ACTION_UP -> {
                down = false
                invalidate()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) {
                    Sounds.click(context)
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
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

    override fun onDraw(canvas: Canvas) {
        val isDown = down || selectedLook
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(if (isDown) pressed else up, null, dst, bmpPaint)
        val h = height.toFloat()
        text.fitText(label, width * 0.70f, h * 0.27f)
        val y = h * (if (isDown) 0.53f else 0.49f)
        canvas.engraved(label, width / 2f, y, text, Retro.BRASS_FILL, Retro.BRASS_LIGHT, Retro.BRASS_DARK, context.dp(0.9f))
    }
}

/** Shows one picture scaled to fit, keeping its shape. */
class PictureView(c: Context, private var bmp: Bitmap) : View(c) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    fun set(b: Bitmap) { bmp = b; invalidate() }
    override fun onDraw(canvas: Canvas) {
        val s = min(width / bmp.width.toFloat(), height / bmp.height.toFloat())
        val w = bmp.width * s
        val h = bmp.height * s
        dst.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        canvas.drawBitmap(bmp, null, dst, paint)
    }
}

/** Tiles a bitmap over the whole canvas (for steel). */
fun tilePaint(c: Context, id: Int, scale: Float = 1f): Paint = Paint().apply {
    shader = BitmapShader(Art.get(c, id), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
        setLocalMatrix(Matrix().apply { setScale(scale, scale) })
    }
}
