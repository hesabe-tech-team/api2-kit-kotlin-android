package com.hesabe.sdk.ui

import com.hesabe.sdk.HesabeError
import com.hesabe.sdk.HesabeTransaction
import com.hesabe.sdk.PaymentResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests for the sheet's decisions that need no screen: how Hesabe is asked, and where a link goes. */
class SheetTests {
    private val paid = PaymentResult.Paid(HesabeTransaction.decode("""{"status":"SUCCESSFUL","amount":"0.250"}"""))
    private val dropped = HesabeError.Connection("net::ERR_CONNECTION_RESET")

    /** What `HesabeClient.settle` answers when Hesabe has no transaction for the token. */
    private fun noTransaction(asked: MutableList<Boolean>): suspend (Boolean) -> PaymentResult = { afterReturn ->
        asked += afterReturn
        if (afterReturn) PaymentResult.Unconfirmed(HesabeError.NoTransaction) else PaymentResult.Canceled
    }

    // MARK: - Settling

    @Test
    fun testAReturnIsSettledWithRepeatedLookupsAndACancelWithOne() = runBlocking {
        val asked = mutableListOf<Boolean>()
        assertEquals(
            PaymentResult.Unconfirmed(HesabeError.NoTransaction),
            settled(PaymentPage.Outcome.Returned, noTransaction(asked)))
        assertEquals(PaymentResult.Canceled, settled(PaymentPage.Outcome.Canceled, noTransaction(asked)))
        assertEquals(listOf(true, false), asked)
    }

    @Test
    fun testAPageThatNeverLoadedIsNotStartedWhenHesabeHasNoTransaction() = runBlocking {
        val asked = mutableListOf<Boolean>()
        val failure = PaymentPage.Outcome.Failed(dropped, pageWasShown = false)
        assertEquals(PaymentResult.NotStarted(dropped), settled(failure, noTransaction(asked)))
        assertEquals(listOf(false), asked)
    }

    @Test
    fun testAPageThatFailedAfterItWasShownIsSettledAsAfterAReturn() = runBlocking {
        val asked = mutableListOf<Boolean>()
        val failure = PaymentPage.Outcome.Failed(dropped, pageWasShown = true)
        // Never NotStarted and never Canceled: the customer may have paid before the
        // page failed, so the token has to stay written down.
        assertEquals(PaymentResult.Unconfirmed(HesabeError.NoTransaction), settled(failure, noTransaction(asked)))
        assertEquals(listOf(true), asked)
    }

    @Test
    fun testAFailedPageStillReportsWhatHesabeRecorded() = runBlocking {
        for (pageWasShown in listOf(false, true)) {
            val failure = PaymentPage.Outcome.Failed(dropped, pageWasShown)
            assertEquals(paid, settled(failure) { paid })
        }
    }

    // MARK: - Links

    @Test
    fun testPagesAndFrameDocumentsAreLoaded() {
        for (scheme in listOf("https", "HTTPS", "http", "about", "blob", "data", "javascript", null)) {
            assertEquals("$scheme", LinkRoute.Load, LinkRoute.of(scheme))
        }
    }

    @Test
    fun testFilesAndOtherAppsContentAreRefused() {
        for (scheme in listOf("file", "FILE", "content", "Content")) {
            assertEquals(scheme, LinkRoute.Refuse, LinkRoute.of(scheme))
        }
    }

    @Test
    fun testEveryOtherSchemeIsForAnotherApp() {
        for (scheme in listOf("intent", "knetpay", "tel", "market", "myapp")) {
            assertEquals(scheme, LinkRoute.Outside, LinkRoute.of(scheme))
        }
    }
}
