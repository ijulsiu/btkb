package dev.btkb

/**
 * The buttons Tab and 1 to 10 above the pads, and the phone's volume keys. Each touches its
 * place on the PC's screen. Without one a button presses its key, and a volume key does nothing here.
 */
class TouchButtons(
    private val sendKeys: (List<Int>) -> Unit,
    private val sendTap: (number: Int, held: Boolean, at: TouchSpot) -> Unit,
) {
    var spots: List<TouchSpot?> = List(COUNT) { null }
        set(value) {
            releaseAll()
            field = value
        }

    /** The held buttons, each with the place where it went down. */
    private val held = linkedMapOf<Int, TouchSpot?>()

    fun isPlaced(button: Int) = spots[button] != null

    fun press(button: Int) {
        if (button in held) return
        val spot = spots[button]
        if (spot == null && button > KEYS.lastIndex) return
        held[button] = spot
        report(button, true, spot)
    }

    fun release(button: Int) {
        if (button !in held) return
        report(button, false, held.remove(button))
    }

    fun releaseAll() = held.keys.toList().forEach(::release)

    private fun report(button: Int, down: Boolean, spot: TouchSpot?) {
        if (spot != null) {
            sendTap(button + 1, down, spot)
        } else {
            sendKeys(held.filterValues { it == null }.keys.map { KEYS[it] })
        }
    }

    companion object {
        val LABELS = listOf("Tab") + (1..10).map { it.toString() }

        /** The volume keys follow the buttons above the pads. */
        val VOLUME_UP = LABELS.size
        val VOLUME_DOWN = VOLUME_UP + 1
        val COUNT = VOLUME_DOWN + 1

        /** HID usages of Tab, 1 to 9 and 0. */
        private val KEYS = listOf(0x2B) + (0x1E..0x27)

        /** The key that [button] presses without a place. Volume keys have none. */
        fun key(button: Int) = KEYS.getOrNull(button)

        /** How large the ring is that shows a button's place. */
        const val RING_SIZE = 0.04f

        fun format(spots: List<TouchSpot?>) = spots.joinToString(";") { it?.format().orEmpty() }

        fun parse(saved: String?): List<TouchSpot?> {
            val parts = saved.orEmpty().split(';')
            return List(COUNT) { TouchSpot.parseOrNull(parts.getOrNull(it)) }
        }
    }
}
