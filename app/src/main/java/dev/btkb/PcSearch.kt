package dev.btkb

import kotlin.concurrent.thread

/**
 * Looks for PCs again and again until [stop]. Each time a new one turns up, [onFound] gets
 * all of them so far, on a background thread.
 */
class PcSearch(
    private val lookOnce: () -> List<WifiDiscovery.Pc> = { WifiDiscovery.findAll() },
    private val pauseMs: Long = 1500,
    private val onFound: (List<WifiDiscovery.Pc>) -> Unit,
) {
    /** The token of the running search, or null. */
    @Volatile private var running: Any? = null

    @Synchronized fun start() {
        if (running != null) return
        val mine = Any()
        running = mine
        thread(isDaemon = true) {
            var known = emptyList<WifiDiscovery.Pc>()
            while (running === mine) {
                val news = lookOnce() - known.toSet()
                if (running !== mine) return@thread
                if (news.isNotEmpty()) {
                    known = known + news
                    onFound(known)
                }
                Thread.sleep(pauseMs)
            }
        }
    }

    @Synchronized fun stop() {
        running = null
    }
}
