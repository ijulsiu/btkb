package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/** Two direction pads: move on the left, camera on the right. Each half of the screen belongs to its pad. */
@SuppressLint("ViewConstructor") // Created in code only.
class PadsView(
    context: Context,
    private val sendKeys: (ByteArray) -> Unit,
    sendMouse: (MouseReport) -> Unit,
    private val sendTouch: (TouchReport) -> Unit,
) : View(context) {
    private var move: DirectionPad = MovePad(sendKeys)
    private val camera = CameraPad(sendMouse)
    private var moveFinger = NONE
    private var cameraFinger = NONE
    private var lastFrame = 0L

    var cameraSpeed by camera::speed

    var connected = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    private val density = resources.displayMetrics.density
    private val box = RectF()
    private val arrow = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Look.DIM
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
    }
    private var moveLabel = context.getString(R.string.pad_move)
    private val cameraLabel = context.getString(R.string.pad_camera)

    private val radius get() = minOf(width / 4f - 16 * density, (height - 2 * text.fontSpacing) / 2)
    private val centerY get() = (height - text.fontSpacing) / 2

    init {
        contentDescription = context.getString(R.string.pads)
    }

    /** Walks by touching the PC's screen at [spot], or with keys when it is null. */
    fun moveBy(spot: TouchSpot?) {
        releaseAll()
        move = if (spot == null) MovePad(sendKeys) else TouchStick(spot, sendTouch)
        moveLabel = context.getString(if (spot == null) R.string.pad_move else R.string.pad_move_touch)
    }

    fun releaseAll() {
        moveFinger = NONE
        cameraFinger = NONE
        move.release()
        camera.release()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onDraw(canvas: Canvas) {
        drawPad(canvas, width / 4f, move.pressed, moveLabel)
        drawPad(canvas, width * 3 / 4f, camera.pressed, cameraLabel)
    }

    private fun drawPad(canvas: Canvas, centerX: Float, pressed: Set<Direction>, label: String) {
        val arm = radius * ARM_WIDTH
        val corner = 8 * density
        fill.color = if (connected) Look.BASE else Look.OFF
        box.set(centerX - arm, centerY - radius, centerX + arm, centerY + radius)
        canvas.drawRoundRect(box, corner, corner, fill)
        box.set(centerX - radius, centerY - arm, centerX + radius, centerY + arm)
        canvas.drawRoundRect(box, corner, corner, fill)
        fill.color = Look.TEXT
        for (direction in pressed) {
            val x = centerX + direction.dx * (radius + arm) / 2
            val y = centerY + direction.dy * (radius + arm) / 2
            val halfX = if (direction.dx == 0) arm else (radius - arm) / 2
            val halfY = if (direction.dy == 0) arm else (radius - arm) / 2
            box.set(x - halfX, y - halfY, x + halfX, y + halfY)
            canvas.drawRoundRect(box, corner, corner, fill)
        }
        for (direction in Direction.entries) {
            fill.color = if (direction in pressed) Look.INK else if (connected) Look.TEXT else Look.DIM
            drawArrow(canvas, centerX, direction)
        }
        canvas.drawText(label, centerX, height - text.descent(), text)
    }

    private fun drawArrow(canvas: Canvas, centerX: Float, direction: Direction) {
        val size = radius * 0.1f
        val x = centerX + direction.dx * radius * 0.68f
        val y = centerY + direction.dy * radius * 0.68f
        arrow.rewind()
        arrow.moveTo(x + direction.dx * size, y + direction.dy * size)
        arrow.lineTo(x - direction.dx * size + direction.dy * size, y - direction.dy * size + direction.dx * size)
        arrow.lineTo(x - direction.dx * size - direction.dy * size, y - direction.dy * size - direction.dx * size)
        arrow.close()
        canvas.drawPath(arrow, fill)
    }

    @SuppressLint("ClickableViewAccessibility") // Pads need raw touches, not clicks.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val finger = event.getPointerId(event.actionIndex)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val onLeft = event.getX(event.actionIndex) < width / 2f
                if (onLeft && moveFinger == NONE) {
                    moveFinger = finger
                } else if (!onLeft && cameraFinger == NONE) {
                    cameraFinger = finger
                    lastFrame = event.eventTime
                    removeCallbacks(turn)
                    postOnAnimation(turn)
                } else {
                    return true
                }
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                follow(event)
            }
            MotionEvent.ACTION_MOVE -> follow(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> when (finger) {
                moveFinger -> {
                    moveFinger = NONE
                    move.release()
                }
                cameraFinger -> {
                    cameraFinger = NONE
                    camera.release()
                }
            }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        invalidate()
        return true
    }

    private fun follow(event: MotionEvent) {
        for (i in 0 until event.pointerCount) {
            val y = (event.getY(i) - centerY) / radius
            when (event.getPointerId(i)) {
                moveFinger -> move.touch((event.getX(i) - width / 4f) / radius, y)
                cameraFinger -> camera.touch((event.getX(i) - width * 3 / 4f) / radius, y)
            }
        }
    }

    /** Runs once per frame for as long as the camera pad is held. */
    private val turn = object : Runnable {
        override fun run() {
            if (cameraFinger == NONE) return
            val now = SystemClock.uptimeMillis()
            camera.tick(now - lastFrame)
            lastFrame = now
            postOnAnimation(this)
        }
    }

    private companion object {
        const val NONE = -1
        const val ARM_WIDTH = 0.33f
    }
}
