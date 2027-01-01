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

    private fun parse(version: String): List<Int>? =
        version.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
}
