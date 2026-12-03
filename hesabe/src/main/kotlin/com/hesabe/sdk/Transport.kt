package com.hesabe.sdk

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine

/** Sends one GET request to Hesabe. Every keyless call is a GET. */
internal fun interface Transport {
    /** @throws java.io.IOException when no answer arrived. */
    suspend fun get(url: String): Answer

    /** Hesabe's answer: the HTTP status and the body as text. */
    class Answer(val status: Int, val body: String)
}

/** The platform's own HTTP client, so the SDK brings no networking library with it. */
internal object HttpTransport : Transport {
    private const val TIMEOUT_MILLISECONDS = 20_000

    /** Hesabe's answers are a few kilobytes. Anything far larger is not one of them. */
    private const val LARGEST_BODY = 1 shl 20

    override suspend fun get(url: String): Transport.Answer = suspendCancellableCoroutine { continuation ->
        val connection = URL(url).openConnection() as HttpURLConnection
        // A blocking read does not notice a cancelled coroutine. Closing the connection
        // ends it.
        continuation.invokeOnCancellation { connection.disconnect() }
        Dispatchers.IO.asExecutor().execute {
            try {
                continuation.resume(read(connection))
            } catch (error: Exception) {
                // Also a SecurityException, when the app's INTERNET permission was removed.
                continuation.resumeWithException(error)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun read(connection: HttpURLConnection): Transport.Answer {
        connection.requestMethod = "GET"
        connection.connectTimeout = TIMEOUT_MILLISECONDS
        connection.readTimeout = TIMEOUT_MILLISECONDS
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")

        val status = connection.responseCode
        // An error status keeps its body on a stream of its own.
        val stream = (if (status >= 400) connection.errorStream else connection.inputStream)
        return Transport.Answer(status, stream?.use(::text).orEmpty())
    }

    private fun text(stream: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            bytes.write(buffer, 0, count)
            if (bytes.size() > LARGEST_BODY) throw IOException("the answer is too large")
        }
        return bytes.toString(Charsets.UTF_8.name())
    }
}
