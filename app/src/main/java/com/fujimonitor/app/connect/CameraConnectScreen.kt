package com.fujimonitor.app.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dedicated Camera Wi‑Fi page. It owns the user-visible explanation of permissions, phone
 * network setup, connection progress and failure remediation before monitor entry is allowed.
 */
@Composable
fun CameraConnectScreen(
    status: CameraConnectStatus,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = status.message()
    val messageColor = if (status is CameraConnectStatus.Error) {
        Color(0xFFFF8A80)
    } else {
        Color(0xFFDBE3EC)
    }

    Column(
        modifier = modifier
            .background(Color(0xFF050708))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Camera Wi‑Fi",
            color = Color(0xFFDBE3EC),
            style = MaterialTheme.typography.headlineSmall,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xC80A0E12))
                .border(1.dp, Color(0xFF38404A))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                color = messageColor,
                fontSize = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Step(1, "Join the camera's FUJIFILM-… network")
            Step(2, "Keep mobile data / \"Switch to mobile data\" off")
            Step(3, "Approve the pairing prompt on the camera")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = onRetry, modifier = Modifier.weight(1f)) {
                Text("Retry")
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text("Back to sources")
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "$number.", color = Color(0xFFDBE3EC))
        Text(text = text, color = Color(0xFF8FA3B6))
    }
}

private fun CameraConnectStatus.message(): String = when (this) {
    CameraConnectStatus.Setup ->
        "Waiting — turn off mobile data if the phone leaves the camera network"
    CameraConnectStatus.Connecting -> "Connecting…"
    CameraConnectStatus.WaitingForLiveView -> "Connected — waiting for live view"
    CameraConnectStatus.Ready -> "Live view ready"
    is CameraConnectStatus.Error -> "Error: $message"
}
