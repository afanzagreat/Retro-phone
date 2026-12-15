package com.retro.rotary

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/** Keeps track of the calls Android hands us. */
object CallManager {
    val calls = mutableListOf<Call>()
    var service: CallService? = null
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun changed() { listeners.toList().forEach { it() } }

    @Suppress("DEPRECATION")
    fun stateOf(call: Call): Int = call.state

    fun primary(): Call? =
        calls.firstOrNull { stateOf(it) == Call.STATE_RINGING }
            ?: calls.firstOrNull { stateOf(it) == Call.STATE_ACTIVE }
            ?: calls.firstOrNull { stateOf(it) != Call.STATE_DISCONNECTED }
            ?: calls.firstOrNull()

    @Suppress("DEPRECATION")
    fun audio(): CallAudioState? = service?.callAudioState
}

/**
 * Rings incoming calls with the old mechanical bell (or the phone's own ringtone),
 * following the ringer switch and Do Not Disturb.
 */
object Ringer {
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    /** When the current ring started, so the call screen can shake in time with the bell. */
    var startedAt = 0L
        private set
    val ringing: Boolean get() = startedAt != 0L

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun start(c: Context, call: Call, quiet: Boolean) {
        stop()
        startedAt = SystemClock.uptimeMillis()
        val am = c.getSystemService(AudioManager::class.java)
        val mode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_SILENT || !dndAllows(c, call)) return
        if (mode == AudioManager.RINGER_MODE_NORMAL && !quiet) playSound(c)
        vibrate(c, quiet)
    }

    fun stop() {
        startedAt = 0L
        try { player?.stop() } catch (e: Exception) { }
        player?.release()
        player = null
        ringtone?.stop()
        ringtone = null
        vibrator?.cancel()
        vibrator = null
    }

    private fun playSound(c: Context) {
        if (Prefs.bell(c)) {
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(c, Uri.parse("android.resource://${c.packageName}/${R.raw.bell}"))
                    isLooping = true
                    prepare()
                    start()
                }
                return
            } catch (e: Exception) {
                player?.release()
                player = null
            }
        }
        try {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(c, uri)?.apply {
                audioAttributes = attrs
                isLooping = true
                play()
            }
        } catch (e: Exception) {
            ringtone = null
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate(c: Context, quiet: Boolean) {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            c.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            c.getSystemService(Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        vibrator = v
        // buzz with the bell: 2 s on, 4 s off; a single nudge when you're already on a call
        val effect = if (quiet) VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
        else VibrationEffect.createWaveform(longArrayOf(0, 1900, 4100), 0)
        v.vibrate(effect, attrs)
    }

    private fun dndAllows(c: Context, call: Call): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return true
        val f = nm.currentInterruptionFilter
        if (f == NotificationManager.INTERRUPTION_FILTER_ALL || f == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return true
        if (Build.VERSION.SDK_INT >= 33) {
            return try {
                val handle = call.details?.handle
                handle != null && nm.matchesCallFilter(handle)
            } catch (e: Exception) {
                false
            }
        }
        return false
    }
}

/** Android binds this while Retro Phone is the default phone app. */
class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state != Call.STATE_RINGING && CallManager.calls.none { CallManager.stateOf(it) == Call.STATE_RINGING }) Ringer.stop()
            CallManager.changed()
            updateNotification()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            CallManager.changed()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallManager.service = this
    }

    override fun onDestroy() {
        Ringer.stop()
        if (CallManager.service === this) CallManager.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.calls.add(call)
        call.registerCallback(callback)
        if (CallManager.stateOf(call) == Call.STATE_RINGING) {
            val busy = CallManager.calls.any { it !== call && CallManager.stateOf(it) == Call.STATE_ACTIVE }
            Ringer.start(this, call, quiet = busy)
        }
        CallManager.changed()
        updateNotification()
        try {
            startActivity(callScreenIntent())
        } catch (e: Exception) {
            // The full-screen notification opens the call screen instead.
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        CallManager.calls.remove(call)
        if (CallManager.calls.none { CallManager.stateOf(it) == Call.STATE_RINGING }) Ringer.stop()
        CallManager.changed()
        updateNotification()
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
        Ringer.stop()
    }

    @Deprecated("Still delivered on every Android version we support")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallManager.changed()
    }

    private fun callScreenIntent() = Intent(this, CallActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val call = CallManager.primary()
        if (call == null || CallManager.stateOf(call) == Call.STATE_DISCONNECTED) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) }
        )
        val open = PendingIntent.getActivity(
            this, 0, callScreenIntent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val ringing = CallManager.stateOf(call) == Call.STATE_RINGING
        val number = call.number()
        val who = PhoneBook.nameFor(this, number) ?: number ?: "Hidden number"
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(if (ringing) "Incoming call" else "On a call")
            .setContentText(who)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
        if (ringing) builder.setFullScreenIntent(open, true)
        try {
            nm.notify(NOTIFICATION_ID, builder.build())
        } catch (e: SecurityException) {
            // Notifications not allowed; the call screen still opens directly.
        }
    }

    companion object {
        private const val CHANNEL = "calls_quiet"
        private const val NOTIFICATION_ID = 1
    }
}
