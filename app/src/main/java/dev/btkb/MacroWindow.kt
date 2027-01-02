package dev.btkb

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Lines up buttons for a macro. Volume keys need a place in [spots], because the PC does not know them. */
class MacroWindow(private val activity: Activity, private val macro: Macro, private val spots: List<TouchSpot?>) {
    private class Row(val button: Int, val view: View, val wait: EditText)

    private val rows = mutableListOf<Row>()
    private val queue = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(activity).apply { addView(queue) }
    private val times = numberField(activity.getString(R.string.macro_endless), decimal = false).apply {
        if (macro.times > 0) setText("${macro.times}")
    }
    private val adders = mutableListOf<View>()
    private val names = TouchButtons.LABELS + activity.getString(R.string.shortcut_volume_up) + activity.getString(R.string.shortcut_volume_down)

    fun show(onSave: (Macro) -> Unit) {
        val add = LinearLayout(activity)
        names.forEachIndexed { i, name ->
            if (i >= TouchButtons.VOLUME_UP && spots[i] == null) return@forEachIndexed
            val button = button(name) {
                addRow(Macro.Step(i, rows.lastOrNull()?.let(::waitOf) ?: Macro.DEFAULT_WAIT))
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
            button.contentDescription = activity.getString(R.string.macro_add, name)
            adders += button
            add.addView(button, LinearLayout.LayoutParams(0, dp(48), if (i >= TouchButtons.VOLUME_UP) 1.4f else 1f))
        }
        val repeat = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(R.string.macro_hint), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text(R.string.macro_repeat).apply { labelFor = times.id })
            addView(times, LinearLayout.LayoutParams(dp(130), dp(48)))
        }
        macro.steps.forEach(::addRow)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(add)
            addView(repeat)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, dp((activity.resources.configuration.screenHeightDp - 190).coerceIn(100, 340))))
        }
        val dialog = AlertDialog.Builder(activity)
            .setView(content)
            .setPositiveButton(R.string.save) { _, _ -> onSave(read()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
        // Wider than usual, for thirteen buttons in one row.
        dialog.window?.setLayout(minOf(activity.resources.displayMetrics.widthPixels, dp(720)), WRAP_CONTENT)
    }

    private fun read() = Macro(
        rows.map { Macro.Step(it.button, waitOf(it)) },
        (times.text.toString().toIntOrNull() ?: 0).coerceAtMost(Macro.MAX_TIMES),
    )

    private fun waitOf(row: Row) = Macro.parseWait(row.wait.text.toString()) ?: Macro.DEFAULT_WAIT

    private fun addRow(step: Macro.Step) {
        val wait = numberField("", decimal = true).apply { setText(Macro.formatWait(step.waitMs)) }
        val view = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val row = Row(step.button, view, wait)
        view.addView(TextView(activity).apply {
            text = activity.getString(R.string.macro_press, names[step.button])
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        view.addView(text(R.string.macro_wait).apply { labelFor = wait.id })
        view.addView(wait, LinearLayout.LayoutParams(dp(80), dp(48)))
        view.addView(text(R.string.macro_seconds))
        view.addView(button(activity.getString(R.string.macro_remove)) {
            rows -= row
            queue.removeView(view)
            updateAdders()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(16) })
        rows += row
        queue.addView(view)
        updateAdders()
    }

    private fun updateAdders() = adders.forEach { it.isEnabled = rows.size < Macro.MAX_STEPS }

    private fun text(id: Int) = TextView(activity).apply { setText(id) }

    private fun numberField(emptyText: String, decimal: Boolean) = EditText(activity).apply {
        id = View.generateViewId()
        hint = emptyText
        setSingleLine()
        inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        filters = arrayOf(InputFilter.LengthFilter(if (decimal) 6 else 4))
        imeOptions = EditorInfo.IME_ACTION_DONE
        gravity = Gravity.CENTER
        setSelectAllOnFocus(true)
    }

    private fun button(label: String, action: () -> Unit) = Button(activity, null, 0).apply {
        text = label
        isAllCaps = false
        setSingleLine()
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.BASE)
        setPadding(dp(12), 0, dp(12), 0) // the background brings its own
        setTextColor(Style.textColors(Look.INK, Look.TEXT))
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
