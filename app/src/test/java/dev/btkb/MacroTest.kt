package dev.btkb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroTest {
    private val spot = TouchSpot(1f, 0f, 0.04f)
    private val noSpots = List<TouchSpot?>(TouchButtons.COUNT) { null }

    /** One group that plays once. */
    private fun macro(vararg steps: Macro.Step, times: Int = 0) = Macro(listOf(Macro.Group(steps.toList())), times)

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test fun survivesSaving() {
        val macro = macro(Macro.Press(0, 500), Macro.Press(12, 60_000), times = 7)
        assertEquals(macro, Macro.parse(macro.format()))
        assertEquals(Macro(), Macro.parse(Macro().format()))
    }

    @Test fun brokenOrMissingMacroIsEmpty() {
        listOf(null, "", "x", "0;99 500", "0;1", "-1;1 500").forEach { assertTrue("$it", Macro.parse(it).steps.isEmpty()) }
    }

    @Test fun waitIsTypedInSeconds() {
        assertEquals(500, Macro.parseWait("0.5"))
        assertEquals(1500, Macro.parseWait("1,5"))
        assertEquals(Macro.MIN_WAIT, Macro.parseWait("0"))
        assertEquals(Macro.MAX_WAIT, Macro.parseWait("99999"))
        assertNull(Macro.parseWait(""))
        assertNull(Macro.parseWait("."))
    }

    @Test fun waitIsShownWithoutNeedlessZeros() {
        assertEquals(listOf("0.05", "0.5", "2", "1.25"), listOf(50, 500, 2000, 1250).map(Macro::formatWait))
    }

    @Test fun placedButtonsTouchAndOthersPressTheirKey() {
        val spots = noSpots.toMutableList().also { it[1] = spot }
        val macro = macro(Macro.Press(1, 500), Macro.Press(0, 2560), times = 300)
        assertArrayEquals(
            bytes(11, 1, 0x2C, 0, 0xFF, 0xFF, 0, 0, 0, 50, 0x2B, 0, 0, 0, 0, 1, 0),
            WifiProtocol.macro(macro, spots),
        )
    }

    @Test fun volumeKeyWithoutAPlaceIsLeftOut() {
        val macro = macro(Macro.Press(TouchButtons.VOLUME_UP, 500))
        assertArrayEquals(bytes(11, 0, 0), WifiProtocol.macro(macro, noSpots))
    }

    @Test fun theLongestMacroFitsAFrame() {
        val groups = List(4) { Macro.Group(listOf(Macro.Press(1, 500)), times = 2) }
        val macro = Macro(groups + Macro.Group(List(Macro.MAX_ROWS - 9) { Macro.Press(1, 500) }, times = 2))
        assertTrue(WifiProtocol.macro(macro, noSpots).size + 16 <= 255)
    }

    @Test fun stateIsToldApartFromPings() {
        assertEquals(true, WifiProtocol.macroState(bytes(11, 1)))
        assertEquals(false, WifiProtocol.macroState(bytes(11, 0)))
        assertNull(WifiProtocol.macroState(bytes(10, 1)))
        assertNull(WifiProtocol.macroState(bytes(11)))
    }

    @Test fun movesSurviveSaving() {
        val macro = macro(Macro.Press(1, 500), Macro.Move(MoveDirection.DOWN_LEFT, 2500, 50))
        assertEquals(macro, Macro.parse(macro.format()))
    }

    @Test fun brokenMoveEmptiesTheMacro() {
        listOf("0;m8 500 500", "0;m-1 500 500", "0;m1 500", "0;m1 1 500", "0;m 500 500").forEach {
            assertTrue(it, Macro.parse(it).steps.isEmpty())
        }
    }

    /** TestMacroMovesWithKeys in the receiver reads the same bytes. */
    @Test fun moveSendsItsDirectionAndTime() {
        val macro = macro(Macro.Move(MoveDirection.UP, 3000, 500), Macro.Move(MoveDirection.UP_LEFT, 2560, 500))
        assertArrayEquals(
            bytes(11, 0, 0, 0xF0, 1, 0x2C, 0, 0, 0, 50, 0xF7, 1, 0, 0, 0, 0, 50),
            WifiProtocol.macro(macro, noSpots),
        )
    }

    @Test fun movePadPlaceOrKeys() {
        assertArrayEquals(bytes(12, 0xFF, 0xFF, 0, 0, 0x33, 0x33), WifiProtocol.macroPlace(TouchSpot(1f, 0f, 0.2f)))
        assertArrayEquals(bytes(12, 0, 0, 0, 0, 0, 0), WifiProtocol.macroPlace(null))
        assertEquals(2, WifiProtocol.macroLevel(bytes(12, 2)))
        assertNull(WifiProtocol.macroLevel(bytes(11, 1)))
    }

    private val press = Macro.Press(0, 500)
    private val move = Macro.Move(MoveDirection.UP, 3000, 500)
    private val grouped = Macro(listOf(Macro.Group(listOf(press), times = 5), Macro.Group(listOf(move))), times = 2)

    @Test fun groupsSurviveSaving() {
        assertEquals(grouped, Macro.parse(grouped.format()))
        assertEquals(listOf(press, move), grouped.steps)
    }

    @Test fun macroSavedBeforeGroupsIsOneGroup() {
        assertEquals(macro(press, move, times = 3), Macro.parse("3;0 500;m0 3000 500"))
    }

    @Test fun brokenGroupEmptiesTheMacro() {
        listOf("0;g0;1 500", "0;g;1 500", "0;g99999;1 500", "0;gx;1 500").forEach { assertTrue(it, Macro.parse(it).steps.isEmpty()) }
    }

    /** TestMacroRepeatsEachGroupByItself in the receiver reads the same kind of steps. */
    @Test fun groupsAreSentWithTheirTimes() {
        assertArrayEquals(
            bytes(11, 0, 2, 0xF8, 0, 5, 0, 0, 0, 0, 0x2B, 0, 0, 0, 0, 0, 50, 0xF8, 0, 1, 0, 0, 0, 0, 0xF0, 1, 0x2C, 0, 0, 0, 50),
            WifiProtocol.macro(grouped, noSpots),
        )
    }

    @Test fun receiverNeedsToBeNewEnoughOnlyForWhatTheMacroUses() {
        assertEquals(0, macro(press).level)
        assertEquals(1, macro(press, move).level)
        assertEquals("groups that play once are sent as plain steps", 1, Macro(listOf(Macro.Group(listOf(press)), Macro.Group(listOf(move)))).level)
        assertEquals(2, Macro(listOf(Macro.Group(listOf(press), times = 2))).level)
    }
}
