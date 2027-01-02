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
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MotionEvent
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
    private lateinit var statusStrip: StatusStrip
    private lateinit var moreButton: Button
    private lateinit var shortcutRow: View
    private lateinit var shortcutButtons: List<Button>
    private lateinit var touchpadView: TouchpadView
    private lateinit var padsView: PadsView
    private lateinit var buttonRow: TouchButtonRow
    private lateinit var gameButton: Button
    private lateinit var macroButton: Button
    private lateinit var padsPanel: View

    /** Shared by the move pad and the buttons above it, which can be held together. */
    private val heldKeys = HeldKeys { link?.sendKeys(it) }
    private val moveKeys = heldKeys.control()
    private val touchButtons = TouchButtons(heldKeys.control()) { number, held, at -> wifi.sendTap(number, held, at) }
    private val placement = Placement(this) { wifi }
    private val fastWifi by lazy { FastWifi(this) }
    private val dimmer = Dimmer({ action -> statusStrip.postDelayed(action, DIM_AFTER_MS) }) { dim ->
        window.attributes = window.attributes.apply {
            screenBrightness = if (dim) DIM else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    private lateinit var topBar: View
    private val games by lazy { Games(prefs.getString(GAMES, null), prefs.getInt(GAME, 1), getString(R.string.game_first)) }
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
        updatePower()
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
        updatePower()
    }

    /** Playing keeps the screen dim. Touching the bar at the top brightens it. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y < topBar.bottom) dimmer.wake()
        return super.dispatchTouchEvent(event)
    }

    private fun updatePower() {
        val connected = onScreen && link?.status == Status.CONNECTED
        fastWifi.on = connected && useWifi
        dimmer.active = connected && hasWindowFocus() && prefs.getBoolean(DIM_SCREEN, true) &&
            (panel == Panel.PADS || panel == Panel.GAME)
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
        buttonRow.releaseAll()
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
        padsPanel.visibility = visibleIf(next == Panel.PADS)
        updatePads()
        // Text needs the height, and games must not have Alt+F4 within reach.
        shortcutRow.visibility =
            visibleIf(prefs.getBoolean(SHORTCUTS, true) && (next == Panel.KEYS || next == Panel.TOUCHPAD))
        if (next == Panel.TEXT) textPanel.open()
        updatePower()
    }

    private fun visibleIf(condition: Boolean) = if (condition) View.VISIBLE else View.GONE

    private fun gameSlots() = GameLayout.parse(prefs.getString(GAME_KEYS, null))

    /** Bluetooth has no touch, so the pads are keys and a mouse there. */
    private fun updatePads() {
        val movesByTouch = movesByTouch()
        val cameraMode = if (useWifi) cameraMode() else CameraMode.MOUSE
        val cameraSpot = TouchSpot.parseOrNull(prefs.getString(games.key(CAMERA_SPOT), null)) ?: TouchSpot.CAMERA
        gameButton.text = games.current.name
        gameButton.visibility = visibleIf(useWifi)
        updateMacroButton()
        padsView.use(
            if (movesByTouch) TouchStick(moveSpot(), wifi::sendTouch) else MovePad(moveKeys),
            if (movesByTouch) R.string.pad_move_touch else R.string.pad_move,
            when (cameraMode) {
                CameraMode.MOUSE -> CameraPad { link?.sendMouse(it) }.also { it.speed = cameraSpeed() }
                CameraMode.SWIPE -> TouchSwipe(cameraSpot, cameraSpeed(), wifi::sendCamera)
                CameraMode.STICK -> TouchStick(cameraSpot, wifi::sendCamera)
            },
            cameraMode.label,
        )
        touchButtons.spots = TouchButtons.parse(if (useWifi) prefs.getString(games.key(BUTTON_SPOTS), null) else null)
    }

    private fun moveSpot() = TouchSpot.parse(prefs.getString(games.key(TOUCH_SPOT), null))

    private fun cameraMode() = CameraMode.entries.find { it.name == prefs.getString(games.key(CAMERA_MODE), null) } ?: CameraMode.MOUSE

    private fun chooseMovePad() = placement.placePad(
        listOf(PadChoice(R.string.move_by_keys), PadChoice(R.string.by_touch, R.string.spot_hint_stick)),
        if (prefs.getBoolean(games.key(MOVE_BY_TOUCH), false)) 1 else 0,
        moveSpot(),
    ) { choice, spot ->
        prefs.edit().putBoolean(games.key(MOVE_BY_TOUCH), choice == 1).putString(games.key(TOUCH_SPOT), spot.format()).apply()
        show(Panel.PADS)
    }

    private fun chooseCameraPad() = placement.placePad(
        listOf(
            PadChoice(R.string.camera_by_mouse),
            PadChoice(R.string.camera_by_swipe, R.string.spot_hint_swipe),
            PadChoice(R.string.camera_by_stick, R.string.spot_hint_stick),
        ),
        cameraMode().ordinal,
        TouchSpot.parseOrNull(prefs.getString(games.key(CAMERA_SPOT), null)) ?: TouchSpot.CAMERA,
    ) { choice, spot ->
        prefs.edit().putString(games.key(CAMERA_MODE), CameraMode.entries[choice].name).putString(games.key(CAMERA_SPOT), spot.format()).apply()
        show(Panel.PADS)
    }

    private fun placeButtons() = placement.placeButtons(buttonSpots()) { spots ->
        prefs.edit().putString(games.key(BUTTON_SPOTS), TouchButtons.format(spots)).apply()
        show(Panel.PADS)
    }

    private fun buttonSpots() = TouchButtons.parse(prefs.getString(games.key(BUTTON_SPOTS), null))

    private fun macro() = Macro.parse(prefs.getString(games.key(MACRO), null))

    private fun editMacro() = MacroWindow(this, macro(), buttonSpots()).show { macro ->
        prefs.edit().putString(games.key(MACRO), macro.format()).apply()
        show(Panel.PADS)
    }

    private fun updateMacroButton() {
        val running = useWifi && wifi.macroRunning == true
        macroButton.setText(if (running) R.string.macro_stop else R.string.macro_start)
        macroButton.visibility = visibleIf(running || useWifi && macro().steps.isNotEmpty())
    }

    private fun toggleMacro() {
        val macro = macro()
        when {
            wifi.status != Status.CONNECTED -> toast(R.string.pick_not_connected)
            wifi.macroRunning == true -> wifi.stopMacro()
            wifi.macroRunning == null || macro.moves && !wifi.macrosCanMove -> toast(R.string.macro_old_receiver)
            else -> wifi.startMacro(macro, buttonSpots(), if (movesByTouch()) moveSpot() else null)
        }
    }

    private fun movesByTouch() = useWifi && prefs.getBoolean(games.key(MOVE_BY_TOUCH), false)

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun cameraSpeed() =
        CameraSpeed.entries.find { it.name == prefs.getString(games.key(CAMERA_SPEED), null) } ?: CameraSpeed.NORMAL

    /** On the D-pad tab a volume key with a place touches it. Otherwise it changes the volume. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val button = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> TouchButtons.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> TouchButtons.VOLUME_DOWN
            else -> return super.dispatchKeyEvent(event)
        }
        if (panel != Panel.PADS || !touchButtons.isPlaced(button)) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) touchButtons.press(button) else touchButtons.release(button)
        return true
    }

    private fun chooseCameraSpeed() {
        val names = arrayOf(R.string.speed_slow, R.string.speed_normal, R.string.speed_fast).map(::getString)
        AlertDialog.Builder(this)
            .setTitle(R.string.camera_speed)
            .setSingleChoiceItems(names.toTypedArray(), cameraSpeed().ordinal) { dialog, i ->
                prefs.edit().putString(games.key(CAMERA_SPEED), CameraSpeed.entries[i].name).apply()
                updatePads()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Opens from the button between the pads. */
    private fun chooseGame() = PopupMenu(this, gameButton).run {
        games.all.forEachIndexed { i, game ->
            menu.add(1, Menu.NONE, Menu.NONE, game.name).apply {
                isChecked = game == games.current
                setOnMenuItemClickListener {
                    games.choose(i)
                    gamesChanged()
                }
            }
        }
        menu.setGroupCheckable(1, true, true)
        fun add(title: Int, action: () -> Unit) = menu.add(title).setOnMenuItemClickListener {
            action()
            true
        }
        add(R.string.game_new) { nameGame(R.string.game_new, "") { games.add(it) } }
        add(R.string.game_rename) { nameGame(R.string.game_rename, games.current.name) { games.renameCurrent(it) } }
        if (games.all.size > 1) add(R.string.game_delete, ::deleteGame)
        show()
    }

    private fun gamesChanged(): Boolean {
        prefs.edit().putString(GAMES, games.format()).putInt(GAME, games.current.id).apply()
        show(Panel.PADS)
        return true
    }

    private fun nameGame(title: Int, name: String, onName: (String) -> Unit) {
        val field = EditText(this).apply {
            setHint(R.string.game_name)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            setText(name)
            selectAll()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(field)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                onName(field.text.toString())
                gamesChanged()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    private fun deleteGame() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_delete_title, games.current.name))
            .setMessage(R.string.game_delete_message)
            .setPositiveButton(R.string.game_delete) { _, _ ->
                prefs.edit().apply { GAME_SETTINGS.forEach { remove(games.key(it)) } }.apply()
                games.removeCurrent()
                gamesChanged()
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
            if (useWifi) { // Bluetooth cannot touch the screen.
                add(getString(R.string.move_pad)) { chooseMovePad() }
                add(getString(R.string.camera_pad)) { chooseCameraPad() }
                add(getString(R.string.touch_buttons)) { placeButtons() }
                add(getString(R.string.macro)) { editMacro() }
            }
            add(getString(R.string.camera_speed)) { chooseCameraSpeed() }
            add(getString(R.string.sticky), prefs.getBoolean(STICKY, true)) { toggle(STICKY) }
            add(getString(R.string.shortcuts), prefs.getBoolean(SHORTCUTS, true)) { toggle(SHORTCUTS) }
            add(getString(R.string.dim_screen), prefs.getBoolean(DIM_SCREEN, true)) { toggle(DIM_SCREEN) }
            add(getString(R.string.game_keys)) { chooseGameSlot() }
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
        updatePads()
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
        statusStrip.showDelay(if (useWifi) delayText() else "")
        keyboardView.capsLock = link?.capsLock == true
        keyboardView.connected = connected
        touchpadView.connected = connected
        padsView.connected = connected
        buttonRow.connected = connected
        updateMacroButton()
        shortcutButtons.forEach { it.isActivated = connected }
        updatePower()
    }

    private fun delayText(): String {
        val delay = wifi.delay ?: return ""
        return if (delay.first == delay.last) getString(R.string.delay, delay.first)
        else getString(R.string.delay_range, delay.first, delay.last)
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

    /** A button between the pads. */
    private fun middleButton(action: () -> Unit) = Button(this, null, 0).apply {
        gravity = Gravity.CENTER
        maxWidth = dp(200)
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.BASE)
        setPadding(dp(16), 0, dp(16), 0) // the background brings its own
        setTextColor(Style.textColors(Look.INK, Look.TEXT))
        setOnClickListener {
            dimmer.wake()
            action()
        }
    }

    private fun buildLayout(): View {
        keyboardView = KeyboardView(this) { link?.sendKeys(it) }
        touchpadView = TouchpadView(this) { link?.sendMouse(it) }
        padsView = PadsView(this)
        buttonRow = TouchButtonRow(this, touchButtons)
        gameButton = middleButton { chooseGame() }
        macroButton = middleButton { toggleMacro() }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(gameButton, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
            addView(macroButton, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
        }
        val padsWithGame = FrameLayout(this).apply {
            addView(padsView)
            addView(middle, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        padsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(buttonRow, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)))
            addView(padsWithGame, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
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
        topBar = bar
        shortcutRow = buildShortcuts()
        val panels = FrameLayout(this).apply {
            addView(keyboardView)
            addView(touchpadView)
            addView(padsPanel)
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
        const val DIM_SCREEN = "dim_screen"
        const val DIM_AFTER_MS = 10_000L
        const val DIM = 0.02f
        const val USE_WIFI = "use_wifi"
        const val PANEL = "panel"
        const val SHORTCUTS = "shortcuts"
        const val GAME_KEYS = "game_keys"
        const val CAMERA_SPEED = "camera_speed"
        const val MOVE_BY_TOUCH = "move_by_touch"
        const val TOUCH_SPOT = "touch_spot"
        const val CAMERA_MODE = "camera_mode"
        const val CAMERA_SPOT = "camera_spot"
        const val BUTTON_SPOTS = "button_spots"
        const val MACRO = "macro"

        /** What each game keeps for itself. */
        val GAME_SETTINGS = listOf(MOVE_BY_TOUCH, TOUCH_SPOT, CAMERA_MODE, CAMERA_SPOT, CAMERA_SPEED, BUTTON_SPOTS, MACRO)
        const val GAMES = "games"
        const val GAME = "game"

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
