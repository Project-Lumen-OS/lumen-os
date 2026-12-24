// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.netapi

import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

class NetApiClientTest {
    private val none = emptyMap<String, String>()
    private fun plan(vararg a: String, env: Map<String, String> = none) = NetApiClient.plan(a.toList(), env)

    @Test fun plans() {
        assertThat(plan("p", "info")).isEqualTo(NetApiClient.Call("GET", "http://p:8070/v1/info", null, null))
        assertThat(plan("host.lan:9000", "state", "--token", "t")).isEqualTo(NetApiClient.Call("GET", "http://host.lan:9000/v1/state", null, "t"))
        assertThat(plan("p", "capabilities", env = mapOf("LUMEN_TOKEN" to "e"))).isEqualTo(NetApiClient.Call("GET", "http://p:8070/v1/capabilities", null, "e"))
        assertThat(plan("p", "state", "--token", "a", env = mapOf("LUMEN_TOKEN" to "e")).token).isEqualTo("a")
        assertThat(plan("p", "state", env = mapOf("LUMEN_TOKEN" to " ")).token).isNull()
        assertThat(plan("p", "pair")).isEqualTo(NetApiClient.Call("POST", "http://p:8070/v1/pair", "{}", null))
        assertThat(plan("p", "pair", "123456", "--client", "My \"PC\"", "--token", "x"))
            .isEqualTo(NetApiClient.Call("POST", "http://p:8070/v1/pair", "{\"pin\":\"123456\",\"client\":\"My \\\"PC\\\"\"}", null))
        assertThat(plan("p", "get", "/v1/picture/mode").url).isEqualTo("http://p:8070/v1/picture/mode")
        assertThat(plan("p", "get", "settings/lamp").url).isEqualTo("http://p:8070/v1/settings/lamp")
        assertThat(plan("p", "delete", "pair").method).isEqualTo("DELETE")
        assertThat(plan("p", "put", "iris", "{\"value\":\"f4\"}")).isEqualTo(NetApiClient.Call("PUT", "http://p:8070/v1/iris", "{\"value\":\"f4\"}", null))
        assertThat(plan("p", "post", "keystone/auto").body).isEqualTo("{}")
        assertThat(plan("p", "post", "lens/zoom", "{\"key\":\"left\"}").body).isEqualTo("{\"key\":\"left\"}")
        assertThat(plan("p", "key", "ok").body).isEqualTo("{\"key\":\"ok\",\"action\":\"click\"}")
        assertThat(plan("p", "key", "right", "down").body).isEqualTo("{\"key\":\"right\",\"action\":\"down\"}")
    }

    @Test fun usageErrors() {
        for (a in listOf(listOf("p"), listOf(), listOf("p", "get"), listOf("p", "put", "iris"), listOf("p", "key"),
                listOf("p", "info", "x"), listOf("p", "fly"), listOf("p", "state", "--token"), listOf("p", "key", "a", "b", "c"))) {
            assertThrows<UsageError> { NetApiClient.plan(a, none) }
        }
    }

    private fun io(): Pair<Io, ByteArrayOutputStream> {
        val out = ByteArrayOutputStream()
        return Io(PrintStream(out, true, Charsets.UTF_8), PrintStream(ByteArrayOutputStream(), true, Charsets.UTF_8)) to out
    }

    @Test fun talksHttp() {
        val seen = mutableListOf<String>()
        val s = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        s.createContext("/v1/") { x ->
            val body = x.requestBody.readBytes().toString(Charsets.UTF_8)
            seen += "${x.requestMethod} ${x.requestURI} ${x.requestHeaders.getFirst("Authorization")} " +
                "${x.requestHeaders.getFirst("Content-Type")} $body"
            val answer = if (x.requestURI.path == "/v1/nope") "{\"error\":{}}" else "{\"ok\":true}"
            val bytes = answer.toByteArray()
            x.sendResponseHeaders(if (x.requestURI.path == "/v1/nope") 404 else 200, bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        s.start()
        try {
            val host = "127.0.0.1:${s.address.port}"
            val (io, out) = io()
            assertThat(NetApiClient.main(listOf(host, "put", "iris", "{\"value\":\"f4\"}", "--token", "T"), io, none)).isEqualTo(0)
            assertThat(out.toString(Charsets.UTF_8)).isEqualTo("HTTP 200\n{\"ok\":true}\n")
            assertThat(NetApiClient.main(listOf(host, "get", "nope"), io, none)).isEqualTo(1)
            assertThat(seen).containsExactly("PUT /v1/iris Bearer T application/json {\"value\":\"f4\"}", "GET /v1/nope null null ").inOrder()
        } finally {
            s.stop(0)
        }
    }

    @Test fun noProjectorIsAToolError() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        assertThrows<ToolError> { NetApiClient.main(listOf("127.0.0.1:$port", "info"), io().first, none) }
    }

    @Test fun ktKnowsTheCommand() {
        val (io, _) = io()
        assertThat(Kt.run(listOf("netapi", "p"), io)).isEqualTo(2)
    }
}
