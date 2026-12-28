package com.madida

import android.app.Notification
import android.content.BroadcastReceiver
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal data class CallUiState(
    val displayName: String,
    val phoneNumber: String,
    val photoPath: String?,
    val callState: Int,
    val incoming: Boolean,
    val muted: Boolean = false,
    val speaker: Boolean = false
)

internal object CallController {
    var uiState by mutableStateOf<CallUiState?>(null)
        private set

    private var currentCall: Call? = null
    private var currentService: MaDidaInCallService? = null
    private val callbacks = LinkedHashMap<Call, Call.Callback>()
    private val incomingCalls = mutableSetOf<Call>()

    fun onCallAdded(service: MaDidaInCallService, call: Call) {
        currentService = service
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        val incoming = call.state == Call.STATE_RINGING
        if (incoming) incomingCalls.add(call)

        val callback = object : Call.Callback() {
            override fun onStateChanged(changedCall: Call, state: Int) {
                if (changedCall.state == Call.STATE_RINGING) incomingCalls.add(changedCall)
                updateCall(changedCall)
                CallNotificationController.show(service, changedCall)
            }

            override fun onDetailsChanged(changedCall: Call, details: Call.Details) {
                updateCall(changedCall)
                CallNotificationController.show(service, changedCall)
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        currentCall = call
        updateCall(call)
        CallNotificationController.show(service, call)

        // Outgoing calls started from MaDida are already user initiated. Open
        // the in-call screen immediately; incoming calls use a full-screen call
        // notification so Android can decide when the screen should appear.
        if (!incoming) {
            try {
                service.startActivity(
                    Intent(service, CallActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            } catch (_: Exception) { }
        }
    }

    fun onCallRemoved(service: MaDidaInCallService, call: Call) {
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        incomingCalls.remove(call)

        if (currentCall === call) {
            currentCall = callbacks.keys.lastOrNull()
            if (currentCall != null) {
                updateCall(currentCall!!)
                CallNotificationController.show(service, currentCall!!)
            } else {
                uiState = null
                currentService = null
                CallNotificationController.cancel(service)
            }
        } else if (callbacks.isEmpty()) {
            uiState = null
            currentService = null
            CallNotificationController.cancel(service)
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState) {
        uiState = uiState?.copy(
            muted = audioState.isMuted,
            speaker = audioState.route == CallAudioState.ROUTE_SPEAKER
        )
    }

    private fun updateCall(call: Call) {
        if (currentCall !== call) return
        val details = call.details
        val rawNumber = details.handle?.schemeSpecificPart.orEmpty()
        val savedContacts = try {
            FamilyStore(currentService ?: return).loadContacts()
        } catch (_: Exception) {
            emptyList()
        }

        val contact = savedContacts.firstOrNull { saved ->
            numbersMatch(saved.phoneNumber, rawNumber)
        } ?: savedContacts.firstOrNull { saved ->
            val caller = details.callerDisplayName.orEmpty().trim()
            caller.isNotBlank() && saved.displayName.trim().equals(caller, ignoreCase = true)
        }

        val callerLabel = contact?.displayName
            ?: details.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: rawNumber.takeIf { it.isNotBlank() }
            ?: "Numéro inconnu"

        val audioState = currentService?.callAudioState
        uiState = CallUiState(
            displayName = callerLabel,
            phoneNumber = rawNumber,
            photoPath = contact?.photoPath,
            callState = call.state,
            incoming = call in incomingCalls || call.state == Call.STATE_RINGING,
            muted = audioState?.isMuted ?: (uiState?.muted ?: false),
            speaker = audioState?.route == CallAudioState.ROUTE_SPEAKER
        )
    }

    private fun numbersMatch(saved: String, incoming: String): Boolean {
        val first = saved.filter { it.isDigit() }
        val second = incoming.filter { it.isDigit() }
        if (first.isBlank() || second.isBlank()) return false
        if (first == second) return true
        val suffixLength = minOf(9, first.length, second.length)
        return suffixLength >= 8 &&
            first.takeLast(suffixLength) == second.takeLast(suffixLength)
    }

    fun answer() {
        try { currentCall?.answer(VideoProfile.STATE_AUDIO_ONLY) } catch (_: Exception) { }
    }

    fun reject() {
        try { currentCall?.reject(false, null) } catch (_: Exception) { }
    }

    fun disconnect() {
        try { currentCall?.disconnect() } catch (_: Exception) { }
    }

    fun toggleMute() {
        val next = !(uiState?.muted ?: false)
        try {
            currentService?.setMuted(next)
            uiState = uiState?.copy(muted = next)
        } catch (_: Exception) { }
    }

    fun toggleSpeaker() {
        val next = !(uiState?.speaker ?: false)
        try {
            currentService?.setAudioRoute(
                if (next) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
            )
            uiState = uiState?.copy(speaker = next)
        } catch (_: Exception) { }
    }
}

class MaDidaInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallController.onCallAdded(this, call)
    }

    override fun onCallRemoved(call: Call) {
        CallController.onCallRemoved(this, call)
        super.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallController.onAudioStateChanged(audioState)
    }
}

private fun loadNotificationPhoto(path: String): android.graphics.Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 512) {
            sampleSize *= 2
        }
        BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
        )
    } catch (_: Exception) {
        null
    }
}

internal object CallNotificationController {
    private const val CHANNEL_ID = "madida_incoming_calls"
    private const val NOTIFICATION_ID = 6401

    fun show(context: Context, call: Call) {
        val state = CallController.uiState
        val incoming = call.state == Call.STATE_RINGING
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Appels MaDida",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications pour les appels entrants et en cours."
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                // Telecom manages the actual phone ringtone. This channel is
                // only responsible for surfacing the call screen.
                setSound(null, null)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val callScreenIntent = Intent(context, CallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            callScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .setContentTitle(state?.displayName ?: "Appel")
            .setContentText(if (incoming) "Appel entrant" else "Appel en cours")
            .setPriority(Notification.PRIORITY_MAX)

        val photoPath = state?.photoPath
        if (!photoPath.isNullOrBlank()) {
            try {
                loadNotificationPhoto(photoPath)?.let { builder.setLargeIcon(it) }
            } catch (_: Exception) { }
        }

        if (incoming) {
            builder.setFullScreenIntent(pendingIntent, true)
            builder.addAction(
                R.drawable.ic_call_notification,
                "Refuser",
                actionPendingIntent(context, CallActionReceiver.ACTION_REJECT, 6403)
            )
            builder.addAction(
                R.drawable.ic_call_notification,
                "Répondre",
                actionPendingIntent(context, CallActionReceiver.ACTION_ANSWER, 6402)
            )
        } else {
            builder.addAction(
                R.drawable.ic_call_notification,
                "Raccrocher",
                actionPendingIntent(context, CallActionReceiver.ACTION_HANG_UP, 6404)
            )
        }

        try {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // On Android 13+ the user may deny notification permission.
            // The service and Telecom call control remain available.
        }
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, CallActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancel(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(NOTIFICATION_ID)
        } catch (_: Exception) { }
    }
}


class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ANSWER -> CallController.answer()
            ACTION_REJECT -> CallController.reject()
            ACTION_HANG_UP -> CallController.disconnect()
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.madida.action.ANSWER_CALL"
        const val ACTION_REJECT = "com.madida.action.REJECT_CALL"
        const val ACTION_HANG_UP = "com.madida.action.HANG_UP_CALL"
    }
}
