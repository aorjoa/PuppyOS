@file:Suppress("DEPRECATION") // Audio route and call state compatibility down to Android 10.
package dev.pettyos.home

import android.app.*
import android.content.Intent
import android.os.Build
import android.telecom.*
import androidx.compose.runtime.*

internal data class PhoneLine(
    val call: Call,
    val state: Int = call.state,
    val caller: String = call.details.run {
        if (handlePresentation != TelecomManager.PRESENTATION_ALLOWED) "Private caller"
        else handle?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: "Unknown caller"
    },
    val connected: Long = call.details.connectTimeMillis
) {
    val ringing get() = state == Call.STATE_RINGING ||
        (Build.VERSION.SDK_INT >= 30 && state == Call.STATE_SIMULATED_RINGING)
    val status get() = when (state) {
        Call.STATE_ACTIVE -> "On a call"
        Call.STATE_HOLDING -> "On hold"
        Call.STATE_DISCONNECTING -> "Ending call"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a SIM"
        else -> if (ringing) "Incoming call" else "Calling…"
    }
    fun respond(accept: Boolean) {
        if (!ringing || Calls.line?.call !== call || call.state != state) return
        if (accept) call.answer(VideoProfile.STATE_AUDIO_ONLY) else call.reject(false, null)
    }
}

// All mutations run on Telecom's main-thread callbacks. No call history is stored.
internal object Calls {
    var lines by mutableStateOf<List<PhoneLine>>(emptyList())
    val line get() = lines.firstOrNull()
    var service by mutableStateOf<PuppyCalls?>(null)
    var audio by mutableStateOf<CallAudioState?>(null)
    var homeVisible = false
    var phoneVisible = false
}

class PuppyCalls : InCallService() {
    private val tracked = linkedSetOf<Call>()
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = refresh()
        override fun onDetailsChanged(call: Call, details: Call.Details) = refresh()
    }

    override fun onCallAdded(call: Call) {
        Calls.service = this
        tracked.add(call)
        call.registerCallback(callback)
        refresh()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        tracked.remove(call)
        refresh()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        Calls.audio = audioState
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        if (Calls.line != null) startActivity(callScreen().putExtra("keypad", showDialpad))
    }

    private fun callScreen() = Intent(this, CallActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun refresh() {
        val previous = Calls.line
        Calls.lines = tracked.map(::PhoneLine).filter { it.state != Call.STATE_DISCONNECTED }
            .sortedBy { when {
                it.ringing -> 0
                it.state == Call.STATE_HOLDING -> 2
                else -> 1
            } }
        val line = Calls.line
        if (line == null) {
            notifications.cancel(94)
            return
        }
        if (previous == line) return
        // Telecom owns ringtone playback, vibrate, Do Not Disturb and audio focus.
        // Avoid a second banner over our own foreground answer controls.
        val alert = line.ringing && (!Calls.homeVisible && !Calls.phoneVisible ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val channel = if (alert) "incoming_calls" else "phone_status"
        notifications.createNotificationChannel(NotificationChannel(channel,
            if (alert) "Incoming calls" else "Call status",
            if (alert) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW
        ).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(this, 94, callScreen(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_paw).setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentTitle(line.status).setContentText(line.caller)
            .setColor(0xff157758.toInt()).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true)
        if (alert) note.setFullScreenIntent(open, true)
        if (line.state == Call.STATE_ACTIVE && line.connected > 0)
            note.setWhen(line.connected).setUsesChronometer(true)
        notifications.notify(94, note.build())
    }

    override fun onDestroy() {
        tracked.forEach { it.unregisterCallback(callback) }
        if (Calls.service === this) {
            Calls.lines = emptyList()
            Calls.service = null
            Calls.audio = null
            notifications.cancel(94)
        }
        super.onDestroy()
    }
}
