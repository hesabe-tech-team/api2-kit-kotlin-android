package com.hesabe.sdk

/**
 * Everything the SDK is told once, at start-up. None of it is secret.
 *
 * @property environment the gateway your server creates sessions on.
 * @property returnURLs the `responseUrl` and `failureUrl` your server sends to the
 *   Checkout API. The SDK ends the payment when Hesabe navigates to either.
 * @property merchantDisplayName shown in the bar above the payment page.
 */
public data class HesabeConfiguration(
    val environment: HesabeEnvironment,
    val returnURLs: ReturnURLs,
    val merchantDisplayName: String? = null,
)
