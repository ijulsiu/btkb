package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Button
import android.widget.LinearLayout

/** One button for each of [TouchButtons]. Several can be held at once, next to the pads below. */
@SuppressLint("ViewConstructor") // Created in code only.
class TouchButtonRow(context: Context, private val buttons: TouchButtons) : LinearLayout(context) {
    var connected = false
        set(value) {
            field = value
            for (i in 0 until childCount) getChildAt(i).isActivated = value
        }

    init {
        TouchButtons.LABELS.forEachIndexed { i, label -> addView(button(i, label), LayoutParams(0, MATCH_PARENT, 1f)) }
    }

    /** Holds a button from outside, such as with a volume key. */
    fun hold(index: Int, down: Boolean) {
        getChildAt(index).isPressed = down
        if (down) buttons.press(index) else buttons.release(index)
    }

    fun releaseAll() {
        buttons.releaseAll()
        for (i in 0 until childCount) getChildAt(i).isPressed = false
    }

    @SuppressLint("ClickableViewAccessibility") // Screen readers use the click listener.
    private fun button(index: Int, label: String) = Button(context, null, 0).apply {
        text = label
        isAllCaps = false
        gravity = android.view.Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        background = Style.states(resources.displayMetrics.density, Look.TEXT, Look.OFF, active = Look.BASE)
        setTextColor(Style.textColors(Look.INK, Look.DIM, active = Look.TEXT))
        setOnClickListener {
            buttons.press(index)
            buttons.release(index)
        }
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    buttons.press(index)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    buttons.release(index)
                }
            }
            true
        }
    }
}
