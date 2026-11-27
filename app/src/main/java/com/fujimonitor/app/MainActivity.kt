package com.fujimonitor.app

import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SourcePickerScreen()
        }
    }
}

@Composable
private fun SourcePickerScreen() {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 24, 24, 24)

                addView(
                    TextView(context).apply {
                        text = "Fuji Monitor"
                        textSize = 24f
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = 24 }
                    }
                )

                listOf("Wi‑Fi", "HDMI / UVC", "Demo").forEach { label ->
                    addView(
                        Button(context).apply {
                            text = label
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = 16 }
                        }
                    )
                }
            }
        }
    )
}
