package dev.btkb

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper

/** Registers the phone as a Bluetooth keyboard, mouse and media remote. All callbacks run on the main thread. */
@SuppressLint("MissingPermission") // MainActivity calls in only after the permissions are granted.
class HidKeyboard(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val onChange: () -> Unit,
) : KeyboardLink {
    override var status = Status.STARTING
        private set
    override val hostName get() = host?.let { it.name ?: it.address }
    override var capsLock = false
        private set

    private var host: BluetoothDevice? = null
    private var lastReport = ByteArray(8)
    private val prefs = context.getSharedPreferences("btkb", Context.MODE_PRIVATE)
    private var hid: BluetoothHidDevice? = null
    private val main = Handler(Looper.getMainLooper())
    private val wheel = WheelSteps()
    private val hwheel = WheelSteps()

    /** Reports that type a text, sent one at a time so that the Bluetooth queue cannot overflow. */
    private val typing = ArrayDeque<ByteArray>()

    /** True between [start] and [stop]. */
    private var wanted = false

    /** True once the proxy was requested. Android reconnects it by itself after Bluetooth restarts. */
    private var bound = false
    private var registered = false

    /** Safe to call repeatedly. Android drops the registration while the app is in the background. */
    override fun start() {
        wanted = true
        if (hid != null) {
            register()
        } else if (!bound) {
            bound = adapter.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
            if (!bound) update(Status.UNSUPPORTED)
        }
    }

    /** Android drops the registration by itself. */
    override fun pause() = Unit

    override fun stop() {
        wanted = false
        typing.clear()
        val proxy = hid ?: return // still binding: onServiceConnected closes it
        host?.let { proxy.disconnect(it) }
        proxy.unregisterApp()
        close(proxy)
        status = Status.STARTING
        host = null
    }

    private fun close(proxy: BluetoothProfile) {
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
        hid = null
        bound = false
        registered = false
    }

    fun pairedDevices(): List<BluetoothDevice> = adapter.bondedDevices.orEmpty().sortedBy { it.name.orEmpty() }

    fun connect(device: BluetoothDevice) {
        if (hid?.connect(device) == true) update(Status.CONNECTING, device)
    }

    override fun disconnect() {
        host?.let { hid?.disconnect(it) }
    }

    override fun sendKeys(report: ByteArray) {
        lastReport = report
        send(HidReport.KEYBOARD_ID, report)
    }

    override fun sendMouse(report: MouseReport) =
        send(HidReport.MOUSE_ID, HidReport.mouse(report, wheel.add(report.wheel), hwheel.add(report.hwheel)))

    override fun sendMedia(usage: Int) {
        send(HidReport.MEDIA_ID, HidReport.media(usage))
        send(HidReport.MEDIA_ID, HidReport.media(0))
    }

    override fun sendText(text: String): Int {
        val strokes = text.map(AsciiKeys::stroke)
        val idle = typing.isEmpty()
        for (stroke in strokes.filterNotNull()) typing += KeyState().chord(stroke.modifiers, stroke.usage)
        if (idle) typeNext()
        return strokes.count { it == null }
    }

    private fun typeNext() {
        sendKeys(typing.removeFirstOrNull() ?: return)
        main.postDelayed(::typeNext, TYPING_MS)
    }

    private fun send(id: Int, report: ByteArray) {
        if (status == Status.CONNECTED) hid?.sendReport(host, id, report)
    }

    private fun register() {
        if (registered) return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "BTKB", "Phone keyboard", "BTKB", BluetoothHidDevice.SUBCLASS1_COMBO, HidReport.DESCRIPTOR,
        )
        registered = hid?.registerApp(sdp, null, null, context.mainExecutor, callback) == true
        if (!registered) update(Status.BLOCKED)
    }

    private fun update(newStatus: Status, device: BluetoothDevice? = null) {
        status = newStatus
        host = device
        if (newStatus != Status.CONNECTED) {
            capsLock = false
            typing.clear()
        }
        onChange()
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (!wanted) {
                close(proxy)
                return
            }
            hid = proxy as BluetoothHidDevice
            register()
        }

        override fun onServiceDisconnected(profile: Int) {
            hid = null
            registered = false
            update(Status.STARTING)
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            if (!isRegistered) {
                update(Status.STARTING)
                // This can arrive late, after the app is back on screen, so try again.
                main.postDelayed({ if (wanted && hid != null) register() }, RETRY_MS)
                return
            }
            update(Status.READY)
            // Windows waits for a keyboard to reconnect by itself, so do that for the last PC.
            val last = prefs.getString(LAST_HOST, null) ?: return
            pairedDevices().firstOrNull { it.address == last }?.let { connect(it) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    prefs.edit().putString(LAST_HOST, device.address).apply()
                    update(Status.CONNECTED, device)
                }
                BluetoothProfile.STATE_CONNECTING -> update(Status.CONNECTING, device)
                BluetoothProfile.STATE_DISCONNECTED -> if (host == null || host == device) update(Status.READY)
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && id.toInt() == HidReport.KEYBOARD_ID) {
                hid?.replyReport(device, type, id, lastReport)
            } else {
                hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            readLeds(data)
        }

        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) = readLeds(data)

        private fun readLeds(data: ByteArray) {
            capsLock = HidReport.capsLock(data)
            onChange()
        }
    }

    companion object {
        const val LAST_HOST = "last_host"
        private const val RETRY_MS = 1000L
        private const val TYPING_MS = 12L
    }
}
