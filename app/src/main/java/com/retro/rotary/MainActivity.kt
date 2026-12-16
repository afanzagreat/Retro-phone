package com.retro.rotary

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var note: TextView
    private val tabs = mutableListOf<BrassButton>()
    private var screen = DIAL
    private val handler = Handler(Looper.getMainLooper())

    private val dialed = StringBuilder()
    private var plate: BrassPlateView? = null
    private var dialBox: View? = null
    private var contactsPane: ContactsPane? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sounds.init(this)
        window.statusBarColor = Color.rgb(16, 38, 38)
        window.navigationBarColor = Color.rgb(16, 38, 38)

        val root = WallpaperLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // top row: paper note (when not default yet) + brass gear
        val top = FrameLayout(this)
        note = typed("NOT YOUR PHONE APP YET — TAP HERE", 13f, Retro.RED_INK).apply {
            background = PaperDrawable(this@MainActivity, cornerDp = 2f)
            setPadding(dpi(22), dpi(16), dpi(22), dpi(16))
            setOnClickListener { requestRole(RoleManager.ROLE_DIALER, REQ_DIALER) }
            rotation = -1.5f
        }
        top.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dpi(4) })
        val gear = PictureView(this, Art.get(this, R.drawable.brass_gear)).apply {
            contentDescription = "Settings"
            setOnClickListener {
                Sounds.click(this@MainActivity)
                show(if (screen == SETTINGS) DIAL else SETTINGS)
            }
        }
        top.addView(gear, FrameLayout.LayoutParams(dpi(54), dpi(54), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dpi(10) })
        col.addView(top, LinearLayout.LayoutParams(-1, dpi(66)))

        content = FrameLayout(this)
        col.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpi(10), dpi(4), dpi(10), dpi(12))
        }
        listOf("DIAL" to DIAL, "CARDS" to CARDS, "LOG" to LOG).forEach { (label, s) ->
            val b = BrassButton(this, label) { show(s) }
            tabs.add(b)
            bar.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dpi(4), 0, dpi(4), 0) })
        }
        col.addView(bar)
        setContentView(root)

        if (!handleDialIntent(intent)) show(DIAL)
        refreshNote()
        if (savedInstanceState == null) {
            if (!holds(RoleManager.ROLE_DIALER)) requestRole(RoleManager.ROLE_DIALER, REQ_DIALER) else askPermissions()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDialIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshNote()
        if (screen == LOG || screen == SETTINGS) show(screen)
        if (screen == DIAL && dialed.isEmpty()) startTone()
    }

    override fun onPause() {
        stopTone()
        super.onPause()
    }

    @Deprecated("Back goes to the dial first")
    override fun onBackPressed() {
        if (screen == CARDS && contactsPane?.closeCard() == true) return
        if (screen != DIAL) {
            show(DIAL)
        } else {
            super.onBackPressed()
        }
    }

    // ---------------- roles & permissions ----------------

    private fun roles(): RoleManager? = getSystemService(RoleManager::class.java)
    private fun holds(role: String) = roles()?.isRoleHeld(role) == true

    private fun requestRole(role: String, code: Int) {
        val rm = roles() ?: return
        if (!rm.isRoleAvailable(role)) { toast("This phone doesn't allow that"); return }
        if (rm.isRoleHeld(role)) { toast("Already set"); return }
        startActivityForResult(rm.createRequestRoleIntent(role), code)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        refreshNote()
        if (requestCode == REQ_DIALER) askPermissions()
        if (screen == SETTINGS) show(SETTINGS)
    }

    private fun askPermissions() {
        val wanted = mutableListOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { !has(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_PERMS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (screen != DIAL) show(screen)
    }

    private fun refreshNote() {
        note.visibility = if (holds(RoleManager.ROLE_DIALER)) View.GONE else View.VISIBLE
    }

    // ---------------- screens ----------------

    private fun show(s: Int) {
        if (s != DIAL) stopTone()
        screen = s
        tabs.forEachIndexed { i, b -> b.selectedLook = (i == s) }
        content.removeAllViews()
        plate = null
        contactsPane = null
        val v = when (s) {
            DIAL -> dialScreen()
            CARDS -> cardsScreen()
            LOG -> logScreen()
            else -> settingsScreen()
        }
        v.alpha = 0f
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.animate().alpha(1f).setDuration(180).start()
        if (s == DIAL && dialed.isEmpty()) startTone()
    }

    private fun handleDialIntent(i: Intent?): Boolean {
        if (i == null) return false
        if (i.action != Intent.ACTION_DIAL && i.action != Intent.ACTION_VIEW) return false
        val data = i.data
        if (data != null && data.scheme == "tel") setNumber(data.schemeSpecificPart)
        show(DIAL)
        return true
    }

    private fun setNumber(n: String) {
        dialed.setLength(0)
        dialed.append(n.filter { it.isDigit() || it == '+' || it == '*' || it == '#' })
    }

    // ---------------- dial ----------------

    private fun dialScreen(): View {
        val screenView = SwipeUpLayout(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        dialBox = box
        screenView.addView(box, FrameLayout.LayoutParams(-1, -1))

        val p = BrassPlateView(this).apply {
            hint = "DIAL A NUMBER"
            setOnClickListener {
                if (dialed.isNotEmpty()) { dialed.setLength(dialed.length - 1); Sounds.click(this@MainActivity); updatePlate() }
            }
            setOnLongClickListener { dialed.setLength(0); updatePlate(); true }
        }
        plate = p
        box.addView(p, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dpi(18), dpi(2), dpi(18), 0) })
        box.addView(typed("tap plate to erase · hold to clear", 12f, Retro.CREAM).apply {
            gravity = Gravity.CENTER
            setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
            alpha = 0.8f
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(4) })

        val dial = RotaryDialView(this).apply {
            onTouchStart = { stopTone() }
            onDigit = { d -> if (dialed.length < 20) dialed.append(d); updatePlate() }
        }
        box.addView(dial, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dpi(6), dpi(6), dpi(6), 0) })

        val hint = TextView(this).apply {
            text = "▲   SWIPE UP TO CALL"
            typeface = Fonts.deco(this@MainActivity)
            textSize = 16f
            letterSpacing = 0.12f
            setTextColor(Retro.CREAM)
            gravity = Gravity.CENTER
            setShadowLayer(dp(4f), 0f, dp(1.5f), Color.BLACK)
        }
        box.addView(hint, LinearLayout.LayoutParams(-1, dpi(40)))
        ObjectAnimator.ofFloat(hint, View.ALPHA, 1f, 0.45f).apply {
            duration = 1500; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
        screenView.onSwipe = { placeCall() }
        screenView.target = box
        updatePlate()
        return screenView
    }

    private fun updatePlate() {
        val p = plate ?: return
        val n = dialed.toString()
        p.main = formatNumber(n)
        p.sub = if (n.length >= 6) (PhoneBook.nameFor(this, n)?.uppercase() ?: "") else ""
    }

    private fun formatNumber(n: String): String = when {
        n.length <= 4 -> n
        n.length <= 7 -> n.dropLast(4) + "-" + n.takeLast(4)
        n.length == 10 -> "${n.substring(0, 3)} ${n.substring(3, 6)} ${n.substring(6)}"
        else -> n.chunked(3).joinToString(" ")
    }

    private fun startTone() {
        Sounds.startDialTone(this)
        handler.removeCallbacksAndMessages(TONE)
        handler.postAtTime({ Sounds.stopDialTone() }, TONE, android.os.SystemClock.uptimeMillis() + 7000)
    }

    private fun stopTone() {
        handler.removeCallbacksAndMessages(TONE)
        Sounds.stopDialTone()
    }

    private fun callNumber(number: String) {
        if (!has(Manifest.permission.CALL_PHONE)) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_PERMS)
            return
        }
        try {
            getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", number, null), Bundle())
        } catch (e: SecurityException) {
            toast("Couldn't place the call")
        }
    }

    private fun placeCall() {
        val number = dialed.toString()
        if (number.isBlank()) {
            plate?.let { p ->
                ObjectAnimator.ofFloat(p, View.TRANSLATION_X, 0f, -dp(12f), dp(10f), -dp(6f), dp(3f), 0f).setDuration(380).start()
            }
            return
        }
        if (!has(Manifest.permission.CALL_PHONE)) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_PERMS)
            return
        }
        stopTone()
        try {
            getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", number, null), Bundle())
            dialed.setLength(0)
            handler.postDelayed({ updatePlate() }, 600)
        } catch (e: SecurityException) {
            toast("Couldn't place the call")
        }
    }

    /** Drag the dial up to call. Children that don't want a touch hand it to us. */
    inner class SwipeUpLayout(c: Context) : FrameLayout(c) {
        var onSwipe: (() -> Unit)? = null
        var target: View? = null
        private var downY = 0f
        private var vt: VelocityTracker? = null

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val t = target ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(e) }
                    t.animate().cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = e.rawY - downY
                    t.translationY = if (dy < 0) dy * 0.35f else dy * 0.08f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e)
                    val v = vt?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                    vt?.recycle(); vt = null
                    val dy = e.rawY - downY
                    val go = e.actionMasked == MotionEvent.ACTION_UP && (dy < -dp(110f) || (dy < -dp(40f) && v < -dp(900f)))
                    if (go) {
                        t.animate().translationY(-dp(40f)).setDuration(120).withEndAction {
                            t.animate().translationY(0f).setInterpolator(OvershootInterpolator(1.2f)).setDuration(420).start()
                        }.start()
                        onSwipe?.invoke()
                    } else {
                        t.animate().translationY(0f).setInterpolator(OvershootInterpolator(1.4f)).setDuration(360).start()
                    }
                }
            }
            return true
        }
    }

    // ---------------- cards (rolodex) ----------------

    private fun cardsScreen(): View {
        if (!has(Manifest.permission.READ_CONTACTS)) return notePage("Allow contacts to see them here.") { askPermissions() }
        val people = try { ContactsRepo.load(this) } catch (e: Exception) {
            return notePage("Couldn't open your contacts.") { askPermissions() }
        }
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.getBoolean("rolodex", false)) {
            val wrap = FrameLayout(this)
            val rolodex = RolodexView(this)
            rolodex.cards = people.map { Card(it.name, it.numbers.map { n -> n.first }) }
            rolodex.onPick = { card -> pickNumber(card) { n -> setNumber(n); show(DIAL) } }
            rolodex.onHold = { card -> pickNumber(card) { n -> confirmBlock(n) } }
            wrap.addView(rolodex, FrameLayout.LayoutParams(-1, -1))
            wrap.addView(typed("[ LIST ]", 14f, Retro.CREAM).apply {
                setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
                setPadding(dpi(14), dpi(8), dpi(14), dpi(8))
                setOnClickListener { prefs.edit().putBoolean("rolodex", false).apply(); show(CARDS) }
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
            return wrap
        }
        return ContactsPane(this, people,
            onCall = { n -> callNumber(n) },
            onDial = { n -> setNumber(n); show(DIAL) },
            onBlock = { n -> confirmBlock(n) },
            onRolodex = { prefs.edit().putBoolean("rolodex", true).apply(); show(CARDS) }
        ).also { contactsPane = it }
    }

    private fun pickNumber(card: Card, then: (String) -> Unit) {
        if (card.numbers.size <= 1) { card.numbers.firstOrNull()?.let(then); return }
        AlertDialog.Builder(this)
            .setTitle(card.name)
            .setItems(card.numbers.toTypedArray()) { _, i -> then(card.numbers[i]) }
            .show()
    }

    // ---------------- typed call log ----------------

    data class LogRow(val line1: String, val line2: String, val number: String, val red: Boolean)

    private fun logScreen(): View {
        if (!has(Manifest.permission.READ_CALL_LOG)) return notePage("Allow call history to type up the log.") { askPermissions() }
        val rows = mutableListOf<LogRow>()
        val fmt = SimpleDateFormat("dd MMM  HH:mm", Locale.US)
        try {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && rows.size < 300) {
                    val num = c.getString(0) ?: ""
                    val name = c.getString(1)
                    val type = c.getInt(2)
                    val (word, red) = when (type) {
                        CallLog.Calls.INCOMING_TYPE -> "IN" to false
                        CallLog.Calls.OUTGOING_TYPE -> "OUT" to false
                        CallLog.Calls.MISSED_TYPE -> "MISSED" to true
                        CallLog.Calls.REJECTED_TYPE -> "DECLINED" to true
                        CallLog.Calls.BLOCKED_TYPE -> "BLOCKED" to true
                        else -> "—" to false
                    }
                    val who = if (!name.isNullOrBlank()) name.uppercase() else num.ifBlank { "HIDDEN NUMBER" }
                    val secs = c.getLong(4)
                    val dur = if (secs > 0) "  ·  %d:%02d".format(secs / 60, secs % 60) else ""
                    val line2 = (if (!name.isNullOrBlank()) num else "") + dur
                    rows.add(LogRow("${fmt.format(Date(c.getLong(3))).uppercase()}   ${word.padEnd(8)} $who", line2.trim(' ', '·'), num, red))
                }
            }
        } catch (e: Exception) {
            return notePage("Couldn't read your call history.") { askPermissions() }
        }
        val page = FrameLayout(this).apply { background = PaperDrawable(this@MainActivity, margin = true) }
        val list = ListView(this).apply {
            divider = null
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            clipToPadding = false
            setPadding(dpi(62), dpi(20), dpi(18), dpi(20))
            isVerticalScrollBarEnabled = false
        }
        list.addHeaderView(typed("CALL  REGISTER", 20f, Retro.INK).apply {
            typeface = Fonts.deco(this@MainActivity)
            setPadding(0, dpi(10), 0, dpi(14))
        }, null, false)
        if (rows.isEmpty()) list.addHeaderView(typed("No calls yet.", 15f, Retro.INK), null, false)
        list.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val box = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dpi(7), 0, dpi(7))
                    addView(typed("", 14.5f, Retro.INK))
                    addView(typed("", 13f, Color.rgb(90, 80, 70)).apply { setPadding(dpi(14), dpi(1), 0, 0) })
                }
                val r = rows[position]
                (box.getChildAt(0) as TextView).apply {
                    text = r.line1
                    setTextColor(if (r.red) Retro.RED_INK else Retro.INK)
                    alpha = 0.88f + (position * 37 % 10) / 100f   // uneven typewriter ink
                }
                (box.getChildAt(1) as TextView).apply {
                    text = r.line2
                    visibility = if (r.line2.isEmpty()) View.GONE else View.VISIBLE
                }
                return box
            }
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            val r = list.getItemAtPosition(pos) as? LogRow ?: return@setOnItemClickListener
            if (r.number.isNotBlank()) { setNumber(r.number); show(DIAL) }
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            (list.getItemAtPosition(pos) as? LogRow)?.let { confirmBlock(it.number) }
            true
        }
        page.addView(list, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(10), dpi(10), dpi(10), dpi(10)) })
        return page.also { it.setPadding(dpi(6), 0, dpi(6), dpi(4)) }
    }

    // ---------------- settings & spam blocker ----------------

    private fun settingsScreen(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(36), dpi(30), dpi(30), dpi(34))
        }
        scroll.addView(col)
        val page = FrameLayout(this).apply {
            background = PaperDrawable(this@MainActivity)
            setPadding(dpi(6), 0, dpi(6), dpi(4))
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
        }

        col.addView(typed("SETTINGS", 24f, Retro.INK).apply { typeface = Fonts.deco(this@MainActivity) })

        heading(col, "TELEPHONE")
        val isDialer = holds(RoleManager.ROLE_DIALER)
        col.addView(checkRow(if (isDialer) "Retro Phone is your phone app" else "Make Retro Phone your phone app", isDialer) {
            requestRole(RoleManager.ROLE_DIALER, REQ_DIALER)
        })

        heading(col, "SPAM BLOCKER")
        val screening = holds(RoleManager.ROLE_CALL_SCREENING)
        col.addView(checkRow(if (screening) "Screening calls before they ring" else "Let Retro Phone screen calls", screening) {
            requestRole(RoleManager.ROLE_CALL_SCREENING, REQ_SCREENING)
        })
        col.addView(checkRow("Block numbers not in my contacts", Blocker.blockUnknown(this)) {
            Blocker.setBlockUnknown(this, !Blocker.blockUnknown(this)); show(SETTINGS)
        })
        col.addView(checkRow("Block hidden / private numbers", Blocker.blockHidden(this)) {
            Blocker.setBlockHidden(this, !Blocker.blockHidden(this)); show(SETTINGS)
        })

        col.addView(typed("Block list (end with * for a whole prefix, e.g. +1800*):", 13f, Color.rgb(90, 80, 70)).apply {
            setPadding(0, dpi(14), 0, dpi(4))
        })
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val input = EditText(this).apply {
            hint = "number"
            typeface = Fonts.typewriter(this@MainActivity)
            textSize = 16f
            setTextColor(Retro.INK)
            setHintTextColor(Color.rgb(160, 150, 130))
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine()
            backgroundTintList = android.content.res.ColorStateList.valueOf(Retro.INK)
        }
        addRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(typed("[ ADD ]", 16f, Retro.RED_INK).apply {
            setPadding(dpi(12), dpi(10), dpi(4), dpi(10))
            setOnClickListener {
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) { Blocker.add(this@MainActivity, v); show(SETTINGS) }
            }
        })
        col.addView(addRow)
        val entries = Blocker.list(this)
        if (entries.isEmpty()) col.addView(typed("— nothing blocked —", 14f, Color.rgb(120, 110, 95)).apply { setPadding(0, dpi(6), 0, 0) })
        for (e in entries) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dpi(6), 0, 0) }
            row.addView(typed(e, 16f, Retro.INK), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(typed("(remove)", 14f, Retro.RED_INK).apply {
                setOnClickListener { Blocker.remove(this@MainActivity, e); show(SETTINGS) }
            })
            col.addView(row)
        }
        val log = Blocker.log(this)
        if (log.isNotEmpty()) {
            col.addView(typed("Recently blocked:", 13f, Color.rgb(90, 80, 70)).apply { setPadding(0, dpi(16), 0, dpi(2)) })
            for (line in log.take(12)) col.addView(typed(line, 12.5f, Retro.RED_INK).apply { setPadding(0, dpi(3), 0, 0) })
            col.addView(typed("(clear)", 14f, Retro.RED_INK).apply {
                setPadding(0, dpi(8), 0, 0)
                setOnClickListener { Blocker.clearLog(this@MainActivity); show(SETTINGS) }
            })
        }

        heading(col, "SOUND")
        col.addView(checkRow("Dial tone when you open the dial", Prefs.dialTone(this)) { Prefs.setDialTone(this, !Prefs.dialTone(this)); show(SETTINGS) })
        col.addView(checkRow("Clicks as the dial winds back", Prefs.sounds(this)) { Prefs.setSounds(this, !Prefs.sounds(this)); show(SETTINGS) })
        col.addView(checkRow("Old bell for incoming calls", Prefs.bell(this)) { Prefs.setBell(this, !Prefs.bell(this)); show(SETTINGS) })
        col.addView(typed("(off = your phone's normal ringtone)", 12f, Color.rgb(120, 110, 95)).apply { setPadding(dpi(34), 0, 0, 0) })

        heading(col, "GOING BACK")
        col.addView(typed("To use your old phone app again: Settings → Apps → Default apps → Phone app.", 13f, Color.rgb(90, 80, 70)))
        return page
    }

    private fun heading(col: LinearLayout, text: String) {
        col.addView(typed(text, 15f, Retro.RED_INK).apply {
            letterSpacing = 0.15f
            setPadding(0, dpi(24), 0, dpi(6))
        })
    }

    private fun checkRow(text: String, on: Boolean, tap: () -> Unit): View =
        typed("[${if (on) "X" else "  "}]  $text", 16f, Retro.INK).apply {
            setPadding(0, dpi(8), 0, dpi(8))
            setOnClickListener { Sounds.click(this@MainActivity); tap() }
        }

    // ---------------- shared bits ----------------

    private fun notePage(msg: String, action: () -> Unit): View {
        val wrap = FrameLayout(this)
        val t = typed("$msg\n\n[ TAP TO ALLOW ]", 17f, Retro.INK).apply {
            gravity = Gravity.CENTER
            background = PaperDrawable(this@MainActivity)
            setPadding(dpi(36), dpi(40), dpi(36), dpi(40))
            rotation = 1.2f
            setOnClickListener { action() }
        }
        wrap.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { setMargins(dpi(24), 0, dpi(24), 0) })
        return wrap
    }

    private fun confirmBlock(number: String) {
        if (number.isBlank()) return
        AlertDialog.Builder(this)
            .setTitle("Block $number?")
            .setMessage("Calls from this number will be turned away before they ring.")
            .setPositiveButton("Block") { _, _ -> Blocker.add(this, number); toast("Blocked") }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun typed(text: String, size: Float, color: Int): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        typeface = Fonts.typewriter(this@MainActivity)
        setTextColor(color)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        const val DIAL = 0
        const val CARDS = 1
        const val LOG = 2
        const val SETTINGS = 3
        private const val REQ_DIALER = 1
        private const val REQ_SCREENING = 2
        private const val REQ_PERMS = 3
        private val TONE = Any()
    }
}
