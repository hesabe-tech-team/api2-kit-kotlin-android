package com.hesabe.sdk.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.ImageView
import com.hesabe.sdk.PaymentMethod
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hesabe's logos for payment methods, each on a white badge so it reads the same in light
 * and dark mode. The method list shows them, and your own screens can too.
 *
 * A logo is fetched once from [PaymentMethod.logoURL] and kept while the app runs. The
 * request carries nothing about the payment or the customer.
 */
public object HesabeLogos {
    /** The width of a badge, in density-independent pixels. */
    public const val BADGE_WIDTH: Int = 46

    /** The height of a badge, in density-independent pixels. */
    public const val BADGE_HEIGHT: Int = 30

    // Both maps are touched on the main thread only.
    private val badges = HashMap<PaymentMethod, Bitmap>()
    private val downloads = HashMap<PaymentMethod, Deferred<ByteArray?>>()

    /** Outlives any one caller, so a row that goes away does not cancel a shared download. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * The method's logo on a badge. `null` when Hesabe has no logo for the method or it
     * could not be fetched: show the method's name alone. A fetch that failed is tried
     * again the next time the logo is asked for.
     */
    public suspend fun badge(context: Context, method: PaymentMethod): Bitmap? =
        withContext(Dispatchers.Main.immediate) {
            badges[method]?.let { return@withContext it }

            // Two rows asking for the same logo share one download.
            val download = downloads.getOrPut(method) {
                scope.async { withContext(Dispatchers.IO) { logoData(method) } }
            }
            val data = download.await()
            downloads.remove(method)

            // Another caller may have drawn the badge while this one waited.
            badges[method]?.let { return@withContext it }
            val density = context.resources.displayMetrics.density
            val logo = data?.let { decode(it, density) } ?: return@withContext null
            draw(logo, density).also { badges[method] = it }
        }

    /** The badge when it has already been fetched. */
    internal fun fetched(method: PaymentMethod): Bitmap? = badges[method]

    /** Starts fetching the logos of [methods], so they are there when a list shows them. */
    internal fun prefetch(context: Context, methods: List<PaymentMethod>) {
        val application = context.applicationContext
        for (method in methods) {
            scope.launch { badge(application, method) }
        }
    }

    private fun logoData(method: PaymentMethod): ByteArray? {
        val connection = URL(method.logoURL).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            if (connection.responseCode == 200) connection.inputStream.use { it.readBytes() } else null
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Hesabe's logos come in every size, up to 1560 by 1000 pixels. The picture is read
     * at about twice the size it is drawn at, so a badge does not hold megabytes.
     */
    private fun decode(data: ByteArray, density: Float): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= BADGE_WIDTH * density * 2) sample *= 2
        val reduced = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(data, 0, data.size, reduced)
    }

    /**
     * A white rounded tile with the logo fitted inside it. Several of Hesabe's logos are
     * dark artwork on a clear background.
     */
    private fun draw(logo: Bitmap, density: Float): Bitmap {
        val width = BADGE_WIDTH * density
        val height = BADGE_HEIGHT * density
        val badge = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(badge)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val inset = density / 2
        val tile = RectF(inset, inset, width - inset, height - inset)
        val corner = 5 * density
        paint.color = Color.WHITE
        canvas.drawRoundRect(tile, corner, corner, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = 0x26000000
        canvas.drawRoundRect(tile, corner, corner, paint)

        val margin = 4 * density
        val scale = minOf((width - 2 * margin) / logo.width, (height - 2 * margin) / logo.height)
        val drawnWidth = logo.width * scale
        val drawnHeight = logo.height * scale
        val left = (width - drawnWidth) / 2
        val top = (height - drawnHeight) / 2
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawBitmap(logo, null, RectF(left, top, left + drawnWidth, top + drawnHeight), paint)
        return badge
    }
}

/**
 * A payment method's logo for your own buttons and rows: the badge the method list shows.
 * It keeps the badge's room while the logo is fetched, and when Hesabe has none.
 *
 *     HesabeMethodLogo(context).apply { method = PaymentMethod.knet }
 */
public class HesabeMethodLogo @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
) : ImageView(context, attributes) {
    private var loading: Job? = null

    /** The method whose logo is shown. `null` shows none. */
    public var method: PaymentMethod? = null
        set(value) {
            if (field == value) return
            field = value
            load()
        }

    init {
        scaleType = ScaleType.FIT_CENTER
        // The method's name is beside it.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(dp(HesabeLogos.BADGE_WIDTH), widthMeasureSpec),
            resolveSize(dp(HesabeLogos.BADGE_HEIGHT), heightMeasureSpec))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        load()
    }

    override fun onDetachedFromWindow() {
        loading?.cancel()
        super.onDetachedFromWindow()
    }

    private fun load() {
        loading?.cancel()
        val method = method
        setImageBitmap(method?.let(HesabeLogos::fetched))
        if (method == null || drawable != null || !isAttachedToWindow) return
        loading = CoroutineScope(Dispatchers.Main.immediate).launch {
            setImageBitmap(HesabeLogos.badge(context, method))
        }
    }
}
