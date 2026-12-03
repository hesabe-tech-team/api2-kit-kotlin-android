package com.hesabe.demo

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hesabe.sdk.HesabeSavedCard
import com.hesabe.sdk.HesabeTransaction
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.PaymentResult
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * One result as the demo shows and keeps it: what the SDK reported, what the server found
 * when it asked Hesabe itself, and everything Hesabe said about the payment.
 */
data class PaymentRecord(
    val id: String = UUID.randomUUID().toString(),
    /** When the demo learned the result, in milliseconds since 1970. */
    val date: Long = System.currentTimeMillis(),
    val flow: Flow,
    val outcome: Outcome,
    /** Why, in the SDK's or the server's words, when there is something to explain. */
    val message: String? = null,
    /** Hesabe's token for the session. A later check asks Hesabe by it. */
    val token: String? = null,
    val reference: String? = null,
    /** With three decimals, as Hesabe or the server wrote it. */
    val amount: String? = null,
    /**
     * Hesabe's record as the SDK read it. `null` when Hesabe has none, and for a
     * saved-card charge, which the SDK takes no part in.
     */
    val transaction: HesabeTransaction? = null,
    /** What the server found when it asked Hesabe itself. */
    val confirmation: SandboxMerchantServer.Confirmation? = null,
    /** Why the server could not be asked. */
    val confirmationError: String? = null,
    /** Hesabe's answer to the server's saved-card charge. */
    val charge: SandboxMerchantServer.Charge? = null,
) {
    /** The SDK's seven results, as a value that can be stored. */
    enum class Outcome { Paid, CardSaved, Failed, Pending, Canceled, Unconfirmed, NotStarted }

    /** How the payment was started. */
    sealed interface Flow {
        /** The checkout sheet. No methods is the Indirect Method: Hesabe's own page. */
        data class Checkout(override val methods: List<PaymentMethod>) : Flow

        /** A session with amount `0.000`, which saves a card and charges nothing. */
        data object AddCard : Flow

        /** The server charged a saved card: no page, and no SDK. */
        data class SavedCard(val name: String) : Flow

        /** Settled by `recoverPayments()` at launch. */
        data object Recovered : Flow

        /** The methods the checkout sheet is asked for. */
        val methods: List<PaymentMethod> get() = emptyList()

        val title: String
            get() = when (this) {
                is Checkout -> when (methods) {
                    emptyList<PaymentMethod>() -> "Indirect Method"
                    listOf(PaymentMethod.knet) -> "KNET"
                    listOf(PaymentMethod.card) -> "Card"
                    else -> "Choose a method"
                }
                AddCard -> "Add a card"
                is SavedCard -> "Saved card"
                Recovered -> "Recovered at launch"
            }
    }

    // MARK: - From a result

    /** Takes what the SDK now says about the same payment. */
    fun applying(result: PaymentResult): PaymentRecord = when (result) {
        is PaymentResult.Paid -> settled(Outcome.Paid, result.transaction)
        is PaymentResult.CardSaved -> settled(Outcome.CardSaved, result.transaction)
        is PaymentResult.Failed -> settled(Outcome.Failed, result.transaction)
        is PaymentResult.Pending -> settled(Outcome.Pending, result.transaction)
        PaymentResult.Canceled -> copy(outcome = Outcome.Canceled, message = null)
        is PaymentResult.Unconfirmed -> copy(outcome = Outcome.Unconfirmed, message = result.error.message)
        is PaymentResult.NotStarted -> copy(outcome = Outcome.NotStarted, message = result.error.message)
    }

    private fun settled(outcome: Outcome, transaction: HesabeTransaction): PaymentRecord = copy(
        outcome = outcome,
        transaction = transaction,
        message = null,
        token = transaction.token ?: token,
        reference = transaction.orderReference ?: reference,
        amount = transaction.amount ?: amount,
    )

    // MARK: - Method

    /**
     * The method the payment was made with, when the demo can tell. Its logo is shown
     * beside the result.
     */
    val method: PaymentMethod?
        get() {
            when (flow) {
                is Flow.Checkout -> if (flow.methods.size == 1) return flow.methods[0]
                Flow.AddCard, is Flow.SavedCard -> return PaymentMethod.card
                Flow.Recovered -> Unit
            }
            // The customer chose in the list or on Hesabe's page. Hesabe's name for the
            // gateway says which: `KNET`, and `MPGS` or `CYBS` for a card (sandbox,
            // November 2026).
            return when (transaction?.paymentType?.uppercase()) {
                "KNET" -> PaymentMethod.knet
                "MPGS", "CYBS" -> PaymentMethod.card
                else -> null
            }
        }

    // MARK: - Verification

    /** What the SDK learned from Hesabe on the device, in one line. */
    val sdkReport: String
        get() {
            if (flow is Flow.SavedCard) return "Not involved. Your server charged the card."
            return when (outcome) {
                Outcome.Paid, Outcome.CardSaved, Outcome.Failed, Outcome.Pending -> transaction?.status ?: "No status"
                Outcome.Canceled -> "No transaction at Hesabe"
                Outcome.Unconfirmed -> "Could not ask Hesabe"
                Outcome.NotStarted -> "The payment never started"
            }
        }

    /** What the server learned by asking Hesabe itself. `null` until it has answered. */
    val serverReport: String?
        get() = charge?.status ?: confirmation?.status ?: confirmationError

    /**
     * Whether the SDK and the server say the same thing, and what that means for the
     * order.
     *
     * @property agrees `null` when there are not two answers to compare.
     */
    class Verdict(val agrees: Boolean?, val text: String)

    val verdict: Verdict
        get() {
            if (charge != null) {
                val consequence = if (charge.paid) "The order can be released." else "Nothing was charged."
                return Verdict(null, "Hesabe answered your server directly. $consequence")
            }
            if (confirmation == null) {
                return Verdict(null, "Your server has not confirmed this payment. Do not release the order.")
            }
            val consequence = if (confirmation.paid) "The order can be released." else "There is nothing to release."
            val sdkStatus = sdkStatus
                ?: return Verdict(null, "Only your server's answer counts here. $consequence")
            return if (sdkStatus.equals(confirmation.status, ignoreCase = true)) {
                Verdict(true, "They agree. $consequence")
            } else {
                Verdict(false, "They disagree. Act on your server's answer. $consequence")
            }
        }

    /**
     * Hesabe's status word as the SDK read it, in the server's terms. `null` when the
     * SDK has nothing to compare.
     */
    private val sdkStatus: String?
        get() = when (outcome) {
            Outcome.Paid, Outcome.CardSaved, Outcome.Failed, Outcome.Pending -> transaction?.status
            Outcome.Canceled -> SandboxMerchantServer.Confirmation.NOT_FOUND
            Outcome.Unconfirmed, Outcome.NotStarted -> null
        }

    companion object {
        /**
         * A result of the checkout sheet or of `recoverPayments()`.
         *
         * @param order the session the payment ran on. It names the payment when Hesabe
         *   has no transaction to name it by.
         */
        fun of(result: PaymentResult, flow: Flow, order: OrderSummary? = null): PaymentRecord =
            PaymentRecord(
                flow = flow, outcome = Outcome.Canceled,
                token = order?.token, reference = order?.reference, amount = order?.amount,
            ).applying(result)

        /**
         * The server's answer to charging a saved card. It is Hesabe's own answer to the
         * server, so there is nothing further to confirm.
         */
        fun of(charge: SandboxMerchantServer.Charge, card: HesabeSavedCard): PaymentRecord =
            PaymentRecord(
                flow = Flow.SavedCard(card.displayName),
                outcome = if (charge.paid) Outcome.Paid else Outcome.Failed,
                message = charge.message, token = charge.token, reference = charge.reference,
                amount = charge.amount, charge = charge,
            )

        /**
         * A saved-card charge whose answer never arrived. The request may have reached
         * Hesabe before the answer was lost, so it is never reported as not paid.
         */
        fun unansweredCharge(card: HesabeSavedCard, error: Throwable): PaymentRecord =
            PaymentRecord(
                flow = Flow.SavedCard(card.displayName), outcome = Outcome.Unconfirmed,
                message = "${error.message} The card may have been charged. Check before paying again.",
            )
    }
}

/**
 * What names an order once its session has gone to the checkout sheet. It is small enough
 * to keep while Android closes the app behind a payment.
 */
data class OrderSummary(val token: String, val reference: String, val amount: String)

// MARK: - History

/**
 * Every result the demo has shown, newest first, kept on the device so an earlier one can
 * be reopened.
 */
class PaymentHistory(private val store: SharedPreferences) {
    var records: List<PaymentRecord> by mutableStateOf(load())
        private set

    operator fun get(id: String): PaymentRecord? = records.firstOrNull { it.id == id }

    fun add(record: PaymentRecord) {
        records = (listOf(record) + records).take(LIMIT)
        save()
    }

    /** Changes one record in place. Nothing happens when it is no longer kept. */
    fun update(id: String, change: (PaymentRecord) -> PaymentRecord) {
        if (this[id] == null) return
        records = records.map { if (it.id == id) change(it) else it }
        save()
    }

    fun clear() {
        records = emptyList()
        save()
    }

    private fun load(): List<PaymentRecord> {
        val saved = store.getString(STORAGE_KEY, null) ?: return emptyList()
        return try {
            val entries = JSONArray(saved)
            (0 until entries.length()).mapNotNull { RecordJSON.read(entries.getJSONObject(it)) }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun save() {
        val entries = JSONArray()
        records.forEach { entries.put(RecordJSON.write(it)) }
        store.edit().putString(STORAGE_KEY, entries.toString()).apply()
    }

    private companion object {
        const val STORAGE_KEY = "paymentHistory"

        /** Enough for a demo. Each record holds Hesabe's answers in full. */
        const val LIMIT = 50
    }
}

/** A record as JSON, for the history kept on the device. */
internal object RecordJSON {
    fun write(record: PaymentRecord): JSONObject = JSONObject()
        .put("id", record.id)
        .put("date", record.date)
        .put("flow", write(record.flow))
        .put("outcome", record.outcome.name)
        .putOpt("message", record.message)
        .putOpt("token", record.token)
        .putOpt("reference", record.reference)
        .putOpt("amount", record.amount)
        // Hesabe's own record. `HesabeTransaction.decode` reads it back unchanged.
        .putOpt("transaction", record.transaction?.rawJSON)
        .putOpt("confirmation", record.confirmation?.let {
            JSONObject().put("paid", it.paid).put("status", it.status).putOpt("transaction", it.transaction?.rawJSON)
        })
        .putOpt("confirmationError", record.confirmationError)
        .putOpt("charge", record.charge?.let {
            JSONObject()
                .put("paid", it.paid).put("status", it.status)
                .putOpt("amount", it.amount).putOpt("reference", it.reference).putOpt("token", it.token)
                .putOpt("paymentId", it.paymentId).putOpt("transactionId", it.transactionId)
                .putOpt("trackId", it.trackId).putOpt("auth", it.auth).putOpt("paidOn", it.paidOn)
                .putOpt("message", it.message).putOpt("raw", it.raw)
        })

    fun read(json: JSONObject): PaymentRecord? {
        val outcome = PaymentRecord.Outcome.entries.firstOrNull { it.name == json.optString("outcome") }
        val flow = json.optJSONObject("flow")?.let(::readFlow)
        if (outcome == null || flow == null) return null
        return PaymentRecord(
            id = json.optString("id"),
            date = json.optLong("date"),
            flow = flow,
            outcome = outcome,
            message = json.text("message"),
            token = json.text("token"),
            reference = json.text("reference"),
            amount = json.text("amount"),
            transaction = json.text("transaction")?.let(::transaction),
            confirmation = json.optJSONObject("confirmation")?.let {
                SandboxMerchantServer.Confirmation(
                    paid = it.optBoolean("paid"), status = it.optString("status"),
                    transaction = it.text("transaction")?.let(::transaction))
            },
            confirmationError = json.text("confirmationError"),
            charge = json.optJSONObject("charge")?.let {
                SandboxMerchantServer.Charge(
                    paid = it.optBoolean("paid"), status = it.optString("status"),
                    amount = it.text("amount"), reference = it.text("reference"), token = it.text("token"),
                    paymentId = it.text("paymentId"), transactionId = it.text("transactionId"),
                    trackId = it.text("trackId"), auth = it.text("auth"), paidOn = it.text("paidOn"),
                    message = it.text("message"), raw = it.text("raw"))
            },
        )
    }

    fun write(flow: PaymentRecord.Flow): JSONObject = when (flow) {
        is PaymentRecord.Flow.Checkout ->
            JSONObject().put("kind", "checkout").put("methods", JSONArray(flow.methods.map { it.rawValue }))
        PaymentRecord.Flow.AddCard -> JSONObject().put("kind", "addCard")
        is PaymentRecord.Flow.SavedCard -> JSONObject().put("kind", "savedCard").put("name", flow.name)
        PaymentRecord.Flow.Recovered -> JSONObject().put("kind", "recovered")
    }

    fun readFlow(json: JSONObject): PaymentRecord.Flow? = when (json.optString("kind")) {
        "checkout" -> {
            val methods = json.optJSONArray("methods") ?: JSONArray()
            PaymentRecord.Flow.Checkout((0 until methods.length()).map { PaymentMethod(methods.optInt(it)) })
        }
        "addCard" -> PaymentRecord.Flow.AddCard
        "savedCard" -> PaymentRecord.Flow.SavedCard(json.optString("name"))
        "recovered" -> PaymentRecord.Flow.Recovered
        else -> null
    }

    private fun transaction(json: String): HesabeTransaction? =
        try {
            HesabeTransaction.decode(json)
        } catch (_: IllegalArgumentException) {
            null
        }

    /** A string field, or `null` when it is absent. `optString` would answer `""`. */
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key)
}
