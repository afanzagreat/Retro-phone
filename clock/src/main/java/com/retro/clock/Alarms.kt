package com.retro.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

enum class Sound(val label: String) { BELL("BELL"), RISING("RISING"), SONG("MY SONG") }

/** days: bit 0 = Monday ... bit 6 = Sunday. 0 = rings once. */
data class Alarm(
    val id: Int,
    var hour: Int = 7,
    var minute: Int = 0,
    var days: Int = 0b0011111,
    var enabled: Boolean = true,
    var sound: Sound = Sound.BELL,
    var songUri: String? = null,
    var songName: String? = null,
    var level: Int = 1
)

object Alarms {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("clock", Context.MODE_PRIVATE)
    const val TIMER_CODE = 99_999

    fun all(c: Context): MutableList<Alarm> {
        val raw = p(c).getString("alarms", null) ?: return mutableListOf()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { i ->
                val o = a.getJSONObject(i)
                Alarm(
                    o.getInt("id"), o.getInt("h"), o.getInt("m"), o.getInt("d"), o.getBoolean("on"),
                    runCatching { Sound.valueOf(o.getString("s")) }.getOrDefault(Sound.BELL),
                    o.optString("u").ifEmpty { null }, o.optString("n").ifEmpty { null }, o.optInt("l", 2)
                )
            }.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun write(c: Context, list: List<Alarm>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("h", it.hour).put("m", it.minute).put("d", it.days)
                .put("on", it.enabled).put("s", it.sound.name).put("u", it.songUri ?: "").put("n", it.songName ?: "").put("l", it.level))
        }
        p(c).edit().putString("alarms", a.toString()).apply()
    }

    fun get(c: Context, id: Int): Alarm? = all(c).firstOrNull { it.id == id }

    fun put(c: Context, alarm: Alarm) {
        val list = all(c).filter { it.id != alarm.id } + alarm
        write(c, list)
        schedule(c)
    }

    fun delete(c: Context, id: Int) {
        cancel(c, id)
        write(c, all(c).filter { it.id != id })
        schedule(c)
    }

    fun newId(c: Context): Int = (all(c).maxOfOrNull { it.id } ?: 0) + 1

    private fun bitFor(dow: Int) = (dow + 5) % 7   // Calendar: Sunday = 1 ... Saturday = 7

    fun nextTrigger(a: Alarm, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, a.hour)
            set(Calendar.MINUTE, a.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        for (i in 0..7) {
            if (cal.timeInMillis > now && (a.days == 0 || ((a.days shr bitFor(cal.get(Calendar.DAY_OF_WEEK))) and 1) == 1)) {
                return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun next(c: Context): Pair<Alarm, Long>? =
        all(c).filter { it.enabled }.map { it to nextTrigger(it) }.minByOrNull { it.second }

    private fun op(c: Context, id: Int, timer: Boolean = false): PendingIntent =
        PendingIntent.getBroadcast(
            c, id,
            Intent(c, AlarmReceiver::class.java).putExtra("id", id).putExtra("timer", timer),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun show(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun cancel(c: Context, id: Int) {
        c.getSystemService(AlarmManager::class.java)?.cancel(op(c, id))
    }

    /** Puts every enabled alarm on Android's alarm clock (it shows in the status bar and survives Doze). */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        for (a in all(c)) {
            val pi = op(c, a.id)
            am.cancel(pi)
            if (!a.enabled) continue
            val t = nextTrigger(a)
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(t, show(c)), pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
            }
        }
    }

    // ---------------- timer ----------------

    fun timerEnd(c: Context): Long = p(c).getLong("timer_end", 0L)
    fun timerLeft(c: Context): Long = p(c).getLong("timer_left", 0L)
    fun timerSet(c: Context): Long = p(c).getLong("timer_set", 5 * 60_000L)

    fun setTimerLength(c: Context, ms: Long) {
        p(c).edit().putLong("timer_set", ms).putLong("timer_left", ms).putLong("timer_end", 0L).apply()
    }

    fun startTimer(c: Context) {
        val left = timerLeft(c).takeIf { it > 0 } ?: timerSet(c)
        val end = System.currentTimeMillis() + left
        p(c).edit().putLong("timer_end", end).putLong("timer_left", left).apply()
        armTimer(c, end)
    }

    fun pauseTimer(c: Context) {
        val end = timerEnd(c)
        if (end == 0L) return
        p(c).edit().putLong("timer_left", (end - System.currentTimeMillis()).coerceAtLeast(0)).putLong("timer_end", 0L).apply()
        c.getSystemService(AlarmManager::class.java)?.cancel(op(c, TIMER_CODE, true))
    }

    fun resetTimer(c: Context) {
        c.getSystemService(AlarmManager::class.java)?.cancel(op(c, TIMER_CODE, true))
        p(c).edit().putLong("timer_end", 0L).putLong("timer_left", timerSet(c)).apply()
    }

    fun timerFinished(c: Context) {
        p(c).edit().putLong("timer_end", 0L).putLong("timer_left", timerSet(c)).apply()
    }

    fun armTimer(c: Context, end: Long) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = op(c, TIMER_CODE, true)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        }
    }

    // ---------------- settings ----------------

    fun use24h(c: Context) = p(c).getBoolean("24h", true)
    fun set24h(c: Context, on: Boolean) = p(c).edit().putBoolean("24h", on).apply()
}

/** Fired by Android at alarm time: starts the ringing and lines up the next one. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val timer = intent.getBooleanExtra("timer", false)
        val id = intent.getIntExtra("id", -1)
        if (timer) {
            Alarms.timerFinished(c)
        } else {
            val a = Alarms.get(c, id) ?: return
            if (!a.enabled) return
            if (a.days == 0) { a.enabled = false; Alarms.put(c, a) } else Alarms.schedule(c)
        }
        val ring = Intent(c, RingService::class.java).putExtra("id", id).putExtra("timer", timer)
        c.startForegroundService(ring)
    }
}

/** After a restart or a clock change, put the alarms back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        Alarms.schedule(c)
        val end = Alarms.timerEnd(c)
        if (end > System.currentTimeMillis()) Alarms.armTimer(c, end) else if (end != 0L) Alarms.timerFinished(c)
    }
}
