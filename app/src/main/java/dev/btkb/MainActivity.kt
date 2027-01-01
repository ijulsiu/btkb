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
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

@SuppressLint("MissingPermission") // Every Bluetooth call sits behind hasPermissions().
class MainActivity : Activity() {
    private lateinit var keyboardView: KeyboardView
    private lateinit var statusText: TextView
    private lateinit var connectButton: Button
    private lateinit var moreButton: Button
    private lateinit var shortcutRow: View
    private lateinit var touchpadView: TouchpadView
    private lateinit var padsView: PadsView
    private lateinit var textPanel: TextPanel
    private lateinit var tabs: Map<Panel, Button>
    private lateinit var wifi: WifiKeyboard

    /** Null when the phone has no Bluetooth. */
    private var hid: HidKeyboard? = null
    private var useWifi = false
    private val link: KeyboardLink? get() = if (useWifi) wifi else hid
    private var panel = Panel.KEYS

    /** Runs while no PC is paired. Opens pairing once per start of the app, so that Cancel means no. */
    private val firstSearch = PcSearch { pcs ->
        runOnUiThread {
            if (pairingOffered || !shouldSearch()) return@runOnUiThread
            pairingOffered = true
            pairWifi(pcs)
        }
    }
    private var pairingOffered = false
    private var onScreen = false
    private var pairing = false
    private val updater by lazy { Updater(this) }

    private enum class Panel(val title: Int) {
        KEYS(R.string.panel_keys),
        TOUCHPAD(R.string.panel_touchpad),
        TEXT(R.string.panel_text),
        GAME(R.string.panel_game),
        PADS(R.string.panel_pads),
    }

    private class Shortcut(val label: Int, val action: () -> Unit)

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
        // Wi-Fi works on every phone, so it comes first unless Bluetooth was used before.
        useWifi = prefs.getBoolean(USE_WIFI, !prefs.contains(HidKeyboard.LAST_HOST))
        setContentView(buildLayout())
        hideSystemBars()
        wifi = WifiKeyboard(
            SavedPc(prefs),
            newClient = { onEvent -> WifiClient { event -> runOnUiThread { onEvent(event) } } },
            search = { name, done ->
                thread {
                    val pc = WifiDiscovery.find(name)
                    runOnUiThread { done(pc) }
                }
            },
            schedule = { delay, action -> statusText.postDelayed(action, delay) },
            onChange = { if (useWifi) render() },
        )
        hid = adapter?.let { HidKeyboard(this, it) { if (!useWifi) render() } }
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        if (savedInstanceState == null && !useWifi && hid != null && !hasPermissions()) {
            requestPermissions(permissions, REQUEST_ON_LAUNCH)
        }
        show(Panel.entries.find { it.name == prefs.getString(PANEL, null) } ?: Panel.KEYS)
        if (savedInstanceState == null) updater.checkDaily()
    }

    override fun onStart() {
        super.onStart()
        onScreen = true
        startLink()
    }

    override fun onStop() {
        releaseAll()
        link?.pause()
        onScreen = false
        updateSearch()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(bluetoothReceiver)
        stopLink()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() else releaseAll()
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
        updateSearch()
    }

    private fun shouldSearch() = onScreen && useWifi && !wifi.isPaired && !pairing

    private fun updateSearch() = if (shouldSearch() && !pairingOffered) firstSearch.start() else firstSearch.stop()

    private fun stopLink() {
        if (useWifi || hasPermissions()) link?.stop()
    }

    private fun releaseAll() {
        keyboardView.releaseAll()
        touchpadView.releaseAll()
        padsView.releaseAll()
    }

    private fun show(next: Panel) {
        releaseAll()
        if (panel == Panel.TEXT && next != Panel.TEXT) textPanel.close()
        panel = next
        prefs.edit().putString(PANEL, next.name).apply()
        tabs.forEach { (tab, button) -> button.isSelected = tab == next }
        val game = next == Panel.GAME
        keyboardView.show(
            if (game) GameLayout.rows(gameSlots()) else KeyLayout.rows,
            sticky = !game && prefs.getBoolean(STICKY, true),
            slides = game,
        )
        keyboardView.visibility = visibleIf(game || next == Panel.KEYS)
        touchpadView.visibility = visibleIf(next == Panel.TOUCHPAD)
        textPanel.visibility = visibleIf(next == Panel.TEXT)
        padsView.visibility = visibleIf(next == Panel.PADS)
        padsView.cameraSpeed = cameraSpeed()
        // Text needs the height, and games must not have Alt+F4 within reach.
        shortcutRow.visibility =
            visibleIf(prefs.getBoolean(SHORTCUTS, true) && (next == Panel.KEYS || next == Panel.TOUCHPAD))
        if (next == Panel.TEXT) textPanel.open()
    }

    private fun visibleIf(condition: Boolean) = if (condition) View.VISIBLE else View.GONE

    private fun gameSlots() = GameLayout.parse(prefs.getString(GAME_KEYS, null))

    private fun cameraSpeed() =
        CameraSpeed.entries.find { it.name == prefs.getString(CAMERA_SPEED, null) } ?: CameraSpeed.NORMAL

    private fun chooseCameraSpeed() {
        val names = arrayOf(R.string.speed_slow, R.string.speed_normal, R.string.speed_fast).map(::getString)
        AlertDialog.Builder(this)
            .setTitle(R.string.camera_speed)
            .setSingleChoiceItems(names.toTypedArray(), cameraSpeed().ordinal) { dialog, i ->
                prefs.edit().putString(CAMERA_SPEED, CameraSpeed.entries[i].name).apply()
                padsView.cameraSpeed = cameraSpeed()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun sendText(text: String): Boolean {
        val link = link
        if (link?.status != Status.CONNECTED) {
            Toast.makeText(this, R.string.text_not_connected, Toast.LENGTH_SHORT).show()
            return false
        }
        val skipped = link.sendText(text)
        if (skipped > 0) {
            Toast.makeText(this, resources.getQuantityString(R.plurals.text_skipped, skipped, skipped), Toast.LENGTH_LONG).show()
        }
        return true
    }

    private fun showMore() {
        val linked = link?.status == Status.CONNECTING || link?.status == Status.CONNECTED || link?.status == Status.UNREACHABLE
        PopupMenu(this, moreButton).apply {
            fun add(title: String, checked: Boolean? = null, action: () -> Unit) {
                menu.add(title).apply {
                    isCheckable = checked != null
                    isChecked = checked == true
                    setOnMenuItemClickListener {
                        action()
                        true
                    }
                }
            }
            add(getString(if (useWifi) R.string.use_bluetooth else R.string.use_wifi)) { switchMode() }
            add(getString(R.string.pair)) { pair() }
            if (linked) add(getString(R.string.disconnect)) { link?.disconnect() }
            add(getString(R.string.sticky), prefs.getBoolean(STICKY, true)) { toggle(STICKY) }
            add(getString(R.string.shortcuts), prefs.getBoolean(SHORTCUTS, true)) { toggle(SHORTCUTS) }
            add(getString(R.string.game_keys)) { chooseGameSlot() }
            add(getString(R.string.camera_speed)) { chooseCameraSpeed() }
            add(getString(R.string.update_check, BuildConfig.VERSION_NAME)) { updater.checkNow() }
            show()
        }
    }

    private fun toggle(setting: String) {
        prefs.edit().putBoolean(setting, !prefs.getBoolean(setting, true)).apply()
        show(panel)
    }

    private fun chooseGameSlot() {
        val slots = gameSlots()
        val labels = slots.mapIndexed { i, usage ->
            getString(R.string.game_keys_slot, i + 1, GameLayout.choices.first { it.usage == usage }.label)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.game_keys)
            .setItems(labels.toTypedArray()) { _, slot -> chooseGameKey(slots, slot) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun chooseGameKey(slots: List<Int>, slot: Int) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_keys_pick, slot + 1))
            .setItems(GameLayout.choices.map { it.label }.toTypedArray()) { _, i ->
                val changed = slots.toMutableList().also { it[slot] = GameLayout.choices[i].usage }
                prefs.edit().putString(GAME_KEYS, GameLayout.format(changed)).apply()
                show(Panel.GAME)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun switchMode() {
        releaseAll()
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

    private fun pairWifi(alreadyFound: List<WifiDiscovery.Pc> = emptyList()) {
        pairing = true
        updateSearch()
        val space = (20 * resources.displayMetrics.density).toInt()
        val searchText = TextView(this)
        val choices = RadioGroup(this)
        val address = dialogField(R.string.wifi_address, InputType.TYPE_TEXT_VARIATION_URI)
        val code = dialogField(R.string.wifi_code, InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
            addView(TextView(context).apply { setText(R.string.wifi_steps) })
            addView(searchText)
            addView(choices)
            addView(address)
            addView(code)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.wifi_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(R.string.connect, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
        var found = emptyList<WifiDiscovery.Pc>()
        fun choose(pc: WifiDiscovery.Pc) {
            address.setText(pc.address)
            code.requestFocus()
        }
        fun showFound(pcs: List<WifiDiscovery.Pc>) {
            found = pcs
            searchText.text = when (pcs.size) {
                0 -> getString(R.string.wifi_searching)
                1 -> getString(R.string.wifi_found, pcs[0].name)
                else -> getString(R.string.wifi_found_several)
            }
            if (pcs.size == 1 && address.text.isEmpty()) choose(pcs[0])
            choices.removeAllViews()
            if (pcs.size < 2) return
            for (pc in pcs) {
                val button = RadioButton(this).apply {
                    id = View.generateViewId()
                    text = getString(R.string.wifi_choice, pc.name, pc.address)
                    setOnClickListener { choose(pc) }
                }
                choices.addView(button)
                if (address.text.toString() == pc.address) choices.check(button.id)
            }
        }
        showFound(alreadyFound)
        val search = PcSearch { pcs -> runOnUiThread { if (dialog.isShowing) showFound(pcs) } }
        search.start()
        dialog.setOnDismissListener {
            search.stop()
            pairing = false
            updateSearch()
        }
        // Set here, not in the builder, so that a typing mistake keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typedAddress = address.text.toString().trim()
            val typedCode = code.text.toString()
            if (typedAddress.isEmpty()) {
                address.error = getString(R.string.wifi_address_missing)
            } else if (!WifiProtocol.isCode(typedCode)) {
                code.error = getString(R.string.wifi_code_invalid)
            } else {
                wifi.pair(typedAddress, typedCode, found.find { it.address == typedAddress }?.name)
                dialog.dismiss()
            }
        }
    }

    private fun dialogField(hintText: Int, type: Int) = EditText(this).apply {
        setHint(hintText)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or type
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isSingleLine = true
    }

    /** The one button for the next step: pair, or connect. */
    private fun connect() {
        when {
            useWifi -> if (needsPairing()) pairWifi() else wifi.connect()
            ensureBluetooth() -> chooseBluetoothPc()
        }
    }

    private fun needsPairing() =
        if (useWifi) !wifi.isPaired || wifi.status == Status.WRONG_CODE else !bluetoothReady()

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
        connectButton.setText(if (needsPairing()) R.string.pair else R.string.connect)
        val useless = status == Status.STARTING || status == Status.UNSUPPORTED || status == Status.BLOCKED
        connectButton.visibility = visibleIf(
            status != Status.CONNECTING && status != Status.CONNECTED && (useWifi || hid != null && !(bluetoothReady() && useless)),
        )
        keyboardView.capsLock = link?.capsLock == true
    }

    private fun wifiStatus(): String {
        val pc = wifi.hostName
        return when (wifi.status) {
            Status.CONNECTING -> getString(R.string.status_connecting, pc)
            Status.CONNECTED -> getString(R.string.status_connected, pc)
            Status.UNREACHABLE -> getString(R.string.status_wifi_unreachable, pc)
            Status.WRONG_CODE -> getString(R.string.status_wifi_wrong_code)
            Status.OUTDATED -> getString(R.string.status_wifi_outdated, pc)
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
        val side = dp(12)
        keyboardView = KeyboardView(this) { link?.sendKeys(it) }
        touchpadView = TouchpadView(this) { link?.sendMouse(it) }
        padsView = PadsView(this, { link?.sendKeys(it) }, { link?.sendMouse(it) })
        textPanel = TextPanel(this, ::sendText)
        statusText = TextView(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 3
            // Long messages share the bar with the tabs, so they shrink instead of being cut off.
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        connectButton = barButton(R.string.connect) { connect() }
        moreButton = barButton(R.string.more) { showMore() }
        tabs = Panel.entries.associateWith { tab ->
            barButton(tab.title) { show(tab) }.apply {
                background = tabBackground()
                setPadding(side, 0, side, 0)
            }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, 0, 0, 0)
            addView(statusText, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            (listOf(connectButton) + tabs.values + moreButton).forEach {
                addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            }
        }
        shortcutRow = buildShortcuts()
        val panels = FrameLayout(this).apply {
            addView(keyboardView)
            addView(touchpadView)
            addView(padsView)
            addView(textPanel)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
            addView(shortcutRow, LinearLayout.LayoutParams(MATCH_PARENT, dp(40)))
            addView(panels, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                val cutout = insets.displayCutout
                val covered = coveredEdges(insets)
                v.setPadding(
                    maxOf(cutout?.safeInsetLeft ?: 0, covered.left),
                    maxOf(cutout?.safeInsetTop ?: 0, covered.top),
                    maxOf(cutout?.safeInsetRight ?: 0, covered.right),
                    maxOf(cutout?.safeInsetBottom ?: 0, covered.bottom),
                )
                insets
            }
        }
    }

    /** What the phone's own keyboard covers, and the navigation buttons that Android shows with it. */
    @Suppress("DEPRECATION") // The replacement needs API 30.
    private fun coveredEdges(insets: WindowInsets): Rect {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Rect(0, 0, 0, insets.systemWindowInsetBottom)
        val edges = insets.getInsets(WindowInsets.Type.ime() or WindowInsets.Type.navigationBars())
        return Rect(edges.left, edges.top, edges.right, edges.bottom)
    }

    private fun buildShortcuts(): View {
        fun keys(label: Int, modifiers: Int, usage: Int) = Shortcut(label) { keyboardView.chord(modifiers, usage) }
        fun media(label: Int, usage: Int) = Shortcut(label) { link?.sendMedia(usage) }
        val shortcuts = listOf(
            keys(R.string.shortcut_alt_tab, ALT, 0x2B),
            keys(R.string.shortcut_desktop, WIN, 0x07),
            keys(R.string.shortcut_tasks, CTRL or SHIFT, 0x29),
            keys(R.string.shortcut_close, ALT, 0x3D),
            keys(R.string.shortcut_copy, CTRL, 0x06),
            keys(R.string.shortcut_paste, CTRL, 0x19),
            media(R.string.shortcut_volume_down, 0xEA),
            media(R.string.shortcut_volume_up, 0xE9),
            media(R.string.shortcut_play, 0xCD),
        )
        return LinearLayout(this).apply {
            for (shortcut in shortcuts) {
                val button = barButton(shortcut.label) { shortcut.action() }.apply {
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isSingleLine = true
                }
                addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** The open panel has a filled tab. */
    private fun tabBackground() = StateListDrawable().apply {
        fun shape(color: Int) = InsetDrawable(
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(5).toFloat()
            },
            dp(2),
        )
        addState(intArrayOf(android.R.attr.state_pressed), shape(getColor(R.color.pressed)))
        addState(intArrayOf(android.R.attr.state_selected), shape(getColor(R.color.selected)))
        addState(intArrayOf(android.R.attr.state_focused), shape(getColor(R.color.pressed)))
        addState(intArrayOf(), shape(Color.TRANSPARENT))
    }

    private fun barButton(text: Int, onClick: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(text)
            isAllCaps = false
            minWidth = dp(64)
            minimumWidth = dp(64)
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
        const val PANEL = "panel"
        const val SHORTCUTS = "shortcuts"
        const val GAME_KEYS = "game_keys"
        const val CAMERA_SPEED = "camera_speed"

        // Modifier bits of a HID keyboard report.
        const val CTRL = 1
        const val SHIFT = 2
        const val ALT = 4
        const val WIN = 8
    }
}
