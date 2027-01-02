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
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

/** Lines up buttons for a macro. Volume keys need a place in [spots], because the PC does not know them. */
class MacroWindow(private val activity: Activity, private val macro: Macro, private val spots: List<TouchSpot?>) {
    /** One step in a group. [read] returns what its fields say now. */
    private class Row(val read: () -> Macro.Step)

    private inner class GroupView(repeats: Int) {
        val rows = mutableListOf<Row>()
        val steps = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        val title = button("") { select(this) }.apply {
            background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.BASE, Look.ACCENT)
            setTextColor(Style.textColors(Look.INK, Look.TEXT, active = Look.INK))
        }
        val repeats = numberField("1", decimal = false).apply { setText("$repeats") }
        val view = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
                addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                addView(text(R.string.macro_group_play).apply { labelFor = this@GroupView.repeats.id })
                addView(this@GroupView.repeats, LinearLayout.LayoutParams(dp(72), dp(48)))
                addView(text(R.string.macro_group_times))
                addView(removeButton { remove(this@GroupView) }, removeParams())
            })
            addView(steps)
        }

        fun read() = Macro.Group(
            rows.map { it.read() },
            (this.repeats.text.toString().toIntOrNull() ?: 1).coerceIn(1, Macro.MAX_TIMES),
        )
    }

    private val groups = mutableListOf<GroupView>()
    private lateinit var selected: GroupView // new steps go here
    private val queue = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val hint = TextView(activity)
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
                addStep(Macro.Press(i, lastWait()))
            }
            addAdder(add, button, name, if (i >= TouchButtons.VOLUME_UP) 1.4f else 1f)
        }
        val move = activity.getString(R.string.macro_move)
        addAdder(add, button(move) { addStep(Macro.Move(MoveDirection.UP, Macro.DEFAULT_HOLD, lastWait())) }, move, 1.6f)
        val repeat = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(hint, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val newGroup = button(activity.getString(R.string.macro_group_add)) {
                addGroup(1)
                showEnd(selected)
            }
            adders += newGroup
            addView(newGroup, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginEnd = dp(16) })
            addView(text(R.string.macro_repeat).apply { labelFor = times.id })
            addView(times, LinearLayout.LayoutParams(dp(130), dp(48)))
        }
        macro.groups.ifEmpty { listOf(Macro.Group(emptyList())) }.forEach { group ->
            addGroup(group.times)
            group.steps.forEach(::addRow)
        }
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
        // Wider than usual, for fourteen buttons in one row.
        dialog.window?.setLayout(minOf(activity.resources.displayMetrics.widthPixels, dp(720)), WRAP_CONTENT)
    }

    private fun addAdder(row: LinearLayout, button: Button, name: String, width: Float) {
        button.contentDescription = activity.getString(R.string.macro_add, name)
        button.setPadding(dp(4), 0, dp(4), 0)
        adders += button
        row.addView(button, LinearLayout.LayoutParams(0, dp(48), width))
    }

    private fun addGroup(times: Int) {
        val group = GroupView(times)
        groups += group
        queue.addView(group.view)
        select(group)
    }

    private fun remove(group: GroupView) {
        val at = groups.indexOf(group)
        groups -= group
        queue.removeView(group.view)
        if (groups.isEmpty()) addGroup(1) else select(if (group == selected) groups[maxOf(at - 1, 0)] else selected)
    }

    private fun select(group: GroupView) {
        selected = group
        groups.forEachIndexed { i, it ->
            it.title.text = activity.getString(R.string.macro_group, i + 1)
            it.title.isActivated = it == group
        }
        hint.text = activity.getString(R.string.macro_hint, groups.indexOf(group) + 1)
        updateAdders()
    }

    private fun addStep(step: Macro.Step) {
        addRow(step)
        showEnd(selected)
    }

    private fun showEnd(group: GroupView) = scroll.post {
        scroll.smoothScrollTo(0, maxOf(0, group.view.bottom - scroll.height))
    }

    private fun lastWait() = (selected.rows.lastOrNull() ?: groups.flatMap { it.rows }.lastOrNull())?.read?.invoke()?.waitMs ?: Macro.DEFAULT_WAIT

    private fun read() = Macro(
        groups.map { it.read() }.filter { it.steps.isNotEmpty() },
        (times.text.toString().toIntOrNull() ?: 0).coerceAtMost(Macro.MAX_TIMES),
    )

    private fun addRow(step: Macro.Step) {
        val group = selected
        val view = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        fun timeField(ms: Int, label: Int): EditText {
            val field = numberField("", decimal = true).apply { setText(Macro.formatWait(ms)) }
            view.addView(text(label).apply { labelFor = field.id })
            view.addView(field, LinearLayout.LayoutParams(dp(72), dp(48)))
            return field
        }
        fun timeOf(field: EditText, default: Int) = Macro.parseWait(field.text.toString()) ?: default
        val title = TextView(activity).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }
        val row = when (step) {
            is Macro.Press -> {
                title.text = activity.getString(R.string.macro_press, names[step.button])
                view.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                val wait = timeField(step.waitMs, R.string.macro_wait)
                Row { Macro.Press(step.button, timeOf(wait, Macro.DEFAULT_WAIT)) }
            }
            is Macro.Move -> {
                title.setText(R.string.macro_move)
                view.addView(title)
                val direction = Spinner(activity).apply {
                    contentDescription = activity.getString(R.string.macro_direction)
                    adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, MoveDirection.entries.map { activity.getString(it.label) })
                    setSelection(step.direction.ordinal)
                }
                view.addView(direction, LinearLayout.LayoutParams(0, dp(48), 1f))
                val hold = timeField(step.holdMs, R.string.macro_hold)
                val wait = timeField(step.waitMs, R.string.macro_hold_wait)
                Row {
                    Macro.Move(
                        MoveDirection.entries[direction.selectedItemPosition],
                        timeOf(hold, Macro.DEFAULT_HOLD),
                        timeOf(wait, Macro.DEFAULT_WAIT),
                    )
                }
            }
        }
        view.addView(text(R.string.macro_seconds))
        view.addView(removeButton {
            group.rows -= row
            group.steps.removeView(view)
            updateAdders()
        }, removeParams())
        group.rows += row
        group.steps.addView(view)
        updateAdders()
    }

    private fun updateAdders() {
        val room = groups.sumOf { 1 + it.rows.size } < Macro.MAX_ROWS
        adders.forEach { it.isEnabled = room }
    }

    private fun removeButton(action: () -> Unit) = button(activity.getString(R.string.macro_remove), action)

    private fun removeParams() = LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(16) }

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
