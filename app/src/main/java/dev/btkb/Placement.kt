package dev.btkb

import android.app.Activity
import android.app.AlertDialog
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** One way a pad can work. Those with a [hint] touch the PC's screen and need a place there. */
class PadChoice(val label: Int, val hint: Int? = null)

/** Windows for choosing where the phone touches the PC's screen. The PC shows the chosen place meanwhile. */
class Placement(private val activity: Activity, private val pc: () -> WifiKeyboard) {
    private fun showRing(spot: TouchSpot?) = pc().showRing(spot)

    /** Takes the place from a tap on the PC's own screen. [onChange] runs whenever it starts or stops waiting. */
    private inner class Picker(val onPlace: (x: Float, y: Float) -> Unit, val onChange: () -> Unit) {
        var waiting = false
            private set
        val button: Button = Button(activity, null, 0).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.BASE)
            setPadding(dp(12), 0, dp(12), 0) // the background brings its own
            setTextColor(Style.textColors(Look.INK, Look.TEXT))
            setOnClickListener { if (waiting) stop() else start() }
        }

        init {
            set(false)
        }

        private fun set(now: Boolean) {
            waiting = now
            button.setText(if (now) R.string.pick_stop else R.string.pick)
        }

        private fun start() {
            set(true)
            pc().pick { place ->
                set(false)
                if (place != null) {
                    onPlace(place.first, place.second)
                } else {
                    Toast.makeText(activity, R.string.pick_not_connected, Toast.LENGTH_LONG).show()
                }
                onChange()
            }
            onChange()
        }

        fun stop() {
            if (!waiting) return
            pc().stopPick()
            set(false)
            onChange()
        }
    }

    /** [hint] with the picker's button next to it. */
    private fun hintRow(hint: TextView, picker: Picker) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(hint, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(picker.button, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(12) })
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    /** Leaves [others] dp for everything else, so that the picture fits small phones too. */
    private fun pictureHeight(others: Int) = dp((activity.resources.configuration.screenHeightDp - others).coerceIn(110, 220))

    fun placePad(choices: List<PadChoice>, chosen: Int, spot: TouchSpot, onSave: (Int, TouchSpot) -> Unit) {
        val spotView = SpotView(activity, spot, ::showRing)
        val hint = TextView(activity).apply { minLines = 2 }
        var chosenHint = 0
        lateinit var picker: Picker
        picker = Picker(spotView::place) {
            hint.setText(if (picker.waiting) R.string.pick_waiting else chosenHint)
        }
        val placing = column(
            hintRow(hint, picker),
            spotView to LinearLayout.LayoutParams(MATCH_PARENT, pictureHeight(230)).apply { topMargin = dp(8) },
            sizeBar(spotView) to null,
        )
        val buttons = choices.map { RadioButton(activity).apply { id = View.generateViewId(); setText(it.label) } }
        val group = RadioGroup(activity).apply {
            orientation = RadioGroup.HORIZONTAL
            buttons.forEach { addView(it, RadioGroup.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginEnd = dp(16) }) }
            setOnCheckedChangeListener { _, id ->
                val text = choices[buttons.indexOfFirst { it.id == id }].hint
                placing.visibility = if (text != null) View.VISIBLE else View.GONE
                picker.stop()
                if (text != null) {
                    chosenHint = text
                    hint.setText(text)
                }
                showRing(if (text != null) spotView.spot else null)
            }
            placing.visibility = View.GONE
            check(buttons[chosen].id)
        }
        open(column(group, placing to null)) {
            onSave(buttons.indexOfFirst { it.isChecked }, spotView.spot ?: spot)
        }
    }

    private fun sizeBar(spotView: SpotView): View {
        val range = TouchSpot.MAX_SIZE - TouchSpot.MIN_SIZE
        val bar = SeekBar(activity).apply {
            id = View.generateViewId()
            max = 100
            progress = (((spotView.spot?.size ?: 0f) - TouchSpot.MIN_SIZE) / range * max).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    spotView.spot = spotView.spot?.copy(size = TouchSpot.MIN_SIZE + range * progress / max)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        return LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(activity).apply { setText(R.string.spot_size); labelFor = bar.id })
            addView(bar, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
    }

    fun placeButtons(current: List<TouchSpot?>, onSave: (List<TouchSpot?>) -> Unit) {
        val labels = TouchButtons.LABELS + activity.getString(R.string.shortcut_volume_up) + activity.getString(R.string.shortcut_volume_down)
        val names = TouchButtons.LABELS + activity.getString(R.string.volume_up) + activity.getString(R.string.volume_down)
        val spots = current.toMutableList()
        var chosen = 0
        val hint = TextView(activity).apply { minLines = 2 }
        val tabs = mutableListOf<Button>()
        lateinit var remove: Button
        lateinit var picker: Picker
        fun describe() {
            val name = names[chosen]
            val placed = spots[chosen] != null
            hint.text = when {
                picker.waiting -> activity.getString(R.string.pick_waiting_button, name)
                placed -> activity.getString(R.string.button_touches, name)
                chosen >= TouchButtons.VOLUME_UP -> activity.getString(R.string.volume_presses, name)
                else -> activity.getString(R.string.button_presses, name)
            }
            remove.isEnabled = placed
        }
        val spotView = SpotView(activity, spots[0]) { spot ->
            spots[chosen] = spot
            showRing(spot)
            describe()
        }
        picker = Picker(spotView::place, ::describe)
        fun choose(button: Int) {
            chosen = button
            tabs.forEachIndexed { i, tab -> tab.isActivated = i == button }
            spotView.spot = spots[button]
            spotView.marks = labels.zip(spots).filterIndexed { i, _ -> i != button }
                .mapNotNull { (name, spot) -> spot?.let { name to it } }
            describe()
        }
        val row = LinearLayout(activity)
        labels.forEachIndexed { i, label ->
            val tab = Button(activity, null, 0).apply {
                text = label
                contentDescription = names[i]
                isAllCaps = false
                setSingleLine()
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.BASE, active = Look.TEXT)
                setTextColor(Style.textColors(Look.INK, Look.TEXT, active = Look.INK))
                setOnClickListener { choose(i) }
            }
            tabs += tab
            row.addView(tab, LinearLayout.LayoutParams(0, dp(48), if (i >= TouchButtons.VOLUME_UP) 1.4f else 1f))
        }
        val dialog = open(
            column(row, hintRow(hint, picker) to null, spotView to LinearLayout.LayoutParams(MATCH_PARENT, pictureHeight(210)).apply { topMargin = dp(4) }),
            neutral = R.string.button_remove,
        ) { onSave(spots) }
        // Wider than usual, for thirteen buttons in one row.
        dialog.window?.setLayout(minOf(activity.resources.displayMetrics.widthPixels, dp(720)), WRAP_CONTENT)
        // Set here, not in the builder, so that it keeps the window open.
        remove = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        remove.setOnClickListener { spotView.spot = null }
        choose(0)
        showRing(spots[0])
    }

    private fun column(first: View, vararg others: Pair<View, LinearLayout.LayoutParams?>) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(first)
        for ((view, params) in others) {
            addView(view, params ?: LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun open(content: View, neutral: Int? = null, onSave: () -> Unit): AlertDialog {
        content.setPadding(dp(20), dp(8), dp(20), 0)
        return AlertDialog.Builder(activity)
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton(R.string.save) { _, _ -> onSave() }
            .setNegativeButton(R.string.cancel, null)
            .apply { if (neutral != null) setNeutralButton(neutral, null) }
            .setOnDismissListener {
                pc().stopPick()
                showRing(null)
            }
            .show()
    }
}
