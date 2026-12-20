package com.projectdeathwish.remedy.audio.automix

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** Lectura de los datos del teléfono (la parte que sí necesita Android). */
object DeviceProbe {
    fun read(context: Context): DeviceSpecs {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else null
        return DeviceSpecs(
            totalRamBytes = info.totalMem,
            cores = Runtime.getRuntime().availableProcessors(),
            sdk = Build.VERSION.SDK_INT,
            soc = soc,
        )
    }
}
