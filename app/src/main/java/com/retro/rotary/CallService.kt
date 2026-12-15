package com.retro.rotary

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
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

/** Android binds this while Retro Phone is the default phone app. */
class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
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
        if (CallManager.service === this) CallManager.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.calls.add(call)
        call.registerCallback(callback)
        CallManager.changed()
        updateNotification()
        try {
            startActivity(callScreenIntent())
        } catch (e: Exception) {
            // The full-screen notification will open the call screen instead.
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        CallManager.calls.remove(call)
        CallManager.changed()
        updateNotification()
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
            NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH)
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
        private const val CHANNEL = "calls"
        private const val NOTIFICATION_ID = 1
    }
}
