package com.hesabe.sdk

/**
 * Everything the SDK can report going wrong. It never carries a key or a card number.
 *
 * `message` is the whole sentence for a screen or a log. `detail`, where there is one, is
 * the part that says why.
 */
public sealed class HesabeError(message: String) : Exception(message) {
    /** The app set something up wrongly. Raised before any payment page opens. */
    public data class Configuration(val detail: String) :
        HesabeError("Hesabe is not set up correctly: $detail")

    /** Hesabe could not be reached, or the connection dropped. */
    public data class Connection(val detail: String) :
        HesabeError("Could not reach Hesabe: $detail")

    /**
     * Hesabe refused the session: it is malformed, already used, or from the other
     * environment. Create a new one on your server.
     */
    public data class Rejected(val detail: String) :
        HesabeError("Hesabe did not accept the payment session: $detail")

    /** The payment flow ended and Hesabe has no transaction for the session yet. */
    public data object NoTransaction :
        HesabeError("Hesabe has no record of this payment yet.") {
        /** One value stands for every such answer, so it carries no stack trace of its own. */
        override fun fillInStackTrace(): Throwable = this
    }
}
