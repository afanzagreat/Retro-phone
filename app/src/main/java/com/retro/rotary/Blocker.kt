package com.retro.rotary

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import java.text.DateFormat
import java.util.Date

/**
 * The spam blocker's rules, saved on the phone.
 * Block list entries are numbers, or prefixes ending in * (e.g. "+1800*").
 */
object Blocker {
    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences("blocker", Context.MODE_PRIVATE)

    fun blockUnknown(c: Context) = prefs(c).getBoolean("unknown", false)
    fun setBlockUnknown(c: Context, on: Boolean) = prefs(c).edit().putBoolean("unknown", on).apply()

    fun blockHidden(c: Context) = prefs(c).getBoolean("hidden", false)
    fun setBlockHidden(c: Context, on: Boolean) = prefs(c).edit().putBoolean("hidden", on).apply()

    fun list(c: Context): List<String> =
        (prefs(c).getString("list", "") ?: "").split("\n").filter { it.isNotBlank() }

    fun add(c: Context, entry: String) {
        val e = entry.trim()
        if (e.isEmpty()) return
        val l = list(c).toMutableList()
        if (l.none { it == e }) l.add(e)
        prefs(c).edit().putString("list", l.joinToString("\n")).apply()
    }

    fun remove(c: Context, entry: String) {
        val l = list(c).filter { it != entry }
        prefs(c).edit().putString("list", l.joinToString("\n")).apply()
    }

    fun log(c: Context): List<String> =
        (prefs(c).getString("log", "") ?: "").split("\n").filter { it.isNotBlank() }

    fun addLog(c: Context, line: String) {
        val l = (listOf(line) + log(c)).take(50)
        prefs(c).edit().putString("log", l.joinToString("\n")).apply()
    }

    fun clearLog(c: Context) = prefs(c).edit().remove("log").apply()

    fun matches(number: String, entry: String): Boolean {
        val e = entry.trim()
        if (e.endsWith("*")) {
            val prefix = e.dropLast(1).filter { it.isDigit() || it == '+' }
            val n = number.filter { it.isDigit() || it == '+' }
            return prefix.isNotEmpty() && n.startsWith(prefix)
        }
        val a = number.filter { it.isDigit() }
        val b = e.filter { it.isDigit() }
        if (a.isEmpty() || b.isEmpty()) return false
        val shortest = minOf(a.length, b.length)
        if (shortest < 7) return a == b
        // Compare the last 9 digits so "+966 5x..." matches "05x...".
        val n = minOf(shortest, 9)
        return a.takeLast(n) == b.takeLast(n)
    }

    /** Returns why the call should be blocked, or null to let it ring. */
    fun decide(c: Context, number: String?): String? {
        if (number.isNullOrBlank()) return if (blockHidden(c)) "Hidden number" else null
        if (list(c).any { matches(number, it) }) return "On your block list"
        if (blockUnknown(c) && c.has(Manifest.permission.READ_CONTACTS) &&
            PhoneBook.nameFor(c, number) == null
        ) return "Not in your contacts"
        return null
    }

    fun stamp(): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date())
}
