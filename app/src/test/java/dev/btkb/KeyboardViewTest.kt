package dev.btkb

import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyboardViewTest {
    private val sent = mutableListOf<String>()
    private lateinit var view: KeyboardView

    // 1500 x 600: one unit is 100 px wide, one row is 100 px tall.
    private val q = 200f to 250f
    private val a = 220f to 350f
    private val shift = 50f to 450f
    private val fn = 1100f to 550f
    private val left = 1250f to 550f

    @Before fun setUp() {
        view = KeyboardView(RuntimeEnvironment.getApplication())
        view.layout(0, 0, 1500, 600)
        view.send = { r -> sent += "${r[0]}:" + r.drop(2).filter { it != 0.toByte() }.joinToString(",") }
    }

    private fun touch(action: Int, vararg points: Pair<Float, Float>, index: Int = 0) {
        val props = Array(points.size) { PointerProperties().apply { id = it } }
        val coords = Array(points.size) { PointerCoords().apply { x = points[it].first; y = points[it].second } }
        val masked = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        view.dispatchTouchEvent(MotionEvent.obtain(0, 10, masked, points.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0))
    }

    private fun tap(p: Pair<Float, Float>) {
        touch(MotionEvent.ACTION_DOWN, p)
        touch(MotionEvent.ACTION_UP, p)
    }

    @Test fun tapSendsPressThenRelease() {
        tap(q)
        assertEquals(listOf("0:20", "0:"), sent)
    }

    @Test fun twoFingersHoldShiftAndLetter() {
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, a, index = 1)
        touch(MotionEvent.ACTION_POINTER_UP, shift, a, index = 1)
        touch(MotionEvent.ACTION_UP, shift)
        assertEquals(listOf("2:", "2:4", "2:", "0:"), sent)
    }

    @Test fun slidingOffAKeyStillReleasesIt() {
        touch(MotionEvent.ACTION_DOWN, q)
        touch(MotionEvent.ACTION_UP, a)
        assertEquals(listOf("0:20", "0:"), sent)
    }

    @Test fun fnSwitchesTheLayerWithoutSendingAnything() {
        tap(fn)
        assertEquals(emptyList<String>(), sent)
        tap(left)
        assertEquals(listOf("0:74", "0:"), sent)
    }

    @Test fun fnTappedAgainReturnsToArrows() {
        tap(fn)
        tap(fn)
        tap(left)
        assertEquals(listOf("0:80", "0:"), sent)
    }

    @Test fun keyHeldWhileFnTogglesReleasesTheSameUsage() {
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_POINTER_DOWN, left, fn, index = 1)
        touch(MotionEvent.ACTION_POINTER_UP, left, fn, index = 1)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals(listOf("0:80", "0:"), sent)
    }

    @Test fun cancelledTouchReleasesEverything() {
        touch(MotionEvent.ACTION_DOWN, q)
        touch(MotionEvent.ACTION_CANCEL, q)
        assertEquals("0:", sent.last())
    }

    @Test fun releaseAllWithNothingPressedSendsNothing() {
        view.releaseAll()
        assertEquals(emptyList<String>(), sent)
    }
}
