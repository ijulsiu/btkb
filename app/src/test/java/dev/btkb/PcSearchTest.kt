package dev.btkb

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class PcSearchTest {
    private val ally = WifiDiscovery.Pc("ALLY-X", "10.0.0.5")
    private val desk = WifiDiscovery.Pc("DESK", "10.0.0.6")
    private val answers = LinkedBlockingQueue<List<WifiDiscovery.Pc>>()
    private val found = LinkedBlockingQueue<List<WifiDiscovery.Pc>>()
    private val search = PcSearch(lookOnce = { answers.take() }, pauseMs = 1) { found += it }

    @After fun stop() = search.stop()

    private fun next() = found.poll(2, TimeUnit.SECONDS)

    @Test fun keepsLookingUntilAPcAppears() {
        search.start()
        answers += listOf(emptyList(), emptyList(), listOf(ally))
        assertEquals(listOf(ally), next())
    }

    @Test fun collectsEveryPcAndReportsOnlyNews() {
        search.start()
        answers += listOf(listOf(ally), listOf(ally), emptyList(), listOf(desk, ally))
        assertEquals(listOf(ally), next())
        assertEquals(listOf(ally, desk), next())
        assertNull(found.poll(100, TimeUnit.MILLISECONDS))
    }

    @Test fun nothingIsReportedAfterStop() {
        search.start()
        search.stop()
        answers += listOf(listOf(ally))
        assertNull(found.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test fun canStartAgain() {
        search.start()
        search.stop()
        search.start()
        answers += listOf(listOf(ally), listOf(ally))
        assertEquals(listOf(ally), next())
    }

    @Test fun startingTwiceSearchesOnce() {
        search.start()
        search.start()
        answers += listOf(listOf(ally), listOf(ally), listOf(ally))
        assertEquals(listOf(ally), next())
        assertNull(found.poll(200, TimeUnit.MILLISECONDS))
    }
}
