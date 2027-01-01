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
import android.graphics.Rect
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
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.roundToInt

@SuppressLint("MissingPermission") // Every Bluetooth call sits behind hasPermissions().
class MainActivity : Activity() {
    private lateinit var keyboardView: KeyboardView
    private lateinit var statusStrip: StatusStrip
    private lateinit var moreButton: Button
    private lateinit var shortcutRow: View
    private lateinit var shortcutButtons: List<Button>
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
    private var pairDialog: AlertDialog? = null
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
            schedule = { delay, action -> statusStrip.postDelayed(action, delay) },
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
            game = game,
        )
        keyboardView.visibility = visibleIf(game || next == Panel.KEYS)
        touchpadView.visibility = visibleIf(next == Panel.TOUCHPAD)
        textPanel.visibility = visibleIf(next == Panel.TEXT)
        padsView.visibility = visibleIf(next == Panel.PADS)
        padsView.cameraSpeed = cameraSpeed()
        updateMovePad()
        // Text needs the height, and games must not have Alt+F4 within reach.
        shortcutRow.visibility =
            visibleIf(prefs.getBoolean(SHORTCUTS, true) && (next == Panel.KEYS || next == Panel.TOUCHPAD))
        if (next == Panel.TEXT) textPanel.open()
    }

    private fun visibleIf(condition: Boolean) = if (condition) View.VISIBLE else View.GONE

    private fun gameSlots() = GameLayout.parse(prefs.getString(GAME_KEYS, null))

    /** Bluetooth has no touch, so the pad uses keys there. */
    private fun updateMovePad() {
        val touch = useWifi && prefs.getBoolean(MOVE_BY_TOUCH, false)
        padsView.moveBy(if (touch) TouchSpot.parse(prefs.getString(TOUCH_SPOT, null)) else null)
    }

    private fun chooseMovePad() {
        val spotView = SpotView(this, TouchSpot.parse(prefs.getString(TOUCH_SPOT, null)), wifi::showRing)
        val range = TouchSpot.MAX_SIZE - TouchSpot.MIN_SIZE
        val size = SeekBar(this).apply {
            max = 100
            progress = ((spotView.spot.size - TouchSpot.MIN_SIZE) / range * max).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) =
                    spotView.resize(TouchSpot.MIN_SIZE + range * progress / max)
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        val placing = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { setText(R.string.spot_hint) })
            // Leaves room for the choices above and the buttons below on small phones.
            val height = (resources.configuration.screenHeightDp - 230).coerceIn(110, 220)
            addView(spotView, LinearLayout.LayoutParams(MATCH_PARENT, dp(height)).apply { topMargin = dp(8) })
            addView(
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    val label = TextView(context).apply {
                        setText(R.string.spot_size)
                        labelFor = View.generateViewId().also { size.id = it }
                    }
                    addView(label)
                    addView(size, LinearLayout.LayoutParams(0, dp(40), 1f))
                },
            )
        }
        val keys = RadioButton(this).apply { id = View.generateViewId(); setText(R.string.move_by_keys) }
        val touch = RadioButton(this).apply { id = View.generateViewId(); setText(R.string.move_by_touch) }
        val choice = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(keys, RadioGroup.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginEnd = dp(24) })
            addView(touch, RadioGroup.LayoutParams(WRAP_CONTENT, dp(48)))
            setOnCheckedChangeListener { _, id ->
                placing.visibility = visibleIf(id == touch.id)
                wifi.showRing(if (id == touch.id) spotView.spot else null)
            }
            placing.visibility = View.GONE
            check(if (prefs.getBoolean(MOVE_BY_TOUCH, false)) touch.id else keys.id)
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(choice)
            addView(placing)
        }
        AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.edit().putBoolean(MOVE_BY_TOUCH, touch.isChecked).putString(TOUCH_SPOT, spotView.spot.format()).apply()
                show(Panel.PADS)
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { wifi.showRing(null) }
            .show()
    }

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
            add(getString(R.string.move_pad)) { chooseMovePad() }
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
        updateMovePad()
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
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                val scan = Button(context).apply {
                    setText(R.string.scan)
                    setOnClickListener { startActivityForResult(Intent(context, ScanActivity::class.java), REQUEST_SCAN) }
                }
                addView(scan, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            }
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
        pairDialog = dialog
        showFound(alreadyFound)
        val search = PcSearch { pcs -> runOnUiThread { if (dialog.isShowing) showFound(pcs) } }
        search.start()
        dialog.setOnDismissListener {
            search.stop()
            pairDialog = null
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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_SCAN || resultCode != RESULT_OK) return
        val scanned = PairingCode.parse(data?.getStringExtra(ScanActivity.RESULT).orEmpty()) ?: return
        wifi.pair(scanned.address, scanned.code, scanned.name)
        pairDialog?.dismiss()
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
        val connected = status == Status.CONNECTED
        val useless = status == Status.STARTING || status == Status.UNSUPPORTED || status == Status.BLOCKED
        val canAct = status != Status.CONNECTING && !connected &&
            (useWifi || hid != null && !(bluetoothReady() && useless))
        statusStrip.show(
            if (useWifi) wifiStatus() else bluetoothStatus(),
            when {
                connected -> StatusStrip.Tone.CONNECTED
                status == Status.CONNECTING -> StatusStrip.Tone.WAITING
                else -> StatusStrip.Tone.ACTION
            },
            if (!canAct) null else if (needsPairing()) R.string.pair else R.string.connect,
        )
        keyboardView.capsLock = link?.capsLock == true
        keyboardView.connected = connected
        touchpadView.connected = connected
        padsView.connected = connected
        shortcutButtons.forEach { it.isActivated = connected }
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
        keyboardView = KeyboardView(this) { link?.sendKeys(it) }
        touchpadView = TouchpadView(this) { link?.sendMouse(it) }
        padsView = PadsView(this, { link?.sendKeys(it) }, { link?.sendMouse(it) }, { wifi.sendTouch(it) })
        textPanel = TextPanel(this, ::sendText)
        statusStrip = StatusStrip(this) { connect() }
        tabs = Panel.entries.associateWith { tab -> tabButton(tab.title, divider = false) { show(tab) } }
        moreButton = tabButton(R.string.more, divider = true) { showMore() }
        val tabStrip = LinearLayout(this).apply {
            (tabs.values + moreButton).forEach { button ->
                // Longer names get more room, and short ones stay wide enough to hit.
                val width = button.paint.measureText(button.text.toString()) + dp(TAB_SPACE)
                addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, width))
            }
        }
        val bar = LinearLayout(this).apply {
            addView(tabStrip, LinearLayout.LayoutParams(0, MATCH_PARENT, TABS_SHARE))
            addView(statusStrip, LinearLayout.LayoutParams(0, MATCH_PARENT, 1 - TABS_SHARE).apply { marginStart = dp(8) })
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
            addView(shortcutRow, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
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
        val windows = listOf(
            keys(R.string.shortcut_alt_tab, ALT, 0x2B),
            keys(R.string.shortcut_desktop, WIN, 0x07),
            keys(R.string.shortcut_tasks, CTRL or SHIFT, 0x29),
            keys(R.string.shortcut_close, ALT, 0x3D),
        )
        val clipboard = listOf(
            keys(R.string.shortcut_copy, CTRL, 0x06),
            keys(R.string.shortcut_paste, CTRL, 0x19),
        )
        val sound = listOf(
            media(R.string.shortcut_volume_down, 0xEA),
            media(R.string.shortcut_volume_up, 0xE9),
            media(R.string.shortcut_play, 0xCD),
        )
        val buttons = mutableListOf<Button>()
        fun group(shortcuts: List<Shortcut>, before: Int, after: Int) = LinearLayout(this).apply {
            setPadding(dp(before), 0, dp(after), 0)
            for (shortcut in shortcuts) {
                val button = barButton(shortcut.label) { shortcut.action() }.apply {
                    background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.OFF, active = Look.QUIET)
                    setTextColor(Style.textColors(Look.INK, Look.DIM, active = Look.TEXT))
                    setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, TypedValue.COMPLEX_UNIT_SP)
                }
                buttons += button
                addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
        }
        shortcutButtons = buttons
        // The first gap sits above the one between the two halves of the keyboard.
        return LinearLayout(this).apply {
            addView(group(windows, 0, 6), LinearLayout.LayoutParams(0, MATCH_PARENT, 6.5f))
            addView(group(clipboard, 6, 6), LinearLayout.LayoutParams(0, MATCH_PARENT, 3.4f))
            addView(group(sound, 6, 0), LinearLayout.LayoutParams(0, MATCH_PARENT, 5.1f))
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun tabButton(text: Int, divider: Boolean, onClick: () -> Unit) = barButton(text, onClick).apply {
        background = Style.tab(resources.displayMetrics.density, divider)
        setTextColor(Style.textColors(Look.INK, Look.TAB, active = Look.TEXT))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (resources.configuration.screenWidthDp < 860) 14f else 15f)
    }

    private fun barButton(text: Int, onClick: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(text)
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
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
        const val REQUEST_SCAN = 3
        const val VISIBLE_SECONDS = 120
        const val STICKY = "sticky"
        const val USE_WIFI = "use_wifi"
        const val PANEL = "panel"
        const val SHORTCUTS = "shortcuts"
        const val GAME_KEYS = "game_keys"
        const val CAMERA_SPEED = "camera_speed"
        const val MOVE_BY_TOUCH = "move_by_touch"
        const val TOUCH_SPOT = "touch_spot"

        /** How much of the top bar belongs to the tabs. The status gets the rest. */
        const val TABS_SHARE = 0.52f
        const val TAB_SPACE = 22

        // Modifier bits of a HID keyboard report.
        const val CTRL = 1
        const val SHIFT = 2
        const val ALT = 4
        const val WIN = 8
    }
}
