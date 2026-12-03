package com.hesabe.sdk

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for what this SDK does itself where the iOS SDK leans on Foundation: reading and
 * writing JSON, and the launch-time recovery of pending payments.
 */
@OptIn(InternalHesabeApi::class)
class AndroidTests {
    // MARK: - JSON

    @Test
    fun testJSONKeepsNumbersAsHesabeWroteThem() {
        val record = JSONValue.parse("""{"Id":100001,"amount":"0.250","rate":0.250,"big":12345678901234567890}""")
        assertEquals("""{"Id":100001,"amount":"0.250","rate":0.250,"big":12345678901234567890}""", record.compact)
    }

    @Test
    fun testAnAmountSentAsANumberKeepsItsDecimals() {
        val saved = HesabeTransaction.decode(
            """{"status":"AUTHORIZED","amount":0.000,"token":842217,"PaymentID":100633710000018265}""")
        assertEquals("0.000", saved.amount)
        assertTrue(saved.isCardSaved)
        assertEquals("842217", saved.token)
        assertEquals("100633710000018265", saved.paymentID)

        val held = HesabeTransaction.decode("""{"status":"AUTHORIZED","amount":0.250}""")
        assertEquals("0.250", held.amount)
        assertFalse(held.isCardSaved)
    }

    @Test
    fun testJSONEscapesAreExactlyFourHexDigits() {
        val backslash = '\\'
        assertEquals(JSONValue.Text("Aé"), JSONValue.parse("\"${backslash}u0041${backslash}u00E9\""))
        // A sign, a space, a letter past f, and three digits before the closing quote.
        for (escape in listOf("+041", "-041", " 041", "00g1", "041")) {
            assertThrows(escape, IllegalArgumentException::class.java) {
                JSONValue.parse("\"${backslash}u$escape\"")
            }
        }
    }

    @Test
    fun testJSONIsPrintedWithSortedKeysAndPlainSlashes() {
        val record = JSONValue.parse("""{"url":"https:\/\/example.com\/a","b":[1,{"z":null,"a":true}],"a":"م\n"}""")
        assertEquals(
            """
            {
              "a": "م\n",
              "b": [
                1,
                {
                  "a": true,
                  "z": null
                }
              ],
              "url": "https://example.com/a"
            }
            """.trimIndent(),
            record.prettyPrinted)
        assertEquals(record, JSONValue.parse(record.prettyPrinted))
    }

    @Test
    fun testJSONRefusesWhatIsNotJSON() {
        for (text in listOf("", "{", "[1,]", "{\"a\":}", "01", "1.", "\"open", "nul", "{} {}", "{'a':1}")) {
            assertNull(text, JSONValue.parseOrNull(text))
        }
        assertNull(JSONValue.parseOrNull("[".repeat(10_000)))
    }

    // MARK: - Saved cards

    @Test
    fun testSavedCardsDecodeTheBareList() {
        val cards = HesabeSavedCard.decodeList(
            """[{"card_id":7,"card_number":"****4242","brand":"union_pay"}]""")
        assertEquals("Union Pay •••• 4242", cards.single().displayName)
        assertThrows(IllegalArgumentException::class.java) { HesabeSavedCard.decodeList("""{"status":false}""") }
    }

    // MARK: - Return URLs

    @Test
    fun testReturnURLsAreAbsolute() {
        assertThrows(IllegalArgumentException::class.java) { ReturnURLs("example.com/return") }
        val urls = ReturnURLs("https://example.com")
        assertTrue(urls.matches("https://example.com/?data=9e5a#top"))
        assertTrue(urls.matches("HTTPS://example.com"))
    }

    @Test
    fun testReturnURLsTakeAnAppsOwnScheme() {
        val plain = ReturnURLs("myapp:return")
        assertTrue(plain.matches("myapp:return?data=9e5a"))
        assertTrue(plain.matches("MyApp:return/"))
        assertFalse(plain.matches("myapp:returning"))
        assertFalse(plain.matches("myapp://return"))
        assertFalse(plain.matches("otherapp:return"))

        val withHost = ReturnURLs("myapp://checkout/done")
        assertTrue(withHost.matches("myapp://CHECKOUT/done/?data=9e5a"))
        assertFalse(withHost.matches("myapp://checkout/other"))
        assertFalse(withHost.matches("myapp:checkout/done"))
    }

    @Test
    fun testReturnURLsCompareTheDecodedPath() {
        val encoded = ReturnURLs("https://example.com/hesabe/return%20page")
        assertTrue(encoded.matches("https://example.com/hesabe/return page"))
        assertTrue(encoded.matches("https://example.com/hesabe/return%20page/?data=9e5a"))
        assertFalse(encoded.matches("https://example.com/hesabe/return+page"))

        val arabic = ReturnURLs("https://example.com/دفع")
        assertTrue(arabic.matches("https://example.com/%D8%AF%D9%81%D8%B9"))
        assertTrue(arabic.matches("https://example.com/%d8%af%d9%81%d8%b9/"))

        // A percent sign that starts no escape is part of the path.
        assertTrue(ReturnURLs("https://example.com/100%").matches("https://example.com/100%25"))
    }

    @Test
    fun testReturnURLsCompareSchemeHostAndPort() {
        val urls = ReturnURLs("https://Example.com:8443/hesabe/return/")
        assertTrue(urls.matches("HTTPS://EXAMPLE.COM:8443/hesabe/return"))
        assertTrue(urls.matches("https://user@example.com:8443/hesabe/return?data=9e5a"))
        assertFalse(urls.matches("https://example.com/hesabe/return"))
        assertFalse(urls.matches("https://example.com:443/hesabe/return"))
        assertFalse(urls.matches("http://example.com:8443/hesabe/return"))
        assertFalse(urls.matches("https://example.com:8443/Hesabe/return"))
        assertFalse(urls.matches("https://example.com:port/hesabe/return"))
    }

    @Test
    fun testReturnURLsRefuseALookAlikeHost() {
        val urls = ReturnURLs("https://example.com/hesabe/return")
        assertFalse(urls.matches("https://example.com.evil.test/hesabe/return"))
        assertFalse(urls.matches("https://example.com@evil.test/hesabe/return"))
        assertFalse(urls.matches("https://evil.test/example.com/hesabe/return"))
        assertFalse(urls.matches("https://evil.test\\@example.com/hesabe/return"))
        assertFalse(urls.matches("https://evil.test?https://example.com/hesabe/return"))
        assertFalse(urls.matches("https://evil.test#@example.com/hesabe/return"))
        // A Cyrillic "а" in the host.
        assertFalse(urls.matches("https://exаmple.com/hesabe/return"))
    }

    // MARK: - Pending payments

    @Test
    fun testRecoveryReportsWhatHasSettledAndKeepsTheRest() = runBlocking<Unit> {
        val store = MemoryPreferences()
        val now = System.currentTimeMillis()
        val monthAgo = now - 30L * 86_400_000
        HesabePendingPayments.track(PendingPayment("8422170", HesabeEnvironment.sandbox, monthAgo), store)
        HesabePendingPayments.track(PendingPayment("8422171", HesabeEnvironment.sandbox, now - 3_000), store)
        HesabePendingPayments.track(PendingPayment("8422172", HesabeEnvironment.sandbox, now - 2_000), store)
        HesabePendingPayments.track(PendingPayment("1000013", HesabeEnvironment.production, now - 1_000), store)

        val paid = """{"status":true,"data":{"data":[{"status":"SUCCESSFUL","amount":"1.000","token":"8422171"}]}}"""
        val notFound = """{"status":false,"message":"Transaction not found","data":null}"""
        val log = mutableListOf<String>()
        val client = HesabeClient(
            environment = HesabeEnvironment.sandbox,
            transport = { url ->
                log += url
                if (url.endsWith("/8422171")) Transport.Answer(200, paid) else Transport.Answer(404, notFound)
            },
            pause = {},
        )
        val settled = client.recoverPayments(store)

        // The paid one is reported once and forgotten. The unpaid one and the other
        // gateway's stay. The month-old one is dropped unasked, and each of the two
        // recent sandbox tokens was asked about once.
        assertEquals(listOf("8422171"), settled.map { (it as PaymentResult.Paid).transaction.token })
        assertEquals(listOf("8422172", "1000013"), HesabePendingPayments.all(store).map { it.token })
        assertEquals(2, log.size)
    }
}
