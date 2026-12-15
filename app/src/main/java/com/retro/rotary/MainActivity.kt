package com.retro.rotary

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var banner: LinearLayout
    private val tabButtons = mutableListOf<Button>()
    private var currentTab = 0

    private val dialed = StringBuilder()
    private var numberView: TextView? = null
    private var nameView: TextView? = null
    private val calc = Calculator()

    data class Row(val title: String, val sub: String, val number: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Retro.CREAM)
        }

        root.addView(label("RETRO  PHONE", 20f, Retro.BRASS).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.25f
            setBackgroundColor(Retro.BLACK)
            setPadding(0, dp(12), 0, dp(12))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Retro.RED)
            setPadding(dp(14), dp(8), dp(10), dp(8))
        }
        banner.addView(
            label("Not your default phone app yet", 15f, Retro.CREAM),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        banner.addView(retroButton("Set", Retro.CREAM, Retro.BLACK) { requestRole(RoleManager.ROLE_DIALER, REQ_DIALER) })
        root.addView(banner)

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Retro.BLACK)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        listOf("Dial", "Recents", "Contacts", "Calc", "Spam").forEachIndexed { i, name ->
            val b = Button(this).apply {
                text = name
                isAllCaps = false
                textSize = 13f
                typeface = Retro.SERIF
                setBackgroundColor(Color.TRANSPARENT)
                stateListAnimator = null
                setOnClickListener { show(i) }
            }
            tabButtons.add(b)
            bar.addView(b, LinearLayout.LayoutParams(0, dp(54), 1f))
        }
        root.addView(bar)
        setContentView(root)

        if (!handleDialIntent(intent)) show(0)
        refreshBanner()

        if (savedInstanceState == null) {
            if (!holds(RoleManager.ROLE_DIALER)) requestRole(RoleManager.ROLE_DIALER, REQ_DIALER)
            else askPermissions()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDialIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshBanner()
        if (currentTab == 1 || currentTab == 4) show(currentTab) // reload recents / blocked log
    }

    // ---------- roles & permissions ----------

    private fun roles(): RoleManager? = getSystemService(RoleManager::class.java)

    private fun holds(role: String): Boolean = roles()?.isRoleHeld(role) == true

    private fun requestRole(role: String, code: Int) {
        val rm = roles() ?: return
        if (!rm.isRoleAvailable(role)) {
            toast("This phone doesn't allow that")
            return
        }
        if (rm.isRoleHeld(role)) {
            toast("Already set")
            return
        }
        startActivityForResult(rm.createRequestRoleIntent(role), code)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        refreshBanner()
        if (requestCode == REQ_DIALER) askPermissions()
        if (currentTab == 4) show(4)
    }

    private fun askPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG
        )
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { !has(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_PERMS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        show(currentTab)
    }

    private fun refreshBanner() {
        banner.visibility = if (holds(RoleManager.ROLE_DIALER)) View.GONE else View.VISIBLE
    }

    // ---------- tabs ----------

    private fun show(tab: Int) {
        currentTab = tab
        tabButtons.forEachIndexed { i, b -> b.setTextColor(if (i == tab) Retro.BRASS else Retro.CREAM) }
        content.removeAllViews()
        val pane = when (tab) {
            0 -> dialPane()
            1 -> recentsPane()
            2 -> contactsPane()
            3 -> calculatorView(calc)
            else -> spamPane()
        }
        content.addView(pane, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun handleDialIntent(i: Intent?): Boolean {
        if (i == null) return false
        if (i.action != Intent.ACTION_DIAL && i.action != Intent.ACTION_VIEW) return false
        val data = i.data
        if (data != null && data.scheme == "tel") {
            dialed.setLength(0)
            dialed.append(data.schemeSpecificPart.filter { it.isDigit() || it == '+' || it == '*' || it == '#' })
        }
        show(0)
        return true
    }

    // ---------- dial ----------

    private fun dialPane(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val num = label("", 34f, Retro.BLACK, Retro.MONO).apply {
            gravity = Gravity.CENTER
            hint = "spin to dial"
            setHintTextColor(Retro.GREY)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.START
        }
        val who = label("", 17f, Retro.BROWN).apply { gravity = Gravity.CENTER }
        numberView = num
        nameView = who
        col.addView(num, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(who, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val dial = RotaryDialView(this).apply {
            onDigit = { d ->
                if (dialed.length < 20) dialed.append(d)
                updateNumber()
            }
        }
        col.addView(dial, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val back = retroButton("⌫", Retro.CREAM, Retro.BLACK) {
            if (dialed.isNotEmpty()) dialed.setLength(dialed.length - 1)
            updateNumber()
        }
        back.setOnLongClickListener { dialed.setLength(0); updateNumber(); true }
        val plus = retroButton("+", Retro.CREAM, Retro.BLACK) {
            if (dialed.isEmpty()) dialed.append('+')
            updateNumber()
        }
        val call = retroButton("Call", Retro.GREEN) { placeCall(dialed.toString()) }
        row.addView(back, LinearLayout.LayoutParams(0, dp(60), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        row.addView(plus, LinearLayout.LayoutParams(0, dp(60), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        row.addView(call, LinearLayout.LayoutParams(0, dp(60), 2f).apply { setMargins(dp(4), 0, dp(4), 0) })
        col.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        updateNumber()
        return col
    }

    private fun updateNumber() {
        val n = dialed.toString()
        numberView?.text = n
        nameView?.text = if (n.length >= 6) PhoneBook.nameFor(this, n) ?: "" else ""
    }

    private fun placeCall(number: String) {
        if (number.isBlank()) {
            toast("Spin a number first")
            return
        }
        if (!has(Manifest.permission.CALL_PHONE)) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_PERMS)
            return
        }
        try {
            getSystemService(TelecomManager::class.java)
                ?.placeCall(Uri.fromParts("tel", number, null), Bundle())
        } catch (e: SecurityException) {
            toast("Couldn't place the call")
        }
    }

    // ---------- recents & contacts ----------

    private fun recentsPane(): View {
        if (!has(Manifest.permission.READ_CALL_LOG)) return permissionPane("Allow call history to see recent calls")
        val rows = mutableListOf<Row>()
        try {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && rows.size < 300) {
                    val num = c.getString(0) ?: ""
                    val name = c.getString(1)
                    val mark = when (c.getInt(2)) {
                        CallLog.Calls.INCOMING_TYPE -> "↙"
                        CallLog.Calls.OUTGOING_TYPE -> "↗"
                        CallLog.Calls.MISSED_TYPE -> "✗"
                        CallLog.Calls.REJECTED_TYPE -> "⊘"
                        CallLog.Calls.BLOCKED_TYPE -> "⛔"
                        else -> "•"
                    }
                    val title = "$mark  ${if (!name.isNullOrBlank()) name else num.ifBlank { "Hidden number" }}"
                    val time = DateUtils.getRelativeTimeSpanString(c.getLong(3)).toString()
                    val sub = if (!name.isNullOrBlank()) "$num  ·  $time" else time
                    rows.add(Row(title, sub, num))
                }
            }
        } catch (e: Exception) {
            return permissionPane("Couldn't read call history")
        }
        return listPane(rows, "No calls yet", onTap = { dialNumber(it.number) }, onLong = { confirmBlock(it.number) })
    }

    private fun contactsPane(): View {
        if (!has(Manifest.permission.READ_CONTACTS)) return permissionPane("Allow contacts to see them here")
        val all = mutableListOf<Row>()
        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { c ->
                val seen = HashSet<String>()
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    if (seen.add(name + num.filter { it.isDigit() })) all.add(Row(name, num, num))
                }
            }
        } catch (e: Exception) {
            return permissionPane("Couldn't read contacts")
        }

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val search = EditText(this).apply {
            hint = "Search"
            setSingleLine()
            textSize = 18f
            typeface = Retro.SERIF
            background = roundedBox(this@MainActivity, Retro.PAPER, 10)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        col.addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(12), dp(10), dp(12), dp(4))
        })
        val adapter = RowAdapter(all.toMutableList())
        val list = makeListView(adapter, onTap = { dialNumber(it.number) }, onLong = { confirmBlock(it.number) })
        col.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                adapter.setRows(if (q.isEmpty()) all else all.filter {
                    it.title.contains(q, ignoreCase = true) || it.number.filter { ch -> ch.isDigit() }.contains(q)
                })
            }
        })
        return col
    }

    private fun dialNumber(number: String) {
        dialed.setLength(0)
        dialed.append(number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' })
        show(0)
    }

    private fun confirmBlock(number: String) {
        if (number.isBlank()) return
        AlertDialog.Builder(this)
            .setTitle("Block $number?")
            .setMessage("Calls from this number will be rejected silently.")
            .setPositiveButton("Block") { _, _ ->
                Blocker.add(this, number)
                toast("Blocked")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    inner class RowAdapter(private var rows: List<Row>) : BaseAdapter() {
        fun setRows(r: List<Row>) {
            rows = r
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val box = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(12), dp(18), dp(12))
                addView(label("", 19f))
                addView(label("", 14f, Retro.GREY, Retro.MONO))
            }
            val r = rows[position]
            (box.getChildAt(0) as TextView).text = r.title
            (box.getChildAt(1) as TextView).text = r.sub
            return box
        }
    }

    private fun makeListView(adapter: RowAdapter, onTap: (Row) -> Unit, onLong: (Row) -> Unit): ListView =
        ListView(this).apply {
            this.adapter = adapter
            divider = android.graphics.drawable.ColorDrawable(Retro.BRASS)
            dividerHeight = 1
            setOnItemClickListener { _, _, pos, _ -> onTap(adapter.getItem(pos) as Row) }
            setOnItemLongClickListener { _, _, pos, _ -> onLong(adapter.getItem(pos) as Row); true }
        }

    private fun listPane(rows: List<Row>, empty: String, onTap: (Row) -> Unit, onLong: (Row) -> Unit): View {
        if (rows.isEmpty()) return messagePane(empty)
        return makeListView(RowAdapter(rows), onTap, onLong)
    }

    private fun messagePane(text: String): View = label(text, 18f, Retro.GREY).apply {
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(24), dp(24), dp(24))
    }

    private fun permissionPane(text: String): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        col.addView(label(text, 18f, Retro.BROWN).apply { gravity = Gravity.CENTER })
        col.addView(retroButton("Allow") { askPermissions() }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })
        return col
    }

    // ---------- spam blocker ----------

    private fun spamPane(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }
        scroll.addView(col)

        col.addView(label("Spam Blocker", 26f))

        val active = holds(RoleManager.ROLE_CALL_SCREENING) || holds(RoleManager.ROLE_DIALER)
        col.addView(label(
            if (active) "● On: calls are checked before they ring" else "○ Off: not allowed to screen calls yet",
            16f, if (active) Retro.GREEN else Retro.RED
        ).apply { setPadding(0, dp(6), 0, dp(6)) })
        if (!holds(RoleManager.ROLE_CALL_SCREENING)) {
            col.addView(retroButton("Use as spam blocker") {
                requestRole(RoleManager.ROLE_CALL_SCREENING, REQ_SCREENING)
            })
        }

        col.addView(spacer())
        col.addView(toggle("Block numbers not in my contacts", Blocker.blockUnknown(this)) {
            Blocker.setBlockUnknown(this, it)
        })
        col.addView(toggle("Block hidden / private numbers", Blocker.blockHidden(this)) {
            Blocker.setBlockHidden(this, it)
        })

        col.addView(spacer())
        col.addView(label("Block list", 21f))
        col.addView(label("Add a number, or a prefix ending in * (e.g. +1800*). Long-press a call in Recents to block it too.", 14f, Retro.GREY)
            .apply { setPadding(0, dp(2), 0, dp(8)) })

        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(this).apply {
            hint = "+966…"
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine()
            background = roundedBox(this@MainActivity, Retro.PAPER, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        addRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        addRow.addView(retroButton("Add") {
            val v = input.text.toString().trim()
            if (v.isNotEmpty()) {
                Blocker.add(this, v)
                show(4)
            }
        })
        col.addView(addRow)

        val entries = Blocker.list(this)
        if (entries.isEmpty()) col.addView(label("Nothing blocked yet.", 15f, Retro.GREY).apply { setPadding(0, dp(8), 0, 0) })
        for (e in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(label(e, 18f, Retro.BLACK, Retro.MONO), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(retroButton("Remove", Retro.CREAM, Retro.RED) {
                Blocker.remove(this, e)
                show(4)
            })
            col.addView(row)
        }

        col.addView(spacer())
        col.addView(label("Recently blocked", 21f))
        val log = Blocker.log(this)
        if (log.isEmpty()) {
            col.addView(label("No calls blocked yet.", 15f, Retro.GREY).apply { setPadding(0, dp(6), 0, 0) })
        } else {
            for (line in log) col.addView(label(line, 14f, Retro.BROWN, Retro.MONO).apply { setPadding(0, dp(6), 0, 0) })
            col.addView(retroButton("Clear log", Retro.CREAM, Retro.BLACK) {
                Blocker.clearLog(this)
                show(4)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        }
        return scroll
    }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun toggle(text: String, on: Boolean, changed: (Boolean) -> Unit): View =
        Switch(this).apply {
            this.text = text
            textSize = 17f
            typeface = Retro.SERIF
            setTextColor(Retro.BLACK)
            isChecked = on
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, isOn -> changed(isOn) }
        }

    private fun spacer(): View = View(this).apply {
        setBackgroundColor(Retro.BRASS)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(16); bottomMargin = dp(16)
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_DIALER = 1
        private const val REQ_SCREENING = 2
        private const val REQ_PERMS = 3
    }
}
