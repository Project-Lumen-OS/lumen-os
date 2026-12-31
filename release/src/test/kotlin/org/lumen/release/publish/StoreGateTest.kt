// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.Refused

/** An image goes out only while Lumen Store serves the apps that it leaves out. */
class StoreGateTest {
    @TempDir lateinit var dir: Path
    private val files = HashMap<String, ByteArray>()
    private var busy = 0
    /** The questions that are there at this moment, and the most that there were. */
    private val now = AtomicInteger()
    private val most = AtomicInteger()
    private var takes = 0L
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { exchange -> exchange.use {
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            Thread.sleep(takes)
            now.decrementAndGet()
            val bytes = files[it.requestURI.path.trimStart('/')]
            if (busy > 0) { busy--; it.sendResponseHeaders(503, -1) } else if (bytes == null) it.sendResponseHeaders(404, -1) else { it.sendResponseHeaders(200, bytes.size.toLong()); it.responseBody.write(bytes) }
        } }
        start()
    }
    @AfterEach fun close() = server.stop(0)

    private fun build(code: Int, vararg models: String) = jsonObject("version_code" to code, "models" to models.toList())
    private fun app(id: String, installed: Boolean, vararg builds: JsonObject, kind: String = "app") = jsonObject("id" to id, "package" to "org.example.$id", "kind" to kind, "preinstalled" to installed, "builds" to builds.toList())
    private fun put(catalog: String, format: Int, vararg modules: JsonObject) {
        val text = jsonObject("format" to format, "modules" to modules.toList()).line().encodeToByteArray()
        files["$catalog/catalog.json"] = text
        files["$catalog/catalog.json.sig"] = Neutral.signature(text)
    }
    private fun whole(preinstalled: Boolean, alpha: Int = 5, vararg models: String = arrayOf("m1")) = arrayOf(app("alpha", preinstalled, build(alpha, *models)), app("beta", preinstalled, build(2, "*")))
    private fun begin() { files.clear(); put("v3", 3, *whole(true)); put("v4", 4, *whole(false)) }
    private fun lacks(model: String = "m1"): List<String> = gate().lacks(model)
    private fun gate(): StoreGate {
        Files.createDirectories(dir.resolve("devices/_image")).let { Files.writeString(it.resolve("bare_apps.tsv"), "# id\nalpha\torg.example.alpha\t5\tA\nbeta\torg.example.beta\t2\tB\n") }
        return StoreGate(dir, "http://127.0.0.1:${server.address.port}", Certificate(Neutral.certificate), Duration.ZERO)
    }

    @Test fun `both catalogs serve every app`() {
        begin()
        assertThat(lacks()).isEmpty()
        busy = 2
        assertThat(lacks()).isEmpty()
        put("v4", 4, *whole(false, 5, "m1", "m2"))
        assertThat(lacks("m2")).isEmpty() // no projector of this model reads v3
        put("v3", 3, *whole(true), app("gamma", false, build(1, "m1", "m2"), kind = "module"))
        assertThat(lacks("m2")).isEmpty() // and a module for it, which a press writes into both catalogs, changes nothing in that
        assertThat(lacks()).isEmpty()
    }

    /** The server counts the questions of a client, and several models are on their way at a time, each with a gate of its own. */
    @Test fun `several models ask one after the other`() {
        begin()
        takes = 10
        val gates = List(3) { gate() }
        Executors.newFixedThreadPool(3).use { pool -> pool.invokeAll(gates.map { Callable { it.lacks("m1") } }).forEach { assertThat(it.get()).isEmpty() } }
        assertThat(most.get()).isEqualTo(1)
    }

    @Test fun `what is missing`() {
        for ((lack, fault) in listOf<Pair<String, () -> Unit>>(
            "store/v3: alpha for m1 is 4, and devices/_image/bare_apps.tsv wants 5 or newer" to { put("v3", 3, *whole(true, 4)) },
            "store/v3: alpha (org.example.alpha) is not a preinstalled app" to { put("v3", 3, whole(false)[0], whole(true)[1]) },
            "store/v4: beta (org.example.beta) is not an app that the Store installs" to { put("v4", 4, whole(false)[0]) },
            "store/v4: beta (org.example.beta) is not an app that the Store installs" to { put("v4", 4, whole(false)[0], whole(true)[1]) },
            "store/v4: beta (org.example.beta) is not an app that the Store installs" to { put("v4", 4, whole(false)[0], app("beta", false, build(2, "*"), kind = "module")) },
            "store/v4: alpha has no build for m1" to { put("v4", 4, *whole(false, 5, "m2")) },
            "store/v4 has the format 3, not 4" to { put("v4", 3, *whole(false)) },
            "store/v3 has no catalog with the signature of the Store" to { files["v3/catalog.json"] = files.getValue("v3/catalog.json") + ' '.code.toByte() },
            "store/v3 has no catalog with the signature of the Store" to { files -= "v3/catalog.json.sig" },
            "store/v4 has no catalog with the signature of the Store" to { files -= "v4/catalog.json" })) {
            begin()
            fault()
            assertThat(lacks()).containsExactly(lack)
        }
    }

    @Test fun `a server that does not answer says nothing about the Store`() {
        begin()
        busy = 99
        assertThat(assertThrows<Refused> { lacks() }).hasMessageThat().contains("cannot be read, so nothing is known about the Store: it says 503")
    }

    @Test fun `the table of the checkout`() { StoreGate(Checkout.root) }
}
