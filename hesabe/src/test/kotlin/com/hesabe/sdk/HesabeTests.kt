package com.hesabe.sdk

import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Answers Hesabe gave on the sandbox in November 2026, replayed without a network. */
@OptIn(InternalHesabeApi::class)
class HesabeTests {
    private val hex = "9e5a960de9a5c9abb43fad522fab51d1567a51fae68b520666a373cf417c7591"

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/Fixtures/$name.json")) { "no fixture $name" }
            .use { it.readBytes().decodeToString() }

    /**
     * A client whose every request is answered from [answers], in order. The last answer
     * repeats. Requests are recorded in [log], and the waits between lookups in [waits].
     */
    private fun client(
        vararg answers: Pair<Int, String>,
        log: MutableList<String> = mutableListOf(),
        waits: MutableList<Long> = mutableListOf(),
    ): HesabeClient = HesabeClient(
        environment = HesabeEnvironment.sandbox,
        transport = { url ->
            log += url
            val (status, body) = answers[minOf(log.size - 1, answers.size - 1)]
            Transport.Answer(status, body)
        },
        pause = { waits += it },
    )

    // MARK: - Session

    @Test
    fun testSessionTakesTheHexData() {
        assertEquals(hex, HesabeSession(" $hex\n").data)
    }

    @Test
    fun testSessionUnwrapsAnEmbeddedSession() {
        val wrapper = """{"data":"$hex","token":"84221700000000000000000000004","payment_types":["1","2"]}"""
        val encoded = Base64.getEncoder().encodeToString(wrapper.toByteArray())
        assertEquals(hex, HesabeSession(encoded).data)
    }

    @Test
    fun testSessionRefusesAnythingElse() {
        assertThrows(HesabeError.Configuration::class.java) { HesabeSession("") }
        assertThrows(HesabeError.Configuration::class.java) {
            HesabeSession("https://sandbox.hesabe.com/payment?data=$hex")
        }
    }

    // MARK: - Details

    @Test
    fun testDetailsReadTheSandboxAnswer() = runBlocking {
        val log = mutableListOf<String>()
        val details = client(200 to fixture("checkout-details"), log = log).details(HesabeSession(hex))

        assertEquals("84221700000000000000000000002", details.token)
        assertEquals("KWD 1.000", details.formattedAmount)
        assertEquals(PaymentMethod(0), details.requestedMethod)
        assertTrue(PaymentMethod.knet in details.paymentMethods)
        assertTrue(PaymentMethod.amex in details.paymentMethods)
        assertTrue(details.paymentMethods.any { it.isGooglePay })
        assertEquals(listOf(9, 10, 11, 13, 14), details.paymentMethods.filter { it.isApplePay }.map { it.rawValue })
        assertEquals(listOf(PaymentMethod.cardCyberSource), details.directGateways)
        assertEquals(listOf("VISA", "MASTERCARD"), details.directCardSchemes)
        assertFalse(details.hasCustomer)
        assertFalse(details.offersCardSaving)
        assertFalse(details.isCardVerification)

        assertEquals("https://sandbox.hesabe.com/api/checkout-details?data=$hex", log.first())
    }

    @Test
    fun testDetailsRejectASessionHesabeRefuses() = runBlocking {
        try {
            client(400 to fixture("checkout-details-rejected")).details(HesabeSession(hex))
            fail("expected a rejection")
        } catch (error: HesabeError) {
            assertEquals(HesabeError.Rejected("Failed to decrypt data parameter"), error)
        }
    }

    @Test
    fun testDetailsRecogniseASessionThatOnlySavesACard() = runBlocking {
        val details = client(200 to fixture("checkout-details-verify")).details(HesabeSession(hex))

        assertEquals("KWD 0.000", details.formattedAmount)
        assertTrue(details.hasCustomer)
        assertTrue(details.offersCardSaving)
        assertTrue(details.isCardVerification)
        assertEquals(listOf(PaymentMethod.card), details.directGateways)
    }

    // MARK: - Methods

    @Test
    fun testCardsUseTheFormOnEitherGateway() = runBlocking {
        val session = HesabeSession(hex)
        val requested = listOf(PaymentMethod.knet, PaymentMethod.card, PaymentMethod.amex)
        // The sandbox on 27 November 2026: types 2 and 5 enabled, the form on gateway 5.
        val cyberSource = client(200 to fixture("checkout-details")).details(session)
        assertEquals(requested, cyberSource.offered(from = requested))
        assertTrue(cyberSource.usesCardForm(PaymentMethod.card))
        assertTrue(cyberSource.usesCardForm(PaymentMethod.cardCyberSource))
        // American Express is not among the schemes the form lists, and KNET is no card.
        assertFalse(cyberSource.usesCardForm(PaymentMethod.amex))
        assertFalse(cyberSource.usesCardForm(PaymentMethod.knet))

        // The sandbox on 17 November 2026: the form on gateway 2.
        val mpgs = client(200 to fixture("checkout-details-verify")).details(session)
        assertTrue(mpgs.usesCardForm(PaymentMethod.card))
    }

    @Test
    fun testACardTypeStandsForTheOneTheAccountHas() = runBlocking {
        // The lists a production account answered with on 27 November 2026: cards through
        // CyberSource, type 5, and no type 2.
        val details = client(200 to fixture("checkout-details-cybersource")).details(HesabeSession(hex))

        assertEquals(
            listOf(PaymentMethod.knet, PaymentMethod.cardCyberSource),
            details.offered(from = listOf(PaymentMethod.knet, PaymentMethod.card, PaymentMethod.amex)))
        assertEquals(
            listOf(PaymentMethod.cardCyberSource),
            details.offered(from = listOf(PaymentMethod.card, PaymentMethod.cardCyberSource)))
        // Google Pay and Apple Pay are enabled on the account and are never offered.
        assertEquals(
            emptyList<PaymentMethod>(),
            details.offered(from = listOf(PaymentMethod.amex, PaymentMethod(16), PaymentMethod(11))))
        assertTrue(details.usesCardForm(PaymentMethod.cardCyberSource))
    }

    @Test
    fun testWithoutADirectGatewayACardOpensThePaymentPage() = runBlocking {
        val answer = """{"status":true,"response":{"token":"8422173","amount":1,"paymentMethods":[1,2]}}"""
        val details = client(200 to answer).details(HesabeSession(hex))

        assertEquals(listOf(PaymentMethod.card), details.offered(from = listOf(PaymentMethod.card)))
        assertFalse(details.usesCardForm(PaymentMethod.card))
    }

    // MARK: - Payment page

    @Test
    fun testPaymentURLOpensHesabesPageOrOneMethod() {
        val client = HesabeClient(HesabeEnvironment.production)
        val session = HesabeSession(hex)
        assertEquals("https://api.hesabe.com/payment?data=$hex", client.paymentURL(session))
        assertEquals(
            "https://api.hesabe.com/payment?data=$hex&paymentType=1",
            client.paymentURL(session, method = PaymentMethod.knet))
    }

    @Test
    fun testALogoIsNamedByItsPaymentType() {
        assertEquals(
            "https://hesabe-assets-ir.s3.eu-west-1.amazonaws.com/landingpage/assets/2.png",
            PaymentMethod.card.logoURL)
    }

    @Test
    fun testCardFormURLCarriesTheSessionAndTheLanguage() {
        val client = HesabeClient(HesabeEnvironment.sandbox)
        val session = HesabeSession(hex)
        assertEquals("https://sandbox.hesabe.com/pay/webview?data=$hex", client.cardFormURL(session))
        assertEquals(
            "https://sandbox.hesabe.com/pay/webview?data=$hex&locale=ar",
            client.cardFormURL(session, language = "ar-KW"))
        assertEquals(
            "https://sandbox.hesabe.com/pay/webview?data=$hex&locale=en",
            client.cardFormURL(session, language = "fr"))
    }

    // MARK: - Outcome

    @Test
    fun testSettleReportsAPaidPayment() = runBlocking {
        val log = mutableListOf<String>()
        val result = client(200 to fixture("enquiry-paid"), log = log)
            .settle(token = "84221700000000000000000000001", afterReturn = true)

        val transaction = (result as? PaymentResult.Paid)?.transaction ?: return@runBlocking fail("$result")
        assertEquals("25.000", transaction.amount)
        assertEquals("ORDER-1001", transaction.orderReference)
        assertEquals("KNET", transaction.paymentType)
        assertEquals(
            listOf("https://sandbox.hesabe.com/api/transaction/enquire/84221700000000000000000000001"), log)
    }

    @Test
    fun testATransactionKeepsHesabesWholeRecord() = runBlocking {
        val attempts = client(200 to fixture("enquiry-paid")).transactions("84221700000000000000000000001")
        val transaction = attempts.first()

        assertEquals("300001", transaction.trackID)
        assertEquals("000001", transaction.terminal)
        assertEquals("B00400", transaction.authCode)
        // The sandbox fills the card fields of a KNET payment with "-NA-".
        assertNull(transaction.cardType)
        assertNull(transaction.maskedCard)
        // Fields the SDK has no name for are still in the record.
        assertTrue("service_type" in transaction.rawJSON)
        assertTrue("Payment Gateway" in transaction.rawJSON)

        // Stored and read again, it is the same transaction.
        assertEquals(transaction, HesabeTransaction.decode(transaction.rawJSON))
    }

    @Test
    fun testSettleWaitsForHesabeToRecordThePayment() = runBlocking {
        val log = mutableListOf<String>()
        val notFound = 404 to fixture("enquiry-not-found")
        val result = client(notFound, notFound, 200 to fixture("enquiry-paid"), log = log)
            .settle(token = "84221700000000000000000000001", afterReturn = true)

        assertTrue("$result", result is PaymentResult.Paid)
        assertEquals(3, log.size)
    }

    @Test
    fun testClosingAnUnpaidSessionIsACancellation() = runBlocking {
        val log = mutableListOf<String>()
        val result = client(404 to fixture("enquiry-not-found"), log = log)
            .settle(token = "84221700000000000000000000003", afterReturn = false)

        assertEquals(PaymentResult.Canceled, result)
        assertEquals(1, log.size)
    }

    @Test
    fun testAReturnWithNoTransactionIsUnconfirmedNotFailed() = runBlocking {
        val log = mutableListOf<String>()
        val waits = mutableListOf<Long>()
        val result = client(404 to fixture("enquiry-not-found"), log = log, waits = waits)
            .settle(token = "84221700000000000000000000003", afterReturn = true)

        assertEquals(PaymentResult.Unconfirmed(HesabeError.NoTransaction), result)
        assertEquals(5, log.size)
        // Five lookups over ten seconds.
        assertEquals(listOf(1_000L, 2_000L, 3_000L, 4_000L), waits)
    }

    @Test
    fun testAnUnreachableHesabeIsUnconfirmedEvenAfterCancel() = runBlocking {
        val result = client(503 to "<html>").settle(token = "84221700000000000000000000003", afterReturn = false)
        assertEquals(PaymentResult.Unconfirmed(HesabeError.Connection("Hesabe answered HTTP 503")), result)
    }

    @Test
    fun testAFailedAttemptIsReportedAsFailed() = runBlocking {
        val failed = """{"status":true,"data":{"data":[{"status":"FAILED","amount":"1.000","Id":7}]}}"""
        val result = client(200 to failed).settle(token = "8422171", afterReturn = true)

        val transaction = (result as? PaymentResult.Failed)?.transaction ?: return@runBlocking fail("$result")
        assertFalse(transaction.isPaid)
    }

    @Test
    fun testASavedCardIsNotReportedAsAPayment() = runBlocking {
        val result = client(200 to fixture("enquiry-card-saved"))
            .settle(token = "84221700000000000000000000005", afterReturn = true)

        val transaction = (result as? PaymentResult.CardSaved)?.transaction ?: return@runBlocking fail("$result")
        assertEquals("0.000", transaction.amount)
        assertEquals("AUTHORIZED", transaction.status)
        assertFalse(transaction.isPaid)
    }

    @Test
    fun testAnAuthorisationWithAnAmountIsNotASavedCard() = runBlocking {
        val held = """{"status":true,"data":{"data":[{"status":"AUTHORIZED","amount":"1.000","Id":8}]}}"""
        val result = client(200 to held).settle(token = "8422172", afterReturn = true)
        assertTrue("$result", result is PaymentResult.Pending)
    }

    // MARK: - Saved cards

    @Test
    fun testSavedCardsDecodeHesabesList() {
        val cards = HesabeSavedCard.decodeList(fixture("saved-cards"))

        assertEquals(listOf(2001, 2002), cards.map { it.id })
        assertEquals("Mastercard •••• 0008", cards[0].displayName)
        assertEquals("01/39", cards[0].expiry)
        assertEquals("Visa •••• 1019", cards[1].displayName)
        assertEquals("Test Customer", cards[1].nameOnCard)
    }

    @Test
    fun testTheTokenCannotChangeThePath() = runBlocking {
        try {
            client(200 to "").transactions("../checkout")
            fail("expected a configuration error")
        } catch (error: HesabeError) {
            assertTrue("$error", error is HesabeError.Configuration)
        }
    }

    // MARK: - Return URLs

    @Test
    fun testReturnURLsMatchWhateverQueryHesabeAdds() {
        val urls = ReturnURLs(
            success = "https://example.com/hesabe/return",
            failure = "https://example.com/hesabe/failed/")
        assertTrue(urls.matches("https://example.com/hesabe/return?data=9e5a"))
        assertTrue(urls.matches("https://EXAMPLE.com/hesabe/failed?data=9e5a"))
        assertFalse(urls.matches("https://example.com/hesabe/returning"))
        assertFalse(urls.matches("https://sandbox.hesabe.com/payment?data=9e5a"))
    }

    @Test
    fun testReturnURLsMatchAnAppsOwnSchemeAndNoLookAlike() {
        val app = ReturnURLs("myshop://hesabe/return")
        assertTrue(app.matches("myshop://hesabe/return?data=9e5a"))
        assertTrue(app.matches("MYSHOP://HESABE/return/"))
        assertFalse(app.matches("https://hesabe/return?data=9e5a"))
        assertFalse(app.matches("myshop://hesabe/other"))

        val noHost = ReturnURLs("myshop:/return")
        assertTrue(noHost.matches("myshop:/return?data=9e5a"))

        val web = ReturnURLs("https://example.com/return")
        assertFalse(web.matches("https://example.com.example.net/return"))
        assertFalse(web.matches("https://example.com:8443/return"))
        assertFalse(web.matches("http://example.com/return"))
    }

    // MARK: - Pending payments

    @Test
    fun testPendingPaymentsSurviveUntilResolved() {
        val store = MemoryPreferences()
        val monthAgo = System.currentTimeMillis() - 30L * 86_400_000

        HesabePendingPayments.track(PendingPayment("a1", HesabeEnvironment.sandbox), store)
        HesabePendingPayments.track(PendingPayment("a1", HesabeEnvironment.sandbox), store)
        HesabePendingPayments.track(PendingPayment("old", HesabeEnvironment.sandbox, startedAt = monthAgo), store)
        assertEquals(listOf("old", "a1"), HesabePendingPayments.all(store).map { it.token })

        HesabePendingPayments.prune(store)
        assertEquals(listOf("a1"), HesabePendingPayments.all(store).map { it.token })

        HesabePendingPayments.resolve("a1", store)
        assertTrue(HesabePendingPayments.all(store).isEmpty())
    }
}
