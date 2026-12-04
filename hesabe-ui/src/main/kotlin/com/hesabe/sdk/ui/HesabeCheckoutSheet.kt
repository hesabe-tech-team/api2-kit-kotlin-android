package com.hesabe.sdk.ui

import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.contract.ActivityResultContract
import com.hesabe.sdk.HesabeConfiguration
import com.hesabe.sdk.HesabeEnvironment
import com.hesabe.sdk.HesabeError
import com.hesabe.sdk.HesabeSession
import com.hesabe.sdk.HesabeTransaction
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.PaymentResult
import com.hesabe.sdk.ReturnURLs

/**
 * The ready-made checkout: a sheet that takes one session, lets the customer pay, asks
 * Hesabe how it ended, and returns that.
 *
 *     private val sheet = HesabeCheckoutSheet(this, configuration) { result -> handle(result) }
 *
 *     sheet.present(session, methods = listOf(PaymentMethod.knet, PaymentMethod.card))
 *
 * Cards are entered in Hesabe's embedded card form inside the sheet. A session with
 * amount `0.000` and a customer shows the same form to save a card without a charge.
 *
 * The sheet is on screen as soon as [present] is called, with a loader for every step
 * that waits on Hesabe: reading the session, opening the payment page, and confirming
 * the payment.
 *
 * It is an activity of the SDK's own, started for a result. So the result still arrives
 * when Android has closed the app's process during 3-D Secure or in a banking app, and
 * the sheet works the same from an activity, a fragment and Compose. In Compose, use
 * [Contract] with `rememberLauncherForActivityResult`.
 *
 * @param caller the activity or fragment the sheet is presented from. Create the sheet
 *   with it, as a property or in `onCreate`: Android takes no new result callbacks once
 *   the activity has started.
 * @param onResult called on the main thread, once for each payment presented.
 */
public class HesabeCheckoutSheet(
    caller: ActivityResultCaller,
    private val configuration: HesabeConfiguration,
    private val strings: HesabeStrings = HesabeStrings.automatic,
    private val onResult: (PaymentResult) -> Unit,
) {
    private var isPresenting = false

    private val launcher = caller.registerForActivityResult(Contract()) { result ->
        isPresenting = false
        onResult(result)
    }

    /**
     * Presents the payment. [onResult] is called once Hesabe has been asked how it ended.
     *
     * @param session a session your server created. It is single use: after any result
     *   except [PaymentResult.NotStarted], pay again with a new one.
     * @param methods the payment methods to offer. One opens that method directly.
     *   Several show a native list of those enabled for the session, each with Hesabe's
     *   logo. None opens Hesabe's own page with every enabled method. Ignored by a
     *   session that only saves a card.
     */
    public fun present(session: HesabeSession, methods: List<PaymentMethod> = emptyList()) {
        if (isPresenting) {
            onResult(PaymentResult.NotStarted(HesabeError.Configuration("the checkout sheet is already presenting")))
            return
        }
        isPresenting = true
        launcher.launch(Request(session, configuration, methods, strings))
    }

    /**
     * One payment for the sheet: the session, and how to present it.
     *
     * @property methods as in [present].
     */
    public class Request(
        public val session: HesabeSession,
        public val configuration: HesabeConfiguration,
        public val methods: List<PaymentMethod> = emptyList(),
        public val strings: HesabeStrings = HesabeStrings.automatic,
    )

    /**
     * The sheet as an Activity Result contract, for Compose and for an app that keeps its
     * own launcher:
     *
     *     val checkout = rememberLauncherForActivityResult(HesabeCheckoutSheet.Contract()) { result ->
     *         handle(result)
     *     }
     *     checkout.launch(HesabeCheckoutSheet.Request(session, configuration, methods))
     */
    public class Contract : ActivityResultContract<Request, PaymentResult>() {
        override fun createIntent(context: Context, input: Request): Intent =
            Intent(context, HesabeCheckoutActivity::class.java).also { CheckoutExtras.write(input, it) }

        override fun parseResult(resultCode: Int, intent: Intent?): PaymentResult =
            CheckoutExtras.readResult(intent)
    }
}

/**
 * A request and its result as intent extras. Everything is a string or a number, so the
 * sheet's activity can be created again from them after Android has closed the process.
 */
internal object CheckoutExtras {
    private const val PREFIX = "com.hesabe.sdk.ui."
    private const val SESSION = PREFIX + "session"
    private const val ENVIRONMENT = PREFIX + "environment"
    private const val SUCCESS_URL = PREFIX + "successURL"
    private const val FAILURE_URL = PREFIX + "failureURL"
    private const val MERCHANT = PREFIX + "merchantDisplayName"
    private const val METHODS = PREFIX + "methods"
    private const val RESULT = PREFIX + "result"
    private const val TRANSACTION = PREFIX + "transaction"
    private const val ERROR = PREFIX + "error"
    private const val DETAIL = PREFIX + "detail"

    fun write(request: HesabeCheckoutSheet.Request, intent: Intent) {
        intent.putExtra(SESSION, request.session.data)
        intent.putExtra(ENVIRONMENT, request.configuration.environment.name)
        intent.putExtra(SUCCESS_URL, request.configuration.returnURLs.success)
        intent.putExtra(FAILURE_URL, request.configuration.returnURLs.failure)
        intent.putExtra(MERCHANT, request.configuration.merchantDisplayName)
        intent.putExtra(METHODS, request.methods.map { it.rawValue }.toIntArray())
        request.strings.write(intent)
    }

    /** The request the sheet was started with, or `null` when the intent is not the SDK's. */
    fun readRequest(intent: Intent): HesabeCheckoutSheet.Request? {
        val environment = HesabeEnvironment.entries.firstOrNull { it.name == intent.getStringExtra(ENVIRONMENT) }
        val strings = HesabeStrings.read(intent)
        val data = intent.getStringExtra(SESSION)
        val success = intent.getStringExtra(SUCCESS_URL)
        val failure = intent.getStringExtra(FAILURE_URL)
        if (environment == null || strings == null || data == null || success == null || failure == null) return null
        return try {
            HesabeCheckoutSheet.Request(
                session = HesabeSession(data),
                configuration = HesabeConfiguration(
                    environment, ReturnURLs(success, failure), intent.getStringExtra(MERCHANT)),
                methods = intent.getIntArrayExtra(METHODS)?.map(::PaymentMethod).orEmpty(),
                strings = strings,
            )
        } catch (_: HesabeError) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun writeResult(result: PaymentResult): Intent {
        val intent = Intent()
        val (name, transaction, error) = when (result) {
            is PaymentResult.Paid -> Triple("paid", result.transaction, null)
            is PaymentResult.CardSaved -> Triple("cardSaved", result.transaction, null)
            is PaymentResult.Failed -> Triple("failed", result.transaction, null)
            is PaymentResult.Pending -> Triple("pending", result.transaction, null)
            PaymentResult.Canceled -> Triple("canceled", null, null)
            is PaymentResult.Unconfirmed -> Triple("unconfirmed", null, result.error)
            is PaymentResult.NotStarted -> Triple("notStarted", null, result.error)
        }
        intent.putExtra(RESULT, name)
        transaction?.let { intent.putExtra(TRANSACTION, it.rawJSON) }
        when (error) {
            is HesabeError.Configuration -> intent.putExtra(ERROR, "configuration").putExtra(DETAIL, error.detail)
            is HesabeError.Connection -> intent.putExtra(ERROR, "connection").putExtra(DETAIL, error.detail)
            is HesabeError.Rejected -> intent.putExtra(ERROR, "rejected").putExtra(DETAIL, error.detail)
            HesabeError.NoTransaction -> intent.putExtra(ERROR, "noTransaction")
            null -> Unit
        }
        return intent
    }

    /**
     * The result the sheet's activity set. An activity that Android ended before it set
     * one may have left a payment in flight, so that is never read as a cancellation.
     */
    fun readResult(intent: Intent?): PaymentResult {
        val transaction = intent?.getStringExtra(TRANSACTION)?.let { json ->
            try {
                HesabeTransaction.decode(json)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val detail = intent?.getStringExtra(DETAIL).orEmpty()
        val error = when (intent?.getStringExtra(ERROR)) {
            "configuration" -> HesabeError.Configuration(detail)
            "connection" -> HesabeError.Connection(detail)
            "rejected" -> HesabeError.Rejected(detail)
            else -> HesabeError.NoTransaction
        }
        return when (intent?.getStringExtra(RESULT)) {
            "paid" -> transaction?.let(PaymentResult::Paid)
            "cardSaved" -> transaction?.let(PaymentResult::CardSaved)
            "failed" -> transaction?.let(PaymentResult::Failed)
            "pending" -> transaction?.let(PaymentResult::Pending)
            "canceled" -> PaymentResult.Canceled
            "unconfirmed" -> PaymentResult.Unconfirmed(error)
            "notStarted" -> PaymentResult.NotStarted(error)
            else -> null
        } ?: PaymentResult.Unconfirmed(HesabeError.Connection("the checkout closed before it had a result"))
    }
}
