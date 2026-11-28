package com.fujimonitor.app

import android.Manifest
import android.os.Build

/**
 * Pure Wi-Fi permission decisions for the guided camera-join flow.
 *
 * Android 13+ can use NEARBY_WIFI_DEVICES; ACCESS_FINE_LOCATION is still requested as a fallback
 * because some builds keep requiring it for WifiManager SSID reads. Older versions only have the
 * location route. The Activity owns the actual launcher; nothing here touches the platform.
 */
object WifiPermissionPolicy {

    fun permissionsFor(sdk: Int): Array<String> =
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun canConnect(sdk: Int, granted: Map<String, Boolean>): Boolean =
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            granted[Manifest.permission.NEARBY_WIFI_DEVICES] == true ||
                granted[Manifest.permission.ACCESS_FINE_LOCATION] == true
        } else {
            granted[Manifest.permission.ACCESS_FINE_LOCATION] == true
        }

    fun denialMessage(sdk: Int): String = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
        "Wi-Fi permission denied. Allow NEARBY_WIFI_DEVICES (or location) to connect to the camera."
    } else {
        "Wi-Fi permission denied. Allow location access to connect to the camera."
    }
}
