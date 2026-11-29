package com.fujimonitor.app.navigation

/** Top-level screens in the manual source-selection flow. */
sealed interface AppScreen {
    data object SourcePicker : AppScreen
    data object CameraConnect : AppScreen
    data object Monitor : AppScreen
}
