package com.hesabe.sdk

import kotlin.io.encoding.Base64

/**
 * One payment, as your server created it with Hesabe's Checkout API.
 *
 * It holds the `response.data` string from the Checkout API answer and nothing else.
 * That string opens one payment and cannot create another, so it is safe on the device.
 * The merchant keys that produced it stay on your server.
 *
 * @param data `response.data` from the Checkout API. A session created with
 *   `embeddedPayment` comes wrapped in base64 JSON; that form is accepted too.
 * @throws HesabeError.Configuration when [data] is neither.
 */
public class HesabeSession(data: String) {
    /** The hex string Hesabe's payment page takes as `data`. */
    public val data: String

    init {
        val trimmed = data.trim()
        this.data = if (isHex(trimmed)) trimmed else unwrapped(trimmed)
    }

    override fun equals(other: Any?): Boolean = other is HesabeSession && other.data == data

    override fun hashCode(): Int = data.hashCode()

    /** The session's `data` opens a payment, so it stays out of logs. */
    override fun toString(): String = "HesabeSession(${data.length} characters)"

    private companion object {
        /**
         * An embedded session is base64 JSON `{data, token, session_id, ...}`. Hesabe's
         * payment page and checkout-details answer 400 for the wrapper and take the inner
         * `data` (sandbox, November 2026).
         */
        fun unwrapped(wrapper: String): String {
            val json = try {
                Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(wrapper).decodeToString()
            } catch (_: IllegalArgumentException) {
                null
            }
            val inner = json?.let(JSONValue::parseOrNull)?.objectOrNull?.get("data")
            return (inner as? JSONValue.Text)?.value?.takeIf(::isHex)
                ?: throw HesabeError.Configuration(
                    "the session is not the response.data string from Hesabe's Checkout API")
        }

        fun isHex(text: String): Boolean =
            text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}
