package dev.btkb

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build

/** Keeps the phone's Wi-Fi from dozing between two presses, which would delay the next one. */
class FastWifi(context: Context) {
    @Suppress("DEPRECATION") // Android 9 has only the older mode.
    private val lock = context.applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF,
        "btkb:wifi",
    )?.apply { setReferenceCounted(false) }

    var on = false
        set(value) {
            if (field == value) return
            field = value
            if (value) lock?.acquire() else lock?.release()
        }
}
