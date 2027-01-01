package dev.btkb

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout

/** Write with the phone's own keyboard, then send. [send] returns false to keep the text. */
@SuppressLint("ViewConstructor") // Created in code only.
class TextPanel(private val activity: Activity, private val send: (String) -> Boolean) : LinearLayout(activity) {
    private val field = EditText(activity).apply {
        setHint(R.string.text_hint)
        gravity = Gravity.TOP
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        // What is typed for the PC, passwords included, stays out of the keyboard's dictionary.
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSaveEnabled = false
    }

    init {
        val side = (12 * resources.displayMetrics.density).toInt()
        setPadding(side, 0, side, 0)
        addView(field, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(button(R.string.text_send) { submit("") })
        addView(button(R.string.text_send_enter) { submit("\n") })
    }

    fun open() {
        field.requestFocus()
        field.post { keyboard().showSoftInput(field, 0) }
    }

    fun close() {
        keyboard().hideSoftInputFromWindow(windowToken, 0)
        field.clearFocus()
    }

    private fun submit(ending: String) {
        val text = field.text.toString() + ending
        if (text.isNotEmpty() && send(text)) field.text.clear()
    }

    private fun button(label: Int, action: () -> Unit) =
        Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
            setText(label)
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun keyboard() = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
}
