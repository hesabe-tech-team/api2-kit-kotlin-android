package com.hesabe.sdk.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.hesabe.sdk.PaymentMethod

/**
 * The native list of payment methods, shown when the app offers more than one. Each row
 * is the method's name beside Hesabe's logo for it, under the amount.
 *
 * @param onChoice called once, with the method tapped.
 */
internal class MethodPickerView(
    context: Context,
    private val methods: List<PaymentMethod>,
    amount: String,
    private val onChoice: (PaymentMethod) -> Unit,
) : ScrollView(context) {
    private val list = LinearLayout(context)
    private val amountLabel = TextView(context)
    private val rows = methods.map { Row(context, it) }
    private var hasChosen = false

    init {
        isFillViewport = true
        list.orientation = LinearLayout.VERTICAL
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        amountLabel.text = amount
        amountLabel.textSize = 14f
        amountLabel.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        amountLabel.setPadding(dp(20), dp(20), dp(20), dp(8))
        list.addView(amountLabel)

        for (row in rows) {
            list.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            row.setOnClickListener { choose(row) }
        }
        apply(Palette.of(context))
    }

    /** Takes the colours of light or dark mode. */
    fun apply(palette: Palette) {
        setBackgroundColor(palette.background)
        amountLabel.setTextColor(palette.secondaryText)
        rows.forEach { it.apply(palette) }
    }

    private fun choose(row: Row) {
        if (hasChosen) return
        hasChosen = true
        // The row answers the tap at once, and no second row can be tapped while the
        // payment page opens.
        row.showSpinner()
        rows.forEach { it.isClickable = false }
        onChoice(row.method)
    }

    /** One method: the logo, the name, and a chevron that gives way to a spinner. */
    private class Row(context: Context, val method: PaymentMethod) : LinearLayout(context) {
        private val name = TextView(context)
        private val chevron = TextView(context)
        private val spinner = ProgressBar(context)
        private val divider = View(context)
        private val content = LinearLayout(context)

        init {
            orientation = VERTICAL
            isFocusable = true

            content.orientation = HORIZONTAL
            content.gravity = Gravity.CENTER_VERTICAL
            content.minimumHeight = dp(60)
            content.setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            // The logo joins its row when it arrives. A method Hesabe has no logo for
            // keeps its name alone, in line with the others.
            content.addView(HesabeMethodLogo(context).also { it.method = method })

            name.text = method.displayName
            name.textSize = 17f
            name.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            content.addView(
                name,
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })

            // U+203A. Android mirrors this glyph when the paragraph runs right to left,
            // and a paragraph with no letters takes its direction from the layout. The
            // text direction is pinned, and the glyph is turned by hand, so the chevron
            // points the right way on every release.
            chevron.text = "›"
            chevron.textDirection = View.TEXT_DIRECTION_LTR
            chevron.textSize = 24f
            chevron.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            content.addView(chevron)

            spinner.isIndeterminate = true
            spinner.visibility = View.GONE
            content.addView(spinner, LayoutParams(dp(22), dp(22)))

            addView(
                divider,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(0.75f).coerceAtLeast(1)).apply {
                    marginStart = dp(20 + HesabeLogos.BADGE_WIDTH + 16)
                })
        }

        override fun onRtlPropertiesChanged(layoutDirection: Int) {
            super.onRtlPropertiesChanged(layoutDirection)
            chevron.scaleX = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
        }

        fun apply(palette: Palette) {
            name.setTextColor(palette.text)
            chevron.setTextColor(palette.secondaryText)
            spinner.indeterminateTintList = ColorStateList.valueOf(palette.secondaryText)
            divider.setBackgroundColor(palette.divider)
            content.background = RippleDrawable(
                ColorStateList.valueOf(palette.divider), ColorDrawable(palette.background), null)
        }

        fun showSpinner() {
            chevron.visibility = View.GONE
            spinner.visibility = View.VISIBLE
        }
    }
}
