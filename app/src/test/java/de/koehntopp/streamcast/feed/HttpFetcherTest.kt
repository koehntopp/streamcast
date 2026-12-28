package de.koehntopp.streamcast.feed

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Runs against a socket on this machine; no outside network. */
class HttpFetcherTest {

    private fun serve(answer: String?, test: (url: String) -> Unit) {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    val socket = server.accept()
                    val input = socket.getInputStream().bufferedReader()
                    while (input.readLine().isNotEmpty()) Unit
                    if (answer != null) {
                        socket.getOutputStream().write(answer.toByteArray())
                        socket.close()
                    } else {
                        input.read() // never answer; wait for the client to hang up
                    }
                }
            }
            test("http://127.0.0.1:${server.localPort}/feed")
        }
    }

    @Test
    fun `returns the body`() =
        serve("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello") { url ->
            assertEquals("hello", runBlocking { HttpFetcher().fetch(url) })
        }

    @Test
    fun `reports http errors`() =
        serve("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n") { url ->
            val error = runCatching { runBlocking { HttpFetcher().fetch(url) } }.exceptionOrNull()
            assertEquals(FeedException.Http(404), error)
        }

    @Test
    fun `a timeout interrupts a server that never answers`() = serve(null) { url ->
        val start = System.nanoTime()
        try {
            runBlocking { withTimeout(300) { HttpFetcher().fetch(url) } }
            fail("expected a timeout")
        } catch (_: TimeoutCancellationException) {
            // expected
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $elapsedMs ms", elapsedMs < 5_000) // the read timeout is 20 s
    }
}
