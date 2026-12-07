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

    private fun start(lan: (InetAddress) -> Boolean = { true }): Int {
        val s = HttpServer(router, 0, { what, _ -> synchronized(warnings) { warnings += what } }, lan, 400)
        server = s
        assertThat(s.start()).isTrue()
        assertThat(s.start()).isTrue()                                  // a second start keeps the one socket
        return s.localPort()
    }

    private fun send(port: Int, text: String): String =
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.soTimeout = 5_000
            c.getOutputStream().write(text.toByteArray(Charsets.ISO_8859_1))
            c.shutdownOutput()
            c.getInputStream().readBytes().toString(Charsets.UTF_8)
        }

    @Test fun answersOverTheSocket() {
        val port = start()
        val r = send(port, "GET /v1/info HTTP/1.1\r\nHost: x\r\n\r\n")
        assertThat(r).startsWith("HTTP/1.1 200 OK\r\n")
        assertThat(r).endsWith("\"auth\":\"bearer\",\"pairing\":\"pin\"}")
        assertThat(server!!.running()).isTrue()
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
        val port = start { busy.countDown(); release.await(5, TimeUnit.SECONDS); false }
        Socket(InetAddress.getLoopbackAddress(), port).use {
            assertThat(busy.await(5, TimeUnit.SECONDS)).isTrue()         // the accept thread is still on this peer
            val stopper = Thread { server!!.stop() }.apply { start() }
            stopper.join(300)
            assertThat(stopper.isAlive).isTrue()                          // stop waits for it
            release.countDown()
            stopper.join(5_000)
            assertThat(stopper.isAlive).isFalse()
        }
        ServerSocket(port).use { }                                      // and the port is free at once
        assertThat(server!!.running()).isFalse()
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
        val port = start()
        val idle = (1 until HttpServer.MAX_CONNECTIONS).map { Socket(InetAddress.getLoopbackAddress(), port) }
        val last: Socket
        try {
            Thread.sleep(150)                                          // every idle one holds a slot
            assertThat(send(port, "GET /v1/info HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 200")   // the last free one
            last = Socket(InetAddress.getLoopbackAddress(), port)
            Thread.sleep(150)
            repeat(HttpServer.MAX_CONNECTIONS) { assertThat(send(port, "GET /v1/info HTTP/1.1\r\n\r\n")).isEmpty() }
            last.close()
        } finally {
            idle.forEach { it.close() }
        }
        Thread.sleep(200)
        assertThat(send(port, "GET /v1/info HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 200")   // the refused gave theirs back
    }

    @Test fun aSilentPeerIsDroppedAfterTheReadTimeout() {
        val port = start()
        Socket(InetAddress.getLoopbackAddress(), port).use { c ->
            c.soTimeout = 5_000
            val t0 = System.nanoTime()
            assertThat(c.getInputStream().read()).isEqualTo(-1)          // closed by the server, no answer
            assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(4_000)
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
