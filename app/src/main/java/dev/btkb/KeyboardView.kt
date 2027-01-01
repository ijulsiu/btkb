package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
    private var game = false

    /** Games want keys that never latch and a thumb that can roll between them. */
    fun show(rows: List<List<Key>>, sticky: Boolean, game: Boolean) {
        releaseAll()
        this.rows = rows
        this.game = game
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

    /** Keys dim while nothing would receive them. */
    var connected = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    private val gap = dp(2f)
    private val seam = dp(6f)
    private val radius = dp(8f)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = medium
    }
    private val box = RectF()
    private val arrow = Path().apply {
        moveTo(0f, dp(7f))
        lineTo(0f, -dp(7f))
        moveTo(-dp(6f), -dp(1f))
        lineTo(0f, -dp(7f))
        lineTo(dp(6f), -dp(1f))
    }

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
            var seamBefore = 0f
            for (key in row) {
                val right = left + key.width * unit
                val seamAfter = if (!game && key.usage in KeyLayout.leftHandEnds) seam else 0f
                box.set(
                    left + gap + seamBefore, rowIndex * rowHeight + gap,
                    right - gap - seamAfter, (rowIndex + 1) * rowHeight - gap,
                )
                if (key.usage != 0) drawKey(canvas, key, rowHeight)
                left = right
                seamBefore = seamAfter
            }
        }
    }

    private fun drawKey(canvas: Canvas, key: Key, rowHeight: Float) {
        val locked = touch.state.isLatched(key.usage) ||
            key.usage == KeyLayout.FN && touch.fn ||
            key.usage == CAPS_LOCK && capsLock
        val look = Look.key(
            character = key.label.length == 1 || key.usage == SPACE,
            home = key.usage in if (game) GameLayout.movement else KeyLayout.homeRow,
            connected = connected,
            pressed = touch.isPressed(key),
            locked = locked,
        )
        if (look.fill != null) {
            paint.color = look.fill
            canvas.drawRoundRect(box, radius, radius, paint)
        }
        if (look.line != null) {
            outline.color = look.line
            val half = outline.strokeWidth / 2
            canvas.drawRoundRect(
                box.left + half, box.top + half, box.right - half, box.bottom - half, radius - half, radius - half, outline,
            )
        }

        val shifted = key.shiftLabel
        val label = when {
            touch.fn && key.fnLabel != null -> key.fnLabel
            shifted != null && touch.state.isShiftActive -> shifted
            else -> key.label
        }
        if (shifted != null && label != shifted) {
            text.color = look.small
            text.typeface = Typeface.DEFAULT
            text.textSize = if (game) sp(16f) else minOf(rowHeight * 0.25f, sp(13f))
            val margin = if (game) dp(10f) else dp(5f)
            canvas.drawText(shifted, box.right - margin - text.measureText(shifted) / 2, box.top + margin - text.ascent() * 0.85f, text)
            text.typeface = medium
        }
        val arrow = ARROWS.indexOf(label)
        if (arrow >= 0) drawArrow(canvas, arrow * 90f, look.text) else drawLabel(canvas, label, rowHeight, look.text)

        paint.color = look.text
        val mark = if (locked) dp(28f) else if (!game && key.usage in KeyLayout.marked) dp(14f) else return
        val bottom = box.bottom - if (locked) dp(5f) else rowHeight * 0.1f
        canvas.drawRect(box.centerX() - mark / 2, bottom - dp(3f), box.centerX() + mark / 2, bottom, paint)
    }

    private fun drawLabel(canvas: Canvas, label: String, rowHeight: Float, color: Int) {
        text.color = color
        text.textSize = when {
            label.length > 1 -> minOf(rowHeight * 0.32f, sp(if (game) 17f else 14f))
            else -> minOf(rowHeight * 0.45f, sp(if (game) 30f else 22f))
        }
        val widest = box.width() - 4 * gap
        val measured = text.measureText(label)
        if (measured > widest) text.textSize *= widest / measured
        canvas.drawText(label, box.centerX(), box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    private fun drawArrow(canvas: Canvas, degrees: Float, color: Int) {
        outline.color = color
        val line = outline.strokeWidth
        outline.strokeWidth = dp(2f)
        canvas.save()
        canvas.rotate(degrees, box.centerX(), box.centerY())
        canvas.translate(box.centerX(), box.centerY())
        canvas.drawPath(arrow, outline)
        canvas.restore()
        outline.strokeWidth = line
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
                if (!game) return true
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

        /** Clockwise from up. */
        val ARROWS = listOf("↑", "→", "↓", "←")
    }
}
