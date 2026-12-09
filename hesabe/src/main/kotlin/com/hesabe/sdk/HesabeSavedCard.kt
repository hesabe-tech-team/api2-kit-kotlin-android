package com.hesabe.sdk

/**
 * A card a customer saved with Hesabe, in the shape of Hesabe's
 * `GET api/direct-payment/cards` answer.
 *
 * That call needs the merchant keys, so the app never makes it. Your server does, and can
 * pass each entry of `cards` through unchanged: [decodeList] reads it. The app shows the
 * list, and your server charges the chosen [id] with `POST api/direct-payment/charge-card`.
 *
 * @property id Hesabe's `card_id`. Only your server can charge or remove it.
 * @property maskedNumber the card number as Hesabe masks it, `****0008`.
 * @property brand the scheme as Hesabe writes it, `MASTERCARD` or `VISA`.
 */
public data class HesabeSavedCard(
    val id: Int,
    val maskedNumber: String,
    val expiryMonth: String,
    val expiryYear: String,
    val brand: String,
    val nameOnCard: String?,
) {
    /** The digits Hesabe leaves visible, `0008`. */
    public val lastFour: String get() = maskedNumber.filter { it.isDigit() }.takeLast(4)

    /** `MM/YY`, as printed on the card. */
    public val expiry: String get() = "$expiryMonth/$expiryYear"

    /** A line for a list: `Mastercard •••• 0008`. */
    public val displayName: String
        get() {
            val key = brand.uppercase().replace('_', ' ')
            val name = NAMES[key]
                ?: key.split(' ').joinToString(" ") { word -> word.lowercase().replaceFirstChar(Char::uppercase) }
            return "$name •••• $lastFour"
        }

    public companion object {
        private val NAMES = mapOf("MASTERCARD" to "Mastercard", "VISA" to "Visa", "AMEX" to "American Express")

        /**
         * Reads one entry of Hesabe's `cards` list.
         *
         * @throws IllegalArgumentException when [json] is not such an entry.
         */
        public fun decode(json: String): HesabeSavedCard =
            decode(requireNotNull(JSONValue.parse(json).objectOrNull) { "a saved card is a JSON object" })

        /**
         * Reads Hesabe's list of saved cards: the `cards` array itself, or an answer that
         * holds it as `cards`, which is how your server can pass it through.
         *
         * @throws IllegalArgumentException when [json] is neither.
         */
        public fun decodeList(json: String): List<HesabeSavedCard> {
            val document = JSONValue.parse(json)
            val entries = document.arrayOrNull ?: document.objectOrNull?.get("cards")?.arrayOrNull
            return requireNotNull(entries) { "no list of cards" }.map { entry ->
                decode(requireNotNull(entry.objectOrNull) { "a saved card is a JSON object" })
            }
        }

        private fun decode(entry: JSONValue.Object): HesabeSavedCard {
            fun text(key: String): String? = (entry[key] as? JSONValue.Text)?.value
            return HesabeSavedCard(
                // Hesabe sends ids as numbers in some answers and as strings in others.
                id = requireNotNull(entry["card_id"]?.intOrNull) { "card_id is not a number" },
                maskedNumber = requireNotNull(text("card_number")) { "card_number is missing" },
                expiryMonth = text("expiry_month").orEmpty(),
                expiryYear = text("expiry_year").orEmpty(),
                brand = text("brand").orEmpty(),
                nameOnCard = text("name_on_card"),
            )
        }
    }
}
