// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.lumen.control.Projector

class HttpServerTest {
    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val warnings = mutableListOf<String>()
    private val router = Router(FakeProjector(), Pairing(store, SecureRandom(), { 0L }))
    private var server: HttpServer? = null

    @AfterEach fun stop() { server?.stop() }

    private fun start(readTimeoutMs: Int = 60_000, lan: (InetAddress) -> Boolean = { true }): Int {
        val s = HttpServer(router, 0, { what, _ -> synchronized(warnings) { warnings += what } }, lan, readTimeoutMs)
        server = s
        assertThat(s.start()).isTrue()
        assertThat(s.start()).isTrue()                                  // a second start keeps the one socket
        return s.localPort()
    }

    private fun send(port: Int, text: String): String =
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.soTimeout = 60_000
            c.getOutputStream().write(text.toByteArray(Charsets.ISO_8859_1))
            c.shutdownOutput()
            c.getInputStream().readBytes().toString(Charsets.UTF_8)
        }

    /** The first answer to TEXT that is not empty, asked again until one comes or MS pass (slots come back on the
     *  server's connection threads, after the peer's close). */
    private fun answered(port: Int, text: String, ms: Long): String {
        val end = System.nanoTime() + ms * 1_000_000
        while (true) {
            val r = send(port, text)
            if (r.isNotEmpty() || System.nanoTime() > end) return r
            Thread.sleep(20)
        }
    }

    /** The row goes off before the thread that opens the port has got to it. */
    @Test fun aServerThatWasSwitchedOffDoesNotOpenItsPort() {
        val s = HttpServer(router, 0, { _, _ -> })
        s.stop()
        assertThat(s.start()).isFalse()
        assertThat(s.running()).isFalse()
        assertThat(s.localPort()).isEqualTo(-1)
    }

    @Test fun answersOverTheSocket() {
        val port = start()
        val r = send(port, "GET /v1/info HTTP/1.1\r\nHost: x\r\n\r\n")
        assertThat(r).startsWith("HTTP/1.1 200 OK\r\n")
        assertThat(r).endsWith("\"auth\":\"bearer\",\"pairing\":\"pin\"}")
        assertThat(r).doesNotContain("Access-Control")
        assertThat(server!!.running()).isTrue()
    }

    @Test fun theSiteGetsItsGrantOverTheSocket() {
        val port = start()
        val r = send(port, "OPTIONS /v1/state HTTP/1.1\r\nOrigin: https://lumen-os.net\r\nAccess-Control-Request-Method: GET\r\n\r\n")
        assertThat(r).startsWith("HTTP/1.1 204 No Content\r\n")
        assertThat(r).contains("\r\nAccess-Control-Allow-Origin: https://lumen-os.net\r\n")
        assertThat(r).contains("\r\nAccess-Control-Allow-Headers: Authorization, Content-Type\r\n")
        assertThat(r).doesNotContain("Content-Length")
    }

    @Test fun aBadRequestGetsAnErrorAnswer() {
        val port = start()
        assertThat(send(port, "BLAH\r\n\r\n")).startsWith("HTTP/1.1 400 Bad Request\r\n")
        assertThat(send(port, "GET / HTTP/1.1\r\nContent-Length: 99999\r\n\r\n")).contains("\"code\":\"too_large\"")
    }

    @Test fun nothingSentNothingAnswered() {
        val port = start()
        assertThat(send(port, "")).isEmpty()
    }

    @Test fun aPeerOffTheLanIsClosedWithNoAnswer() {
        val port = start { false }
        assertThat(send(port, "GET /v1/info HTTP/1.1\r\n\r\n")).isEmpty()
    }

    @Test fun stopClosesThePort() {
        val port = start()
        server!!.stop()
        server!!.stop()
        assertThat(server!!.running()).isFalse()
        assertThat(server!!.localPort()).isEqualTo(-1)
        ServerSocket(port).use { }                                      // free again
        assertThat(warnings).isEmpty()
    }

    @Test fun stopReturnsOnlyWhenTheAcceptThreadLetTheSocketGo() {
        val busy = CountDownLatch(1)
        val release = CountDownLatch(1)
        val port = start { busy.countDown(); release.await(60, TimeUnit.SECONDS); false }
        Socket(InetAddress.getLoopbackAddress(), port).use {
            assertThat(busy.await(60, TimeUnit.SECONDS)).isTrue()         // the accept thread is still on this peer
            val stopper = Thread { server!!.stop() }.apply { start() }
            stopper.join(300)
            assertThat(stopper.isAlive).isTrue()                          // stop waits for it
            release.countDown()
            stopper.join(60_000)
            assertThat(stopper.isAlive).isFalse()
        }
        ServerSocket(port).use { }                                      // and the port is free at once
        assertThat(server!!.running()).isFalse()
    }

    private fun warned(): List<String> = synchronized(warnings) { warnings.toList() }

    @Test fun aStopThatIsInterruptedLeavesTheMarkOfIt() {
        val busy = CountDownLatch(1)
        val release = CountDownLatch(1)
        val port = start { busy.countDown(); release.await(60, TimeUnit.SECONDS); false }
        Socket(InetAddress.getLoopbackAddress(), port).use {
            assertThat(busy.await(60, TimeUnit.SECONDS)).isTrue()         // the accept thread is still on this peer
            Thread.currentThread().interrupt()
            server!!.stop()
            assertThat(Thread.interrupted()).isTrue()
            assertThat(server!!.running()).isFalse()
            release.countDown()
        }
    }

    /** A port that breaks by itself is said in the log, one that is stopped is not (stopClosesThePort). */
    @Test fun aBrokenPortIsLogged() {
        start()
        val accept = server!!.acceptor
        server!!.socket.close()
        accept.join(60_000)
        assertThat(warned()).containsExactly("accept")
    }

    @Test fun aPeerThatBreaksOffIsLogged() {
        val port = start()
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.setSoLinger(true, 0)                                       // its close resets the connection
            c.getOutputStream().write("GET /v1".toByteArray())
        }
        val end = System.nanoTime() + 60_000_000_000
        while (warned().isEmpty() && System.nanoTime() < end) Thread.sleep(5)
        assertThat(warned()).containsExactly("connection")
        assertThat(send(port, "GET /v1/info HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 200")
    }

    @Test fun noThreadOfItKeepsTheProcess() {
        Thread { start() }.apply { isDaemon = false; start(); join() }
        assertThat(server!!.acceptor.isDaemon).isTrue()
    }

    @Test fun aTakenPortLeavesTheApiOff() {
        ServerSocket(0).use { taken ->
            val s = HttpServer(router, taken.localPort, { what, _ -> warnings += what }, { true }, 400)
            assertThat(s.start()).isFalse()
            assertThat(s.running()).isFalse()
            assertThat(warnings).containsExactly("port ${taken.localPort}")
        }
    }

    @Test fun moreThanTheLimitAtOnceAreClosed() {
        // The idle peers hold their slots until they close: the read timeout is far longer than the case.
        // The server accepts in connect order, so each of them holds its slot before the next peer is accepted.
        val port = start()
        val get = "GET /v1/info HTTP/1.1\r\n\r\n"
        val idle = (1 until HttpServer.MAX_CONNECTIONS).map { Socket(InetAddress.getLoopbackAddress(), port) }
        val last: Socket
        try {
            assertThat(send(port, get)).startsWith("HTTP/1.1 200")      // the last free one
            last = Socket(InetAddress.getLoopbackAddress(), port)
            repeat(HttpServer.MAX_CONNECTIONS) { assertThat(send(port, get)).isEmpty() }
            last.close()
        } finally {
            idle.forEach { it.close() }
        }
        assertThat(answered(port, get, 60_000)).startsWith("HTTP/1.1 200")   // the refused gave theirs back
    }

    @Test fun aSilentPeerIsDroppedAfterTheReadTimeout() {
        val port = start(readTimeoutMs = 400)
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.soTimeout = 60_000
            assertThat(c.getInputStream().read()).isEqualTo(-1)          // closed by the server, no answer
        }
    }

    @Test fun outcomesNameThemselves() {
        assertThat(Projector.Outcome.DONE.toString()).isEqualTo("DONE")
        assertThat(Projector.Outcome.refused("x").toString()).isEqualTo("REFUSED x")
    }

    @Test fun theLanRuleIsTheCommandCoresOne() {
        val s = HttpServer(router, 0) { _, _ -> }
        val home = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 5))   // a home LAN address
        assertThat(s.lan.test(home)).isTrue()
        assertThat(s.lan.test(InetAddress.getByName("8.8.8.8"))).isFalse()
    }
}
