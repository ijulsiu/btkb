package dev.btkb

/** Dims the screen a while after [wake]. [schedule] runs its action after that while. */
class Dimmer(private val schedule: (() -> Unit) -> Unit, private val dim: (Boolean) -> Unit) {
    private var dimmed = false

    /** Changes whenever a wait ends early, so that its timer is ignored. */
    private var wait = 0

    var active = false
        set(value) {
            if (field == value) return
            field = value
            wake()
        }

    fun wake() {
        val mine = ++wait
        set(false)
        if (active) schedule { if (mine == wait) set(true) }
    }

    private fun set(now: Boolean) {
        if (dimmed == now) return
        dimmed = now
        dim(now)
    }
}
