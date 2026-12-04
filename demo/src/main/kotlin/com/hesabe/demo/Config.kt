package com.hesabe.demo

import com.hesabe.sdk.HesabeConfiguration
import com.hesabe.sdk.HesabeEnvironment
import com.hesabe.sdk.ReturnURLs
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Everything the app itself is told. None of it is secret: the sandbox keys are in
 * `SandboxMerchantServer.kt`, which stands in for your server.
 */
object Config {
    /**
     * The gateway the sessions are created on. `SandboxMerchantServer` is fixed to the
     * sandbox, so this changes only when your own server creates the sessions.
     */
    val environment = HesabeEnvironment.sandbox

    /**
     * The `responseUrl` and `failureUrl` every session is created with. The SDK ends the
     * payment when Hesabe navigates to it. Nothing is ever fetched from it.
     */
    const val returnURL = "https://example.com/hesabe/return"

    /** The price shown in the app. The server charges its own copy of it. */
    val unitPrice = BigDecimal("0.250")

    val hesabe: HesabeConfiguration
        get() = HesabeConfiguration(
            environment = environment,
            returnURLs = ReturnURLs(returnURL),
            merchantDisplayName = "Hesabe Demo",
        )
}

/** The only place a `BigDecimal` becomes text: three decimals, as Hesabe writes amounts. */
fun hesabeAmount(amount: BigDecimal): String = amount.setScale(3, RoundingMode.HALF_UP).toPlainString()
