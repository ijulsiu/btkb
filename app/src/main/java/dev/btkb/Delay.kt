package dev.btkb

/** How long the PC takes to answer, from the last few measurements. */
class Delay {
    private val recent = ArrayDeque<Int>()

    /** The usual delay in milliseconds, up to the longest one if that is enough to be felt. */
    val range: IntRange?
        get() {
            if (recent.isEmpty()) return null
            val usual = recent.sorted()[recent.size / 2]
            val longest = recent.max()
            return usual..(if (longest - usual > FELT_MS) longest else usual)
        }

    fun add(ms: Int) {
        recent.addLast(ms)
        if (recent.size > KEPT) recent.removeFirst()
    }

    fun clear() = recent.clear()

    private companion object {
        const val KEPT = 10
        const val FELT_MS = 30
    }
}
