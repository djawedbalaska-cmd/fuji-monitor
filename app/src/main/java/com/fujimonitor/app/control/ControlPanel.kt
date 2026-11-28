package com.fujimonitor.app.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.PropertyValue

/**
 * Camera controls for Wi-Fi/demo sources. HDMI/UVC (video-only) sources expose no control
 * channel, so nothing is composed at all in that case.
 */
@Composable
fun ControlPanel(
    viewModel: ControlViewModel,
    modifier: Modifier = Modifier,
) {
    if (!viewModel.controlsAvailable) return

    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(viewModel) { viewModel.load() }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.available.sortedBy { it.ordinal }.forEach { property ->
            PropertyPicker(
                property = property,
                current = state.values[property],
                onPick = { value -> viewModel.onValuePicked(property, value) },
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = viewModel::onShutter) { Text("Shutter / Release") }
            Button(onClick = viewModel::onRecToggle) {
                Text(if (state.recActive) "Stop REC" else "REC")
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { viewModel.onFocusStep(-1) },
                enabled = state.focusStepAvailable,
            ) { Text("Focus -") }
            Button(
                onClick = { viewModel.onFocusStep(1) },
                enabled = state.focusStepAvailable,
            ) { Text("Focus +") }
            FilterChip(
                selected = state.focusMagnifier,
                onClick = viewModel::onFocusMagnifierToggle,
                label = { Text("Focus magnifier") },
            )
        }
        if (!state.focusStepAvailable) {
            Text(
                text = "Focus stepping unavailable: no verified X‑T30 II opcode (hardware validation pending)",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun PropertyPicker(
    property: CameraProperty,
    current: PropertyValue?,
    onPick: (PropertyValue) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val options = remember(property, current) { optionsFor(property, current) }

    Column {
        Text(text = property.name, style = MaterialTheme.typography.labelSmall)
        Box {
            Button(onClick = { expanded = true }) {
                Text(text = current?.label ?: "-")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { value ->
                    DropdownMenuItem(
                        text = { Text(text = value.label) },
                        onClick = {
                            expanded = false
                            onPick(value)
                        },
                    )
                }
            }
        }
    }
}

/**
 * The source reports current values but not a list of legal ones, so the picker offers known
 * camera settings and always keeps the value actually reported by the camera selectable.
 */
private fun optionsFor(property: CameraProperty, current: PropertyValue?): List<PropertyValue> {
    val candidates = when (property) {
        CameraProperty.APERTURE -> listOf("F2", "F2.8", "F4", "F5.6", "F8", "F11")
            .map { PropertyValue(it, it.replace("F", "f/")) }
        CameraProperty.SHUTTER -> listOf("1/60", "1/125", "1/250", "1/500", "1/1000")
            .map { PropertyValue(it, it) }
        CameraProperty.ISO -> listOf("160", "200", "400", "800", "1600", "3200")
            .map { PropertyValue(it, it) }
        CameraProperty.WHITE_BALANCE -> listOf("AUTO", "5500K", "TUNGSTEN", "FLUORESCENT", "SHADE")
            .map { PropertyValue(it, it) }
        CameraProperty.FILM_SIMULATION -> listOf("PROVIA", "VELVIA", "ASTIA", "CLASSIC_CHROME", "ACROS")
            .map { PropertyValue(it, it) }
    }
    return if (current != null && candidates.none { it.raw == current.raw }) {
        listOf(current) + candidates
    } else {
        candidates
    }
}
