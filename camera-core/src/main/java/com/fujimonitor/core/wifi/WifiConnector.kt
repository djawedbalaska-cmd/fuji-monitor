package com.fujimonitor.core.wifi

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log

/**
 * Checks that the phone is actually on the camera's Wi-Fi network before opening a socket.
 *
 * In the guided manual-join flow Android's default route already points at the camera, so
 * no per-socket network binding is required; [bindToCameraNetwork] only confirms that the
 * active network is Wi-Fi. Both methods are open so tests can substitute deterministic
 * values while still exercising the real [verifySsid] logic.
 */
open class WifiConnector(private val context: Context) {

    open fun currentSsid(): String? {
        if (!hasLocationPermission()) return null
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null
        val ssid = runCatching { wifi.connectionInfo?.ssid }.getOrNull() ?: return null
        return ssid.trim('"').takeIf { it.isNotEmpty() }
    }

    open fun bindToCameraNetwork(): Boolean {
        val connectivity = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Trims, upper-cases and accepts only Fujifilm camera AP names. */
    fun verifySsid(ssid: String?): Boolean {
        val normalized = ssid?.trim()?.uppercase() ?: return false
        val accepted = normalized.startsWith(SSID_PREFIX)
        if (!accepted) Log.d(TAG, "Rejected non-camera SSID: $normalized")
        return accepted
    }

    private fun hasLocationPermission(): Boolean {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val nearby = Manifest.permission.NEARBY_WIFI_DEVICES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(nearby) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(fine) == PackageManager.PERMISSION_GRANTED
        }
        return context.checkSelfPermission(fine) == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        const val SSID_PREFIX = "FUJIFILM-"
        const val TAG = "WifiConnector"
    }
}
