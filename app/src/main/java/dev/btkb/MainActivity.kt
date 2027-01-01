package dev.btkb

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.concurrent.thread

@SuppressLint("MissingPermission") // Every Bluetooth call sits behind hasPermissions().
class MainActivity : Activity() {
    private lateinit var keyboardView: KeyboardView
    private lateinit var statusText: TextView
    private lateinit var modeButton: Button
    private lateinit var pairButton: Button
    private lateinit var connectButton: Button
    private lateinit var wifi: WifiKeyboard

    /** Null when the phone has no Bluetooth. */
    private var hid: HidKeyboard? = null
    private var useWifi = false
    private val link: KeyboardLink? get() = if (useWifi) wifi else hid

    private val adapter: BluetoothAdapter? by lazy { getSystemService(BluetoothManager::class.java)?.adapter }
    private val prefs by lazy { getSharedPreferences("btkb", MODE_PRIVATE) }

    private val permissions =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            emptyArray()
        }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!useWifi) startLink()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        useWifi = prefs.getBoolean(USE_WIFI, false)
        setContentView(buildLayout())
        hideSystemBars()
        wifi = WifiKeyboard(this) { if (useWifi) render() }
        hid = adapter?.let { HidKeyboard(this, it) { if (!useWifi) render() } }
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        if (savedInstanceState == null && !useWifi && hid != null && !hasPermissions()) {
            requestPermissions(permissions, REQUEST_ON_LAUNCH)
        }
    }

    override fun onStart() {
        super.onStart()
        startLink()
    }

    override fun onStop() {
        keyboardView.releaseAll()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(bluetoothReceiver)
        stopLink()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() else keyboardView.releaseAll()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (hasPermissions()) {
            startLink()
        } else if (requestCode == REQUEST_ON_TAP && permissions.none { shouldShowRequestPermissionRationale(it) }) {
            // Android no longer shows the prompt after repeated refusals.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private fun hasPermissions() =
        permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun bluetoothReady() = hasPermissions() && adapter?.isEnabled == true

    private fun startLink() {
        if (useWifi || bluetoothReady()) link?.start()
        render()
    }

    private fun stopLink() {
        if (useWifi || hasPermissions()) link?.stop()
    }

    private fun switchMode() {
        keyboardView.releaseAll()
        stopLink()
        useWifi = !useWifi
        prefs.edit().putBoolean(USE_WIFI, useWifi).apply()
        startLink()
    }

    /** Asks for whatever is missing. Returns true when Bluetooth can be used now. */
    private fun ensureBluetooth(): Boolean {
        if (!hasPermissions()) {
            requestPermissions(permissions, REQUEST_ON_TAP)
        } else if (adapter?.isEnabled != true) {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            return true
        }
        return false
    }

    private fun pair() {
        if (useWifi) pairWifi() else if (ensureBluetooth()) pairBluetooth()
    }

    private fun pairBluetooth() {
        AlertDialog.Builder(this)
            .setTitle(R.string.pair_title)
            .setMessage(getString(R.string.pair_steps, adapter?.name ?: Build.MODEL))
            .setPositiveButton(R.string.pair_visible) { _, _ ->
                startActivity(
                    Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_SECONDS),
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pairWifi() {
        val space = (20 * resources.displayMetrics.density).toInt()
        val search = TextView(this).apply { setText(R.string.wifi_searching) }
        val address = dialogField(R.string.wifi_address, InputType.TYPE_TEXT_VARIATION_URI)
        val code = dialogField(R.string.wifi_code, InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(TextView(context).apply { setText(R.string.wifi_steps) })
            addView(search)
            addView(address)
            addView(code)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.wifi_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(R.string.connect, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
        var found: WifiDiscovery.Pc? = null
        // Set here, not in the builder, so that a typing mistake keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typedAddress = address.text.toString().trim()
            val typedCode = code.text.toString()
            if (typedAddress.isEmpty()) {
                address.error = getString(R.string.wifi_address_missing)
            } else if (!WifiProtocol.isCode(typedCode)) {
                code.error = getString(R.string.wifi_code_invalid)
            } else {
                wifi.pair(typedAddress, typedCode, found?.takeIf { it.address == typedAddress }?.name)
                dialog.dismiss()
            }
        }
        thread {
            val pc = WifiDiscovery.find(name = null)
            runOnUiThread {
                found = pc
                search.text = if (pc == null) getString(R.string.wifi_not_found) else getString(R.string.wifi_found, pc.name)
                if (pc != null && address.text.isEmpty()) {
                    address.setText(pc.address)
                    code.requestFocus()
                }
            }
        }
    }

    private fun dialogField(hintText: Int, type: Int) = EditText(this).apply {
        setHint(hintText)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or type
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isSingleLine = true
    }

    private fun connectOrDisconnect() {
        val status = link?.status
        when {
            status == Status.CONNECTING || status == Status.CONNECTED -> link?.disconnect()
            useWifi -> if (wifi.isPaired) wifi.connect() else pairWifi()
            ensureBluetooth() -> chooseBluetoothPc()
        }
    }

    private fun chooseBluetoothPc() {
        val hid = hid ?: return
        val devices = hid.pairedDevices()
        if (devices.isEmpty()) {
            pairBluetooth()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.connect_title)
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i -> hid.connect(devices[i]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun render() {
        val status = link?.status
        statusText.text = if (useWifi) wifiStatus() else bluetoothStatus()
        modeButton.setText(if (useWifi) R.string.use_bluetooth else R.string.use_wifi)
        val linked = status == Status.CONNECTING || status == Status.CONNECTED
        connectButton.setText(if (linked) R.string.disconnect else R.string.connect)
        val usable = useWifi || hid != null &&
            (!bluetoothReady() || status != Status.STARTING && status != Status.UNSUPPORTED && status != Status.BLOCKED)
        pairButton.isEnabled = usable
        connectButton.isEnabled = usable
        keyboardView.capsLock = link?.capsLock == true
    }

    private fun wifiStatus(): String {
        val pc = wifi.hostName
        return when (wifi.status) {
            Status.CONNECTING -> getString(R.string.status_connecting, pc)
            Status.CONNECTED -> getString(R.string.status_connected, pc)
            Status.UNREACHABLE -> getString(R.string.status_wifi_unreachable, pc)
            Status.WRONG_CODE -> getString(R.string.status_wifi_wrong_code)
            else -> if (wifi.isPaired) getString(R.string.status_wifi_ready, pc) else getString(R.string.status_wifi_new)
        }
    }

    private fun bluetoothStatus(): String {
        val hid = hid ?: return getString(R.string.status_unsupported)
        if (!hasPermissions()) return getString(R.string.status_permission)
        if (adapter?.isEnabled != true) return getString(R.string.status_bluetooth_off)
        return when (hid.status) {
            Status.STARTING -> getString(R.string.status_starting)
            Status.UNSUPPORTED -> getString(R.string.status_unsupported)
            Status.BLOCKED -> getString(R.string.status_blocked)
            Status.CONNECTING -> getString(R.string.status_connecting, hid.hostName)
            Status.CONNECTED -> getString(R.string.status_connected, hid.hostName)
            else -> getString(R.string.status_ready)
        }
    }

    private fun buildLayout(): View {
        val density = resources.displayMetrics.density
        val barHeight = (48 * density).toInt()
        val side = (12 * density).toInt()

        keyboardView = KeyboardView(this) { link?.send(it) }
        keyboardView.sticky = prefs.getBoolean(STICKY, true)

        statusText = TextView(this).apply {
            textSize = 14f
            maxLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        modeButton = barButton(R.string.use_wifi) { switchMode() }
        pairButton = barButton(R.string.pair) { pair() }
        connectButton = barButton(R.string.connect) { connectOrDisconnect() }
        val stickySwitch = Switch(this).apply {
            setText(R.string.sticky)
            switchPadding = side / 2
            isChecked = keyboardView.sticky
            setOnCheckedChangeListener { _, on ->
                keyboardView.sticky = on
                prefs.edit().putBoolean(STICKY, on).apply()
            }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, 0, side, 0)
            addView(statusText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(modeButton, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(pairButton, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(connectButton, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(stickySwitch, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, barHeight))
            addView(keyboardView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                insets.displayCutout.let {
                    v.setPadding(it?.safeInsetLeft ?: 0, it?.safeInsetTop ?: 0, it?.safeInsetRight ?: 0, it?.safeInsetBottom ?: 0)
                }
                insets
            }
        }
    }

    private fun barButton(text: Int, onClick: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(text)
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    @Suppress("DEPRECATION") // The replacement needs API 30.
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.apply {
                hide(WindowInsets.Type.systemBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private companion object {
        const val REQUEST_ON_LAUNCH = 1
        const val REQUEST_ON_TAP = 2
        const val VISIBLE_SECONDS = 120
        const val STICKY = "sticky"
        const val USE_WIFI = "use_wifi"
    }
}
