package com.hesabe.sdk

/**
 * A Hesabe payment type id. Hesabe calls it `paymentType`.
 *
 * It is a class, not an enum, so a type Hesabe adds later still works: pass its id.
 */
public class PaymentMethod(public val rawValue: Int) {
    /**
     * True for the four card types, which Hesabe's Direct Method takes: 2 and 5 are Visa
     * and Mastercard, 7 and 8 are American Express.
     */
    public val isCard: Boolean get() = rawValue in intArrayOf(2, 5, 7, 8)

    /** True for the two American Express types, 7 and 8. */
    public val isAmex: Boolean get() = rawValue == 7 || rawValue == 8

    /**
     * The payment type for the same cards on Hesabe's other card gateway: 2 and 5 are one
     * pair, 7 and 8 the other. `null` for every method that is not a card.
     */
    internal val sameCardsOnOtherGateway: PaymentMethod?
        get() = when (rawValue) {
            2 -> cardCyberSource
            5 -> card
            7 -> amexMPGS
            8 -> amex
            else -> null
        }

    /**
     * True for the six Apple Pay types, 9 to 14. Apple Pay does not exist on Android, so
     * the method list never offers them, even when the account has them enabled.
     */
    public val isApplePay: Boolean get() = rawValue in 9..14

    /**
     * True for Google Pay, type 16. It is not part of this version of the SDK, so the
     * method list never offers it, even when the account has it enabled.
     */
    public val isGooglePay: Boolean get() = rawValue == 16

    /**
     * Hesabe's logo for the method: a PNG in Hesabe's assets bucket, named by the payment
     * type id. Hesabe has none for some ids, and the address then answers 404.
     */
    public val logoURL: String get() = "$LOGOS/$rawValue.png"

    /** The name shown in the method list. */
    public val displayName: String
        get() = when (rawValue) {
            1 -> "KNET"
            2, 5 -> "Visa / Mastercard"
            7, 8 -> "American Express"
            9, 10 -> "Apple Pay"
            11, 12 -> "Apple Pay (KNET)"
            13 -> "Apple Pay (international cards)"
            14 -> "Apple Pay (American Express)"
            16 -> "Google Pay"
            18 -> "Deema"
            20 -> "Samsung Pay"
            else -> "Payment method $rawValue"
        }

    override fun equals(other: Any?): Boolean = other is PaymentMethod && other.rawValue == rawValue

    override fun hashCode(): Int = rawValue

    override fun toString(): String = "PaymentMethod($rawValue)"

    @Suppress("ConstPropertyName") // The names are the ones Hesabe's other SDKs use.
    public companion object {
        private const val LOGOS = "https://hesabe-assets-ir.s3.eu-west-1.amazonaws.com/landingpage/assets"

        @JvmField
        public val knet: PaymentMethod = PaymentMethod(1)

        /**
         * Visa and Mastercard. The id is the MPGS one. On an account whose cards go
         * through CyberSource the checkout sheet offers type 5 for it: see
         * [CheckoutDetails.offered].
         */
        @JvmField
        public val card: PaymentMethod = PaymentMethod(2)

        /** Visa and Mastercard through CyberSource. */
        @JvmField
        public val cardCyberSource: PaymentMethod = PaymentMethod(5)

        /**
         * American Express. On an account that has type 8 and not 7, the checkout sheet
         * offers 8 for it.
         */
        @JvmField
        public val amex: PaymentMethod = PaymentMethod(7)

        /** American Express through MPGS. */
        @JvmField
        public val amexMPGS: PaymentMethod = PaymentMethod(8)

        @JvmField
        public val deema: PaymentMethod = PaymentMethod(18)

        @JvmField
        public val samsungPay: PaymentMethod = PaymentMethod(20)
    }
}
