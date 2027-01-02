package dev.btkb

/** Controls a PC running btkb-receiver. Reconnects by itself while the app is on screen. */
class WifiKeyboard(
    private val store: Store,
    private val newClient: (onEvent: (WifiClient.Event) -> Unit) -> Client,
    private val search: (name: String, done: (WifiDiscovery.Pc?) -> Unit) -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val onChange: () -> Unit,
) : KeyboardLink {
    /** One connection. Its events must arrive on the main thread. */
    interface Client {
        fun connect(address: String, code: String)
        fun send(message: ByteArray)
        fun close()
    }

    interface Store {
        var address: String?
        var code: String?
        var name: String?
    }

    override var status = Status.READY
        private set
    override var capsLock = false
        private set
    override val hostName get() = store.name ?: store.address
    val isPaired get() = store.address != null && store.code != null

    private var client: Client? = null
    private var onPicked: ((Pair<Float, Float>?) -> Unit)? = null
    private var onScreen = false
    private var disconnectedByUser = false
    private var failures = 0
    private val delays = Delay()

    /** How long the PC takes to answer, in milliseconds. Null until known. */
    val delay get() = delays.range

    /** Whether the PC plays a macro. Null until it says so, which receivers before 1.8 never do. */
    var macroRunning: Boolean? = null
        private set

    /** The highest [Macro.level] the PC can play. */
    var macroLevel = 0
        private set

    /** Follow a new address only once per attempt: a PC with two would send us in circles. */
    private var followed = false

    /** Changes with every attempt, so that late answers to an older one are ignored. */
    private var attempt = 0

    fun pair(address: String, code: String, name: String?) {
        store.address = address
        store.code = code
        store.name = name
        connect()
    }

    override fun start() {
        onScreen = true
        if (!disconnectedByUser && status != Status.CONNECTED && status != Status.CONNECTING) connect()
    }

    override fun pause() {
        onScreen = false
    }

    fun connect() {
        disconnectedByUser = false
        failures = 0
        if (isPaired) open(Status.CONNECTING)
    }

    override fun stop() {
        attempt++
        client?.close()
        client = null
        update(Status.READY)
    }

    override fun disconnect() {
        disconnectedByUser = true
        stop()
    }

    override fun sendKeys(report: ByteArray) = send(WifiProtocol.keys(report))
    override fun sendMouse(report: MouseReport) = send(WifiProtocol.mouse(report))
    fun sendTouch(report: TouchReport) = send(WifiProtocol.touch(report))
    fun sendCamera(report: TouchReport) = send(WifiProtocol.camera(report))
    fun sendTap(number: Int, held: Boolean, at: TouchSpot) = send(WifiProtocol.tap(number, held, at))
    fun showRing(spot: TouchSpot?) = send(WifiProtocol.ring(spot))
    /** Without a [moveSpot], moving presses W, A, S and D. */
    fun startMacro(macro: Macro, spots: List<TouchSpot?>, moveSpot: TouchSpot?) {
        if (macro.steps.any { it is Macro.Move }) send(WifiProtocol.macroPlace(moveSpot))
        send(WifiProtocol.macro(macro, spots))
    }

    fun stopMacro() = startMacro(Macro(), emptyList(), null)
    override fun sendMedia(usage: Int) = send(WifiProtocol.media(usage))
    override fun sendText(text: String): Int {
        WifiProtocol.text(text).forEach(::send)
        return 0
    }

    /** Asks for a tap on the PC's screen. [done] gets the place, or null when the connection ends first. */
    fun pick(done: (Pair<Float, Float>?) -> Unit) {
        if (status != Status.CONNECTED) {
            done(null)
            return
        }
        onPicked = done
        send(WifiProtocol.pick(true))
    }

    fun stopPick() {
        if (onPicked != null) send(WifiProtocol.pick(false))
        onPicked = null
    }

    private fun picked(place: Pair<Float, Float>?) {
        val done = onPicked ?: return
        onPicked = null
        done(place)
    }

    private fun send(message: ByteArray) {
        if (status == Status.CONNECTED) client?.send(message)
    }

    private fun open(shown: Status) {
        val address = store.address ?: return
        val code = store.code ?: return
        client?.close()
        val mine = ++attempt
        client = newClient { event -> if (mine == attempt) handle(event) }
        update(shown)
        client?.connect(address, code)
    }

    private fun handle(event: WifiClient.Event) {
        when (event) {
            WifiClient.Event.Connected -> {
                failures = 0
                followed = false
                update(Status.CONNECTED)
                send(WifiProtocol.askMacro())
                send(WifiProtocol.askMacroLevel())
            }
            is WifiClient.Event.Leds -> {
                capsLock = event.capsLock
                onChange()
            }
            is WifiClient.Event.Delay -> {
                delays.add(event.ms)
                onChange()
            }
            is WifiClient.Event.Macro -> {
                macroRunning = event.running
                onChange()
            }
            is WifiClient.Event.MacroLevel -> macroLevel = event.level
            is WifiClient.Event.Picked -> picked(event.x to event.y)
            WifiClient.Event.WrongCode -> update(Status.WRONG_CODE)
            WifiClient.Event.Outdated -> update(Status.OUTDATED)
            WifiClient.Event.Lost -> {
                if (status == Status.CONNECTED) update(Status.UNREACHABLE)
                findAgain()
            }
        }
    }

    /** Routers hand out new addresses, so look for the same PC by name as well. */
    private fun findAgain() {
        val name = store.name
        if (name == null || followed) {
            retryLater()
            return
        }
        val mine = attempt
        search(name) { pc ->
            if (mine != attempt) return@search
            if (pc == null || pc.address == store.address) {
                retryLater()
            } else {
                store.address = pc.address
                followed = true
                open(status)
            }
        }
    }

    private fun retryLater() {
        update(Status.UNREACHABLE)
        followed = false
        if (!onScreen) return
        val mine = attempt
        schedule(RETRY_MS[failures.coerceAtMost(RETRY_MS.lastIndex)]) {
            if (mine == attempt && onScreen) open(Status.UNREACHABLE)
        }
        failures++
    }

    private fun update(newStatus: Status) {
        status = newStatus
        if (newStatus != Status.CONNECTED) {
            capsLock = false
            delays.clear()
            macroRunning = null
            macroLevel = 0
        }
        onChange()
        if (newStatus != Status.CONNECTED) picked(null)
    }

    private companion object {
        val RETRY_MS = longArrayOf(500, 1000, 2000, 4000)
    }
}
