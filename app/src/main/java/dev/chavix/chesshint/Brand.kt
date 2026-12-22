package dev.chavix.chesshint

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Name and colors of the app. Change them here and the activity, the panel and the arrow follow. */
object Brand {
    const val NAME = "ChessHint"
    const val AUTHOR = "chavixq"
    const val HANDLE = "@chavixq"
    const val TAGLINE = "tu copiloto de ajedrez"

    val BG = 0xFF0E0F1C.toInt()
    val BG_TOP = 0xFF1B1E45.toInt()
    val CARD = 0xFF171A2E.toInt()
    val PANEL = 0xF0101224.toInt()
    val CHIP = 0xFF252A47.toInt()
    val CHIP_PRESSED = 0xFF343B66.toInt()
    val DANGER = 0xFF4A1F33.toInt()
    val DANGER_PRESSED = 0xFF6A2B49.toInt()
    val CYAN = 0xFF22E4FF.toInt()
    val PINK = 0xFFFF3D9A.toInt()
    val GOLD = 0xFFFFC857.toInt()
    val TEXT = 0xFFF2F4FF.toInt()
    val TEXT_DIM = 0xFF9BA3C7.toInt()
    val OK = 0xFF5CF2A4.toInt()
    val BAD = 0xFFFF6B7A.toInt()
}

/** Small view factories shared by the activity and the overlay panel (framework widgets only, no AndroidX). */
object Ui {
    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun shape(fill: Int, radiusPx: Float, strokeColor: Int = 0, strokePx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }

    fun gradient(
        from: Int,
        to: Int,
        radiusPx: Float,
        orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.LEFT_RIGHT
    ): GradientDrawable =
        GradientDrawable(orientation, intArrayOf(from, to)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
        }

    private fun pressable(normal: Drawable, pressed: Drawable): StateListDrawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }

    /** (Re)paints a pill-shaped button: highlighted with the brand gradient, dark red when [danger], plain otherwise. */
    fun restyle(tv: TextView, selected: Boolean, danger: Boolean = false) {
        val r = dp(tv.context, 14f).toFloat()
        val bg: Drawable = when {
            selected -> pressable(gradient(Brand.CYAN, Brand.PINK, r), gradient(Brand.PINK, Brand.CYAN, r))
            danger -> pressable(shape(Brand.DANGER, r), shape(Brand.DANGER_PRESSED, r))
            else -> pressable(shape(Brand.CHIP, r), shape(Brand.CHIP_PRESSED, r))
        }
        tv.background = bg
        tv.setTextColor(if (selected) Brand.BG else Brand.TEXT)
        tv.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** A big tappable pill. Two-line labels ("emoji\nname") are fine. */
    fun pill(
        ctx: Context,
        label: String,
        selected: Boolean = false,
        sizeSp: Float = 13f,
        heightDp: Float = 46f,
        danger: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(ctx).apply {
        text = label
        textSize = sizeSp
        gravity = Gravity.CENTER
        maxLines = 2
        minHeight = dp(ctx, heightDp)
        setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
        isClickable = true
        setOnClickListener { onClick() }
        restyle(this, selected, danger)
    }

    /** Small dim explanatory text. */
    fun caption(ctx: Context, text: String, sizeSp: Float = 12f): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(Brand.TEXT_DIM)
        setPadding(dp(ctx, 6f), dp(ctx, 4f), dp(ctx, 6f), dp(ctx, 4f))
    }

    fun row(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

    /** Layout of one cell of a [row]: equal share of the width (or [weight]) with a small margin. */
    fun cell(ctx: Context, weight: Float = 1f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
            val m = dp(ctx, 3f)
            setMargins(m, m, m, m)
        }

    /** An invisible cell that keeps the other cells of a short last row at the same width. */
    fun spacer(ctx: Context): View = View(ctx)
}
