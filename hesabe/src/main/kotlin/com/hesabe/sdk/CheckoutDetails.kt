package com.hesabe.sdk

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What Hesabe says about a session before anything is paid: the amount and the payment
 * methods enabled for it. Read from `api/checkout-details`, which takes the session's
 * `data` and no merchant key.
 *
 * @property token Hesabe's token for the session. The outcome is looked up by it.
 * @property requestedMethod the payment type the server asked for. `0` leaves the choice
 *   to the customer.
 * @property paymentMethods every payment type enabled for this session.
 * @property directGateways the card gateways behind Hesabe's embedded card form on this
 *   account, as payment type ids. `[5]`, CyberSource, on the sandbox and on a production
 *   account on 27 November 2026. `[2]`, MPGS, on the sandbox ten days earlier. Empty when
 *   the account has no Direct Method.
 * @property directCardSchemes the card schemes the form accepts, as Hesabe names them:
 *   `VISA` and `MASTERCARD` with CyberSource, and also `DINERS_CLUB` and `UNION_PAY` with
 *   MPGS (sandbox, November 2026).
 * @property hasCustomer true when your server put a Hesabe customer on the session
 *   (`customer_id`).
 * @property offersCardSaving true when the card form offers to save the card: `saveCard`
 *   with a customer.
 */
@ConsistentCopyVisibility
public data class CheckoutDetails internal constructor(
    val token: String,
    val amount: BigDecimal,
    val currency: String,
    val requestedMethod: PaymentMethod,
    val paymentMethods: List<PaymentMethod>,
    val directGateways: List<PaymentMethod>,
    val directCardSchemes: List<String>,
    val hasCustomer: Boolean,
    val offersCardSaving: Boolean,
) {
    /**
     * True for a session that saves a card and charges nothing: amount `0.000` with a
     * customer. The card form then reads "Save Card" in place of "Pay".
     */
    public val isCardVerification: Boolean get() = amount.signum() == 0 && hasCustomer

    /**
     * The methods among [from] that this session can be paid with, in the order asked
     * for. Apple Pay and Google Pay are left out.
     *
     * Hesabe has one payment type per card gateway, and the gateway is Hesabe's setting
     * for the account, not the app's choice. So a card type the session does not have
     * stands for the type it has for the same cards: `card` is offered as type 5 on an
     * account with 5 and not 2, which is what a production account listed in November
     * 2026.
     */
    public fun offered(from: List<PaymentMethod>): List<PaymentMethod> {
        val offered = mutableListOf<PaymentMethod>()
        for (method in from) {
            if (method.isApplePay || method.isGooglePay) continue
            val enabled = if (method in paymentMethods) method else method.sameCardsOnOtherGateway
            if (enabled == null || enabled !in paymentMethods || enabled in offered) continue
            offered += enabled
        }
        return offered
    }

    /**
     * True when the method is paid in Hesabe's embedded card form: a card type, on an
     * account with a direct card gateway. The form uses that gateway whichever card type
     * was asked for: a session created with payment type 2 saved its card as `CYBS` on
     * the sandbox on 26 November 2026. Every other method opens Hesabe's payment page.
     */
    public fun usesCardForm(method: PaymentMethod): Boolean {
        if (!method.isCard || directGateways.isEmpty()) return false
        // Hesabe's name for American Express in this list has not been seen: no account
        // the SDK was run against has it (December 2026). The names seen are capitals
        // with underscores, as in `UNION_PAY`, so `AMEX` and `AMERICAN_EXPRESS` both count.
        return !method.isAmex || directCardSchemes.any { it.uppercase().startsWith("AM") }
    }

    /** The amount as Hesabe writes it: the currency and three decimals, `KWD 1.000`. */
    public val formattedAmount: String
        get() = "$currency ${amount.setScale(3, RoundingMode.HALF_UP).toPlainString()}"

    internal companion object {
        /**
         * Reads the `response` object of Hesabe's answer.
         *
         * Hesabe sends the amount as a number here and as a string elsewhere, and the
         * payment type as `"0"` (sandbox, November 2026). Both spellings are read.
         *
         * @throws IllegalArgumentException when the token or the amount is missing.
         */
        fun decode(response: JSONValue.Object): CheckoutDetails {
            val token = requireNotNull(response["token"]?.textOrNull) { "token is missing" }
            val amount = when (val value = response["amount"]) {
                is JSONValue.Number -> value.text.toBigDecimalOrNull()
                is JSONValue.Text -> value.value.trim().toBigDecimalOrNull()
                else -> null
            }
            return CheckoutDetails(
                token = token,
                amount = requireNotNull(amount) { "amount is not a number" },
                currency = (response["currency"] as? JSONValue.Text)?.value ?: "KWD",
                requestedMethod = PaymentMethod(response["paymentTypeId"]?.intOrNull ?: 0),
                paymentMethods = methods(response["paymentMethods"]),
                directGateways = methods(response["activeDirectGatewayIds"]),
                directCardSchemes = response["directSupportedCardTypes"]?.arrayOrNull
                    ?.mapNotNull { (it as? JSONValue.Text)?.value }.orEmpty(),
                hasCustomer = response["hasCustomer"]?.boolOrNull ?: false,
                offersCardSaving = response["merchantSaveCard"]?.boolOrNull ?: false,
            )
        }

        private fun methods(list: JSONValue?): List<PaymentMethod> =
            list?.arrayOrNull?.mapNotNull { it.intOrNull }?.map(::PaymentMethod).orEmpty()
    }
}
