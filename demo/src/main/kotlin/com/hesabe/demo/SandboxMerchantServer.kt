//  SANDBOX DEMO ONLY. Do not ship this file, and do not copy it into an app.
//
//  It does a merchant server's work inside the app, so the demo runs from Android Studio
//  with nothing else to start. To do that it holds Hesabe's published sandbox keys and
//  encrypts with them.
//
//  In a live app the merchant keys and this code are on your server, never in the app.
//  Anything compiled into an app can be read out of it, so keys in an app are keys
//  anyone can use: to create sessions for any amount, to read your transactions and to
//  charge your customers' saved cards.
//
//  What to build instead: each method of `SandboxMerchantServer` is one endpoint of
//  your server, which the app calls over HTTPS. The paths are yours to name.
//
//      POST /payments/session   {"quantity": 2, "saveCard": false}
//        answers  {"data": "9e5a960d...", "token": "842217...",
//                  "reference": "AND-1795564800000", "amount": "0.500"}
//      POST /payments/confirm   {"token": "842217..."}
//        answers  {"paid": true, "status": "SUCCESSFUL", "transaction": {...}}
//      POST /cards/session      {}
//        answers  as /payments/session, with "amount": "0.000"
//      GET  /cards
//        answers  {"cards": [...]}, Hesabe's list unchanged
//      POST /cards/charge       {"cardId": 2001, "quantity": 2}
//        answers  {"paid": true, "status": "CAPTURED", "amount": "0.500", ...}
//      POST /cards/remove       {"cardId": 2001}
//        answers  {"removed": true}
//
//  Your server takes the customer from its own login, never from a value the app
//  sends, and it owns the price: the app says what was ordered, never what it costs.

package com.hesabe.demo

import android.content.Context
import com.hesabe.sdk.HesabeError
import com.hesabe.sdk.HesabeSavedCard
import com.hesabe.sdk.HesabeSession
import com.hesabe.sdk.HesabeTransaction
import java.io.IOException
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** What can go wrong between the demo's server and Hesabe. */
sealed class MerchantServerError(message: String) : Exception(message) {
    /** No answer arrived. Hesabe may still have acted on the request. */
    class Unreachable(detail: String) : MerchantServerError("Could not reach Hesabe: $detail")

    /** Hesabe answered, and not with what was asked for. */
    class Refused(detail: String) : MerchantServerError("The request was refused: $detail")
}

/**
 * The demo's stand-in for your server: every Hesabe call that needs the merchant keys.
 * Each method is one endpoint of the server you build, named in its comment.
 */
class SandboxMerchantServer(context: Context) {
    /**
     * Hesabe's published sandbox account. Yours come from Merchant Panel, Profile,
     * Merchant Keys, and exist on your server only.
     */
    private object Keys {
        const val MERCHANT_CODE = "842217"
        const val ACCESS_CODE = "c333729b-d060-4b74-a49d-7686a8353481"

        /** The AES-256 key, 32 characters. */
        const val SECRET_KEY = "PkW64zMe5NVdrlPVNnjo2Jy9nOb7v1Xg"

        /** The AES initialisation vector, 16 characters. */
        const val IV_KEY = "5NVdrlPVNnjo2Jy9"
    }

    /** A session created with Hesabe's Checkout API. */
    class Order(
        /** `response.data` from the Checkout API, which is all the SDK takes. */
        val session: HesabeSession,
        /** Hesabe's token for the session. The outcome is looked up by it. */
        val token: String,
        val reference: String,
        /** The amount Hesabe was asked for, with three decimals. */
        val amount: String,
    )

    /** What the server found when it asked Hesabe about a payment itself. */
    data class Confirmation(
        val paid: Boolean,
        /** Hesabe's status word, or `NOT_FOUND`. */
        val status: String,
        /** Hesabe's record as the server read it. */
        val transaction: HesabeTransaction?,
    ) {
        companion object {
            /** The status the server reports when Hesabe has no transaction for the token. */
            const val NOT_FOUND = "NOT_FOUND"
        }
    }

    /** Hesabe's answer to the server charging a saved card. */
    data class Charge(
        val paid: Boolean,
        /** Hesabe's result code, `CAPTURED` when paid. `DECLINED` when the card was refused. */
        val status: String,
        val amount: String? = null,
        val reference: String? = null,
        val token: String? = null,
        val paymentId: String? = null,
        val transactionId: String? = null,
        val trackId: String? = null,
        /** The issuer's authorisation code. */
        val auth: String? = null,
        /** Kuwait time (UTC+3) with no zone, as Hesabe writes it. */
        val paidOn: String? = null,
        /** Why the charge did not go through. */
        val message: String? = null,
        /** Hesabe's whole answer as indented JSON. */
        val raw: String? = null,
    )

    private val store = context.applicationContext.getSharedPreferences("com.hesabe.demo.server", Context.MODE_PRIVATE)

    // MARK: - Payments

    /**
     * `POST /payments/session`. Creates the session the SDK pays.
     *
     * @param saveCard puts the customer on the session, so Hesabe's card form offers to
     *   save the card.
     */
    suspend fun createSession(quantity: Int, saveCard: Boolean = false): Order {
        val amount = price(quantity)
        val customer = if (saveCard) customerID() else null
        return checkout(amount, reference = REFERENCE_PREFIX + stamp(), customer)
    }

    /**
     * `POST /payments/confirm`. Asks Hesabe about a payment with the merchant keys. What
     * the app reports travelled through the customer's device, so this answer, not the
     * SDK's, is the one that releases an order.
     */
    suspend fun confirm(token: String): Confirmation {
        // The token goes into the path, so it must not be able to change the path.
        if (token.isEmpty() || !token.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }) {
            throw MerchantServerError.Refused("the token is not alphanumeric")
        }

        val answer = send("GET", "api/transaction/$token")
        // A session nobody has paid has no transaction, and Hesabe says "not found".
        if (answer.isNotFound) {
            return Confirmation(paid = false, status = Confirmation.NOT_FOUND, transaction = null)
        }
        val record = answer.record()
        return Confirmation(
            paid = isPaid(record),
            status = text(record.opt("status")) ?: "UNKNOWN",
            transaction = try {
                HesabeTransaction.decode(record.toString())
            } catch (_: IllegalArgumentException) {
                null
            },
        )
    }

    // MARK: - Saved cards

    /**
     * `POST /cards/session`. A session that saves a card and charges nothing: amount
     * `0.000` with the customer. The SDK shows Hesabe's card form for it and reports
     * `PaymentResult.CardSaved`.
     */
    suspend fun createCardSession(): Order =
        checkout(BigDecimal.ZERO, reference = REFERENCE_PREFIX + "CARD-" + stamp(), customer = customerID())

    /**
     * `GET /cards`. The customer's saved cards, as Hesabe lists them. The SDK's
     * `HesabeSavedCard` decodes each entry unchanged.
     */
    suspend fun savedCards(): List<HesabeSavedCard> {
        val customer = storedCustomerID ?: return emptyList()
        val answer = send("GET", "api/direct-payment/cards", JSONObject().put("customer_id", customer))
        val list = answer.payload().optJSONArray("cards") ?: return emptyList()
        return try {
            HesabeSavedCard.decodeList(list.toString())
        } catch (_: IllegalArgumentException) {
            throw MerchantServerError.Refused("Hesabe's list of cards could not be read")
        }
    }

    /**
     * `POST /cards/charge`. Charges a saved card. There is no page and no 3-D Secure:
     * Hesabe authenticated the card when it was saved. The answer is Hesabe's own, so the
     * payment is already confirmed.
     */
    suspend fun charge(card: HesabeSavedCard, quantity: Int): Charge {
        val amount = hesabeAmount(price(quantity))
        val customer = storedCustomerID ?: throw MerchantServerError.Refused("this card is not saved")
        val reference = REFERENCE_PREFIX + stamp()
        // With the customer on the charge, Hesabe refuses a card saved by anyone else.
        // Sent once and never again: Hesabe has no idempotency keys, so a retry is a
        // second charge.
        val answer = send(
            "POST", "api/direct-payment/charge-card",
            JSONObject()
                .put("card_id", card.id)
                .put("amount", amount)
                .put("customer_id", customer)
                .put("order_reference", reference))
        // The card was refused. That is an answer, not a request that went wrong.
        if (answer.isDecline) {
            return Charge(
                paid = false, status = "DECLINED", amount = amount, reference = reference,
                message = answer.message)
        }
        val payment = answer.payload()
        return Charge(
            paid = isPaid(payment),
            status = text(payment.opt("resultCode")) ?: "UNKNOWN",
            amount = text(payment.opt("amount")) ?: amount,
            reference = reference,
            token = text(payment.opt("paymentToken")),
            paymentId = text(payment.opt("paymentId")),
            transactionId = text(payment.opt("transactionId")),
            trackId = text(payment.opt("trackID")),
            auth = text(payment.opt("auth")),
            paidOn = text(payment.opt("paidOn")),
            raw = prettyJSON(payment),
        )
    }

    /**
     * `POST /cards/remove`. Hesabe's call takes any card id of the merchant, so the
     * server checks that the card belongs to this customer first.
     */
    suspend fun remove(card: HesabeSavedCard) {
        if (savedCards().none { it.id == card.id }) throw MerchantServerError.Refused("this card is not saved")
        send("DELETE", "api/direct-payment/cards/${card.id}", JSONObject()).payload()
    }

    // MARK: - The customer

    private val storedCustomerID: Int?
        get() = store.getInt(CUSTOMER_KEY, 0).takeIf { it != 0 }

    /**
     * The Hesabe customer the saved cards belong to. The demo has one, created on first
     * use and remembered on the device. Your server keeps one per user account, in the
     * user's row.
     */
    private suspend fun customerID(): Int {
        storedCustomerID?.let { return it }
        // Hesabe refuses a second customer with the same email or mobile number.
        val stamp = stamp().takeLast(8)
        val customer = send(
            "POST", "api/direct-payment/customer",
            JSONObject()
                .put("name", "Demo Customer")
                .put("email", "demo-$stamp@example.com")
                .put("mobile_number", stamp)
        ).payload()
        val id = text(customer.opt("customer_id"))?.toIntOrNull()
            ?: throw MerchantServerError.Refused("Hesabe did not return a customer")
        store.edit().putInt(CUSTOMER_KEY, id).apply()
        return id
    }

    // MARK: - Hesabe's Checkout API

    /**
     * `POST https://sandbox.hesabe.com/checkout`, the call that creates a session.
     *
     * @param customer the Hesabe customer a card may be saved for.
     */
    private suspend fun checkout(amount: BigDecimal, reference: String, customer: Int?): Order {
        val total = hesabeAmount(amount)
        val payload = JSONObject()
            .put("amount", total)
            .put("currency", "KWD")
            // 0 leaves the method to the app and the card gateway to Hesabe, so one
            // session serves KNET and cards on any account.
            .put("paymentType", 0)
            .put("orderReferenceNumber", reference)
            // The address the SDK watches for. Nothing is ever fetched from it.
            .put("responseUrl", Config.returnURL)
            .put("failureUrl", Config.returnURL)
            .put("version", "2.0")
        if (customer != null) {
            // With these, Hesabe's card form offers to save the card. A session with a
            // customer is a version 3.0 request.
            payload.put("saveCard", true).put("customer_id", customer).put("version", "3.0")
        }

        val answer = send("POST", "checkout", payload)
        // `data` is what the SDK takes. It opens this one payment and nothing else.
        val data = answer.payload().optString("data").takeIf { it.isNotEmpty() }
        val token = text(answer.envelope.opt("token"))
        if (data == null || token == null) throw MerchantServerError.Refused("Hesabe returned no session")
        return try {
            Order(HesabeSession(data), token, reference, total)
        } catch (error: HesabeError) {
            throw MerchantServerError.Refused(error.message.orEmpty())
        }
    }

    private fun price(quantity: Int): BigDecimal {
        if (quantity !in 1..20) throw MerchantServerError.Refused("the quantity must be from 1 to 20")
        return UNIT_PRICE * BigDecimal(quantity)
    }

    // MARK: - Hesabe's wire format

    /**
     * Sends one request to Hesabe. The access code is a header. A payload gains the
     * merchant code and goes out encrypted as `data`: in the query of a GET, in the body
     * of anything else.
     */
    private suspend fun send(method: String, path: String, payload: JSONObject? = null): Answer =
        withContext(Dispatchers.IO) {
            var address = "$GATEWAY/$path"
            var body: ByteArray? = null
            if (payload != null) {
                payload.put("merchantCode", Keys.MERCHANT_CODE)
                val data = cipher.encrypt(payload.toString().toByteArray())
                if (method == "GET") {
                    address += "?data=$data"
                } else {
                    body = JSONObject().put("data", data).toString().toByteArray()
                }
            }

            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                // Hesabe never redirects an API call, and following one would send the
                // access code to wherever it points.
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 30_000
                connection.readTimeout = 30_000
                connection.useCaches = false
                connection.setRequestProperty("accessCode", Keys.ACCESS_CODE)
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Content-Type", "application/json")
                if (body != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use { it.write(body) }
                }

                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                Answer(status, envelope(text, status))
            } catch (error: IOException) {
                throw MerchantServerError.Unreachable(error.message ?: error.javaClass.simpleName)
            } finally {
                connection.disconnect()
            }
        }

    /** One answer from Hesabe: the HTTP status and the envelope, decrypted. */
    private class Answer(val status: Int, val envelope: JSONObject) {
        /**
         * Hesabe sets `status` to false when it refuses, and does not always change the
         * HTTP status to match.
         */
        val isRefusal: Boolean get() = envelope.opt("status") == false || status >= 300

        /** Hesabe's words for a refusal, or the field errors when it lists those. */
        val message: String
            get() {
                (envelope.opt("message") as? String)?.takeIf { it.isNotEmpty() }?.let { return it }
                val fields = envelope.optJSONObject("data")
                val lines = fields?.keys()?.asSequence()?.mapNotNull { key ->
                    val messages = fields.optJSONArray(key) ?: return@mapNotNull null
                    "$key: " + (0 until messages.length()).joinToString(" ") { messages.optString(it) }
                }?.sorted()?.toList().orEmpty()
                return if (lines.isEmpty()) "Hesabe answered HTTP $status" else lines.joinToString("\n")
            }

        /**
         * True when Hesabe has nothing under the key that was looked up. It says so with
         * HTTP 404 or in the message, and not always with both.
         */
        val isNotFound: Boolean
            get() = status == 404 || (isRefusal && message.contains("not found", ignoreCase = true))

        /**
         * True when the card was refused, by its issuer or by Hesabe: "Invalid card or
         * customer" for a card the customer never saved (sandbox, November 2026). Hesabe
         * reports both as a refused request whose message says why.
         */
        val isDecline: Boolean
            get() {
                if (!isRefusal || status in setOf(401, 403, 429)) return false
                val words = message.lowercase()
                return DECLINE_WORDS.any { it in words }
            }

        /** What was asked for: `response`, or `data` in the answers that name it so. */
        fun payload(): JSONObject {
            if (isRefusal) throw MerchantServerError.Refused(message)
            return envelope.optJSONObject("response") ?: envelope.optJSONObject("data") ?: JSONObject()
        }

        /**
         * A transaction's fields. Hesabe's lookups do not agree on where the record sits:
         * it is the answer itself, or one level down in `data`.
         */
        fun record(): JSONObject {
            val payload = payload()
            val inner = payload.optJSONObject("data")
            return if (inner != null && inner.has("status")) inner else payload
        }

        private companion object {
            /** What Hesabe's message says when a card is refused. */
            val DECLINE_WORDS = listOf(
                "insufficient funds", "do not honour", "do not honor", "declined",
                "not eligible for merchant-initiated charge", "expired card", "stolen", "lost card",
                "invalid card",
            )
        }
    }

    private companion object {
        /** Fixed to the sandbox. Nothing in this file can reach the live gateway. */
        const val GATEWAY = "https://sandbox.hesabe.com"

        /** The server owns the price. The app sends what was ordered, never what it costs. */
        val UNIT_PRICE = BigDecimal("0.250")

        /**
         * Starts every order reference. The published sandbox account is shared, so the
         * reference says which demo made the order.
         */
        const val REFERENCE_PREFIX = "AND-"

        const val CUSTOMER_KEY = "customer.${Keys.MERCHANT_CODE}"

        val cipher = HesabeCipher(Keys.SECRET_KEY, Keys.IV_KEY)

        /**
         * Hesabe answers in hex ciphertext when it accepts a request and in plain JSON
         * for most refusals, so the body is read for what it is, not for what the status
         * code suggests.
         */
        fun envelope(body: String, status: Int): JSONObject {
            val text = body.trim()
            if (isHex(text)) return decrypted(text)

            val json = try {
                JSONTokener(text).nextValue()
            } catch (_: JSONException) {
                null
            }
            if (json is String && isHex(json)) return decrypted(json)
            if (json is JSONObject) {
                val response = json.opt("response")
                return if (response is String && isHex(response)) decrypted(response) else json
            }
            throw MerchantServerError.Refused("Hesabe answered HTTP $status with nothing readable")
        }

        fun decrypted(hex: String): JSONObject =
            try {
                JSONObject(cipher.decrypt(hex).toString(Charsets.UTF_8))
            } catch (_: JSONException) {
                throw MerchantServerError.Refused("Hesabe's answer could not be decrypted")
            }

        /**
         * True only when Hesabe says the money moved. The numeric status decides when
         * there is one: it does not change with casing or wording.
         */
        fun isPaid(record: JSONObject): Boolean {
            text(record.opt("payment_status"))?.toIntOrNull()?.let { code ->
                // 1 is paid. 6 is paid through a multivendor split.
                return code == 1 || code == 6
            }
            return listOf("status", "result_code", "resultCode").any { key ->
                (record.opt(key) as? String)?.trim()?.uppercase() in setOf("SUCCESSFUL", "SUCCESS", "CAPTURED", "PAID")
            }
        }

        /** Hesabe sends ids as strings in some answers and as numbers in others. */
        fun text(value: Any?): String? = when (value) {
            is String -> value
            is Int, is Long -> value.toString()
            is Number -> BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
            else -> null
        }

        /** Milliseconds since 1970, for a reference no other order of the demo has. */
        fun stamp(): String = System.currentTimeMillis().toString()

        /** Indented JSON with its keys sorted and its slashes left as they are. */
        fun prettyJSON(value: Any?, indent: String = ""): String = when (value) {
            is JSONObject -> {
                val inner = "$indent  "
                val fields = value.keys().asSequence().sorted().map { key ->
                    "$inner${JSONObject.quote(key)}: ${prettyJSON(value.opt(key), inner)}"
                }.toList()
                if (fields.isEmpty()) "{}" else fields.joinToString(",\n", "{\n", "\n$indent}")
            }
            is JSONArray -> {
                val inner = "$indent  "
                val items = (0 until value.length()).map { inner + prettyJSON(value.opt(it), inner) }
                if (items.isEmpty()) "[]" else items.joinToString(",\n", "[\n", "\n$indent]")
            }
            is String -> JSONObject.quote(value).replace("\\/", "/")
            null, JSONObject.NULL -> "null"
            else -> value.toString()
        }

        fun isHex(text: String): Boolean =
            text.isNotEmpty() && text.length % 2 == 0 &&
                text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}

/**
 * AES-256-CBC as Hesabe uses it: the payload is padded to a 32-byte block, not AES's 16,
 * every pad byte holds the pad length, and the result is written as lowercase hex.
 */
private class HesabeCipher(secretKey: String, ivKey: String) {
    private val key = SecretKeySpec(secretKey.toByteArray(), "AES")
    private val iv = IvParameterSpec(ivKey.toByteArray())

    init {
        require(key.encoded.size == 32 && iv.iv.size == 16) {
            "the secret key must be 32 bytes and the IV key 16 bytes"
        }
    }

    fun encrypt(plaintext: ByteArray): String {
        val padLength = 32 - plaintext.size % 32
        val padded = plaintext + ByteArray(padLength) { padLength.toByte() }
        return crypt(Cipher.ENCRYPT_MODE, padded).joinToString("") { "%02x".format(it) }
    }

    fun decrypt(hex: String): ByteArray {
        val ciphertext = try {
            ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        } catch (_: NumberFormatException) {
            throw unreadable()
        }
        val padded = crypt(Cipher.DECRYPT_MODE, ciphertext)

        // Every pad byte holds the pad length. Some of Hesabe's answers are padded with
        // zeros instead.
        val last = padded.lastOrNull()?.toInt() ?: return padded
        if (last in 1..32 && last <= padded.size && padded.takeLast(last).all { it.toInt() == last }) {
            return padded.copyOf(padded.size - last)
        }
        return padded.copyOf(padded.indexOfLast { it.toInt() != 0 } + 1)
    }

    private fun crypt(mode: Int, input: ByteArray): ByteArray =
        try {
            // No padding option: Hesabe's padding is added and removed above, not by
            // the cipher.
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(mode, key, iv)
            cipher.doFinal(input)
        } catch (_: GeneralSecurityException) {
            throw unreadable()
        }

    private fun unreadable() = MerchantServerError.Refused("Hesabe's answer could not be decrypted")
}
