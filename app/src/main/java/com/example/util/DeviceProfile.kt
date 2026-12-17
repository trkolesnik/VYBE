package com.example.util

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

data class DeviceCapabilities(
    val isLowRamDevice: Boolean,
    val isTelevision: Boolean,
    val totalRamMb: Long,
)

object DeviceProfile {
    // Covers all <= 2 GB RAM phones, TV sticks, and Android Go devices (accounting for kernel-reserved RAM)
    private const val LOW_RAM_THRESHOLD_BYTES = 2_600_000_000L

    @Volatile
    private var cached: DeviceCapabilities? = null

    fun inspect(context: Context): DeviceCapabilities {
        cached?.let { return it }
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val totalBytes = runCatching {
            am?.getMemoryInfo(memInfo)
            memInfo.totalMem
        }.getOrDefault(0L)
        val systemLowRam = runCatching { am?.isLowRamDevice == true }.getOrDefault(false)
        val uiModeManager = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val uiModeType = runCatching { uiModeManager?.currentModeType }.getOrNull()
            ?: (appContext.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
        val pm = appContext.packageManager
        val hasLeanback = runCatching { pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }.getOrDefault(false)
        val hasTouch = runCatching { pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) }.getOrDefault(true)

        return evaluateCapabilities(
            isSystemLowRam = systemLowRam,
            totalRamBytes = totalBytes,
            uiModeType = uiModeType,
            hasLeanbackFeature = hasLeanback,
            hasTouchscreen = hasTouch,
        ).also { cached = it }
    }

    fun isLowRam(context: Context): Boolean = inspect(context).isLowRamDevice

    fun isTelevision(context: Context): Boolean = inspect(context).isTelevision

    internal fun evaluateCapabilities(
        isSystemLowRam: Boolean,
        totalRamBytes: Long,
        uiModeType: Int,
        hasLeanbackFeature: Boolean,
        hasTouchscreen: Boolean,
    ): DeviceCapabilities {
        val isTv = uiModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            (hasLeanbackFeature && !hasTouchscreen)
        val isLowRam = isSystemLowRam || (totalRamBytes in 1L..LOW_RAM_THRESHOLD_BYTES)
        return DeviceCapabilities(
            isLowRamDevice = isLowRam,
            isTelevision = isTv,
            totalRamMb = if (totalRamBytes > 0L) totalRamBytes / (1024L * 1024L) else 0L,
        )
    }
}
