package com.hesabe.sdk

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
