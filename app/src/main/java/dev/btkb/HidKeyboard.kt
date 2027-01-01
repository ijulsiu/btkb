package dev.btkb

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

/** Registers the phone as a Bluetooth HID keyboard. All callbacks run on the main thread. */
@SuppressLint("MissingPermission") // MainActivity calls in only after the permissions are granted.
class HidKeyboard(
    private val context: Context,
    private val currentReport: () -> ByteArray,
    private val onChange: () -> Unit,
) {
    enum class Status { STARTING, UNSUPPORTED, BLOCKED, READY, CONNECTING, CONNECTED }

    var status = Status.STARTING
        private set
    var host: BluetoothDevice? = null
        private set
    var capsLock = false
        private set

    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private val prefs = context.getSharedPreferences("btkb", Context.MODE_PRIVATE)
    private var hid: BluetoothHidDevice? = null
    private var binding = false
    private var registered = false

    /** Safe to call repeatedly. Android drops the registration while the app is in the background. */
    fun start() {
        if (hid != null) {
            register()
        } else if (!binding) {
            binding = adapter.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
            if (!binding) update(Status.UNSUPPORTED)
        }
    }

    fun stop() {
        val proxy = hid ?: return
        host?.let { proxy.disconnect(it) }
        proxy.unregisterApp()
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
        hid = null
        binding = false
        registered = false
    }

    fun pairedDevices(): List<BluetoothDevice> = adapter.bondedDevices.orEmpty().sortedBy { it.name.orEmpty() }

    fun connect(device: BluetoothDevice) {
        if (hid?.connect(device) == true) update(Status.CONNECTING, device)
    }

    fun disconnect() {
        host?.let { hid?.disconnect(it) }
    }

    fun send(report: ByteArray) {
        if (status == Status.CONNECTED) hid?.sendReport(host, HidReport.ID, report)
    }

    private fun register() {
        if (registered) return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "BTKB", "Phone keyboard", "BTKB", BluetoothHidDevice.SUBCLASS1_KEYBOARD, HidReport.DESCRIPTOR,
        )
        registered = hid?.registerApp(sdp, null, null, context.mainExecutor, callback) == true
        if (!registered) update(Status.BLOCKED)
    }

    private fun update(newStatus: Status, device: BluetoothDevice? = null) {
        status = newStatus
        host = device
        if (newStatus != Status.CONNECTED) capsLock = false
        onChange()
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            hid = proxy as BluetoothHidDevice
            register()
        }

        override fun onServiceDisconnected(profile: Int) {
            hid = null
            binding = false
            registered = false
            update(Status.STARTING)
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            if (!isRegistered) {
                update(Status.STARTING)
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
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                hid?.replyReport(device, type, id, currentReport())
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

    private companion object {
        const val LAST_HOST = "last_host"
    }
}
