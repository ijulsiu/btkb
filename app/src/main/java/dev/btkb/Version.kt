package dev.btkb

object Version {
    /** Compares a release tag such as "v1.2" with the installed version. Unreadable tags are never newer. */
    fun isNewer(tag: String, installed: String): Boolean {
        val new = parse(tag) ?: return false
        val old = parse(installed) ?: return false
        for (i in 0 until maxOf(new.size, old.size)) {
            val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    /** Recognizes the app among the files of a release, such as "btkb-1.2.apk". */
    fun isApp(fileName: String) = APP.matches(fileName)

    private val APP = Regex("""btkb[-_.0-9]*\.apk""")

    private fun parse(version: String): List<Int>? =
        version.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
}
