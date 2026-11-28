package com.fujimonitor.app.session

import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundServiceTypeTest {

    @Test
    fun api_34_uses_special_use_type() {
        assertEquals(0, MonitorForegroundService.foregroundServiceType(33))
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            MonitorForegroundService.foregroundServiceType(34),
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            MonitorForegroundService.foregroundServiceType(35),
        )
    }
}
