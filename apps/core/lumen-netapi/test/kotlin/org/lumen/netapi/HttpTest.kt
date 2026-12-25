// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class HttpTest {
    private fun read(text: String): Http.Request? = Http.read(ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)))

    private fun bad(text: String): Http.Bad = assertThrows { read(text) }

    @Test fun readsARequest() {
        val r = read("PUT /v1/iris?x=1 HTTP/1.1\r\nHost: p\r\nContent-Type: application/json\r\nContent-Length: 17\r\n\r\n{\"value\":\"f2_8\"}x")!!
        assertThat(r.method).isEqualTo("PUT")
        assertThat(r.path).isEqualTo("/v1/iris")
        assertThat(r.header("CONTENT-TYPE")).isEqualTo("application/json")
        assertThat(r.headers).containsEntry("host", "p")
        assertThat(r.body).isEqualTo("{\"value\":\"f2_8\"}x")
    }

    @Test fun noBodyWithoutLength() {
        assertThat(read("GET /v1/info HTTP/1.0\r\n\r\nrest")!!.body).isEmpty()
    }

    @Test fun headerValuesAreTrimmedAndMayHoldColons() {
        assertThat(read("GET / HTTP/1.1\r\nAuthorization:   Bearer a:b  \r\n\r\n")!!.header("authorization")).isEqualTo("Bearer a:b")
    }

    @Test fun nothingSentIsNoRequest() {
        assertThat(read("")).isNull()
    }

    @Test fun badRequests() {
        assertThat(bad("GET /\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("GET / SPDY/3\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("GET / HTTP/1.1\r\nno colon\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("GET / HTTP/1.1\r\n: empty name\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("GET / HTTP/1.1\r\nHost: x").status).isEqualTo(400)
        assertThat(bad("POST / HTTP/1.1\r\nContent-Length: x\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("POST / HTTP/1.1\r\nContent-Length: -1\r\n\r\n").status).isEqualTo(400)
        assertThat(bad("POST / HTTP/1.1\r\nContent-Length: 5\r\n\r\nab").status).isEqualTo(400)
        assertThat(bad("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n").status).isEqualTo(400)
    }

    @Test fun limits() {
        val big = bad("GET / HTTP/1.1\r\nX: " + "a".repeat(Http.MAX_HEAD) + "\r\n\r\n")
        assertThat(big.status).isEqualTo(413)
        assertThat(big.code).isEqualTo("too_large")
        assertThat(bad("POST / HTTP/1.1\r\nContent-Length: ${Http.MAX_BODY + 1}\r\n\r\n").status).isEqualTo(413)
        val body = "a".repeat(Http.MAX_BODY)
        assertThat(read("POST / HTTP/1.1\r\nContent-Length: ${Http.MAX_BODY}\r\n\r\n$body")!!.body).hasLength(Http.MAX_BODY)
    }

    @Test fun aHeadOneOverTheLimitIsNot() {
        val line = "GET / HTTP/1.1\r\nX: "
        val pad = "a".repeat(Http.MAX_HEAD - line.length - 3)
        assertThat(bad(line + pad + "\r\n\r\n").status).isEqualTo(413)
    }

    @Test fun zeroLengthAndOddTargets() {
        assertThat(read("POST /v1/pair HTTP/1.1\r\nContent-Length: 0\r\n\r\n")!!.body).isEmpty()
        assertThat(read("GET ?x=1 HTTP/1.1\r\n\r\n")!!.path).isEmpty()
        assertThat(read("GET /a?b?c HTTP/1.1\r\n\r\n")!!.path).isEqualTo("/a")
        assertThat(read("GET / HTTP/1.1\r\nX: a\u0000b\r\n\r\n")!!.header("x")).isEqualTo("a\u0000b")
    }

    @Test fun aHeadJustUnderTheLimitIsRead() {
        val line = "GET / HTTP/1.1\r\nX: "
        val pad = "a".repeat(Http.MAX_HEAD - line.length - 4)
        assertThat(read(line + pad + "\r\n\r\n")!!.header("x")).hasLength(pad.length)
    }

    @Test fun writesAnAnswer() {
        val out = ByteArrayOutputStream()
        Http.write(out, Http.Response(409, "{\"a\":\"é\"}"))
        val text = out.toString(Charsets.UTF_8)
        assertThat(text).startsWith("HTTP/1.1 409 Conflict\r\n")
        assertThat(text).contains("Content-Type: application/json; charset=utf-8\r\n")
        assertThat(text).contains("Content-Length: 10\r\n")
        assertThat(text).contains("Connection: close\r\n")
        assertThat(text).doesNotContain("Access-Control")
        assertThat(text).endsWith("\r\n\r\n{\"a\":\"é\"}")
    }

    @Test fun theAnswerIsOutWhenTheWriteReturns() {
        val out = ByteArrayOutputStream()
        Http.write(BufferedOutputStream(out), Http.Response(200, "{}"))
        assertThat(out.toString(Charsets.UTF_8)).endsWith("\r\n\r\n{}")
    }

    @Test fun reasons() {
        mapOf(200 to "OK", 204 to "No Content", 302 to "Found", 400 to "Bad Request", 401 to "Unauthorized",
            404 to "Not Found", 405 to "Method Not Allowed",
            409 to "Conflict", 413 to "Payload Too Large", 415 to "Unsupported Media Type", 429 to "Too Many Requests",
            500 to "Internal Server Error", 501 to "Not Implemented", 503 to "Service Unavailable",
            504 to "Gateway Timeout", 418 to "Error").forEach { (s, r) -> assertThat(Http.reason(s)).isEqualTo(r) }
    }

    @Test fun writesHeaderLinesAndOtherTypes() {
        val out = ByteArrayOutputStream()
        val r = Http.Response(200, "text/html; charset=utf-8", "<p>й</p>", linkedMapOf()).with("X-A", "1").with("X-B", "2")
        Http.write(out, r)
        assertThat(out.toString(Charsets.UTF_8)).isEqualTo("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: 9\r\nCache-Control: no-store\r\nX-A: 1\r\nX-B: 2\r\nConnection: close\r\n\r\n<p>й</p>")
    }

    @Test fun noContentHasNoTypeAndNoLength() {
        val out = ByteArrayOutputStream()
        Http.write(out, Http.Response(204, null, "", linkedMapOf()).with("Allow", "OPTIONS, GET"))
        assertThat(out.toString(Charsets.UTF_8))
            .isEqualTo("HTTP/1.1 204 No Content\r\nCache-Control: no-store\r\nAllow: OPTIONS, GET\r\nConnection: close\r\n\r\n")
        val moved = ByteArrayOutputStream()
        Http.write(moved, Http.Response(302, null, "", linkedMapOf()).with("Location", "/docs"))
        assertThat(moved.toString(Charsets.UTF_8))
            .isEqualTo("HTTP/1.1 302 Found\r\nContent-Length: 0\r\nCache-Control: no-store\r\nLocation: /docs\r\nConnection: close\r\n\r\n")
    }

    @Test fun withMakesANewAnswer() {
        val a = Http.Response(200, "{}")
        val b = a.with("X", "1")
        assertThat(a.headers).isEmpty()
        assertThat(b.headers).containsExactly("X", "1")
        assertThat(b.status).isEqualTo(200)
        assertThat(b.type).isEqualTo(Http.JSON)
        assertThat(b.body).isEqualTo("{}")
        assertThat(b.with("X", "2").headers).containsExactly("X", "2")
    }
}
