package com.hesabe.sdk.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue
import android.view.View

/**
 * The sheet's few colours, for light and dark mode.
 *
 * They are set in code and not in a theme. The sheet keeps its activity through a change
 * of dark mode, because a new activity would lose the payment page, so nothing re-reads a
 * theme when the mode changes.
 */
internal class Palette private constructor(
    val background: Int,
    val text: Int,
    val secondaryText: Int,
    val divider: Int,
    val accent: Int,
    val onAccent: Int,
) {
    companion object {
        const val SUCCESS = 0xFF2E9E4F.toInt()
        const val WARNING = 0xFFF08C00.toInt()

        private val light = Palette(
            background = Color.WHITE,
            text = 0xFF1C1B1F.toInt(),
            secondaryText = 0xFF6B6B70.toInt(),
            divider = 0x1F000000,
            accent = 0xFF0B57D0.toInt(),
            onAccent = Color.WHITE,
        )

        private val dark = Palette(
            background = 0xFF121214.toInt(),
            text = 0xFFE6E1E5.toInt(),
            secondaryText = 0xFFA5A5AB.toInt(),
            divider = 0x33FFFFFF,
            accent = 0xFFA8C7FA.toInt(),
            onAccent = 0xFF062E6F.toInt(),
        )

        fun of(context: Context): Palette {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) dark else light
        }
    }
}

/** Density-independent pixels as pixels. */
internal fun View.dp(value: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

internal fun View.dp(value: Int): Int = dp(value.toFloat())
