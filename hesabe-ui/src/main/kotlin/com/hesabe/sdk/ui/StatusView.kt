package com.hesabe.sdk.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * The SDK's one full-screen status: a loader with a line of text, a settled result, or a
 * failure with a way to try again. The sheet shows it while it reads the session, while a
 * payment page opens, and while Hesabe is asked how the payment ended, so the customer
 * never looks at a screen that does not answer a tap.
 */
internal class StatusView(context: Context) : LinearLayout(context) {
    private val spinner = ProgressBar(context)
    private val icon = ImageView(context)
    private val label = TextView(context)
    private val retryButton = Button(context)
    private var onRetry: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(32), dp(32), dp(32), dp(32))
        // The status covers the payment page. A tap on it must not reach the page.
        isClickable = true

        icon.visibility = View.GONE
        // The message says the same thing.
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icon, LayoutParams(dp(56), dp(56)))

        spinner.isIndeterminate = true
        addView(spinner, LayoutParams(dp(44), dp(44)))

        label.textSize = 17f
        label.typeface = Typeface.DEFAULT_BOLD
        label.gravity = Gravity.CENTER
        // A screen reader says each new line as it appears.
        label.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        retryButton.visibility = View.GONE
        retryButton.textSize = 15f
        retryButton.typeface = Typeface.DEFAULT_BOLD
        retryButton.isAllCaps = false
        retryButton.minHeight = dp(48)
        retryButton.minimumHeight = dp(48)
        retryButton.setPadding(dp(24), 0, dp(24), 0)
        // The button is flat: no shadow rises under it when it is pressed.
        retryButton.stateListAnimator = null
        retryButton.setOnClickListener { onRetry?.invoke() }
        addView(
            retryButton,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })

        apply(Palette.of(context))
    }

    /** Takes the colours of light or dark mode. */
    fun apply(palette: Palette) {
        setBackgroundColor(palette.background)
        label.setTextColor(palette.text)
        spinner.indeterminateTintList = ColorStateList.valueOf(palette.secondaryText)
        retryButton.setTextColor(palette.onAccent)
        val shape = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(palette.accent)
        }
        retryButton.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, shape)
    }

    /** A spinner over one line saying what the customer is waiting for. */
    fun showLoading(message: String) {
        icon.visibility = View.GONE
        retryButton.visibility = View.GONE
        spinner.visibility = View.VISIBLE
        label.text = message
    }

    /** The settled outcome, the way a card terminal shows its result before printing. */
    fun showResult(succeeded: Boolean, message: String) {
        spinner.visibility = View.GONE
        retryButton.visibility = View.GONE
        icon.setImageDrawable(ResultIcon(succeeded))
        icon.visibility = View.VISIBLE
        label.text = message
    }

    /** What went wrong, with a button that runs [onRetry]. */
    fun showFailure(message: String, retryTitle: String, onRetry: () -> Unit) {
        spinner.visibility = View.GONE
        icon.visibility = View.GONE
        label.text = message
        retryButton.text = retryTitle
        retryButton.visibility = View.VISIBLE
        this.onRetry = onRetry
    }
}

/** A filled circle with a tick, or with an exclamation mark, drawn to any size. */
private class ResultIcon(private val succeeded: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Path()

    override fun draw(canvas: Canvas) {
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        val centerX = bounds.exactCenterX()
        val centerY = bounds.exactCenterY()

        paint.style = Paint.Style.FILL
        paint.color = if (succeeded) Palette.SUCCESS else Palette.WARNING
        canvas.drawCircle(centerX, centerY, size / 2, paint)

        paint.color = 0xFFFFFFFF.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.09f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        mark.rewind()
        if (succeeded) {
            mark.moveTo(centerX - size * 0.22f, centerY + size * 0.02f)
            mark.lineTo(centerX - size * 0.06f, centerY + size * 0.18f)
            mark.lineTo(centerX + size * 0.24f, centerY - size * 0.16f)
            canvas.drawPath(mark, paint)
        } else {
            canvas.drawLine(centerX, centerY - size * 0.24f, centerX, centerY + size * 0.06f, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(centerX, centerY + size * 0.25f, size * 0.055f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("The platform no longer asks for it.")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
