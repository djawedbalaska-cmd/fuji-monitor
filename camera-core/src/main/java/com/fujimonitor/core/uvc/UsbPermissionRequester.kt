package com.fujimonitor.core.uvc

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import com.mikimn.droiduvc.uvcDevices
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Hosts all USB-host interactions for [UvcSource] so the source can be tested on the JVM
 * without hardware. Every method is [open] for the same reason.
 *
 * Android requires both the runtime CAMERA permission and the per-device USB permission
 * before a UVC file descriptor may be used. The USB permission is asynchronous, so
 * [request] waits for the system broadcast; it is called from a background thread by
 * [UvcSource.connect].
 */
open class UsbPermissionRequester(private val context: Context? = null) {

    private val manager: UsbManager? = context?.getSystemService(UsbManager::class.java)
    private val permissionAction = "${context?.packageName ?: PACKAGE_FALLBACK}.USB_PERMISSION"

    private val receiverLock = Any()
    private var permissionReceiver: BroadcastReceiver? = null
    private var detachReceiver: BroadcastReceiver? = null
    private var permissionLatch: CountDownLatch? = null

    /** True when both CAMERA and this device's USB permission are available. */
    open fun request(device: UsbDevice): Boolean {
        val ctx = context ?: return false
        val usb = manager ?: return false

        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // A plain Context cannot show a runtime permission dialog; the caller can retry
            // after the Activity has been granted CAMERA.
            if (ctx is Activity) {
                ctx.requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST_CODE)
            }
            return false
        }
        if (usb.hasPermission(device)) return true

        val latch = CountDownLatch(1)
        permissionLatch = latch
        registerPermissionReceiver(ctx)
        try {
            // The system fills the EXTRA_DEVICE/EXTRA_PERMISSION_GRANTED extras into this
            // PendingIntent, so it must be mutable on API 31+ (FLAG_IMMUTABLE would drop them).
            val flags = if (Build.VERSION.SDK_INT >= 31) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(permissionAction).setPackage(ctx.packageName)
            usb.requestPermission(device, PendingIntent.getBroadcast(ctx, device.deviceId, intent, flags))
            latch.await(PERMISSION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } finally {
            permissionLatch = null
            unregisterPermissionReceiver(ctx)
        }
        return usb.hasPermission(device)
    }

    /** Attached devices that expose a USB Video Class interface. */
    open fun attachedDevices(): List<UsbDevice> = manager?.uvcDevices().orEmpty()

    /** Opens the USB connection whose file descriptor is handed to droiduvc. */
    open fun openConnection(device: UsbDevice): UsbDeviceConnection? = try {
        manager?.openDevice(device)
    } catch (error: RuntimeException) {
        null
    }

    /** Called when the device is unplugged while streaming. */
    open fun registerDetachListener(onDetach: () -> Unit) {
        val ctx = context ?: return
        synchronized(receiverLock) {
            if (detachReceiver != null) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) onDetach()
                }
            }
            detachReceiver = receiver
            register(ctx, receiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED))
        }
    }

    /** Unregisters both the detach and permission receivers. Safe to call more than once. */
    open fun unregister() {
        val ctx = context ?: return
        synchronized(receiverLock) {
            detachReceiver?.let { ctx.unregisterSafely(it) }
            detachReceiver = null
            permissionReceiver?.let { ctx.unregisterSafely(it) }
            permissionReceiver = null
        }
    }

    private fun registerPermissionReceiver(ctx: Context) {
        synchronized(receiverLock) {
            if (permissionReceiver != null) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == permissionAction) permissionLatch?.countDown()
                }
            }
            permissionReceiver = receiver
            register(ctx, receiver, IntentFilter(permissionAction))
        }
    }

    private fun unregisterPermissionReceiver(ctx: Context) {
        synchronized(receiverLock) {
            permissionReceiver?.let { ctx.unregisterSafely(it) }
            permissionReceiver = null
        }
    }

    private fun register(ctx: Context, receiver: BroadcastReceiver, filter: IntentFilter) {
        // Not exported: only the system's USB service sends these broadcasts to us.
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            ctx.registerReceiver(receiver, filter)
        }
    }

    private fun Context.unregisterSafely(receiver: BroadcastReceiver) {
        try {
            unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered by the system; nothing to do.
        }
    }

    private companion object {
        const val CAMERA_REQUEST_CODE = 42
        const val PERMISSION_TIMEOUT_SECONDS = 10L
        const val PACKAGE_FALLBACK = "com.fujimonitor"
    }
}
