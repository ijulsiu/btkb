package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/** A touchpad with left, middle and right buttons below it. */
@SuppressLint("ViewConstructor") // Created in code only.
class TouchpadView(context: Context, emit: (MouseReport) -> Unit) : View(context) {
    private class Button(val index: Int, val label: String, val weight: Float)

    private val buttons = listOf(
        Button(0, context.getString(R.string.mouse_left), 2f),
        Button(2, context.getString(R.string.mouse_middle), 1f),
        Button(1, context.getString(R.string.mouse_right), 2f),
    )
    private val hint = context.getString(R.string.touchpad_hint).split('\n')
    private val gestures = TouchpadGestures(emit) { delay, action -> postDelayed(action, delay) }

    /** Fingers that went down on a button. All others belong to the pad. */
    private val buttonFingers = mutableMapOf<Int, Button>()

    var connected = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    private val density = resources.displayMetrics.density
    private val gap = 2 * density
    private val barHeight = 56 * density
    private val box = RectF()
    private val radius = 8 * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Look.LINE
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
    }

    init {
        contentDescription = context.getString(R.string.touchpad)
    }

    fun releaseAll() {
        buttonFingers.clear()
        gestures.cancel()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onDraw(canvas: Canvas) {
        val padBottom = height - barHeight
        draw(canvas, 0f, 0f, width.toFloat(), padBottom, Look.PAD)
        canvas.drawRoundRect(box, radius, radius, outline)
        text.color = Look.DIM
        val line = text.fontSpacing * 1.3f
        hint.forEachIndexed { i, row ->
            canvas.drawText(row, width / 2f, padBottom / 2 + (i - (hint.size - 1) / 2f) * line, text)
        }
        var left = 0f
        for (button in buttons) {
            val right = left + width * button.weight / TOTAL_WEIGHT
            val look = Look.key(
                character = true, home = button.index != 2, connected, pressed = button in buttonFingers.values, locked = false,
            )
            draw(canvas, left, padBottom, right, height.toFloat(), look.fill ?: Look.BASE)
            text.color = look.text
            canvas.drawText(button.label, box.centerX(), box.centerY() - (text.ascent() + text.descent()) / 2, text)
            left = right
        }
    }

    private fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        box.set(left + gap, top + gap, right - gap, bottom - gap)
        fill.color = color
        canvas.drawRoundRect(box, radius, radius, fill)
    }

    private fun buttonAt(x: Float, y: Float): Button? {
        if (y < height - barHeight) return null
        var right = 0f
        for (button in buttons) {
            right += width * button.weight / TOTAL_WEIGHT
            if (x < right) return button
        }
        return buttons.last()
    }

    @SuppressLint("ClickableViewAccessibility") // A touchpad needs raw touches, not clicks.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val finger = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val button = buttonAt(event.getX(index), event.getY(index))
                if (button == null) {
                    gestures.down(finger, event.getX(index) / density, event.getY(index) / density, event.eventTime)
                } else {
                    buttonFingers[finger] = button
                    gestures.button(button.index, true)
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> gestures.move(
                (0 until event.pointerCount).filter { event.getPointerId(it) !in buttonFingers }
                    .associate { event.getPointerId(it) to (event.getX(it) / density to event.getY(it) / density) },
                event.eventTime,
            )
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val button = buttonFingers.remove(finger)
                if (button == null) {
                    gestures.up(finger, event.eventTime)
                } else {
                    if (button !in buttonFingers.values) gestures.button(button.index, false)
                    invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    private companion object {
        const val TOTAL_WEIGHT = 5f
    }
}
