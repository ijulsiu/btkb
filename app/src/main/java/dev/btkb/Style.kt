package dev.btkb

import android.R.attr.state_activated
import android.R.attr.state_focused
import android.R.attr.state_pressed
import android.R.attr.state_selected
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity

/** Backgrounds and text colors for buttons. A pressed button is always light with dark text. */
object Style {
    /** A rounded button. [active] is used while the view is activated. */
    fun states(density: Float, pressed: Int, normal: Int, active: Int = normal): Drawable {
        fun shape(color: Int, focused: Boolean = false) = InsetDrawable(
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = 8 * density
                if (focused) setStroke((3 * density).toInt(), Look.TEXT)
            },
            (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(),
        )
        return StateListDrawable().apply {
            addState(intArrayOf(state_pressed), shape(pressed))
            addState(intArrayOf(state_focused), shape(active, focused = true))
            addState(intArrayOf(state_activated), shape(active))
            addState(intArrayOf(), shape(normal))
        }
    }

    /** A tab. The open one is filled and underlined. [divider] draws a line before it. */
    fun tab(density: Float, divider: Boolean): Drawable {
        fun shape(color: Int, focused: Boolean = false) = GradientDrawable().apply {
            val r = 8 * density
            setColor(color)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            if (focused) setStroke((3 * density).toInt(), Look.TEXT)
        }
        fun edge(base: Drawable, color: Int, edgeGravity: Int, width: Int, height: Int) =
            LayerDrawable(arrayOf(base, GradientDrawable().apply { setColor(color) })).apply {
                setLayerGravity(1, edgeGravity)
                setLayerSize(1, width, height)
            }
        val clear = shape(Color.TRANSPARENT)
        return StateListDrawable().apply {
            addState(intArrayOf(state_pressed), shape(Look.TEXT))
            addState(intArrayOf(state_focused, state_selected), shape(Look.BASE, focused = true))
            addState(intArrayOf(state_focused), shape(Color.TRANSPARENT, focused = true))
            addState(
                intArrayOf(state_selected),
                edge(shape(Look.BASE), Look.TEXT, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL, -1, (4 * density).toInt()),
            )
            addState(
                intArrayOf(),
                if (divider) edge(clear, Look.LINE, Gravity.START or Gravity.FILL_VERTICAL, density.toInt(), -1) else clear,
            )
        }
    }

    /** [active] is used while the view is activated or selected. */
    fun textColors(pressed: Int, normal: Int, active: Int = normal) = ColorStateList(
        arrayOf(intArrayOf(state_pressed), intArrayOf(state_activated), intArrayOf(state_selected), intArrayOf()),
        intArrayOf(pressed, active, active, normal),
    )
}
