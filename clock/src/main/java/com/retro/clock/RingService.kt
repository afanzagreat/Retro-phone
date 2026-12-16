package com.retro.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Rings until the puzzle is solved: plays the alarm's sound on the alarm stream,
 * vibrates, and keeps the alarm volume pinned at maximum so it can't be turned down.
 */
class RingService : Service() {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wake: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var rising = false

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val keeper = object : Runnable {
        override fun run() {
            holdVolume()
            if (rising) {
                // gentle at first, full volume after about 40 seconds
                val t = (SystemClock.uptimeMillis() - startedAt) / 40_000f
                val v = (0.12f + 0.88f * t).coerceAtMost(1f)
                try { player?.setVolume(v, v) } catch (e: Exception) { }
            }
            if (SystemClock.uptimeMillis() - startedAt > 60 * 60_000L) { stopEverything(); return }
            handler.postDelayed(this, 400)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        val timer = intent?.getBooleanExtra("timer", false) ?: false
        val id = intent?.getIntExtra("id", -1) ?: -1
        isTimer = timer
        currentId = id
        startForeground(NOTIFICATION_ID, notification(timer), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (!ringing) {
            ringing = true
            startedAt = SystemClock.uptimeMillis()
            wake = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "retroclock:ring")
                ?.apply { acquire(61 * 60_000L) }
            val alarm = if (timer) null else Alarms.get(this, id)
            play(if (timer) Sound.BELL else alarm?.sound ?: Sound.BELL, alarm?.songUri)
            vibrate()
            handler.post(keeper)
        }
        try {
            startActivity(ringScreen())
        } catch (e: Exception) {
            // the full-screen notification opens it instead
        }
        return START_REDELIVER_INTENT
    }

    private fun ringScreen() = Intent(this, RingActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        .putExtra("timer", isTimer)

    private fun notification(timer: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
            }
        )
        val open = PendingIntent.getActivity(this, 1, ringScreen(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (timer) "Time's up" else "Wake up")
            .setContentText(if (timer) "Tap to stop the timer" else "Solve the puzzle to stop the alarm")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .build()
    }

    private fun play(sound: Sound, song: String?) {
        rising = sound == Sound.RISING
        val tries = mutableListOf<() -> Unit>()
        if (sound == Sound.SONG && song != null) tries.add { start(Uri.parse(song)) }
        if (sound == Sound.RISING) tries.add { start(raw(R.raw.alarm_rising)) }
        tries.add { start(raw(R.raw.alarm_bell)) }
        for (t in tries) {
            try { t(); return } catch (e: Exception) { player?.release(); player = null }
        }
    }

    private fun raw(id: Int) = Uri.parse("android.resource://$packageName/$id")

    private fun start(uri: Uri) {
        player = MediaPlayer().apply {
            setAudioAttributes(attrs)
            setDataSource(this@RingService, uri)
            isLooping = true
            prepare()
            if (rising) setVolume(0.12f, 0.12f)
            start()
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else getSystemService(Vibrator::class.java)
        if (v == null || !v.hasVibrator()) return
        vibrator = v
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 500), 0), attrs)
    }

    private fun holdVolume() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        try {
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max) am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
        } catch (e: SecurityException) {
            // Do Not Disturb can refuse volume changes
        }
    }

    private fun stopEverything() {
        handler.removeCallbacks(keeper)
        try { player?.stop() } catch (e: Exception) { }
        player?.release()
        player = null
        vibrator?.cancel()
        vibrator = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        ringing = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(keeper)
        player?.release()
        vibrator?.cancel()
        wake?.let { if (it.isHeld) it.release() }
        ringing = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.retro.clock.STOP"
        private const val CHANNEL = "ringing"
        private const val NOTIFICATION_ID = 7
        @Volatile var ringing = false
        @Volatile var isTimer = false
        @Volatile var currentId = -1

        /** Ring an alarm right now, to try it out. */
        fun test(c: Context, id: Int) {
            c.startForegroundService(Intent(c, RingService::class.java).putExtra("id", id).putExtra("timer", false))
        }

        fun stop(c: Context) {
            c.startService(Intent(c, RingService::class.java).setAction(ACTION_STOP))
        }
    }
}
