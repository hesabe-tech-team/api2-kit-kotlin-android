package com.hesabe.sdk

/**
 * A payment as Hesabe recorded it. Read from `api/transaction/enquire/<token>`.
 *
 * [rawJSON] is Hesabe's own record, and [decode] reads it again, so an app can store a
 * result and read it back unchanged.
 */
public class HesabeTransaction private constructor(
    /** Hesabe's whole record of the attempt, every field as sent. */
    private val record: JSONValue.Object,
    /**
     * Hesabe's status word. Observed so far: `SUCCESSFUL`, `FAILED` (a declined card, an
     * abandoned 3-D Secure) and `AUTHORIZED` (a card saved without a charge).
     */
    public val status: String,
) {
    public val token: String? = text("token")

    /** The amount charged, with three decimals, as Hesabe writes it. */
    public val amount: String? = text("amount")

    /** The order reference your server sent as `orderReferenceNumber`. */
    public val orderReference: String? = text("reference_number")

    public val paymentID: String? = text("PaymentID")

    public val transactionID: String? = text("TransactionID")

    /** The gateway's track id for the attempt. */
    public val trackID: String? = text("TrackID")

    /** The gateway terminal that took the payment. */
    public val terminal: String? = text("Terminal")

    /**
     * The authorisation code the bank gave the payment, when Hesabe reports one: `B00400`
     * for a KNET payment (sandbox, November 2026).
     */
    public val authCode: String? = text("auth_code")

    /** Hesabe's name for the method used, for example `KNET`. */
    public val paymentType: String? = text("payment_type")

    /**
     * The card scheme, when Hesabe reports one. The sandbox writes `-NA-` for KNET and for
     * MPGS, which is read as `null` (November 2026).
     */
    public val cardType: String? = text("customerCardType").unlessNotApplicable()

    /** The card number as Hesabe masks it, when Hesabe reports one. */
    public val maskedCard: String? = text("customerCard").unlessNotApplicable()

    /** Kuwait time (UTC+3) with no zone, as Hesabe writes it. */
    public val datetime: String? = text("datetime")

    /**
     * Hesabe's whole record as indented JSON, for a developer to read. It holds the
     * customer's name, email and mobile number as your server sent them to Hesabe: keep
     * it out of logs and off the screens your customers see.
     */
    public val rawJSON: String get() = record.prettyPrinted

    /** True only when Hesabe says the money moved. */
    public val isPaid: Boolean get() = status.uppercase() == "SUCCESSFUL"

    /**
     * True for a card verification that went through: the card is authenticated and
     * stored, and nothing was charged. Hesabe records it as `AUTHORIZED` with amount
     * `0.000` (sandbox, November 2026).
     */
    public val isCardSaved: Boolean
        get() = status.uppercase() == "AUTHORIZED" && amount?.trim()?.toBigDecimalOrNull()?.signum() == 0

    /** True when Hesabe recorded the attempt as over without a payment. */
    public val isFailed: Boolean
        get() = status.uppercase() in setOf("FAILED", "CANCELLED", "CANCELED", "DECLINED")

    override fun equals(other: Any?): Boolean = other is HesabeTransaction && other.record == record

    override fun hashCode(): Int = record.hashCode()

    /** The record holds the customer's details, so only what names the payment is printed. */
    override fun toString(): String = "HesabeTransaction(status=$status, token=$token)"

    /** Hesabe sends ids as strings in some answers and as numbers in others. */
    private fun text(key: String): String? = record[key]?.textOrNull

    /** Hesabe fills a card field it has nothing for with `-NA-`. */
    private fun String?.unlessNotApplicable(): String? = takeUnless { it == "-NA-" }

    public companion object {
        /**
         * Reads a transaction from Hesabe's record of it: one entry of the enquiry's
         * answer, or a [rawJSON] stored earlier.
         *
         * @throws IllegalArgumentException when [json] is not such a record.
         */
        public fun decode(json: String): HesabeTransaction =
            decode(requireNotNull(JSONValue.parse(json).objectOrNull) { "a transaction is a JSON object" })

        internal fun decode(record: JSONValue.Object): HesabeTransaction {
            val status = requireNotNull((record["status"] as? JSONValue.Text)?.value) { "status is missing" }
            return HesabeTransaction(record, status)
        }
    }
}

/**
 * How a payment ended. Every case comes from asking Hesabe, never from the redirect.
 *
 * Show it to the customer. Release the order from your server, which asks Hesabe itself:
 * a result that travelled through the device is not proof for fulfilment.
 */
public sealed interface PaymentResult {
    /** Hesabe confirms the payment. */
    public data class Paid(val transaction: HesabeTransaction) : PaymentResult

    /**
     * Hesabe authenticated the card and stored it for the session's customer. Nothing was
     * charged. Your server finds the card in its list of the customer's cards.
     */
    public data class CardSaved(val transaction: HesabeTransaction) : PaymentResult

    /** Hesabe recorded the attempt and it did not go through. Nothing was charged. */
    public data class Failed(val transaction: HesabeTransaction) : PaymentResult

    /** Hesabe has the payment and has not settled it. Do not charge again. */
    public data class Pending(val transaction: HesabeTransaction) : PaymentResult

    /** The customer closed the payment and Hesabe has no transaction for the session. */
    public data object Canceled : PaymentResult

    /**
     * The flow ended and the SDK could not find out how. The customer may have been
     * charged. Ask again with [HesabeClient.settle] or from your server.
     */
    public data class Unconfirmed(val error: HesabeError) : PaymentResult

    /** The payment never started. Nothing was charged. */
    public data class NotStarted(val error: HesabeError) : PaymentResult
}
