package com.retro.calc

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/** Keeps the current tape, the torn-off tapes and the mode between visits. */
object Store {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("calc", Context.MODE_PRIVATE)

    fun full(c: Context) = p(c).getBoolean("full", false)
    fun setFull(c: Context, on: Boolean) = p(c).edit().putBoolean("full", on).apply()

    fun save(c: Context, t: Tape) {
        val o = JSONObject()
        o.put("started", t.started)
        val ss = JSONArray()
        for (s in t.sessions) {
            val so = JSONObject()
            so.put("time", s.time)
            so.put("closed", s.closed)
            val ls = JSONArray()
            for (l in s.lines) {
                ls.put(JSONObject().put("op", l.op.name).put("v", l.value.toPlainString()).put("ch", l.chained))
            }
            so.put("lines", ls)
            ss.put(so)
        }
        o.put("sessions", ss)
        p(c).edit().putString("tape", o.toString()).apply()
    }

    fun load(c: Context): Tape {
        val t = Tape()
        val raw = p(c).getString("tape", null) ?: return t
        try {
            val o = JSONObject(raw)
            t.started = o.optLong("started", System.currentTimeMillis())
            val ss = o.getJSONArray("sessions")
            for (i in 0 until ss.length()) {
                val so = ss.getJSONObject(i)
                val s = Session(so.optLong("time"))
                s.closed = so.optBoolean("closed")
                val ls = so.getJSONArray("lines")
                for (k in 0 until ls.length()) {
                    val lo = ls.getJSONObject(k)
                    s.lines.add(Line(Op.valueOf(lo.getString("op")), BigDecimal(lo.getString("v")), lo.optBoolean("ch")))
                }
                t.sessions.add(s)
            }
            // an unfinished sum from last time is closed so the keys start fresh
            t.sessions.lastOrNull()?.closed = true
            t.recompute()
        } catch (e: Exception) {
            t.clearAll()
        }
        return t
    }

    data class Saved(val time: Long, val text: String) {
        /** Just the results: "=", "EACH", "WITH VAT"... lines. */
        val totals: List<Pair<String, String>>
            get() = text.lines().mapNotNull { line ->
                val label = line.take(12).trim()
                if (label in TOTAL_LABELS) label to line.drop(12).trim() else null
            }
    }

    private val TOTAL_LABELS = setOf("=", "EACH", "WITH VAT", "BEFORE VAT")

    fun history(c: Context): List<Saved> {
        val raw = p(c).getString("history", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it).let { o -> Saved(o.getLong("t"), o.getString("x")) } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun putHistory(c: Context, list: List<Saved>) {
        val a = JSONArray()
        list.take(60).forEach { a.put(JSONObject().put("t", it.time).put("x", it.text)) }
        p(c).edit().putString("history", a.toString()).apply()
    }

    fun addHistory(c: Context, text: String) = putHistory(c, listOf(Saved(System.currentTimeMillis(), text)) + history(c))
    fun removeHistory(c: Context, time: Long) = putHistory(c, history(c).filter { it.time != time })
}

/** Rubber key thock, printer buzz and paper tear. Quiet on silent/vibrate. */
object Sfx {
    private var pool: SoundPool? = null
    private var thock = 0
    private var printId = 0
    private var tear = 0

    fun init(c: Context) {
        if (pool != null) return
        val sp = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()
        thock = sp.load(c.applicationContext, R.raw.key_thock, 1)
        printId = sp.load(c.applicationContext, R.raw.tape_print, 1)
        tear = sp.load(c.applicationContext, R.raw.tape_tear, 1)
        pool = sp
    }

    private fun ok(c: Context): Boolean =
        c.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL

    fun thock(c: Context) { if (ok(c)) pool?.play(thock, 0.6f, 0.6f, 1, 0, 0.95f + (Math.random() * 0.1).toFloat()) }
    fun print(c: Context) { if (ok(c)) pool?.play(printId, 0.5f, 0.5f, 1, 0, 1f) }
    fun tear(c: Context) { if (ok(c)) pool?.play(tear, 0.7f, 0.7f, 1, 0, 1f) }
}
