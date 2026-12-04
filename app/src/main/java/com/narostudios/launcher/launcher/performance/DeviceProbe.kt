package com.narostudios.launcher.launcher.performance

import android.app.ActivityManager
import android.content.Context

object DeviceProbe {
    fun read(context: Context): DeviceProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return DeviceProfile((info.totalMem / 1_048_576).toInt(), (info.availMem / 1_048_576).toInt(), Runtime.getRuntime().availableProcessors())
    }
}
