package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View

/** A small picture of the PC's screen. Drag the ring to the place to touch. */
@SuppressLint("ViewConstructor") // Created in code only.
class SpotView(context: Context, spot: TouchSpot?, private val onMove: (TouchSpot?) -> Unit) : View(context) {
    /** The ring. Without one, touching the picture creates it. */
    var spot = spot
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            onMove(value)
        }

    /** Other places, shown by name. */
    var marks: List<Pair<String, TouchSpot>> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val screen = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
    }

    init {
        contentDescription = context.getString(R.string.spot_picture)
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

        canvas.save()
        canvas.clipRect(screen)
        paint.style = Paint.Style.FILL
        paint.color = Look.DIM
        for ((name, mark) in marks) {
            canvas.drawText(name, x(mark), y(mark) - (paint.ascent() + paint.descent()) / 2, paint)
        }
        spot?.let { drawRing(canvas, it) }
        canvas.restore()
    }

    private fun drawRing(canvas: Canvas, ring: TouchSpot) {
        paint.color = Look.TEXT
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        canvas.drawCircle(x(ring), y(ring), ring.size * screen.height(), paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x(ring), y(ring), 2 * density, paint)
    }

    private fun x(place: TouchSpot) = screen.left + place.x * screen.width()
    private fun y(place: TouchSpot) = screen.top + place.y * screen.height()

    @SuppressLint("ClickableViewAccessibility") // The ring is dragged, not clicked.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        place((event.x - screen.left) / screen.width(), (event.y - screen.top) / screen.height())
        return true
    }

    /** Moves the ring, or creates it. */
    fun place(x: Float, y: Float) {
        spot = TouchSpot(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), spot?.size ?: TouchButtons.RING_SIZE)
    }

    private companion object {
        const val ASPECT = 16f / 9
    }
}
