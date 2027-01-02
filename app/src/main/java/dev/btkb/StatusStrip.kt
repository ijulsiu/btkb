package dev.btkb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Says whether the PC is connected: a whole bar when it is, a broken one when not. */
@SuppressLint("ViewConstructor") // Created in code only.
class StatusStrip(context: Context, onButton: () -> Unit) : LinearLayout(context) {
    enum class Tone { CONNECTED, WAITING, ACTION }

    private val density = resources.displayMetrics.density
    private val bar = Bar(context)
    private val message = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        maxLines = 3
        setPadding(0, px(4), 0, px(4))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    /** Apart from [message], so that screen readers do not read out every change. */
    private val delayText = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(Look.DIM)
        maxLines = 1
    }
    private val button = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(Style.textColors(pressed = Look.INK, normal = Look.TEXT))
        background = Style.states(density, pressed = Look.TEXT, normal = Look.INK)
        setPadding(0, 0, 0, 0)
        setOnClickListener { onButton() }
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(bar, LayoutParams(px(28), px(5)).apply { marginEnd = px(12) })
        addView(message, LayoutParams(0, MATCH_PARENT, 1f))
        addView(delayText, LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply { marginStart = px(8) })
        addView(button, LayoutParams(px(96), MATCH_PARENT).apply { marginStart = px(8) })
    }

    /** [action] is the button's text, or null for no button. */
    fun show(text: String, tone: Tone, action: Int?) {
        val urgent = tone == Tone.ACTION
        background = if (urgent) GradientDrawable().apply { setColor(Look.NOTICE); cornerRadius = 8 * density } else null
        setPadding(px(if (urgent) 14 else 8), 0, px(if (action == null) 14 else 2), 0)
        bar.whole = tone == Tone.CONNECTED
        bar.paint.color = if (bar.whole) Look.ACCENT else if (urgent) Look.INK else Look.DIM
        bar.invalidate()
        message.setTextColor(if (urgent) Look.INK else Look.TEXT)
        // Long messages shrink instead of being cut off.
        message.setAutoSizeTextTypeUniformWithConfiguration(10, if (urgent) 14 else 16, 1, TypedValue.COMPLEX_UNIT_SP)
        if (message.text.toString() != text) message.text = text
        button.visibility = if (action == null) View.GONE else View.VISIBLE
        if (action != null) button.setText(action)
    }

    /** The delay to the PC, or empty while it is unknown. */
    fun showDelay(text: String) {
        if (delayText.text.toString() != text) delayText.text = text
    }

    private fun px(dp: Int) = (dp * density).toInt()

    private class Bar(context: Context) : View(context) {
        val paint = Paint()
        var whole = false

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (whole) {
                canvas.drawRect(0f, 0f, w, h, paint)
            } else {
                canvas.drawRect(0f, 0f, w / 3, h, paint)
                canvas.drawRect(w * 2 / 3, 0f, w, h, paint)
            }
        }
    }
}
