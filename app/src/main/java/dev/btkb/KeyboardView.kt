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

    private var rows = KeyLayout.rows
    private var slides = false

    /** Games want keys that never latch and a thumb that can roll between them. */
    fun show(rows: List<List<Key>>, sticky: Boolean, slides: Boolean) {
        releaseAll()
        this.rows = rows
        this.slides = slides
        touch.state.sticky = sticky
        invalidate()
    }

    /** Taps a shortcut such as Alt+Tab. */
    fun chord(modifiers: Int, usage: Int) {
        touch.chord(modifiers, usage)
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
        val rowHeight = height / rows.size.toFloat()
        rows.forEachIndexed { rowIndex, row ->
            var left = 0f
            for (key in row) {
                val right = left + key.width * unit
                box.set(left + gap, rowIndex * rowHeight + gap, right - gap, (rowIndex + 1) * rowHeight - gap)
                if (key.usage != 0) drawKey(canvas, key, rowHeight)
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

        val shifted = key.shiftLabel
        val label = when {
            touch.fn && key.fnLabel != null -> key.fnLabel
            shifted != null && touch.state.isShiftActive -> shifted
            else -> key.label
        }
        if (shifted != null && label != shifted) {
            text.color = TEXT_DIM
            text.textSize = minOf(rowHeight * 0.24f, sp(13f))
            canvas.drawText(shifted, box.right - 4 * gap - text.measureText(shifted) / 2, box.top + 2 * gap - text.ascent(), text)
        }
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
                touch.down(finger, keyAt(event, index), event.eventTime)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> touch.up(finger, event.eventTime)
            MotionEvent.ACTION_CANCEL -> touch.releaseAll()
            MotionEvent.ACTION_MOVE -> {
                if (!slides) return true
                for (i in 0 until event.pointerCount) touch.slide(event.getPointerId(i), keyAt(event, i), event.eventTime)
            }
            else -> return true
        }
        invalidate()
        return true
    }

    private fun keyAt(event: MotionEvent, index: Int) =
        KeyLayout.keyAt(rows, event.getX(index), event.getY(index), width.toFloat(), height.toFloat())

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
        val TEXT_DIM = Color.parseColor("#A9ADB5")
        val ACCENT = Color.parseColor("#FFB454") // same as @color/accent
        val TEXT_ON_ACCENT = Color.parseColor("#17181B")
    }
}
