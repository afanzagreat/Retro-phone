package com.retro.rotary

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.widget.Button
import android.widget.TextView

/** Colours and fonts for the whole app: cream plate, black bakelite, brass and brown. */
object Retro {
    val CREAM = Color.parseColor("#F2E6C9")
    val PAPER = Color.parseColor("#FBF4E2")
    val BLACK = Color.parseColor("#1C1A17")
    val BROWN = Color.parseColor("#6B3E26")
    val BRASS = Color.parseColor("#B8924A")
    val RED = Color.parseColor("#A3352B")
    val GREEN = Color.parseColor("#3F6B3A")
    val GREY = Color.parseColor("#8A8170")
    val SERIF: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val MONO: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.label(
    text: String,
    size: Float = 18f,
    color: Int = Retro.BLACK,
    face: Typeface = Retro.SERIF
): TextView = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    typeface = face
}

fun Context.retroButton(
    text: String,
    bg: Int = Retro.BROWN,
    fg: Int = Retro.CREAM,
    onClick: () -> Unit
): Button = Button(this).apply {
    this.text = text
    isAllCaps = false
    textSize = 17f
    typeface = Retro.SERIF
    setTextColor(fg)
    background = roundedBox(this@retroButton, bg)
    setPadding(dp(14), dp(10), dp(14), dp(10))
    stateListAnimator = null
    setOnClickListener { onClick() }
}

fun roundedBox(c: Context, fill: Int, radiusDp: Int = 14): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = c.dp(radiusDp).toFloat()
    setStroke(c.dp(2), Retro.BLACK)
}

fun Context.has(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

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
