package com.retro.rotary

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Incoming-call and in-call screen. */
class CallActivity : Activity() {

    private lateinit var nameView: TextView
    private lateinit var numberView: TextView
    private lateinit var statusView: TextView
    private lateinit var incomingRow: LinearLayout
    private lateinit var activeBox: LinearLayout
    private lateinit var keypad: LinearLayout
    private lateinit var muteBtn: Button
    private lateinit var speakerBtn: Button

    private val handler = Handler(Looper.getMainLooper())
    private var proximityLock: PowerManager.WakeLock? = null
    private val listener: () -> Unit = { runOnUiThread { refresh() } }
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Retro.CREAM)
            setPadding(dp(20), dp(40), dp(20), dp(28))
        }

        root.addView(label("☎", 96f, Retro.BLACK).apply { gravity = Gravity.CENTER })
        nameView = label("", 30f).apply { gravity = Gravity.CENTER }
        numberView = label("", 18f, Retro.BROWN, Retro.MONO).apply { gravity = Gravity.CENTER }
        statusView = label("", 18f, Retro.GREY).apply { gravity = Gravity.CENTER }
        root.addView(nameView)
        root.addView(numberView)
        root.addView(statusView)

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Ringing: answer / decline.
        incomingRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        incomingRow.addView(
            retroButton("Decline", Retro.RED) { CallManager.primary()?.reject(false, null) },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(10) }
        )
        incomingRow.addView(
            retroButton("Answer", Retro.GREEN) {
                CallManager.primary()?.answer(VideoProfile.STATE_AUDIO_ONLY)
            },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(10) }
        )
        root.addView(incomingRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // In a call: keypad, mute, speaker, hang up.
        activeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        keypad = buildKeypad().apply { visibility = View.GONE }
        activeBox.addView(keypad)

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        muteBtn = retroButton("Mute", Retro.CREAM, Retro.BLACK) { toggleMute() }
        speakerBtn = retroButton("Speaker", Retro.CREAM, Retro.BLACK) { toggleSpeaker() }
        val keypadBtn = retroButton("Keypad", Retro.CREAM, Retro.BLACK) {
            keypad.visibility = if (keypad.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        for (b in listOf(muteBtn, keypadBtn, speakerBtn)) {
            controls.addView(b, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                setMargins(dp(5), dp(5), dp(5), dp(5))
            })
        }
        activeBox.addView(controls)
        activeBox.addView(
            retroButton("Hang up", Retro.RED) { CallManager.primary()?.disconnect() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(12) }
        )
        root.addView(activeBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    private fun buildKeypad(): LinearLayout {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val keys = listOf("123", "456", "789", "*0#")
        for (r in keys) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (ch in r) {
                row.addView(retroButton(ch.toString(), Retro.PAPER, Retro.BLACK) { sendTone(ch) },
                    LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(5), dp(4), dp(5), dp(4)) })
            }
            grid.addView(row)
        }
        return grid
    }

    private fun sendTone(ch: Char) {
        val call = CallManager.primary() ?: return
        call.playDtmfTone(ch)
        handler.postDelayed({ call.stopDtmfTone() }, 180)
    }

    @Suppress("DEPRECATION")
    private fun toggleMute() {
        val muted = CallManager.audio()?.isMuted == true
        CallManager.service?.setMuted(!muted)
    }

    @Suppress("DEPRECATION")
    private fun toggleSpeaker() {
        val onSpeaker = CallManager.audio()?.route == CallAudioState.ROUTE_SPEAKER
        CallManager.service?.setAudioRoute(
            if (onSpeaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER
        )
    }

    override fun onStart() {
        super.onStart()
        CallManager.addListener(listener)
        handler.post(ticker)
    }

    override fun onStop() {
        CallManager.removeListener(listener)
        handler.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onDestroy() {
        setProximity(false)
        super.onDestroy()
    }

    private fun refresh() {
        val call = CallManager.primary()
        if (call == null) {
            setProximity(false)
            finish()
            return
        }
        val number = call.number()
        val name = PhoneBook.nameFor(this, number)
        nameView.text = name ?: number ?: "Hidden number"
        numberView.text = if (name != null) (number ?: "") else ""

        val state = CallManager.stateOf(call)
        statusView.text = when (state) {
            Call.STATE_RINGING -> "Incoming call…"
            Call.STATE_NEW, Call.STATE_DIALING, Call.STATE_CONNECTING,
            Call.STATE_SELECT_PHONE_ACCOUNT -> "Calling…"
            Call.STATE_ACTIVE -> elapsed(call)
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Call ended"
            else -> ""
        }

        val ringing = state == Call.STATE_RINGING
        incomingRow.visibility = if (ringing) View.VISIBLE else View.GONE
        activeBox.visibility = if (ringing) View.GONE else View.VISIBLE

        val audio = CallManager.audio()
        val muted = audio?.isMuted == true
        val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
        muteBtn.text = if (muted) "Unmute" else "Mute"
        muteBtn.background = roundedBox(this, if (muted) Retro.BRASS else Retro.CREAM)
        speakerBtn.background = roundedBox(this, if (speaker) Retro.BRASS else Retro.CREAM)

        val inCall = state == Call.STATE_ACTIVE || state == Call.STATE_DIALING ||
            state == Call.STATE_CONNECTING || state == Call.STATE_HOLDING
        setProximity(inCall && !speaker)
    }

    private fun elapsed(call: Call): String {
        val start = call.details?.connectTimeMillis ?: 0L
        if (start <= 0L) return "Connected"
        val s = ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    /** Turns the screen off when the phone is held to your ear. */
    private fun setProximity(on: Boolean) {
        if (on) {
            if (proximityLock == null) {
                val pm = getSystemService(PowerManager::class.java) ?: return
                if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
                proximityLock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "retrophone:ear")
            }
            proximityLock?.let { if (!it.isHeld) it.acquire() }
        } else {
            proximityLock?.let { if (it.isHeld) it.release() }
        }
    }
}
