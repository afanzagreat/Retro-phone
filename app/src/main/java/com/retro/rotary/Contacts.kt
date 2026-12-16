package com.retro.rotary

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/** A contact with all its numbers. numbers = (number, type label). */
data class Person(
    val id: Long,
    val name: String,
    val numbers: List<Pair<String, String>>,
    val starred: Boolean,
    val photo: String?
) {
    val initial: Char get() = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.let { if (it.isLetter()) it else '#' } ?: '#'
}

object ContactsRepo {
    fun load(c: Context): List<Person> {
        val byId = LinkedHashMap<Long, MutableList<Any?>>()
        c.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL,
                ContactsContract.CommonDataKinds.Phone.STARRED,
                ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI
            ),
            null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
        )?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getLong(0)
                val name = cur.getString(1) ?: continue
                val num = cur.getString(2) ?: continue
                val type = ContactsContract.CommonDataKinds.Phone.getTypeLabel(c.resources, cur.getInt(3), cur.getString(4)).toString()
                val entry = byId.getOrPut(id) { mutableListOf(name, mutableListOf<Pair<String, String>>(), cur.getInt(5) == 1, cur.getString(6)) }
                @Suppress("UNCHECKED_CAST")
                val nums = entry[1] as MutableList<Pair<String, String>>
                if (nums.none { it.first.filter(Char::isDigit) == num.filter(Char::isDigit) }) nums.add(num to type)
            }
        }
        @Suppress("UNCHECKED_CAST")
        return byId.map { (id, e) -> Person(id, e[0] as String, e[1] as List<Pair<String, String>>, e[2] as Boolean, e[3] as String?) }
    }
}

/**
 * Contacts the easy way: a search slip at the top (name or any part of a number),
 * favourites along the top, an A–Z list on paper with a letter strip to jump,
 * and a big index card for each person with call, message, dial and block.
 */
class ContactsPane(
    c: Context,
    private val people: List<Person>,
    private val onCall: (String) -> Unit,
    private val onDial: (String) -> Unit,
    private val onBlock: (String) -> Unit,
    private val onRolodex: () -> Unit
) : FrameLayout(c) {

    private sealed class Item {
        data class Header(val letter: Char) : Item()
        data class Row(val p: Person) : Item()
    }

    private var items: List<Item> = emptyList()
    private val list = ListView(c)
    private val strip = LetterStrip(c)
    private val favs = HorizontalScrollView(c)
    private val empty: TextView
    private val search: EditText
    private var card: View? = null

    private fun typed(text: String, size: Float, color: Int) = TextView(context).apply {
        this.text = text
        textSize = size
        typeface = Fonts.typewriter(context)
        setTextColor(color)
    }

    init {
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        addView(col, LayoutParams(-1, -1))

        // search slip
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = PaperDrawable(c, cornerDp = 3f)
            setPadding(c.dpi(22), c.dpi(12), c.dpi(16), c.dpi(12))
        }
        bar.addView(typed("⌕", 22f, Retro.RED_INK), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = c.dpi(8) })
        search = EditText(c).apply {
            hint = "name or number"
            typeface = Fonts.typewriter(c)
            textSize = 18f
            setTextColor(Retro.INK)
            setHintTextColor(Color.rgb(150, 140, 120))
            background = null
            setSingleLine()
            setPadding(0, 0, 0, 0)
        }
        bar.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        val clear = typed("✕", 18f, Retro.INK).apply {
            setPadding(c.dpi(10), c.dpi(4), c.dpi(10), c.dpi(4))
            visibility = View.GONE
            setOnClickListener { search.setText("") }
        }
        bar.addView(clear)
        bar.addView(typed("ROLODEX", 12f, Retro.RED_INK).apply {
            setPadding(c.dpi(10), c.dpi(6), 0, c.dpi(6))
            setOnClickListener { Sounds.click(context); onRolodex() }
        })
        col.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(c.dpi(6), 0, c.dpi(6), 0) })

        // favourites
        favs.isHorizontalScrollBarEnabled = false
        val favRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(c.dpi(10), 0, c.dpi(10), 0) }
        favs.addView(favRow)
        people.filter { it.starred }.forEach { p ->
            val chip = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(c.dpi(6), c.dpi(4), c.dpi(6), c.dpi(4))
                setOnClickListener { showCard(p) }
            }
            chip.addView(Avatar(c, p, 54), LinearLayout.LayoutParams(c.dpi(54), c.dpi(54)))
            chip.addView(TextView(c).apply {
                text = p.name.substringBefore(' ').take(10)
                textSize = 13f
                typeface = Fonts.typewriter(c)
                setTextColor(Retro.CREAM)
                setShadowLayer(c.dp(3f), 0f, c.dp(1f), Color.BLACK)
                gravity = Gravity.CENTER
            })
            favRow.addView(chip, LinearLayout.LayoutParams(c.dpi(78), -2))
        }
        if (favRow.childCount > 0) {
            col.addView(favs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dpi(4) })
        }

        // the list on paper, with the letter strip down its right edge
        val page = FrameLayout(c).apply { background = PaperDrawable(c, margin = true) }
        list.apply {
            divider = null
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(c.dpi(18), c.dpi(18), c.dpi(40), c.dpi(18))
            adapter = Adapter()
            setOnItemClickListener { _, _, pos, _ -> (items.getOrNull(pos) as? Item.Row)?.let { showCard(it.p) } }
            setOnItemLongClickListener { _, _, pos, _ ->
                (items.getOrNull(pos) as? Item.Row)?.let { r -> r.p.numbers.firstOrNull()?.let { onBlock(it.first) } }
                true
            }
        }
        page.addView(list, LayoutParams(-1, -1))
        page.addView(strip, LayoutParams(c.dpi(30), -1, Gravity.END).apply { setMargins(0, c.dpi(20), c.dpi(14), c.dpi(20)) })
        empty = typed("", 16f, Color.rgb(120, 110, 95)).apply { gravity = Gravity.CENTER; setPadding(c.dpi(40), 0, c.dpi(40), 0) }
        page.addView(empty, LayoutParams(-1, -1))
        col.addView(page, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(c.dpi(4), c.dpi(4), c.dpi(4), 0) })

        strip.onLetter = { l ->
            val i = items.indexOfFirst { it is Item.Header && it.letter == l }
            if (i >= 0) list.setSelection(i)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                favs.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE
                filter(q)
            }
        })
        filter("")
    }

    private fun filter(q: String) {
        val query = q.trim().lowercase()
        val digits = query.filter { it.isDigit() }
        val matches = if (query.isEmpty()) people else people.filter { p ->
            val n = p.name.lowercase()
            n.contains(query) ||
                n.split(' ', '-', '.').filter { it.isNotEmpty() }.map { it[0] }.joinToString("").startsWith(query) ||
                (digits.length >= 2 && p.numbers.any { it.first.filter(Char::isDigit).contains(digits) })
        }.sortedBy { p -> if (p.name.lowercase().startsWith(query)) 0 else 1 }
        val out = ArrayList<Item>()
        if (query.isEmpty()) {
            var last = ' '
            for (p in matches) {
                if (p.initial != last) { out.add(Item.Header(p.initial)); last = p.initial }
                out.add(Item.Row(p))
            }
        } else {
            matches.forEach { out.add(Item.Row(it)) }
        }
        items = out
        strip.letters = if (query.isEmpty()) out.filterIsInstance<Item.Header>().map { it.letter } else emptyList()
        (list.adapter as BaseAdapter).notifyDataSetChanged()
        empty.text = when {
            people.isEmpty() -> "No contacts yet."
            out.isEmpty() -> "Nobody matches “$q”."
            else -> ""
        }
        empty.visibility = if (out.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1
        override fun isEnabled(position: Int) = items[position] is Item.Row

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return when (val it = items[position]) {
                is Item.Header -> {
                    val t = (convertView as? TextView) ?: typed("", 15f, Retro.RED_INK).apply {
                        setPadding(context.dpi(4), context.dpi(14), 0, context.dpi(2))
                        letterSpacing = 0.2f
                    }
                    t.text = it.letter.toString()
                    t
                }
                is Item.Row -> {
                    val row = (convertView as? RowView) ?: RowView(context)
                    row.bind(it.p)
                    row
                }
            }
        }
    }

    private inner class RowView(c: Context) : LinearLayout(c) {
        private val avatar = Avatar(c, null, 42)
        private val name = typed("", 17f, Retro.INK).apply { setSingleLine() }
        private val sub = typed("", 13f, Color.rgb(110, 100, 88)).apply { setSingleLine() }
        private val call = CallButton(c)
        private var person: Person? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, c.dpi(7), 0, c.dpi(7))
            addView(avatar, LayoutParams(c.dpi(42), c.dpi(42)))
            val texts = LinearLayout(c).apply { orientation = VERTICAL; setPadding(c.dpi(12), 0, c.dpi(8), 0) }
            texts.addView(name)
            texts.addView(sub)
            addView(texts, LayoutParams(0, -2, 1f))
            addView(call, LayoutParams(c.dpi(42), c.dpi(42)))
            call.setOnClickListener {
                val p = person ?: return@setOnClickListener
                pickNumber(p) { onCall(it) }
            }
        }

        fun bind(p: Person) {
            person = p
            avatar.person = p
            name.text = p.name
            val first = p.numbers.firstOrNull()
            sub.text = if (first == null) "" else "${first.first}  ·  ${first.second.lowercase()}" +
                if (p.numbers.size > 1) "  +${p.numbers.size - 1}" else ""
        }
    }

    private fun pickNumber(p: Person, then: (String) -> Unit) {
        if (p.numbers.size <= 1) { p.numbers.firstOrNull()?.let { then(it.first) }; return }
        android.app.AlertDialog.Builder(context)
            .setTitle(p.name)
            .setItems(p.numbers.map { "${it.first}   (${it.second})" }.toTypedArray()) { _, i -> then(p.numbers[i].first) }
            .show()
    }

    // ---------------- the big index card ----------------

    fun closeCard(): Boolean {
        val v = card ?: return false
        card = null
        v.animate().alpha(0f).setDuration(140).withEndAction { removeView(v) }.start()
        return true
    }

    private fun showCard(p: Person) {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(windowToken, 0)
        card?.let { removeView(it) }
        val scrim = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setOnClickListener { closeCard() }
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = PaperDrawable(context, cornerDp = 4f)
            setPadding(context.dpi(30), context.dpi(30), context.dpi(30), context.dpi(26))
            isClickable = true
            rotation = -0.8f
        }
        sheet.addView(Avatar(context, p, 96, withPhoto = true), LinearLayout.LayoutParams(context.dpi(96), context.dpi(96)))
        sheet.addView(TextView(context).apply {
            text = p.name
            typeface = Fonts.deco(context)
            textSize = 24f
            setTextColor(Retro.INK)
            gravity = Gravity.CENTER
            setPadding(0, context.dpi(10), 0, context.dpi(6))
        })
        sheet.addView(View(context).apply { setBackgroundColor(Color.argb(150, 190, 45, 40)) }, LinearLayout.LayoutParams(-1, context.dpi(1)))
        for ((num, type) in p.numbers) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, context.dpi(10), 0, context.dpi(4))
            }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(typed(num, 19f, Retro.INK))
            texts.addView(typed(type.uppercase(), 11f, Retro.RED_INK).apply { letterSpacing = 0.12f })
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(typed("SMS", 14f, Retro.RED_INK).apply {
                setPadding(context.dpi(10), context.dpi(10), context.dpi(10), context.dpi(10))
                setOnClickListener {
                    try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, Uri.parse("smsto:$num"))) } catch (e: Exception) { }
                }
            })
            row.addView(CallButton(context).apply { setOnClickListener { closeCard(); onCall(num) } },
                LinearLayout.LayoutParams(context.dpi(46), context.dpi(46)))
            sheet.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun action(label: String, color: Int, run: () -> Unit) = typed("[ $label ]", 13f, color).apply {
            setPadding(context.dpi(6), context.dpi(16), context.dpi(6), 0)
            setOnClickListener { run() }
        }
        actions.addView(action("DIAL", Retro.INK) { closeCard(); pickNumber(p) { onDial(it) } })
        actions.addView(action("EDIT", Retro.INK) {
            try {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, p.id)))
            } catch (e: Exception) { }
        })
        actions.addView(action("BLOCK", Retro.RED_INK) { pickNumber(p) { onBlock(it) } })
        sheet.addView(actions)

        val scroll = ScrollView(context).apply { addView(sheet); isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(0, context.dpi(10), 0, context.dpi(10)) }
        scrim.addView(scroll, LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(context.dpi(20), 0, context.dpi(20), 0) })
        card = scrim
        scrim.alpha = 0f
        addView(scrim, LayoutParams(-1, -1))
        scrim.animate().alpha(1f).setDuration(160).start()
        sheet.translationY = context.dp(40f)
        sheet.animate().translationY(0f).setDuration(220).start()
    }
}

/** Round monogram in red ink, or the contact's photo. */
class Avatar(c: Context, p: Person?, private val sizeDp: Int, private val withPhoto: Boolean = false) : FrameLayout(c) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Retro.RED_INK; strokeWidth = c.dp(1.6f) }
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.deco(c); color = Retro.RED_INK; textAlign = Paint.Align.CENTER }
    private val photo = ImageView(c).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
        }
        clipToOutline = true
        visibility = View.GONE
    }
    var person: Person? = null
        set(v) { field = v; loadPhoto(); invalidate() }

    init {
        setWillNotDraw(false)
        addView(photo, LayoutParams(-1, -1))
        person = p
    }

    private fun loadPhoto() {
        val uri = person?.photo
        if (!withPhoto || uri == null) { photo.visibility = View.GONE; return }
        try {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { s ->
                photo.setImageBitmap(BitmapFactory.decodeStream(s))
                photo.visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            photo.visibility = View.GONE
        }
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f - ring.strokeWidth
        canvas.drawCircle(width / 2f, height / 2f, r, ring)
        letter.textSize = r * 1.05f
        canvas.drawText((person?.initial ?: ' ').toString(), width / 2f, height / 2f + letter.textSize * 0.36f, letter)
    }
}

/** Small brass button with a telephone on it. */
class CallButton(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Retro.BRASS_FILL; textAlign = Paint.Align.CENTER }
    private var down = false
    init { isClickable = true; contentDescription = "Call" }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f * 0.92f
        val cx = width / 2f
        val cy = height / 2f
        p.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.45f, r * 1.6f,
            if (down) intArrayOf(Color.rgb(200, 160, 80), Color.rgb(140, 100, 40), Color.rgb(70, 48, 16))
            else intArrayOf(Color.rgb(255, 228, 150), Color.rgb(190, 145, 65), Color.rgb(90, 62, 22)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, p)
        glyph.textSize = r * 1.1f
        canvas.drawText("☎", cx, cy + glyph.textSize * 0.36f, glyph)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                down = false
                invalidate()
                if (e.actionMasked == MotionEvent.ACTION_UP) { Sounds.click(context); performClick() }
            }
        }
        return true
    }
}

/** A–Z down the right edge: touch or slide to jump. */
class LetterStrip(c: Context) : View(c) {
    var letters: List<Char> = emptyList()
        set(v) { field = v; invalidate() }
    var onLetter: ((Char) -> Unit)? = null
    private var active = -1
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.typewriter(c); textAlign = Paint.Align.CENTER }

    override fun onDraw(canvas: Canvas) {
        if (letters.isEmpty()) return
        val step = height / letters.size.toFloat()
        p.textSize = min(step * 0.85f, context.dp(13f))
        letters.forEachIndexed { i, l ->
            p.color = if (i == active) Retro.RED_INK else Color.rgb(120, 100, 80)
            p.isFakeBoldText = i == active
            canvas.drawText(l.toString(), width / 2f, step * (i + 0.5f) + p.textSize * 0.36f, p)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = (e.y / height * letters.size).toInt().coerceIn(0, letters.size - 1)
                if (i != active) {
                    active = i
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onLetter?.invoke(letters[i])
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
                active = -1
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
