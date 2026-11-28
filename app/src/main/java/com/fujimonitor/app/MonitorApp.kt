package com.fujimonitor.app

import android.app.Application
import com.fujimonitor.app.session.MonitorService

class MonitorApp : Application() {
    /** Shared by the UI toggle and the foreground service for the lifetime of the process. */
    val monitorService: MonitorService by lazy { MonitorService(applicationContext) }
}
