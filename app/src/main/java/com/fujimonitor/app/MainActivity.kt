package com.fujimonitor.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SourcePickerScreen()
        }
    }
}

@Composable
fun SourcePickerScreen() {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Fuji Monitor",
                style = MaterialTheme.typography.headlineMedium
            )
            Button(onClick = { }) {
                Text(text = "Wi‑Fi")
            }
            Button(onClick = { }) {
                Text(text = "HDMI / UVC")
            }
            Button(onClick = { }) {
                Text(text = "Demo")
            }
        }
    }
}
