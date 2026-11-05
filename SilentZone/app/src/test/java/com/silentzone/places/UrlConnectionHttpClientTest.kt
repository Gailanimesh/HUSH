package com.silentzone.places

import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.UrlConnectionHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

private const val CR = 13
private const val LF = 10
private val CRLF = String(charArrayOf(13.toChar(), 10.toChar()))

class UrlConnectionHttpClientTest {

    // android.jar (the unit-test compile classpath) has no com.sun.net.httpserver, so this is a
    // minimal HTTP/1.1 server over ServerSocket: one request per connection, then close.
    private lateinit var server: ServerSocket
    private var worker: Thread? = null

    @Volatile private var lastMethod: String? = null
    @Volatile private var lastBody: String? = null
    @Volatile private var lastContentType: String? = null
    @Volatile private var lastCustomHeader: String? = null

    private val client = UrlConnectionHttpClient(2_000, 2_000, "HushTest/1.0")

    private val base get() = "http://127.0.0.1:${server.localPort}"

    @Before
    fun setUp() {
        server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { handle(it) }
                } catch (_: Exception) {
                    // socket closed in tearDown, or a client hung up
                }
            }
        }
    }

    private fun handle(socket: Socket) {
        val input = socket.getInputStream()
        fun readLine(): String {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c == -1 || c == LF) break
                if (c != CR) sb.append(c.toChar())
            }
            return sb.toString()
        }
        val requestLine = readLine().split(" ")
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine()
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val length = headers["content-length"]?.toInt() ?: 0
        val body = ByteArray(length).also { buf ->
            var off = 0
            while (off < length) {
                val n = input.read(buf, off, length - off)
                if (n < 0) break
                off += n
            }
        }.toString(Charsets.UTF_8)
        lastMethod = requestLine[0]
        lastBody = body
        lastContentType = headers["content-type"]
        lastCustomHeader = headers["x-test"]

        val (status, text) = when (requestLine[1]) {
            "/missing" -> "404 Not Found" to "nope"
            else -> "200 OK" to "echo:$body"
        }
        val payload = text.toByteArray(Charsets.UTF_8)
        val out = socket.getOutputStream()
        out.write(
            listOf("HTTP/1.1 $status", "Content-Length: ${payload.size}", "Connection: close", "", "")
                .joinToString(CRLF).toByteArray(Charsets.UTF_8)
        )
        out.write(payload)
        out.flush()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun postFormSendsUrlEncodedBodyAndReturnsCodeAndBody() = runTest {
        val response = client.postForm(
            "$base/echo",
            mapOf("data" to "[out:json];a b&c", "x" to "é"),
            mapOf("X-Test" to "yes")
        )
        assertEquals(200, response.code)
        assertEquals("POST", lastMethod)
        assertEquals("data=%5Bout%3Ajson%5D%3Ba+b%26c&x=%C3%A9", lastBody)
        assertEquals("echo:data=%5Bout%3Ajson%5D%3Ba+b%26c&x=%C3%A9", response.body)
        assertTrue(lastContentType!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals("yes", lastCustomHeader)
    }

    @Test
    fun getReturnsCodeAndBodyForOk() = runTest {
        val response = client.get("$base/echo", mapOf("X-Test" to "g"))
        assertEquals(200, response.code)
        assertEquals("GET", lastMethod)
        assertEquals("g", lastCustomHeader)
        assertEquals("echo:", response.body)
    }

    @Test
    fun getReturnsNon2xxInsteadOfThrowing() = runTest {
        val response = client.get("$base/missing")
        assertEquals(404, response.code)
        assertEquals("nope", response.body)
    }

    @Test
    fun cancellingACallDisconnectsPromptly() = runBlocking {
        // A server that accepts and never answers: without a disconnect on cancel, the call
        // would sit out the whole 10 s read timeout.
        val silent = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val held = java.util.Collections.synchronizedList(mutableListOf<Socket>())
        thread(isDaemon = true) {
            while (!silent.isClosed) {
                try {
                    held += silent.accept()
                } catch (_: Exception) {
                    // closed below
                }
            }
        }
        val slow = UrlConnectionHttpClient(2_000, 10_000, "HushTest/1.0")
        val url = "http://127.0.0.1:${silent.localPort}/never"
        try {
            val calls: List<Pair<String, suspend () -> Unit>> = listOf(
                "GET" to { slow.get(url) },
                "POST" to { slow.postForm(url, mapOf("data" to "x")) }
            )
            for ((name, call) in calls) {
                var thrown: Throwable? = null
                val job = launch(Dispatchers.Default) {
                    try {
                        call()
                    } catch (e: Throwable) {
                        thrown = e
                        throw e
                    }
                }
                delay(200)
                val cancelledAt = System.nanoTime()
                job.cancel()
                job.join()
                val tookMs = (System.nanoTime() - cancelledAt) / 1_000_000
                assertTrue("$name took $tookMs ms after cancel", tookMs < 2_000)
                assertTrue("$name threw $thrown", thrown is CancellationException)
            }
        } finally {
            silent.close()
            synchronized(held) { held.forEach { runCatching { it.close() } } }
        }
    }

    @Test
    fun closedPortIsOffline() = runTest {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        try {
            client.get("http://127.0.0.1:$port/x")
            fail("expected PlacesException")
        } catch (e: PlacesException) {
            assertEquals(PlacesException.Kind.OFFLINE, e.kind)
        }
    }
}
