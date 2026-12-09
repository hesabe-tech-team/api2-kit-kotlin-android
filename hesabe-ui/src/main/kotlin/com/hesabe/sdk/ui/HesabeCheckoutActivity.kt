package com.hesabe.sdk.ui

import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import com.hesabe.sdk.CheckoutDetails
import com.hesabe.sdk.HesabeClient
import com.hesabe.sdk.HesabeError
import com.hesabe.sdk.HesabePendingPayments
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.PaymentResult
import com.hesabe.sdk.PendingPayment
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The checkout sheet on screen. [HesabeCheckoutSheet.Contract] starts it and reads its
 * result. An app never starts it directly.
 *
 * One payment is one coroutine, top to bottom: read the session, let the customer choose
 * a method, show the payment page, ask Hesabe how it ended, return that.
 */
internal class HesabeCheckoutActivity : ComponentActivity() {
    private val scope = MainScope()
    private lateinit var request: HesabeCheckoutSheet.Request
    private lateinit var client: HesabeClient
    private lateinit var layout: SheetLayout

    private var page: PaymentPage? = null

    /** What Cancel and system Back do at this step. `null` while they do nothing. */
    private var onCancel: (() -> Unit)? = null

    /**
     * The session's token from the moment its payment page opens. It is kept across the
     * activity being created again, when the page itself is lost.
     */
    private var openedToken: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val request = CheckoutExtras.readRequest(intent)
        if (request == null) {
            finish(PaymentResult.NotStarted(HesabeError.Configuration("the checkout was opened without a session")))
            return
        }
        this.request = request
        client = HesabeClient(request.configuration.environment)

        layout = SheetLayout(this, request.strings.cancel, request.strings.isRightToLeft)
        layout.onCancel = { onCancel?.invoke() }
        setContentView(layout)
        window.setBackgroundDrawable(ColorDrawable(Palette.of(this).background))

        // System Back is Cancel, at every step: the sheet never closes without asking
        // Hesabe what happened to a payment whose page was open.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                onCancel?.invoke()
            }
        })

        // Android can end the app with a payment page open, and then nothing emptied that
        // page's store. It is deleted before this payment starts, and also when this
        // sheet comes back without its page. After the first frame: the web view takes a
        // moment to start, and the loader is on screen by then.
        Choreographer.getInstance().postFrameCallback {
            layout.post {
                try {
                    PaymentWebData.deleteStale()
                } catch (_: RuntimeException) {
                    // No working System WebView. The payment page reports that itself.
                }
            }
        }

        val restoredToken = savedInstanceState?.getString(STATE_TOKEN)
        scope.launch {
            finish(if (restoredToken == null) checkout() else resume(restoredToken))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        openedToken?.let { outState.putString(STATE_TOKEN, it) }
    }

    /**
     * The activity lives through rotation, dark mode and every other change of
     * configuration, because a new activity would lose the payment page half-way. So the
     * colours are changed here by hand.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::layout.isInitialized) return
        enableEdgeToEdge()
        val palette = Palette.of(this)
        window.setBackgroundDrawable(ColorDrawable(palette.background))
        layout.apply(palette)
        page?.apply(palette)
    }

    override fun onDestroy() {
        scope.cancel()
        page?.destroy()
        page = null
        super.onDestroy()
    }

    private fun finish(result: PaymentResult) {
        setResult(RESULT_OK, CheckoutExtras.writeResult(result))
        finish()
    }

    // MARK: - The payment

    private suspend fun checkout(): PaymentResult {
        val strings = request.strings
        val configuration = request.configuration

        // Fetched while the session is read, so the method list opens with its logos.
        if (request.methods.size > 1) HesabeLogos.prefetch(this, request.methods)

        val details = when (val start = start()) {
            is Start.Ready -> start.details
            is Start.Ended -> return start.result
        }

        // A session that only saves a card has one way through: the card form.
        val offered = if (details.isCardVerification) emptyList() else details.offered(request.methods)
        if (!details.isCardVerification && request.methods.isNotEmpty() && offered.isEmpty()) {
            return PaymentResult.NotStarted(
                HesabeError.Configuration("none of the requested payment methods is enabled for this session"))
        }

        var method = offered.singleOrNull()
        if (offered.size > 1) {
            layout.title = configuration.merchantDisplayName ?: strings.chooseMethod
            method = choose(offered, details.formattedAmount) ?: return PaymentResult.Canceled
        }

        // Cards go to Hesabe's embedded form. Every other method, and a card the form
        // does not take on this account, goes to Hesabe's payment page.
        val usesCardForm = details.isCardVerification || (method?.let(details::usesCardForm) ?: false)
        val ended = CompletableDeferred<PaymentPage.Outcome>()
        val page = try {
            PaymentPage(
                activity = this,
                pageURL = if (usesCardForm) {
                    client.cardFormURL(request.session, strings.languageCode)
                } else {
                    client.paymentURL(request.session, method)
                },
                returnURLs = configuration.returnURLs,
                onShown = { layout.showStatus(covering = false) },
                onProgress = layout::showProgress,
                onOutcome = { ended.complete(it) },
            )
        } catch (_: RuntimeException) {
            // The system's web view is missing, disabled or being updated.
            return PaymentResult.NotStarted(HesabeError.Configuration("this device has no working System WebView"))
        }
        this.page = page

        // Written down before the page opens: from here on money can move without the
        // app seeing the end of it.
        withContext(Dispatchers.IO) {
            HesabePendingPayments.track(
                PendingPayment(details.token, configuration.environment), applicationContext)
        }
        openedToken = details.token

        layout.title = if (details.isCardVerification) {
            strings.addCard
        } else {
            configuration.merchantDisplayName ?: method?.displayName
        }
        // The loader takes the method list's place and stays until the page is there.
        layout.status.showLoading(strings.opening(method, usesCardForm))
        layout.showStatus(covering = true)
        layout.setBody(page.view)
        onCancel = page::cancel
        page.load()

        return confirm(details.token, ended.await())
    }

    /**
     * The activity was created again after its payment page had opened: Android closed
     * the app while the customer was in a banking app, or to free memory. The page and
     * what was typed in it are gone, and the session cannot be opened a second time, so
     * the sheet goes straight to asking Hesabe. A payment Hesabe has no record of stays
     * written down for [HesabeClient.recoverPayments], and is never called canceled.
     */
    private suspend fun resume(token: String): PaymentResult {
        openedToken = token
        layout.title = request.configuration.merchantDisplayName
        return confirm(token, PaymentPage.Outcome.Returned)
    }

    /** Covers the page, asks Hesabe how the payment ended, and shows the answer. */
    private suspend fun confirm(token: String, outcome: PaymentPage.Outcome): PaymentResult {
        onCancel = null
        layout.isCancelEnabled = false
        page?.stop()
        layout.status.showLoading(request.strings.confirming)
        layout.showStatus(covering = true)

        val result = settled(outcome) { afterReturn -> client.settle(token, afterReturn) }

        when (result) {
            is PaymentResult.Paid, is PaymentResult.CardSaved, is PaymentResult.Failed,
            PaymentResult.Canceled, is PaymentResult.NotStarted ->
                withContext(Dispatchers.IO) { HesabePendingPayments.resolve(token, applicationContext) }
            // Left for recoverPayments() at the next launch.
            is PaymentResult.Pending, is PaymentResult.Unconfirmed -> Unit
        }

        request.strings.summary(result)?.let { summary ->
            layout.status.showResult(summary.succeeded, summary.message)
            delay(SETTLED_MILLISECONDS)
        }
        return result
    }

    // MARK: - Reading the session

    /** How the first step ended: with the session read, or with the checkout over. */
    private sealed interface Start {
        class Ready(val details: CheckoutDetails) : Start
        class Ended(val result: PaymentResult) : Start
    }

    /** Reads the session from Hesabe behind a loader. The sheet is already on screen. */
    private suspend fun start(): Start {
        val strings = request.strings
        layout.title = request.configuration.merchantDisplayName

        while (true) {
            layout.status.showLoading(strings.preparing)
            layout.showStatus(covering = true)

            val attempt = scope.async {
                try {
                    Result.success(client.details(request.session))
                } catch (error: HesabeError) {
                    Result.failure(error)
                }
            }
            onCancel = { attempt.cancel() }
            val read = try {
                attempt.await()
            } catch (_: CancellationException) {
                // Cancel ended the request. When the sheet itself is going away, so does
                // this coroutine.
                currentCoroutineContext().ensureActive()
                return Start.Ended(PaymentResult.Canceled)
            }

            read.getOrNull()?.let { return Start.Ready(it) }
            val error = read.exceptionOrNull() as? HesabeError
                ?: HesabeError.Connection("the session could not be read")
            // Reading a session changes nothing at Hesabe, so a lost connection is tried
            // again in place. A session Hesabe refused stays refused.
            if (error !is HesabeError.Connection || !offerRetry(error, strings.tryAgain)) {
                return Start.Ended(PaymentResult.NotStarted(error))
            }
        }
    }

    /** Shows what went wrong. True when the customer asks to try again, false on Cancel. */
    private suspend fun offerRetry(error: HesabeError, retryTitle: String): Boolean =
        suspendCancellableCoroutine { waiting ->
            layout.status.showFailure(error.message.orEmpty(), retryTitle) {
                if (waiting.isActive) waiting.resume(true)
            }
            onCancel = { if (waiting.isActive) waiting.resume(false) }
        }

    // MARK: - Choosing a method

    /** Shows the method list. `null` when the customer cancels. */
    private suspend fun choose(offered: List<PaymentMethod>, amount: String): PaymentMethod? =
        suspendCancellableCoroutine { waiting ->
            val picker = MethodPickerView(this, offered, amount) { method ->
                if (waiting.isActive) waiting.resume(method)
            }
            layout.setBody(picker)
            layout.showStatus(covering = false)
            onCancel = { if (waiting.isActive) waiting.resume(null) }
        }

    private companion object {
        const val STATE_TOKEN = "com.hesabe.sdk.ui.openedToken"

        /** How long the settled outcome stays on screen before the sheet closes. */
        const val SETTLED_MILLISECONDS = 1_200L
    }
}
