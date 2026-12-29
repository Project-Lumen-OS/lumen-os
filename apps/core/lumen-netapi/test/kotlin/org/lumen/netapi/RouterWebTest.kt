// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** The router's web side: the pages the projector serves itself, CORS for the Lumen site, the operation table. */
class RouterWebTest {
    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val pairing = Pairing(store, SecureRandom(), { 0L })
    private val p = FakeProjector()
    private val files = mapOf("docs.html" to "<!doctype html><title>t</title>", "docs.css" to "a{}", "docs.js" to "x()",
        "openapi.json" to "{\"openapi\":\"3.1.0\"}")
    private val router = Router(p, pairing) { files[it] }
    private lateinit var token: String

    @BeforeEach fun pair() {
        token = pairing.pair(pairing.pin(), "test").token
    }

    private fun call(method: String, path: String, origin: String? = null, auth: String? = null, body: String? = null): Http.Response {
        val h = linkedMapOf<String, String>()
        if (origin != null) h["origin"] = origin
        if (auth != null) h["authorization"] = "Bearer $auth"
        if (body != null) h["content-type"] = "application/json"
        return router.handle(Http.Request(method, path, h, body ?: ""))
    }

    // ---------------------------------------------------------------- the projector's own pages

    @Test fun pagesAreServedOpenWithTheirTypeAndPolicy() {
        val types = mapOf("/docs" to "text/html; charset=utf-8", "/docs.css" to "text/css; charset=utf-8",
            "/docs.js" to "text/javascript; charset=utf-8", "/openapi.json" to "application/json; charset=utf-8")
        for ((path, type) in types) {
            val r = call("GET", path)
            assertThat(r.status).isEqualTo(200)
            assertThat(r.type).isEqualTo(type)
            assertThat(r.body).isEqualTo(files[DocPages.PAGES[path]])
            assertThat(r.headers).containsEntry("Content-Security-Policy", DocPages.PAGE_CSP)
            assertThat(r.headers).containsEntry("X-Content-Type-Options", "nosniff")
        }
        assertThat(call("GET", "/docs/").body).isEqualTo(files["docs.html"])
        assertThat(call("POST", "/docs").status).isEqualTo(405)
    }

    @Test fun thePagePolicyAllowsOnlyThisProjector() {
        assertThat(DocPages.PAGE_CSP).contains("connect-src 'self';")
        assertThat(DocPages.PAGE_CSP).contains("script-src 'self';")
        assertThat(DocPages.PAGE_CSP).doesNotContain("unsafe")
    }

    @Test fun theRootLeadsToTheDocs() {
        val r = call("GET", "/")
        assertThat(r.status).isEqualTo(302)
        assertThat(r.type).isNull()
        assertThat(r.body).isEmpty()
        assertThat(r.headers).containsExactly("Location", "/docs")
    }

    @Test fun aMissingPageIsNotFound() {
        val bare = Router(p, pairing)
        assertThat(bare.handle(Http.Request("GET", "/docs", emptyMap(), "")).status).isEqualTo(404)
        assertThat(bare.handle(Http.Request("GET", "/openapi.json", emptyMap(), "")).status).isEqualTo(404)
    }

    @Test fun typesByName() {
        assertThat(DocPages.type("a.html")).isEqualTo("text/html; charset=utf-8")
        assertThat(DocPages.type("a.css")).isEqualTo("text/css; charset=utf-8")
        assertThat(DocPages.type("a.js")).isEqualTo("text/javascript; charset=utf-8")
        assertThat(DocPages.type("a.json")).isEqualTo(Http.JSON)
    }

    // ---------------------------------------------------------------- CORS

    @Test fun theSiteMayReadAnswers() {
        val r = call("GET", "/v1/info", Router.SITE)
        assertThat(r.headers).containsEntry("Access-Control-Allow-Origin", "https://lumen-os.net")
        assertThat(r.headers).containsEntry("Vary", "Origin")
        val e = call("GET", "/v1/state", Router.SITE)                      // errors too: the page shows them
        assertThat(e.status).isEqualTo(401)
        assertThat(e.headers).containsEntry("Access-Control-Allow-Origin", Router.SITE)
        assertThat(call("GET", "/v1/state", Router.SITE, token).headers).containsKey("Access-Control-Allow-Origin")
    }

    @Test fun noOtherOriginGetsAGrant() {
        for (o in listOf(null, "https://evil.example", "http://lumen-os.net", "https://lumen-os.net.evil.example", "null")) {
            assertThat(call("GET", "/v1/info", o).headers).isEmpty()
            assertThat(call("OPTIONS", "/v1/state", o).headers.keys).containsExactly("Allow")
        }
    }

    @Test fun thePreflightOfTheSite() {
        val r = call("OPTIONS", "/v1/picture/mode", Router.SITE)
        assertThat(r.status).isEqualTo(204)
        assertThat(r.type).isNull()
        assertThat(r.headers).containsExactly(
            "Allow", "OPTIONS, GET, PUT",
            "Access-Control-Allow-Methods", "GET, PUT",
            "Access-Control-Allow-Headers", "Authorization, Content-Type",
            "Access-Control-Max-Age", "600",
            "Access-Control-Allow-Origin", Router.SITE,
            "Vary", "Origin").inOrder()
        assertThat(p.calls).isEmpty()
    }

    @Test fun aPreflightNeedsNoTokenAndAPath() {
        assertThat(call("OPTIONS", "/v1/state").status).isEqualTo(204)          // a preflight never carries a token
        assertThat(call("OPTIONS", "/v1/pair").headers).containsEntry("Allow", "OPTIONS, POST, DELETE")
        assertThat(call("OPTIONS", "/v1/settings/eye").headers).containsEntry("Allow", "OPTIONS, GET, PUT")
        assertThat(call("OPTIONS", "/v1/nope").status).isEqualTo(404)
        assertThat(call("OPTIONS", "/nope").status).isEqualTo(404)
    }

    // ---------------------------------------------------------------- the table

    @Test fun everyOperation() {
        assertThat(router.operations()).containsExactly(
            "GET /", "GET /docs", "GET /docs.css", "GET /docs.js", "GET /openapi.json",
            "GET /v1/info", "POST /v1/pair", "DELETE /v1/pair", "GET /v1/capabilities", "GET /v1/state",
            "GET /v1/status", "GET /v1/signal",
            "GET /v1/power", "PUT /v1/power", "GET /v1/input", "PUT /v1/input", "GET /v1/volume", "PUT /v1/volume",
            "POST /v1/key", "GET /v1/settings", "GET /v1/picture/mute", "PUT /v1/picture/mute", "POST /v1/focus/auto",
            "GET /v1/picture/mode", "PUT /v1/picture/mode", "GET /v1/iris", "PUT /v1/iris", "GET /v1/light",
            "PUT /v1/light", "POST /v1/keystone/auto", "POST /v1/focus/manual", "POST /v1/lens/zoom",
            "POST /v1/lens/shift", "POST /v1/lens/memory", "POST /v1/keystone/manual", "GET /v1/lens/memory",
            "GET /v1/keystone/corners", "POST /v1/lens/memory/{id}/recall", "POST /v1/power/{id}", "POST /v1/picture/mute/{id}", "POST /v1/input/{id}",
            "POST /v1/volume/{id}", "POST /v1/picture/mode/{id}", "POST /v1/iris/{id}", "POST /v1/light/{id}",
            "POST /v1/keystone/corner/{id}",
            "POST /v1/focus/near", "POST /v1/focus/far", "POST /v1/lens/zoom/bigger", "POST /v1/lens/zoom/smaller",
            "POST /v1/lens/shift/up", "POST /v1/lens/shift/down", "POST /v1/lens/shift/left", "POST /v1/lens/shift/right",
            "POST /v1/lens/shift/fine/up", "POST /v1/lens/shift/fine/down", "POST /v1/lens/shift/fine/left", "POST /v1/lens/shift/fine/right",
            "GET /v1/settings/{id}",
            "PUT /v1/settings/{id}", "POST /v1/actions/{id}", "POST /v1/screens/{id}").inOrder()
    }

    @Test fun pathsMatch() {
        val exact = Router.Op("GET", "/v1/state", true, { true }) { _, _ -> Answers.ok(Http.fields()) }
        assertThat(exact.match("/v1/state")).isEmpty()
        assertThat(exact.match("/v1/states")).isNull()
        val tpl = Router.Op("GET", "/v1/settings/{id}", true, { true }) { _, _ -> Answers.ok(Http.fields()) }
        assertThat(tpl.match("/v1/settings/picture.mode")).isEqualTo("picture.mode")
        assertThat(tpl.match("/v1/settings")).isNull()
        assertThat(tpl.match("/v1/actions/x")).isNull()
    }

    @Test fun anIdKeepsInnerSlashes() {
        assertThat(call("GET", "/v1/settings/a/b", auth = token).status).isEqualTo(501)      // no such feature
        assertThat(call("GET", "/v1/settings/eye///", auth = token).status).isEqualTo(200)
    }
}
