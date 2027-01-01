package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GamesTest {
    private val games = Games(null, 0, "Game 1")
    private fun names() = games.all.map { it.name }

    @Test fun firstGameKeepsTheSettingsFromBeforeGames() {
        assertEquals(listOf("Game 1"), names())
        assertEquals("button_spots", games.key("button_spots"))
    }

    @Test fun newGameIsCurrentAndHasItsOwnSettings() {
        games.add("Racing")
        assertEquals("Racing", games.current.name)
        assertEquals("button_spots@2", games.key("button_spots"))
        games.choose(0)
        assertEquals("button_spots", games.key("button_spots"))
    }

    @Test fun survivesARestart() {
        games.add("A: b, c")
        games.add("Third")
        games.choose(1)
        val again = Games(games.format(), games.current.id, "Game 1")
        assertEquals(games.all, again.all)
        assertEquals("A: b, c", again.current.name)
    }

    @Test fun deletedGameLeavesTheOthersAlone() {
        games.add("Second")
        games.add("Third")
        games.choose(1)
        games.removeCurrent()
        assertEquals(listOf("Game 1", "Third"), names())
        assertEquals("Game 1", games.current.name)
        games.choose(1)
        assertEquals("spot@3", games.key("spot"))
    }

    @Test fun deletedFirstGameIsNotBroughtBack() {
        games.add("Second")
        games.choose(0)
        games.removeCurrent()
        assertEquals("spot@2", games.key("spot"))
        assertEquals(listOf("Second"), Games(games.format(), 2, "Game 1").all.map { it.name })
    }

    @Test fun lastGameStays() {
        games.removeCurrent()
        assertEquals(listOf("Game 1"), names())
    }

    @Test fun namesAreOneTidyLine() {
        games.add("  Two\nlines  ")
        assertEquals("Two lines", games.current.name)
        assertFalse(games.add("  "))
        games.renameCurrent(" ")
        assertEquals("Two lines", games.current.name)
        games.renameCurrent("Better")
        assertEquals(listOf("Game 1", "Better"), names())
    }
}
