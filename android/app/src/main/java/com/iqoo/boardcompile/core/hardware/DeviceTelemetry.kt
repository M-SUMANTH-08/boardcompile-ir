package com.iqoo.boardcompile.core.hardware

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

data class DeviceTelemetrySnapshot(
    val isAirplaneMode: Boolean,
    val isNetworkConnected: Boolean,
    val availRamMb: Long,
    val totalRamMb: Long,
    val thermalStatusLabel: String,
    val thermalLevel: Int,
    val androidApiLevel: Int,
)

object DeviceTelemetryReader {
    fun read(context: Context): DeviceTelemetrySnapshot {
        val airplaneMode = try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0,
            ) != 0
        } catch (_: Exception) {
            false
        }

        val isConnected = readNetworkConnected(context)

        var availMb = 0L
        var totalMb = 0L
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (activityManager != null) {
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)
            availMb = memInfo.availMem / (1024L * 1024L)
            totalMb = memInfo.totalMem / (1024L * 1024L)
        }

        val (thermalLabel, thermalLevel) = readThermalStatus(context)

        return DeviceTelemetrySnapshot(
            isAirplaneMode = airplaneMode,
            isNetworkConnected = isConnected,
            availRamMb = availMb,
            totalRamMb = totalMb,
            thermalStatusLabel = thermalLabel,
            thermalLevel = thermalLevel,
            androidApiLevel = Build.VERSION.SDK_INT,
        )
    }

    private fun readNetworkConnected(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun readThermalStatus(context: Context): Pair<String, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "API ${Build.VERSION.SDK_INT} (N/A)" to -1
        }
        val powerManager =
            context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return "Unavailable" to -1
        val status = powerManager.currentThermalStatus
        val label = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "Nominal (None)"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Status #$status"
        }
        return label to status
    }
}
