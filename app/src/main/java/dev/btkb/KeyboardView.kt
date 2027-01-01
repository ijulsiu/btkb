package dev.btkb

import android.content.Context
import android.view.View

class KeyboardView(context: Context) : View(context) {
    val state = KeyState()
    var send: (ByteArray) -> Unit = {}
    var capsLock = false
    fun releaseAll() {}
}
