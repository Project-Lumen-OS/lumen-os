// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.security.SecureRandom
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.lumen.control.KeyAction
import org.lumen.control.Projector
import org.lumen.control.RemoteKey

/**
 * The OpenAPI document the projector serves and the Lumen site shows (assets/lumen_netapi/openapi.json) against the
 * code: an operation in the router and not in the document, or in the document and not in the router, is red; so is
 * an example request the router refuses, an open/token mismatch, a key, kind, error code or limit the code does not
 * have, and a page that loads anything from outside the projector.
 */
class OpenApiTest {
    private val assets = File(System.getProperty("netapi.assets"))
    private val doc = Http.parse(File(assets, "openapi.json").readText()) as Map<*, *>
    private val paths = doc["paths"] as Map<*, *>
    private val components = doc["components"] as Map<*, *>
    private val schemas = components["schemas"] as Map<*, *>

    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val pairing = Pairing(store, SecureRandom(), { 0L })

    /** A projector with every feature the document's examples name. */
    private val projector = FakeProjector().apply {
        feats = mutableListOf(
            Projector.Feature("picture.mode", Projector.CHOICE, listOf("ai", "standard", "sport", "office"), 0, 0),
            Projector.Feature("picture.iris", Projector.CHOICE, listOf("dynamic", "f2", "f3", "f4", "f5_5", "f7"), 0, 0),
            Projector.Feature("lamp", Projector.SLIDER, emptyList(), 1, 10),
            Projector.Feature("eye", Projector.CHOICE, listOf("off", "on"), 0, 0),
            Projector.Feature("keystone.ak_now", Projector.ACTION, emptyList(), 0, 0),
            Projector.Feature("keystone.restore", Projector.ACTION, emptyList(), 0, 0),
            Projector.Feature("focus.af_now", Projector.ACTION, emptyList(), 0, 0),
            Projector.Feature("focus.manual", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("zoom", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("zoom.move", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("keystone.manual", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("keystone.rotation", Projector.SCREEN, emptyList(), 0, 0),
            Projector.Feature("settings.temperature", Projector.INFO, emptyList(), 0, 0),
        )
        lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa"), Projector.LensSlot(3, "Bed")), 3, false)
        motors = setOf(Projector.FOCUS, Projector.ZOOM, Projector.SHIFT, Projector.SHIFT_FINE)
        keystone = FakeProjector.corners()
        sig = mapOf("port" to 1, "width" to 3840, "height" to 2160, "rate_centi" to 2398, "hdr" to "hdr_hdr10")
    }
    private val router = Router(projector, pairing) { name -> File(assets, name).takeIf { it.isFile }?.readText() }

    private data class Operation(val method: String, val path: String, val spec: Map<*, *>)

    private val operations: List<Operation> = paths.flatMap { (path, item) ->
        (item as Map<*, *>).map { (method, op) -> Operation(method.toString().uppercase(), path.toString(), op as Map<*, *>) }
    }

    private fun Operation.open(): Boolean = (spec["security"] as? List<*>)?.isEmpty() == true

    /** The path with its {id} filled from the parameter's example. */
    private fun Operation.url(): String {
        val id = (spec["parameters"] as? List<*>)?.map { it as Map<*, *> }?.firstOrNull { it["name"] == "id" }
        return if (id == null) path else path.replace("{id}", id["example"].toString())
    }

    private fun Operation.example(): String? {
        val content = ((spec["requestBody"] as? Map<*, *>)?.get("content") as? Map<*, *>)?.get("application/json") as? Map<*, *>
        return content?.get("example")?.let { json(it) }
    }

    private fun json(v: Any?): String = when (v) {
        null -> "null"
        is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { json(it.key.toString()) + ":" + json(it.value) }
        is List<*> -> v.joinToString(",", "[", "]") { json(it) }
        else -> v.toString()
    }

    private fun call(o: Operation, token: String?, body: String? = o.example()): Http.Response {
        val h = linkedMapOf<String, String>()
        if (token != null) h["authorization"] = "Bearer $token"
        if (body != null) h["content-type"] = "application/json"
        return router.handle(Http.Request(o.method, o.url(), h, body ?: ""))
    }

    private fun freshToken(): String = pairing.pair(pairing.pin(), "openapi test").token

    @Test fun theDocumentListsEveryOperationOfTheRouterAndNoOther() {
        val documented = operations.map { "${it.method} ${it.path}" }
        assertThat(documented).containsNoDuplicates()
        val code = router.operations()
        assertWithMessage("in the router, not in openapi.json").that(code - documented.toSet()).isEmpty()
        assertWithMessage("in openapi.json, not in the router").that(documented - code.toSet()).isEmpty()
    }

    @Test fun everyExampleRequestIsTakenAsDocumented() {
        for (o in operations) {
            val token = freshToken()
            if (o.path == "/v1/pair" && o.method == "POST") store.m[Pairing.KEY_PIN] = "123456"   // the example's code
            val r = call(o, token)
            val documented = (o.spec["responses"] as Map<*, *>).keys.map { it.toString() }
            assertWithMessage("${o.method} ${o.url()} answered ${r.status} ${r.body}").that(r.status).isLessThan(400)
            assertWithMessage("${o.method} ${o.url()}: ${r.status} is not among its documented answers $documented")
                .that(documented).contains(r.status.toString())
        }
    }

    @Test fun theTokenRuleIsTheDocumentsOne() {
        for (o in operations) {
            if (o.path == "/v1/pair" && o.method == "POST") store.m[Pairing.KEY_PIN] = "123456"
            val r = call(o, null)
            if (o.open()) assertWithMessage("${o.method} ${o.path} is open").that(r.status).isNotEqualTo(401)
            else assertWithMessage("${o.method} ${o.path} needs the token").that(r.status).isEqualTo(401)
        }
    }

    @Test fun namedEndpointsNameTheirMenuFeature() {
        val named = Router.SETTINGS + Router.ACTIONS + Router.SCREENS + mapOf("focus/auto" to "focus.af_now")
        val documented = operations.filter { it.spec.containsKey("x-feature") }
            .associate { it.path.removePrefix("/v1/") to it.spec["x-feature"].toString() }
        assertThat(documented).isEqualTo(named)
    }

    @Test fun enumsAreTheCodes() {
        fun enumOf(name: String) = ((schemas[name] as Map<*, *>)["enum"] as List<*>).map { it.toString() }
        assertThat(enumOf("Key")).containsExactlyElementsIn(RemoteKey.values().map { it.name.lowercase() }).inOrder()
        assertThat(enumOf("KeyAction")).containsExactlyElementsIn(KeyAction.values().map { it.name.lowercase() }).inOrder()
        assertThat(enumOf("FeatureKind")).containsExactly(Projector.TOGGLE, Projector.CHOICE, Projector.SLIDER,
            Projector.ACTION, Projector.SCREEN, Projector.INFO).inOrder()
    }

    @Test fun theCornersAndTheMotorsAreTheCodes() {
        fun words(schema: Any?) = (((schema as Map<*, *>)["enum"]) as List<*>).map { it.toString() }
        fun of(name: String, field: String) = ((schemas[name] as Map<*, *>)["properties"] as Map<*, *>)[field]
        assertThat(words(((operations.single { it.path == "/v1/keystone/corner/{id}" }.spec["parameters"] as List<*>)[0] as Map<*, *>)["schema"])).isEqualTo(LensPaths.CORNER_WORDS)
        for (s in listOf("CornerStepped", "CornerStepping")) assertThat(words(of(s, "corner"))).isEqualTo(Projector.CORNERS)
        assertThat((of("Corners", "corners") as Map<*, *>)["required"]).isEqualTo(Projector.CORNERS)
        val motors = Router.MOVES.values.map { it.motor }.distinct()
        for (s in listOf("LensStepped", "LensStepping")) assertThat(words(of(s, "motor"))).isEqualTo(motors)
        assertThat(words((of("Capabilities", "motors") as Map<*, *>)["items"])).isEqualTo(motors)
    }

    /** A program that uses the network API is written after this document: an answer with another word would be one that it does not know. */
    @Test fun everyRefusalHasACodeOfTheDocument() {
        val seen = sortedSetOf<String>()
        fun take(r: Http.Response) { if (r.status >= 400) seen += ((Http.parse(r.body) as Map<*, *>)["error"] as Map<*, *>)["code"].toString() }
        fun ask(method: String, path: String, token: String?, body: String?, type: String = "application/json") =
            take(router.handle(Http.Request(method, path, listOfNotNull(token?.let { "authorization" to "Bearer $it" }, "content-type" to type).toMap(), body ?: "")))
        for (o in operations) {
            for (outcome in listOf(Projector.Outcome.DONE, Projector.Outcome.NOT_READY, Projector.Outcome.TIMEOUT, Projector.Outcome.FAILED, Projector.Outcome.refused("a_reason"))) {
                projector.outcome = outcome
                take(call(o, freshToken()))
            }
            projector.outcome = Projector.Outcome.DONE
            take(call(o, null))
            for (body in listOf("{}", "[]", "no json", "{\"value\":\"no such value\"}")) ask(o.method, o.url(), freshToken(), body)
            ask(o.method, o.url(), freshToken(), "{}", "text/plain")
            ask("PATCH", o.url(), freshToken(), null)
        }
        ask("GET", "/v1/nothing", freshToken(), null)
        projector.vol = IntArray(0)                                        // an answer that nobody expects
        for (o in operations) take(call(o, freshToken()))
        projector.motors = emptySet()
        projector.feats.clear()
        for (o in operations) take(call(o, freshToken()))
        repeat(Pairing.MAX_TRIES + 1) { ask("POST", "/v1/pair", null, "{\"pin\":\"not it\"}") }
        for (request in listOf("no request\r\n\r\n", "POST /v1/pair HTTP/1.1\r\nContent-Length: ${Http.MAX_BODY + 1}\r\n\r\n")) {
            seen += assertThrows<Http.Bad> { Http.read(request.byteInputStream()) }.code
        }
        assertThat(seen).containsExactlyElementsIn(((schemas["ErrorCode"] as Map<*, *>)["enum"] as List<*>).map { it.toString() })
    }

    @Test fun limitsAndNumbersAreTheCodes() {
        val x = doc["x-lumen"] as Map<*, *>
        val limits = x["limits"] as Map<*, *>
        val pin = x["pairing"] as Map<*, *>
        fun n(m: Map<*, *>, k: String) = m[k].toString().toLong()
        assertThat(n(x, "api")).isEqualTo(Router.API.toLong())
        assertThat((doc["info"] as Map<*, *>)["version"]).isEqualTo(Router.API.toString())
        assertThat(n(x, "port")).isEqualTo(HttpServer.PORT.toLong())
        val server = ((doc["servers"] as List<*>)[0] as Map<*, *>)["variables"] as Map<*, *>
        assertThat((server["port"] as Map<*, *>)["default"]).isEqualTo(HttpServer.PORT.toString())
        assertThat(x["cors"]).isEqualTo(Router.SITE)
        assertThat(n(limits, "head")).isEqualTo(Http.MAX_HEAD.toLong())
        assertThat(n(limits, "body")).isEqualTo(Http.MAX_BODY.toLong())
        assertThat(n(limits, "connections")).isEqualTo(HttpServer.MAX_CONNECTIONS.toLong())
        assertThat(n(limits, "readTimeoutMs")).isEqualTo(HttpServer.READ_TIMEOUT_MS.toLong())
        assertThat(n(limits, "lensWaitMs")).isEqualTo(LensPaths.WAIT_MS)
        assertThat(n(limits, "steps")).isEqualTo(LensPaths.MAX_STEPS.toLong())
        assertThat(n(limits, "pixels")).isEqualTo(LensPaths.MAX_PIXELS.toLong())
        for ((path, most) in mapOf("/v1/lens/shift/fine/up" to LensPaths.MAX_STEPS, "/v1/keystone/corner/{id}" to LensPaths.MAX_PIXELS)) {
            val steps = (operations.single { it.path == path }.spec["parameters"] as List<*>).map { it as Map<*, *> }.single { it["name"] == "steps" }["schema"] as Map<*, *>
            assertWithMessage(path).that(n(steps, "maximum")).isEqualTo(most.toLong())
        }
        assertThat(x["linkToken"]).isEqualTo(Access.TOKEN_PARAM)
        val link = ((components["securitySchemes"] as Map<*, *>)["link"] as Map<*, *>)
        assertThat(link["in"]).isEqualTo("query")
        assertThat(link["name"]).isEqualTo(Access.TOKEN_PARAM)
        assertThat(n(pin, "digits")).isEqualTo(Pairing.PIN_DIGITS.toLong())
        assertThat(n(pin, "tries")).isEqualTo(Pairing.MAX_TRIES.toLong())
        assertThat(n(pin, "lockMs")).isEqualTo(Pairing.LOCK_MS)
        assertThat(n(pin, "clients")).isEqualTo(Pairing.MAX_CLIENTS.toLong())
    }

    @Test fun everyOperationIsDescribedInBothLanguages() {
        val tags = (doc["tags"] as List<*>).map { (it as Map<*, *>)["name"] }
        for (o in operations) {
            val ru = o.spec["x-ru"] as Map<*, *>
            for (text in listOf(o.spec["summary"], o.spec["description"], ru["summary"], ru["description"])) {
                assertWithMessage("${o.method} ${o.path}").that(text.toString()).isNotEmpty()
                assertWithMessage("${o.method} ${o.path}: no dashes or semicolons in visible text")
                    .that(text.toString()).doesNotContainMatch("[\u2014\u2013;]")
            }
            assertThat(tags).contains((o.spec["tags"] as List<*>).single())
        }
    }

    @Test fun everyReferenceResolves() {
        val refs = Regex("\"\\\$ref\":\"#/components/(schemas|responses)/([A-Za-z]+)\"").findAll(json(doc)).toList()
        assertThat(refs).isNotEmpty()
        for (r in refs) assertWithMessage(r.value).that((components[r.groupValues[1]] as Map<*, *>).keys).contains(r.groupValues[2])
    }

    @Test fun thePagesLoadNothingFromOutsideTheProjector() {
        val html = File(assets, "docs.html").readText()
        assertThat(html).contains("src=\"/docs.js\"")
        assertThat(html).contains("href=\"/docs.css\"")
        assertThat(html).contains("data-spec=\"/openapi.json\"")
        assertThat(html).doesNotContainMatch("""(src|href)\s*=\s*["']?(https?:)?//""")
        val css = File(assets, "docs.css").readText()
        assertThat(css).doesNotContainMatch("""@import|url\(""")
        val js = File(assets, "docs.js").readText()
        assertThat(js).doesNotContainMatch("""\.src\s*=|import\(|importScripts|innerHTML|eval\(""")
        assertThat(js).contains("textContent")
        for (name in listOf("docs.html", "docs.css", "docs.js", "openapi.json")) {
            assertWithMessage("$name: no private LAN address (published byte for byte)").that(File(assets, name).readText())
                .doesNotContainMatch("""\b(192\.168|10\.\d+|172\.(1[6-9]|2\d|3[01]))\.\d+\.\d+""")
        }
    }
}
