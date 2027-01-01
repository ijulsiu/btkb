package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** A small picture of the PC's screen. Drag the ring to where the game has its joystick. */
@SuppressLint("ViewConstructor") // Created in code only.
class SpotView(context: Context, spot: TouchSpot, private val onMove: (TouchSpot) -> Unit) : View(context) {
    var spot = spot
        private set(value) {
            if (field == value) return
            field = value
            invalidate()
            onMove(value)
        }

    private val density = resources.displayMetrics.density
    private val screen = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = context.getString(R.string.spot_hint)
    }

    fun resize(size: Float) {
        spot = spot.copy(size = size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val height = minOf(h.toFloat(), w / ASPECT)
        val width = height * ASPECT
        screen.set((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2)
        screen.inset(density, density)
    }

    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Look.PAD
        canvas.drawRoundRect(screen, 4 * density, 4 * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = Look.LINE
        canvas.drawRoundRect(screen, 4 * density, 4 * density, paint)

        val x = screen.left + spot.x * screen.width()
        val y = screen.top + spot.y * screen.height()
        canvas.save()
        canvas.clipRect(screen)
        paint.color = Look.TEXT
        paint.strokeWidth = 2 * density
        canvas.drawCircle(x, y, spot.size * screen.height(), paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, 3 * density, paint)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility") // The ring is dragged, not clicked.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        spot = spot.copy(
            x = ((event.x - screen.left) / screen.width()).coerceIn(0f, 1f),
            y = ((event.y - screen.top) / screen.height()).coerceIn(0f, 1f),
        )
        return true
    }

    private companion object {
        const val ASPECT = 16f / 9
    }
}
