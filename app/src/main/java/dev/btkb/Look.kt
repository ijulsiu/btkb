package dev.btkb

/** Colors for one key. Without [fill] it is an outline in [line]. */
data class KeyLook(val fill: Int?, val line: Int?, val text: Int, val small: Int)

/** The app's colors, as ARGB. */
object Look {
    const val TEXT = 0xFFF2EFEA.toInt()
    const val INK = 0xFF17181B.toInt()
    const val DIM = 0xFFA9ADB5.toInt()
    const val SMALL = 0xFFB4B8C0.toInt()
    const val TAB = 0xFFC8CBD1.toInt()
    const val LINE = 0xFF70757F.toInt()
    const val LINE_OFF = 0xFF3A3E46.toInt()
    const val HOME = 0xFF646974.toInt()
    const val BASE = 0xFF373B43.toInt()
    const val QUIET = 0xFF2E3138.toInt()
    const val OFF = 0xFF212328.toInt()
    const val PAD = 0xFF1A1C20.toInt()

    /** Behind a message that needs the person to do something. */
    const val NOTICE = 0xFFC9CCD2.toInt()

    /** Only for what is on: a connection, or a locked key. */
    const val ACCENT = 0xFFFFB454.toInt()

    /** [character] keys type something. All others are outlined, so the letters stand out. */
    fun key(character: Boolean, home: Boolean, connected: Boolean, pressed: Boolean, locked: Boolean) = when {
        locked -> KeyLook(ACCENT, null, INK, INK)
        pressed -> KeyLook(TEXT, null, INK, INK)
        !connected -> KeyLook(OFF.takeIf { character }, LINE_OFF.takeIf { !character }, DIM, DIM)
        !character -> KeyLook(null, LINE, TEXT, SMALL)
        home -> KeyLook(HOME, null, TEXT, TEXT)
        else -> KeyLook(BASE, null, TEXT, SMALL)
    }
}
