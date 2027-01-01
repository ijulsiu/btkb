package dev.btkb

/** The games that pads and buttons are placed for. Each has its own settings under [key]. */
class Games(saved: String?, currentId: Int, firstName: String) {
    data class Game(val id: Int, val name: String)

    private val list = saved.orEmpty().lines().mapNotNull(::parse).ifEmpty { listOf(Game(FIRST, firstName)) }.toMutableList()
    private var index = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)

    val all: List<Game> get() = list
    val current get() = list[index]

    /** Where the current game keeps a setting. The first game uses the names from before there were games. */
    fun key(setting: String) = if (current.id == FIRST) setting else "$setting@${current.id}"

    fun choose(position: Int) {
        index = position
    }

    /** Adds a game and chooses it. Returns false for an empty name. */
    fun add(name: String): Boolean {
        val tidy = tidy(name) ?: return false
        list += Game(list.maxOf { it.id } + 1, tidy)
        index = list.lastIndex
        return true
    }

    fun renameCurrent(name: String) {
        list[index] = current.copy(name = tidy(name) ?: return)
    }

    /** The last game stays. */
    fun removeCurrent() {
        if (list.size < 2) return
        list.removeAt(index)
        index = 0
    }

    fun format() = list.joinToString("\n") { "${it.id} ${it.name}" }

    private fun parse(line: String): Game? {
        val id = line.substringBefore(' ').toIntOrNull() ?: return null
        return Game(id, line.substringAfter(' '))
    }

    private fun tidy(name: String) = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).ifEmpty { null }

    private companion object {
        const val FIRST = 1
        const val MAX_NAME = 30
    }
}
