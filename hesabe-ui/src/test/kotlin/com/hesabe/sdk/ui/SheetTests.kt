package com.hesabe.sdk.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests for the sheet's decisions that need no screen: where a link in the payment page goes. */
class SheetTests {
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
