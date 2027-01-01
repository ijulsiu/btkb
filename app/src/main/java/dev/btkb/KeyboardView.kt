package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

@SuppressLint("ViewConstructor") // Created in code only.
class KeyboardView(context: Context, send: (ByteArray) -> Unit) : View(context) {
    private val touch = TouchKeys(KeyState(), send)

    var sticky: Boolean
        get() = touch.state.sticky
        set(value) {
            touch.state.sticky = value
            invalidate()
        }

    var capsLock = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    private val gap = dp(2f)
    private val radius = dp(5f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val box = RectF()

    init {
        contentDescription = context.getString(R.string.keyboard)
    }

    fun releaseAll() {
        touch.releaseAll()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Keep the back gesture from stealing Tab, Shift, Enter and the arrows.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onDraw(canvas: Canvas) {
        val unit = width / KeyLayout.UNITS
        val rowHeight = height / KeyLayout.rows.size.toFloat()
        KeyLayout.rows.forEachIndexed { rowIndex, row ->
            var left = 0f
            for (key in row) {
                val right = left + key.width * unit
                box.set(left + gap, rowIndex * rowHeight + gap, right - gap, (rowIndex + 1) * rowHeight - gap)
                drawKey(canvas, key, rowHeight)
                left = right
            }
        }
    }

    private fun drawKey(canvas: Canvas, key: Key, rowHeight: Float) {
        val on = touch.state.isLatched(key.usage) ||
            key.usage == KeyLayout.FN && touch.fn ||
            key.usage == CAPS_LOCK && capsLock
        fill.color = when {
            on -> ACCENT
            touch.isPressed(key) -> KEY_PRESSED
            key.label.length == 1 || key.usage == SPACE -> KEY
            else -> KEY_SPECIAL
        }
        canvas.drawRoundRect(box, radius, radius, fill)

        val label = if (touch.fn) key.fnLabel ?: key.label else key.label
        text.color = if (on) TEXT_ON_ACCENT else TEXT
        text.textSize = if (label.length == 1) minOf(rowHeight * 0.38f, sp(20f)) else minOf(rowHeight * 0.28f, sp(14f))
        val widest = box.width() - 2 * gap
        val measured = text.measureText(label)
        if (measured > widest) text.textSize *= widest / measured
        canvas.drawText(label, box.centerX(), box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    @SuppressLint("ClickableViewAccessibility") // Keys need press and release, not clicks.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val finger = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val key = KeyLayout.keyAt(event.getX(index), event.getY(index), width.toFloat(), height.toFloat())
                touch.down(finger, key, event.eventTime)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> touch.up(finger, event.eventTime)
            MotionEvent.ACTION_CANCEL -> touch.releaseAll()
            else -> return true
        }
        invalidate()
        return true
    }

    private fun dp(value: Float) = value * resources.displayMetrics.density
    private fun sp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private companion object {
        const val CAPS_LOCK = 0x39
        const val SPACE = 0x2C
        val KEY = Color.parseColor("#2F3238")
        val KEY_SPECIAL = Color.parseColor("#212328")
        val KEY_PRESSED = Color.parseColor("#5A5F69")
        val TEXT = Color.parseColor("#F2EFEA")
        val ACCENT = Color.parseColor("#FFB454") // same as @color/accent
        val TEXT_ON_ACCENT = Color.parseColor("#17181B")
    }
}
