package com.hesabe.sdk

import android.content.Context
import android.content.SharedPreferences
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The calls a device can make to Hesabe with a session and no merchant key: read the
 * session, build the payment page's address, and ask how the payment ended.
 *
 * Creating a session, refunds and everything else that needs the access code or the
 * secret key belong on your server.
 */
public class HesabeClient internal constructor(
    public val environment: HesabeEnvironment,
    /** Sends one request. Replaced in tests. */
    private val transport: Transport,
    /** Waits a number of milliseconds. Replaced in tests. */
    private val pause: suspend (Long) -> Unit,
) {
    public constructor(environment: HesabeEnvironment) : this(environment, HttpTransport, { delay(it) })

    // MARK: - Session

    /**
     * Reads the session's amount and enabled payment methods.
     *
     * @throws HesabeError.Rejected when Hesabe does not accept the session, which is also
     *   its answer for one that was already paid.
     * @throws HesabeError.Connection when Hesabe could not be reached.
     */
    public suspend fun details(session: HesabeSession): CheckoutDetails {
        val answer = send(endpoint("api/checkout-details", "data" to session.data))
        val unreadable = "Hesabe answered HTTP ${answer.status}"
        val envelope = JSONValue.parseOrNull(answer.body)?.objectOrNull ?: throw HesabeError.Rejected(unreadable)
        val response = envelope["response"]?.objectOrNull
        if (answer.status != 200 || envelope["status"]?.boolOrNull != true || response == null) {
            throw HesabeError.Rejected((envelope["message"] as? JSONValue.Text)?.value ?: unreadable)
        }
        return try {
            CheckoutDetails.decode(response)
        } catch (_: IllegalArgumentException) {
            throw HesabeError.Rejected(unreadable)
        }
    }

    /**
     * The address of the payment page for a session.
     *
     * @param method the payment type to open directly. A session created with
     *   `paymentType` 0 goes straight to that method's page: `paymentType=1` answered
     *   with a redirect to KNET (sandbox, November 2026). `null` opens Hesabe's own page,
     *   which lists every enabled method.
     */
    public fun paymentURL(session: HesabeSession, method: PaymentMethod? = null): String =
        if (method == null) {
            endpoint("payment", "data" to session.data)
        } else {
            endpoint("payment", "data" to session.data, "paymentType" to method.rawValue.toString())
        }

    /**
     * The address of Hesabe's embedded card form for a session: the card fields and the
     * pay button, served by Hesabe, with 3-D Secure inside the same page.
     *
     * Hesabe serves it to in-app web views only. A browser gets HTTP 403 (sandbox,
     * November 2026).
     *
     * @param language `ar` for Arabic. Anything else is English.
     */
    public fun cardFormURL(session: HesabeSession, language: String? = null): String =
        if (language == null) {
            endpoint("pay/webview", "data" to session.data)
        } else {
            endpoint("pay/webview", "data" to session.data, "locale" to if (language.startsWith("ar")) "ar" else "en")
        }

    // MARK: - Outcome

    /**
     * Every attempt Hesabe recorded for a session token. Empty when it has none, which
     * means no payment reached Hesabe.
     *
     * @throws HesabeError.Connection when Hesabe could not be asked.
     */
    public suspend fun transactions(token: String): List<HesabeTransaction> {
        // The token goes into the path, so it must not be able to change the path.
        if (token.isEmpty() || !token.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }) {
            throw HesabeError.Configuration("the session token is not alphanumeric")
        }
        val answer = send(endpoint("api/transaction/enquire/$token"))
        val envelope = JSONValue.parseOrNull(answer.body)?.objectOrNull
        val status = envelope?.get("status")?.boolOrNull

        // An unpaid session answers 404 {"status":false,"message":"Transaction not found"}.
        if (answer.status == 404 && status == false) return emptyList()
        if (answer.status != 200 || envelope == null || status == null) {
            throw HesabeError.Connection("Hesabe answered HTTP ${answer.status}")
        }
        return attempts(envelope["data"])
    }

    /**
     * Asks Hesabe how a payment ended.
     *
     * @param afterReturn `true` when the customer came back from the payment page, so a
     *   transaction is expected and the lookup is repeated for about ten seconds while
     *   Hesabe records it. `false` when the customer closed the page: one lookup, and no
     *   transaction means [PaymentResult.Canceled].
     */
    public suspend fun settle(token: String, afterReturn: Boolean): PaymentResult {
        // Five lookups at most: Hesabe limits lookups to 30 a minute.
        val waits = if (afterReturn) longArrayOf(0, 1_000, 2_000, 3_000, 4_000) else longArrayOf(0)
        var unsettled: HesabeTransaction? = null
        var lastError: HesabeError = HesabeError.NoTransaction

        for (wait in waits) {
            if (wait > 0) pause(wait)
            try {
                val attempts = transactions(token)
                attempts.firstOrNull { it.isPaid }?.let { return PaymentResult.Paid(it) }
                attempts.firstOrNull { it.isCardSaved }?.let { return PaymentResult.CardSaved(it) }
                attempts.firstOrNull { it.isFailed }?.let { return PaymentResult.Failed(it) }
                unsettled = attempts.firstOrNull() ?: unsettled
                lastError = HesabeError.NoTransaction
            } catch (error: HesabeError) {
                lastError = error
            }
        }

        unsettled?.let { return PaymentResult.Pending(it) }
        if (!afterReturn && lastError == HesabeError.NoTransaction) return PaymentResult.Canceled
        return PaymentResult.Unconfirmed(lastError)
    }

    // MARK: - Pending payments

    /**
     * Settles payments this device started and never saw the end of: the app was closed
     * during 3-D Secure, or the customer never came back from a banking app. Call it at
     * launch. Each payment is reported once it is paid, saved or failed.
     *
     * A payment whose checkout sheet Android brought back with the app is reported by
     * that sheet as well. Act on a result once per token, and leave this call out while
     * a sheet of yours is open.
     */
    public suspend fun recoverPayments(context: Context): List<PaymentResult> =
        recoverPayments(HesabePendingPayments.store(context))

    /** As [recoverPayments], for payments kept in a preferences file of your own. */
    public suspend fun recoverPayments(store: SharedPreferences): List<PaymentResult> {
        val pending = withContext(Dispatchers.IO) {
            HesabePendingPayments.prune(store)
            HesabePendingPayments.all(store)
        }
        val settled = mutableListOf<PaymentResult>()
        for (payment in pending) {
            if (payment.environment != environment) continue
            when (val result = settle(payment.token, afterReturn = false)) {
                is PaymentResult.Paid, is PaymentResult.CardSaved, is PaymentResult.Failed -> {
                    withContext(Dispatchers.IO) { HesabePendingPayments.resolve(payment.token, store) }
                    settled += result
                }
                is PaymentResult.Pending, PaymentResult.Canceled,
                is PaymentResult.Unconfirmed, is PaymentResult.NotStarted -> continue
            }
        }
        return settled
    }

    // MARK: - Transport

    private fun endpoint(path: String, vararg query: Pair<String, String>): String {
        val address = "${environment.baseURL}/$path"
        if (query.isEmpty()) return address
        return address + "?" + query.joinToString("&") { (name, value) ->
            "$name=${URLEncoder.encode(value, "UTF-8")}"
        }
    }

    private suspend fun send(url: String): Transport.Answer =
        try {
            transport.get(url)
        } catch (error: HesabeError) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw HesabeError.Connection(error.message ?: error.javaClass.simpleName)
        }

    /**
     * `{"status":true,"message":"Transaction found","data":{"data":[...]}}`. A single
     * record directly under `data` is read too.
     */
    private fun attempts(data: JSONValue?): List<HesabeTransaction> {
        val payload = data?.objectOrNull ?: return emptyList()
        val list = payload["data"]?.arrayOrNull
        val records = list?.mapNotNull { it.objectOrNull } ?: listOf(payload)
        return records.mapNotNull { record ->
            try {
                HesabeTransaction.decode(record)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
