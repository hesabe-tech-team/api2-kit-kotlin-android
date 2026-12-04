package com.hesabe.sdk

/**
 * Which Hesabe gateway a session belongs to. A session only works on the gateway that
 * created it.
 *
 * @property baseURL the gateway's base URL.
 */
@Suppress("EnumEntryName") // The names are the ones Hesabe's other SDKs use.
public enum class HesabeEnvironment(public val baseURL: String) {
    sandbox("https://sandbox.hesabe.com"),
    production("https://api.hesabe.com"),
}
