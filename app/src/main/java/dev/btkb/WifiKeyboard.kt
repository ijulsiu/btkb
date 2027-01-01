package dev.btkb

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

/** Sends key reports to btkb-receiver on a PC in the same network. */
class WifiKeyboard(context: Context, private val onChange: () -> Unit) : KeyboardLink {
    override var status = Status.READY
        private set
    override var capsLock = false
        private set
    override val hostName get() = prefs.getString(NAME, null) ?: address

    private val prefs = context.getSharedPreferences("btkb", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val address get() = prefs.getString(ADDRESS, null)
    private val code get() = prefs.getString(CODE, null)
    private var client: WifiClient? = null

    val isPaired get() = address != null && code != null

    fun pair(address: String, code: String, name: String?) {
        prefs.edit().putString(ADDRESS, address).putString(CODE, code).putString(NAME, name).apply()
        connect()
    }

    override fun start() {
        if (isPaired && status != Status.CONNECTED && status != Status.CONNECTING) connect()
    }

    fun connect() = connect(searchOnFailure = true)

    override fun stop() = disconnect()

    override fun disconnect() {
        client?.close()
        client = null
        update(Status.READY)
    }

    override fun send(report: ByteArray) {
        if (status == Status.CONNECTED) client?.send(report)
    }

    private fun connect(searchOnFailure: Boolean) {
        val address = address ?: return
        val code = code ?: return
        client?.close()
        lateinit var mine: WifiClient
        mine = WifiClient { event -> main.post { if (client === mine) handle(event, searchOnFailure) } }
        client = mine
        update(Status.CONNECTING)
        mine.connect(address, code)
    }

    private fun handle(event: WifiClient.Event, searchOnFailure: Boolean) {
        when (event) {
            WifiClient.Event.Connected -> update(Status.CONNECTED)
            is WifiClient.Event.Leds -> {
                capsLock = event.capsLock
                onChange()
            }
            WifiClient.Event.WrongCode -> update(Status.WRONG_CODE)
            WifiClient.Event.Lost ->
                if (status == Status.CONNECTING && searchOnFailure) findAgain() else update(Status.UNREACHABLE)
        }
    }

    /** Routers hand out new addresses, so look for the same PC by name before giving up. */
    private fun findAgain() {
        val failed = client
        val name = prefs.getString(NAME, null)
        if (name == null) {
            update(Status.UNREACHABLE)
            return
        }
        thread {
            val pc = WifiDiscovery.find(name)
            main.post {
                if (client !== failed) return@post
                if (pc == null || pc.address == address) {
                    update(Status.UNREACHABLE)
                } else {
                    prefs.edit().putString(ADDRESS, pc.address).apply()
                    connect(searchOnFailure = false)
                }
            }
        }
    }

    private fun update(newStatus: Status) {
        status = newStatus
        if (newStatus != Status.CONNECTED) capsLock = false
        onChange()
    }

    private companion object {
        const val ADDRESS = "wifi_address"
        const val CODE = "wifi_code"
        const val NAME = "wifi_name"
    }
}
