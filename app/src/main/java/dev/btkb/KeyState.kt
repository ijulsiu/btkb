package dev.btkb

/**
 * Turns key presses into HID reports. Each call returns the reports to send, in order.
 *
 * With [sticky] on, a quick tap on Ctrl, Shift or Alt latches it for the next key, so
 * shortcuts work with one thumb. Win never latches: a tap has to open Start.
 */
class KeyState {
    var sticky = true
        set(value) {
            field = value
            if (!value) latched = 0
        }

    private val keys = mutableListOf<Int>()
    private var held = 0
    private var latched = 0

    /** Latched modifiers currently applied to [latchOwner]. */
    private var applied = 0
    private var latchOwner = 0

    /** Modifier that would latch on release, and when it went down. */
    private var latchCandidate = 0
    private var latchCandidateAt = 0L

    val isShiftActive get() = (held or latched or applied) and SHIFTS != 0

    fun isLatched(usage: Int) = isModifier(usage) && latched and bit(usage) != 0

    fun down(usage: Int, timeMs: Long): List<ByteArray> {
        if (isModifier(usage)) {
            val bit = bit(usage)
            if (held and bit != 0) return emptyList()
            latchCandidate = if (latched and bit != 0 || bit and LATCHABLE == 0) 0 else bit
            latchCandidateAt = timeMs
            latched = latched and bit.inv()
            held = held or bit
            return listOf(report())
        }
        if (usage in keys) return emptyList()
        latchCandidate = 0
        val reports = mutableListOf<ByteArray>()
        // Modifiers change in their own report, so the host never sees the key first.
        if (applied != latched) {
            applied = latched
            reports += report()
        }
        latched = 0
        latchOwner = usage
        keys += usage
        reports += report()
        return reports
    }

    fun up(usage: Int, timeMs: Long): List<ByteArray> {
        if (isModifier(usage)) {
            val bit = bit(usage)
            if (held and bit == 0) return emptyList()
            held = held and bit.inv()
            if (sticky && latchCandidate == bit && timeMs - latchCandidateAt <= TAP_MS) {
                latched = latched or bit
            }
            return listOf(report())
        }
        if (!keys.remove(usage)) return emptyList()
        val reports = mutableListOf(report())
        if (applied != 0 && usage == latchOwner) {
            applied = 0
            reports += report()
        }
        return reports
    }

    /** Taps [usage] with [modifiers], for shortcut buttons. Keys already held stay held. */
    fun chord(modifiers: Int, usage: Int): List<ByteArray> {
        latched = 0
        val during = held or applied or modifiers
        return listOf(
            HidReport.build(during, keys),
            HidReport.build(during, keys + usage),
            HidReport.build(during, keys),
            report(),
        )
    }

    fun releaseAll(): List<ByteArray> {
        keys.clear()
        held = 0
        latched = 0
        applied = 0
        latchCandidate = 0
        return listOf(report())
    }

    private fun report() = HidReport.build(held or applied, keys)

    private fun isModifier(usage: Int) = usage in 0xE0..0xE7
    private fun bit(usage: Int) = 1 shl (usage - 0xE0)

    private companion object {
        const val TAP_MS = 300L
        const val SHIFTS = 0x22
        const val LATCHABLE = 0x77 // everything except left and right Win
    }
}
