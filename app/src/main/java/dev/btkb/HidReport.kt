package dev.btkb

object HidReport {
    const val ID = 1
    private const val MAX_KEYS = 6

    /** Standard keyboard: 8 modifier bits, 1 reserved byte, 6 key slots, plus LED output. */
    val DESCRIPTOR: ByteArray = intArrayOf(
        0x05, 0x01, // Usage Page (Generic Desktop)
        0x09, 0x06, // Usage (Keyboard)
        0xA1, 0x01, // Collection (Application)
        0x85, ID, //   Report ID
        0x05, 0x07, //   Usage Page (Keyboard)
        0x19, 0xE0, //   Usage Minimum (Left Control)
        0x29, 0xE7, //   Usage Maximum (Right GUI)
        0x15, 0x00, //   Logical Minimum (0)
        0x25, 0x01, //   Logical Maximum (1)
        0x75, 0x01, //   Report Size (1)
        0x95, 0x08, //   Report Count (8)
        0x81, 0x02, //   Input (Data, Variable, Absolute)
        0x75, 0x08, //   Report Size (8)
        0x95, 0x01, //   Report Count (1)
        0x81, 0x01, //   Input (Constant)
        0x05, 0x08, //   Usage Page (LEDs)
        0x19, 0x01, //   Usage Minimum (Num Lock)
        0x29, 0x05, //   Usage Maximum (Kana)
        0x75, 0x01, //   Report Size (1)
        0x95, 0x05, //   Report Count (5)
        0x91, 0x02, //   Output (Data, Variable, Absolute)
        0x75, 0x03, //   Report Size (3)
        0x95, 0x01, //   Report Count (1)
        0x91, 0x01, //   Output (Constant)
        0x05, 0x07, //   Usage Page (Keyboard)
        0x19, 0x00, //   Usage Minimum (0)
        0x29, 0x65, //   Usage Maximum (Application)
        0x15, 0x00, //   Logical Minimum (0)
        0x25, 0x65, //   Logical Maximum (101)
        0x75, 0x08, //   Report Size (8)
        0x95, MAX_KEYS, //   Report Count (6)
        0x81, 0x00, //   Input (Data, Array)
        0xC0, // End Collection
    ).map { it.toByte() }.toByteArray()

    fun build(modifiers: Int, keys: List<Int>): ByteArray {
        val report = ByteArray(2 + MAX_KEYS)
        report[0] = modifiers.toByte()
        keys.take(MAX_KEYS).forEachIndexed { i, usage -> report[2 + i] = usage.toByte() }
        return report
    }

    /** Some Bluetooth stacks prepend the report ID, so read the last byte. */
    fun capsLock(data: ByteArray): Boolean = data.isNotEmpty() && data.last().toInt() and 0x02 != 0
}
