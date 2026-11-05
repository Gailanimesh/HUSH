package com.silentzone.data.places

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

data class HttpResponse(val code: Int, val body: String)

interface HttpClient {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): HttpResponse
}

/**
 * [HttpClient] over [HttpURLConnection]. Non-2xx responses are returned, not thrown;
 * callers map status codes to [PlacesException] kinds. Cancelling the calling coroutine
 * disconnects the request, so the call ends at once with CancellationException.
 */
class UrlConnectionHttpClient(
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
    private val userAgent: String
) : HttpClient {

    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse =
        execute(url, "GET", headers, null)

    override suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String>
    ): HttpResponse {
        val body = form.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return execute(
            url,
            "POST",
            headers + ("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"),
            body
        )
    }

    private suspend fun execute(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?
    ): HttpResponse = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var connected = false
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", userAgent)
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                // Must be set before connect(): setDoOutput throws once connected.
                if (body != null) doOutput = true
            }
            connection = conn
            coroutineScope {
                // Socket I/O blocks and ignores cancellation; disconnecting is what interrupts it.
                // UNDISPATCHED: the watcher is waiting before any I/O starts, even if cancelled at once.
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        conn.disconnect()
                    }
                }
                try {
                    conn.connect()
                    // A cancellation before the socket existed had nothing to disconnect: stop here,
                    // or the call would run on to its read timeout.
                    ensureActive()
                    connected = true
                    if (body != null) {
                        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    HttpResponse(code, text)
                } finally {
                    watcher.cancel()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // After a disconnect on cancellation the blocked call fails: report the cancellation.
            ensureActive()
            throw when (e) {
                is UnknownHostException, is ConnectException -> PlacesException(PlacesException.Kind.OFFLINE, e.message, e)
                // Timing out before connecting means no usable network; afterwards, a slow server.
                is SocketTimeoutException -> PlacesException(
                    if (connected) PlacesException.Kind.UNAVAILABLE else PlacesException.Kind.OFFLINE,
                    e.message,
                    e
                )
                is IOException -> PlacesException(PlacesException.Kind.UNAVAILABLE, e.message, e)
                else -> e
            }
        } finally {
            connection?.disconnect()
        }
    }
}
