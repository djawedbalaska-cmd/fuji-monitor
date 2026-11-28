package com.fujimonitor.app

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiPermissionPolicyTest {

    @Test
    fun pre_13_requires_location_only() {
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            WifiPermissionPolicy.permissionsFor(32).toList(),
        )
        assertTrue(
            WifiPermissionPolicy.canConnect(
                32,
                mapOf(Manifest.permission.ACCESS_FINE_LOCATION to true),
            ),
        )
        assertFalse(
            WifiPermissionPolicy.canConnect(
                32,
                mapOf(Manifest.permission.NEARBY_WIFI_DEVICES to true),
            ),
        )
    }

    @Test
    fun android_13_requests_nearby_devices_with_location_fallback() {
        assertEquals(
            listOf(
                Manifest.permission.NEARBY_WIFI_DEVICES,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ),
            WifiPermissionPolicy.permissionsFor(33).toList(),
        )
        assertTrue(
            WifiPermissionPolicy.canConnect(
                33,
                mapOf(Manifest.permission.NEARBY_WIFI_DEVICES to true),
            ),
        )
        assertTrue(
            WifiPermissionPolicy.canConnect(
                35,
                mapOf(Manifest.permission.ACCESS_FINE_LOCATION to true),
            ),
        )
        assertFalse(WifiPermissionPolicy.canConnect(35, emptyMap()))
    }

    @Test
    fun denial_message_names_the_required_permission() {
        assertTrue(WifiPermissionPolicy.denialMessage(35).contains("NEARBY_WIFI_DEVICES"))
        assertTrue(WifiPermissionPolicy.denialMessage(32).contains("location"))
    }
}
