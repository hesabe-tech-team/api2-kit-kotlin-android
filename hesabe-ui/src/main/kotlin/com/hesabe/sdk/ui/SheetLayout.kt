package com.hesabe.sdk.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * The sheet's frame: a bar with Cancel, a title and a small spinner, over the screen of
 * the moment and the status that covers it.
 *
 * @param rightToLeft `true` lays the sheet out from right to left, whatever the device
 *   language is. Android applies it in an app whose manifest has
 *   `android:supportsRtl="true"`.
 */
internal class SheetLayout(context: Context, cancelTitle: String, rightToLeft: Boolean) : LinearLayout(context) {
    /** Covers the body while the sheet waits on Hesabe. */
    val status = StatusView(context)

    private val cancelButton = Button(context)
    private val titleLabel = TextView(context)
    private val progress = ProgressBar(context)
    private val divider = View(context)
    private val content = FrameLayout(context)
    private var body: View? = null

    /** Runs when Cancel is tapped. */
    var onCancel: (() -> Unit)? = null

    var title: String?
        get() = titleLabel.text?.toString()
        set(value) {
            titleLabel.text = value.orEmpty()
        }

    /** False while Hesabe is asked how the payment ended: that cannot be left half-way. */
    var isCancelEnabled: Boolean
        get() = cancelButton.isEnabled
        set(value) {
            cancelButton.isEnabled = value
            cancelButton.alpha = if (value) 1f else 0.4f
        }

    init {
        orientation = VERTICAL
        layoutDirection = if (rightToLeft) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        val bar = FrameLayout(context)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, dp(56)))

        cancelButton.text = cancelTitle
        cancelButton.textSize = 16f
        cancelButton.isAllCaps = false
        cancelButton.minWidth = 0
        cancelButton.minimumWidth = 0
        cancelButton.setPadding(dp(16), 0, dp(16), 0)
        cancelButton.stateListAnimator = null
        cancelButton.background = borderlessRipple()
        cancelButton.setOnClickListener { onCancel?.invoke() }
        bar.addView(
            cancelButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START or Gravity.CENTER_VERTICAL))

        titleLabel.textSize = 17f
        titleLabel.typeface = Typeface.DEFAULT_BOLD
        titleLabel.gravity = Gravity.CENTER
        titleLabel.maxLines = 1
        titleLabel.ellipsize = TextUtils.TruncateAt.END
        bar.addView(
            titleLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ).apply {
                // Room for Cancel on one side, and the same on the other so the title
                // stays in the middle.
                marginStart = dp(96)
                marginEnd = dp(96)
            })

        progress.isIndeterminate = true
        progress.visibility = View.GONE
        bar.addView(
            progress,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(20)
            })

        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, dp(0.75f).coerceAtLeast(1)))

        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(status, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)

        // The sheet draws behind the system bars. It keeps its content clear of them, of
        // a display cutout, and of the keyboard when a card is typed.
        setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val clear = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                setPadding(clear.left, clear.top, clear.right, clear.bottom)
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
        apply(Palette.of(context))
    }

    /** Takes the colours of light or dark mode. */
    fun apply(palette: Palette) {
        setBackgroundColor(palette.background)
        cancelButton.setTextColor(palette.accent)
        titleLabel.setTextColor(palette.text)
        progress.indeterminateTintList = ColorStateList.valueOf(palette.secondaryText)
        divider.setBackgroundColor(palette.divider)
        status.apply(palette)
        (body as? MethodPickerView)?.apply(palette)
    }

    /** Puts the method list or the payment page under the status. */
    fun setBody(view: View) {
        body?.let(content::removeView)
        body = view
        content.addView(view, 0, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** Shows the status over the body, or uncovers the body. */
    fun showStatus(covering: Boolean) {
        status.visibility = if (covering) View.VISIBLE else View.GONE
    }

    /** The small spinner in the bar, for a page that loads behind the one on screen. */
    fun showProgress(loading: Boolean) {
        progress.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun borderlessRipple() =
        context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless)).let {
            val ripple = it.getDrawable(0)
            it.recycle()
            ripple
        }
}
