package com.madida

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.telecom.Call

private val CallBackground = Color(0xFF07172D)
private val CallGreen = Color(0xFF15985B)
private val CallRed = Color(0xFFCE3434)
private val CallControl = Color(0xFF183752)

class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        setContent {
            MaterialTheme {
                val call = CallController.uiState
                LaunchedEffect(call == null) {
                    if (call == null) finish()
                }
                if (call != null) {
                    CallScreen(
                        call = call,
                        onAnswer = { CallController.answer() },
                        onReject = { CallController.reject() },
                        onHangUp = { CallController.disconnect() },
                        onToggleMute = { CallController.toggleMute() },
                        onToggleSpeaker = { CallController.toggleSpeaker() }
                    )
                } else {
                    Surface(Modifier.fillMaxSize(), color = CallBackground) { }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (CallController.uiState == null) finish()
    }
}

@Composable
private fun CallScreen(
    call: CallUiState,
    onAnswer: () -> Unit,
    onReject: () -> Unit,
    onHangUp: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit
) {
    val ringing = call.incoming && call.callState == Call.STATE_RINGING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CallBackground)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                if (ringing) "Appel entrant" else when (call.callState) {
                    Call.STATE_DIALING, Call.STATE_CONNECTING -> "Appel en cours…"
                    Call.STATE_HOLDING -> "Appel en attente"
                    else -> "Appel"
                },
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                call.displayName,
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            if (call.phoneNumber.isNotBlank()) {
                Text(
                    call.phoneNumber,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        ContactPhotoView(
            photoPath = call.photoPath,
            initial = call.displayName.take(1).uppercase(),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            initialSize = 84,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit
        )
        Spacer(Modifier.height(20.dp))

        if (ringing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlButton(
                    color = CallRed,
                    icon = { Icon(Icons.Default.CallEnd, contentDescription = "Refuser", tint = Color.White, modifier = Modifier.size(42.dp)) },
                    onClick = onReject
                )
                CallControlButton(
                    color = CallGreen,
                    icon = { Icon(Icons.Default.Call, contentDescription = "Répondre", tint = Color.White, modifier = Modifier.size(46.dp)) },
                    onClick = onAnswer
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlButton(
                    color = if (call.muted) CallGreen else CallControl,
                    icon = {
                        Icon(
                            if (call.muted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Micro",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    },
                    onClick = onToggleMute,
                    size = 76
                )
                CallControlButton(
                    color = CallRed,
                    icon = { Icon(Icons.Default.CallEnd, contentDescription = "Raccrocher", tint = Color.White, modifier = Modifier.size(44.dp)) },
                    onClick = onHangUp,
                    size = 96
                )
                CallControlButton(
                    color = if (call.speaker) CallGreen else CallControl,
                    icon = { Icon(Icons.Default.VolumeUp, contentDescription = "Haut-parleur", tint = Color.White, modifier = Modifier.size(36.dp)) },
                    onClick = onToggleSpeaker,
                    size = 76
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun CallControlButton(
    color: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    size: Int = 92
) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(size.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = Color.White
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { icon() }
    }
}
