package com.retro.rotary

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Ringing: the red phone on the wallpaper, lift the handset to answer.
 * On a call: a steel control panel with a glowing window, toggle switches and a big red hang-up button.
 */
class CallActivity : Activity() {

    private lateinit var root: FrameLayout
    private var mode = -1

    // ringing
    private var plate: BrassPlateView? = null

    // on a call
    private var glass: DisplayWindow? = null
    private var mute: ToggleSwitchView? = null
    private var speaker: ToggleSwitchView? = null
    private var keys: ToggleSwitchView? = null
    private var middle: FrameLayout? = null
    private var useButtons = false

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
        Sounds.init(this)
        root = FrameLayout(this)
        setContentView(root)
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

    // ---------------- building the two screens ----------------

    private fun buildRinging() {
        glass = null; mute = null; speaker = null; keys = null; middle = null
        window.statusBarColor = Color.rgb(16, 38, 38)
        window.navigationBarColor = Color.rgb(16, 38, 38)
        val bg = WallpaperLayout(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dpi(28), 0, dpi(18))
        }
        bg.addView(col, FrameLayout.LayoutParams(-1, -1))

        val p = BrassPlateView(this)
        plate = p
        col.addView(p, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dpi(18), 0, dpi(18), 0) })
        val title = cream("INCOMING  CALL", 20f, deco = true)
        col.addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dpi(14) })
        ObjectAnimator.ofFloat(title, View.ALPHA, 1f, 0.35f).apply {
            duration = 1000; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }

        val stage = PhoneStageView(this).apply {
            onLift = {
                CallManager.primary()?.answer(VideoProfile.STATE_AUDIO_ONLY)
                Ringer.stop()
            }
        }
        col.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dpi(6), dpi(6), dpi(6), 0) })
        col.addView(cream("▲  lift the handset to answer", 15f, deco = false), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dpi(10) })
        val decline = BrassButton(this, "DECLINE") {
            Ringer.stop()
            CallManager.primary()?.reject(false, null)
        }
        col.addView(decline, LinearLayout.LayoutParams(dpi(190), -2).apply { topMargin = dpi(12) })
        root.removeAllViews()
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
    }

    private fun buildPanel() {
        plate = null
        window.statusBarColor = Color.rgb(70, 73, 78)
        window.navigationBarColor = Color.rgb(70, 73, 78)
        val panel = SteelPanel(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dpi(22), dpi(48), dpi(22), dpi(26))
        }
        panel.addView(col, FrameLayout.LayoutParams(-1, -1))

        val w = DisplayWindow(this)
        glass = w
        col.addView(w, LinearLayout.LayoutParams(-1, dpi(150)))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val m = ToggleSwitchView(this, "MUTE") { on -> CallManager.service?.setMuted(on) }
        val sp = ToggleSwitchView(this, "SPEAKER") { on -> setSpeaker(on) }
        val k = ToggleSwitchView(this, "KEYS") { on -> showKeys(on) }
        mute = m; speaker = sp; keys = k
        for (t in listOf(m, sp, k)) row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(18) })

        val mid = FrameLayout(this)
        middle = mid
        col.addView(mid, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, dpi(6), 0, dpi(6)) })
        showKeys(false)

        col.addView(RedButtonView(this, "HANG  UP") {
            CallManager.primary()?.disconnect()
        }, LinearLayout.LayoutParams(dpi(150), dpi(150)))

        root.removeAllViews()
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showKeys(on: Boolean) {
        val mid = middle ?: return
        mid.removeAllViews()
        if (!on) {
            mid.addView(GrilleView(this), FrameLayout.LayoutParams(-1, -1))
            return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val switcher = TextView(this).apply {
            text = if (useButtons) "rotary  ·  [BUTTONS]" else "[ROTARY]  ·  buttons"
            typeface = Fonts.typewriter(this@CallActivity)
            textSize = 14f
            setTextColor(Color.rgb(40, 43, 48))
            setShadowLayer(1f, 1f, 1f, Color.argb(200, 255, 255, 255))
            setPadding(dpi(12), dpi(6), dpi(12), dpi(6))
            setOnClickListener { useButtons = !useButtons; Sounds.click(this@CallActivity); showKeys(true) }
        }
        box.addView(switcher)
        val pad: View = if (useButtons) KeypadView(this) { ch -> tone(ch) }
        else RotaryDialView(this).apply { onDigit = { ch -> tone(ch) } }
        box.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f))
        mid.addView(box, FrameLayout.LayoutParams(-1, -1))
    }

    private fun tone(ch: Char) {
        val call = CallManager.primary() ?: return
        call.playDtmfTone(ch)
        handler.postDelayed({ call.stopDtmfTone() }, 160)
    }

    @Suppress("DEPRECATION")
    private fun setSpeaker(on: Boolean) {
        CallManager.service?.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)
    }

    private fun cream(text: String, size: Float, deco: Boolean) = TextView(this).apply {
        this.text = text
        textSize = size
        typeface = if (deco) Fonts.deco(this@CallActivity) else Fonts.typewriter(this@CallActivity)
        letterSpacing = if (deco) 0.12f else 0f
        setTextColor(Retro.CREAM)
        gravity = Gravity.CENTER
        setShadowLayer(dp(4f), 0f, dp(1.5f), Color.BLACK)
    }

    // ---------------- keeping it in step with the call ----------------

    private fun refresh() {
        val call = CallManager.primary()
        if (call == null) {
            setProximity(false)
            finish()
            return
        }
        val state = CallManager.stateOf(call)
        val wanted = if (state == Call.STATE_RINGING) 0 else 1
        if (wanted != mode) {
            mode = wanted
            if (wanted == 0) buildRinging() else buildPanel()
        }

        val number = call.number()
        val name = PhoneBook.nameFor(this, number)
        val shownName = (name ?: number ?: "Hidden number").uppercase()

        plate?.let {
            it.main = shownName
            it.sub = if (name != null) (number ?: "") else ""
        }
        glass?.let {
            it.line1 = shownName
            it.line2 = if (name != null) (number ?: "") else ""
            it.line3 = when (state) {
                Call.STATE_NEW, Call.STATE_DIALING, Call.STATE_CONNECTING,
                Call.STATE_SELECT_PHONE_ACCOUNT -> "CALLING…"
                Call.STATE_ACTIVE -> elapsed(call)
                Call.STATE_HOLDING -> "ON HOLD"
                Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "CALL ENDED"
                else -> ""
            }
        }
        val audio = CallManager.audio()
        val onSpeaker = audio?.route == CallAudioState.ROUTE_SPEAKER
        mute?.let { if (it.on != (audio?.isMuted == true)) it.on = audio?.isMuted == true }
        speaker?.let { if (it.on != onSpeaker) it.on = onSpeaker }

        val inCall = state == Call.STATE_ACTIVE || state == Call.STATE_DIALING ||
            state == Call.STATE_CONNECTING || state == Call.STATE_HOLDING
        setProximity(inCall && !onSpeaker)
    }

    private fun elapsed(call: Call): String {
        val start = call.details?.connectTimeMillis ?: 0L
        if (start <= 0L) return "CONNECTED"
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
