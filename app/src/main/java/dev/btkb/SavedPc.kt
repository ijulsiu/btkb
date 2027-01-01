package dev.btkb

import android.content.SharedPreferences

/** The PC paired over Wi-Fi. */
class SavedPc(private val prefs: SharedPreferences) : WifiKeyboard.Store {
    override var address by Entry("wifi_address")
    override var code by Entry("wifi_code")
    override var name by Entry("wifi_name")

    private inner class Entry(private val key: String) {
        operator fun getValue(owner: SavedPc, property: kotlin.reflect.KProperty<*>): String? = prefs.getString(key, null)
        operator fun setValue(owner: SavedPc, property: kotlin.reflect.KProperty<*>, value: String?) =
            prefs.edit().putString(key, value).apply()
    }
}
