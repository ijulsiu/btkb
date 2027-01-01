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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

@SuppressLint("MissingPermission") // Every Bluetooth call sits behind hasPermissions().
class MainActivity : Activity() {
    private lateinit var keyboardView: KeyboardView
    private lateinit var statusText: TextView
    private lateinit var connectButton: Button
    private lateinit var hid: HidKeyboard

    private val adapter: BluetoothAdapter? by lazy { getSystemService(BluetoothManager::class.java)?.adapter }

    private val permissions =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            emptyArray()
        }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = startIfReady()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildLayout())
        hideSystemBars()
        if (adapter == null) {
            statusText.setText(R.string.status_unsupported)
            connectButton.isEnabled = false
            return
        }
        hid = HidKeyboard(this, { keyboardView.state.report() }, ::render)
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        if (savedInstanceState == null && !hasPermissions()) requestPermissions(permissions, REQUEST_ON_LAUNCH)
    }

    override fun onStart() {
        super.onStart()
        startIfReady()
    }

    override fun onStop() {
        keyboardView.releaseAll()
        super.onStop()
    }

    override fun onDestroy() {
        if (::hid.isInitialized) {
            unregisterReceiver(bluetoothReceiver)
            if (hasPermissions()) hid.stop()
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() else keyboardView.releaseAll()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (hasPermissions()) {
            startIfReady()
        } else if (requestCode == REQUEST_ON_TAP && permissions.none { shouldShowRequestPermissionRationale(it) }) {
            // Android no longer shows the prompt after repeated refusals.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private fun hasPermissions() =
        permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun startIfReady() {
        if (!::hid.isInitialized) return
        if (hasPermissions() && adapter?.isEnabled == true) hid.start()
        render()
    }

    /** Asks for whatever is missing. Returns true when Bluetooth can be used now. */
    private fun ensureBluetooth(): Boolean {
        if (!::hid.isInitialized) return false
        if (!hasPermissions()) {
            requestPermissions(permissions, REQUEST_ON_TAP)
            return false
        }
        if (adapter?.isEnabled != true) {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return false
        }
        return hid.status in listOf(
            HidKeyboard.Status.READY, HidKeyboard.Status.CONNECTING, HidKeyboard.Status.CONNECTED,
        )
    }

    private fun pair() {
        if (!ensureBluetooth()) return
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

    private fun connectOrDisconnect() {
        if (!ensureBluetooth()) return
        if (hid.status != HidKeyboard.Status.READY) {
            hid.disconnect()
            return
        }
        val devices = hid.pairedDevices()
        if (devices.isEmpty()) {
            pair()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.connect_title)
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i -> hid.connect(devices[i]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun render() {
        val name = if (hasPermissions()) hid.host?.let { it.name ?: it.address } else null
        statusText.text = when {
            !hasPermissions() -> getString(R.string.status_permission)
            adapter?.isEnabled != true -> getString(R.string.status_bluetooth_off)
            else -> when (hid.status) {
                HidKeyboard.Status.STARTING -> getString(R.string.status_starting)
                HidKeyboard.Status.UNSUPPORTED -> getString(R.string.status_unsupported)
                HidKeyboard.Status.BLOCKED -> getString(R.string.status_blocked)
                HidKeyboard.Status.READY -> getString(R.string.status_ready)
                HidKeyboard.Status.CONNECTING -> getString(R.string.status_connecting, name)
                HidKeyboard.Status.CONNECTED -> getString(R.string.status_connected, name)
            }
        }
        val linked = hid.status == HidKeyboard.Status.CONNECTING || hid.status == HidKeyboard.Status.CONNECTED
        connectButton.setText(if (linked) R.string.disconnect else R.string.connect)
        keyboardView.capsLock = hid.capsLock
    }

    private fun buildLayout(): View {
        val density = resources.displayMetrics.density
        val barHeight = (48 * density).toInt()
        val side = (12 * density).toInt()
        val prefs = getSharedPreferences("btkb", MODE_PRIVATE)

        keyboardView = KeyboardView(this).apply { send = { if (::hid.isInitialized) hid.send(it) } }
        keyboardView.state.sticky = prefs.getBoolean(STICKY, true)

        statusText = TextView(this).apply {
            textSize = 14f
            maxLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val pairButton = barButton(R.string.pair) { pair() }
        connectButton = barButton(R.string.connect) { connectOrDisconnect() }
        val stickySwitch = Switch(this).apply {
            setText(R.string.sticky)
            switchPadding = side / 2
            isChecked = keyboardView.state.sticky
            setOnCheckedChangeListener { _, on ->
                keyboardView.state.sticky = on
                keyboardView.invalidate()
                prefs.edit().putBoolean(STICKY, on).apply()
            }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, 0, side, 0)
            addView(statusText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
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
    }
}
