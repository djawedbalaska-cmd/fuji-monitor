package com.fujimonitor.core

/** Which transport a [CameraSource] is backed by. */
enum class SourceType {
    /** Fujifilm Wi-Fi (libfuji) connection. */
    WIFI,

    /** HDMI capture through a UVC device. Video only, no camera controls. */
    UVC,

    /** Synthetic source used for UI development and unit tests. */
    DEMO,
}
