package com.hesabe.sdk

import java.io.ByteArrayOutputStream

/**
 * The `responseUrl` and `failureUrl` your server puts in every Checkout API request.
 *
 * Hesabe sends the customer to one of them when the payment ends. The SDK stops that
 * navigation before it loads, so neither has to exist, and both may be the same URL.
 * Which one was reached proves nothing: the outcome comes from a lookup.
 *
 * Any URL with a scheme is taken, an app's own scheme included: `https://example.com/return`
 * and `myapp:return` both work.
 *
 * @throws IllegalArgumentException when either has no scheme.
 */
public data class ReturnURLs(val success: String, val failure: String) {
    /** One URL used as both `responseUrl` and `failureUrl`. */
    public constructor(url: String) : this(url, url)

    private val successParts = requireNotNull(Parts.of(success)) { "success is not a URL with a scheme" }
    private val failureParts = requireNotNull(Parts.of(failure)) { "failure is not a URL with a scheme" }

    /** True when [url] is one of the two, whatever query Hesabe added to it. */
    public fun matches(url: String): Boolean {
        val candidate = Parts.of(url) ?: return false
        return candidate == successParts || candidate == failureParts
    }

    /**
     * The parts of a URL that say where it leads: everything but the user, the query and
     * the fragment. The scheme and the host are compared without case, the port as a
     * number, and the path with its percent-escapes decoded and one trailing slash
     * ignored. A URL with no `//` after its scheme, such as `myapp:return`, has no host.
     *
     * The URL is split by hand. `java.net.URI` refuses characters that a query added by a
     * gateway can hold, and `android.net.Uri` does not exist in a unit test.
     */
    private data class Parts(val scheme: String, val host: String?, val port: Int?, val path: String) {
        companion object {
            fun of(url: String): Parts? {
                val text = url.trim()
                val schemeEnd = text.indexOf(':')
                if (schemeEnd <= 0) return null
                val scheme = text.substring(0, schemeEnd)
                if (!isLetter(scheme[0]) || !scheme.all { isLetter(it) || it in '0'..'9' || it in "+-." }) return null

                var rest = text.substring(schemeEnd + 1).substringBefore('#').substringBefore('?')
                var host: String? = null
                var port: Int? = null
                if (rest.startsWith("//")) {
                    // A browser reads a backslash after the host as a slash, so the host
                    // ends there too.
                    val authority = rest.substring(2).let { tail ->
                        val end = tail.indexOfFirst { it == '/' || it == '\\' }
                        if (end < 0) tail else tail.substring(0, end)
                    }
                    val hostAndPort = authority.substringAfterLast('@')
                    rest = rest.substring(2 + authority.length)

                    // An IPv6 host is in brackets and holds colons of its own.
                    val portColon = hostAndPort.lastIndexOf(':')
                    val hasPort = portColon > hostAndPort.lastIndexOf(']')
                    host = decoded(if (hasPort) hostAndPort.substring(0, portColon) else hostAndPort).lowercase()
                    val digits = if (hasPort) hostAndPort.substring(portColon + 1) else ""
                    if (digits.isNotEmpty()) port = digits.toIntOrNull()?.takeIf { it >= 0 } ?: return null
                }
                return Parts(scheme.lowercase(), host, port, normalized(decoded(rest)))
            }

            private fun isLetter(character: Char): Boolean = character in 'a'..'z' || character in 'A'..'Z'

            private fun normalized(path: String): String {
                val trimmed = if (path.length > 1 && path.endsWith("/")) path.dropLast(1) else path
                return trimmed.ifEmpty { "/" }
            }

            /**
             * [text] with its percent-escapes read as UTF-8, so `%20` and a space are the
             * same path. A `%` that starts no escape stays as it is.
             */
            private fun decoded(text: String): String {
                if ('%' !in text) return text
                val bytes = ByteArrayOutputStream(text.length)
                var index = 0
                while (index < text.length) {
                    val high = hexDigit(text.getOrNull(index + 1))
                    val low = hexDigit(text.getOrNull(index + 2))
                    if (text[index] == '%' && high != null && low != null) {
                        bytes.write(high * 16 + low)
                        index += 3
                    } else {
                        val next = text.indexOf('%', index + 1).let { if (it < 0) text.length else it }
                        val literal = text.substring(index, next).toByteArray(Charsets.UTF_8)
                        bytes.write(literal, 0, literal.size)
                        index = next
                    }
                }
                return bytes.toString(Charsets.UTF_8.name())
            }

            private fun hexDigit(character: Char?): Int? = when (character) {
                null -> null
                in '0'..'9' -> character - '0'
                in 'a'..'f' -> character - 'a' + 10
                in 'A'..'F' -> character - 'A' + 10
                else -> null
            }
        }
    }
}
