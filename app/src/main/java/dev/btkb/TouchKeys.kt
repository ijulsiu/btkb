package dev.btkb

/** Tracks which finger holds which key, and the Fn layer. */
class TouchKeys(val state: KeyState, private val send: (ByteArray) -> Unit) {
    /** Keeps the usage sent on press, so a layer change cannot leave a key stuck. */
    private class Held(val key: Key, val usage: Int)

    private val fingers = mutableMapOf<Int, Held>()

    var fn = false
        private set

    fun isPressed(key: Key) = fingers.values.any { it.key == key }

    fun down(finger: Int, key: Key, timeMs: Long) {
        val usage = if (fn) key.fnUsage ?: key.usage else key.usage
        fingers[finger] = Held(key, usage)
        if (usage == KeyLayout.FN) fn = !fn else state.down(usage, timeMs).forEach(send)
    }

    fun up(finger: Int, timeMs: Long) {
        val usage = fingers.remove(finger)?.usage ?: return
        if (usage == KeyLayout.FN || fingers.values.any { it.usage == usage }) return
        state.up(usage, timeMs).forEach(send)
    }

    fun releaseAll() {
        val reports = state.releaseAll()
        if (fingers.isNotEmpty()) reports.forEach(send)
        fingers.clear()
    }
}
