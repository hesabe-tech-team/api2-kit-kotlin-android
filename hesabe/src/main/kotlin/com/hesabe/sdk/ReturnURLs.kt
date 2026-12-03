package com.hesabe.sdk

/**
 * The `responseUrl` and `failureUrl` your server puts in every Checkout API request.
 *
 * Hesabe sends the customer to one of them when the payment ends. The SDK stops that
 * navigation before it loads, so neither has to exist, and both may be the same URL.
 * Which one was reached proves nothing: the outcome comes from a lookup.
 *
 * @throws IllegalArgumentException when either is not an absolute URL.
 */
public data class ReturnURLs(val success: String, val failure: String) {
    /** One URL used as both `responseUrl` and `failureUrl`. */
    public constructor(url: String) : this(url, url)

    private val successParts = requireNotNull(Parts.of(success)) { "success is not an absolute URL" }
    private val failureParts = requireNotNull(Parts.of(failure)) { "failure is not an absolute URL" }

    /** True when [url] is one of the two, whatever query Hesabe added to it. */
    public fun matches(url: String): Boolean {
        val candidate = Parts.of(url) ?: return false
        return candidate == successParts || candidate == failureParts
    }

    /**
     * The parts of a URL that say where it leads: everything but the query and the
     * fragment. The scheme and the host are compared without case, and one trailing
     * slash on the path is ignored.
     *
     * The URL is split by hand. `java.net.URI` refuses characters that a query added by a
     * gateway can hold, and `android.net.Uri` does not exist in a unit test.
     */
    private data class Parts(val scheme: String, val host: String, val port: String?, val path: String) {
        companion object {
            fun of(url: String): Parts? {
                val text = url.trim()
                val schemeEnd = text.indexOf("://")
                if (schemeEnd <= 0) return null
                val scheme = text.substring(0, schemeEnd)
                if (!scheme.all { it.isLetterOrDigit() || it in "+-." }) return null

                val rest = text.substring(schemeEnd + 3)
                val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
                val authority = if (authorityEnd < 0) rest else rest.substring(0, authorityEnd)
                val hostAndPort = authority.substringAfterLast('@')
                if (hostAndPort.isEmpty()) return null

                // An IPv6 host is in brackets and holds colons of its own.
                val portColon = hostAndPort.lastIndexOf(':')
                val hasPort = portColon > hostAndPort.lastIndexOf(']')
                val host = if (hasPort) hostAndPort.substring(0, portColon) else hostAndPort
                val port = if (hasPort) hostAndPort.substring(portColon + 1).ifEmpty { null } else null

                val afterAuthority = if (authorityEnd < 0) "" else rest.substring(authorityEnd)
                val path = afterAuthority.substringBefore('#').substringBefore('?')
                return Parts(scheme.lowercase(), host.lowercase(), port, normalized(path))
            }

            private fun normalized(path: String): String {
                val trimmed = if (path.length > 1 && path.endsWith("/")) path.dropLast(1) else path
                return trimmed.ifEmpty { "/" }
            }
        }
    }
}
