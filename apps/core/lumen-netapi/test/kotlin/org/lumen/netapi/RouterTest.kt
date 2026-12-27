// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.lumen.control.Projector

class RouterTest {
    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val pairing = Pairing(store, SecureRandom(), { 0L })
    private val p = FakeProjector()
    private val router = Router(p, pairing)
    private lateinit var token: String

    @BeforeEach fun pair() {
        token = pairing.pair(pairing.pin(), "test").token
    }

    private fun call(method: String, path: String, body: String? = null, auth: String? = token,
                     type: String? = "application/json"): Http.Response {
        val h = linkedMapOf<String, String>()
        if (auth != null) h["authorization"] = "Bearer $auth"
        if (type != null && body != null) h["content-type"] = type
        return router.handle(Http.Request(method, path, h, body ?: ""))
    }

    private fun Http.Response.code(): String = Regex("\"code\":\"([a-z_]+)\"").find(body)!!.groupValues[1]

    // ---------------------------------------------------------------- pairing and tokens

    /** The tables of addresses are made with it before any test begins, and the documentation lists them in their order. */
    @Test
    fun `a table keeps its pairs in order`() {
        assertThat(Router.map("b", "2", "a", "1").toList()).containsExactly("b" to "2", "a" to "1").inOrder()
        assertThat(Router.map()).isEmpty()
    }

    @Test fun infoIsOpen() {
        val r = call("GET", "/v1/info", auth = null)
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"api\":1,\"model\":\"M0001\",\"name\":\"Test projector\",\"device\":\"Living room\"," +
            "\"build\":\"1.0.9\",\"id\":\"${pairing.id()}\",\"auth\":\"bearer\",\"pairing\":\"pin\"}")
        assertThat(call("POST", "/v1/info", auth = null).status).isEqualTo(405)
    }

    @Test fun everythingElseNeedsAToken() {
        for (path in listOf("/v1/capabilities", "/v1/state", "/v1/power", "/v1/settings", "/v1/settings/eye", "/v1/nope")) {
            val r = call("GET", path, auth = null)
            assertThat(r.status).isEqualTo(401)
            assertThat(r.code()).isEqualTo("unauthorized")
            assertThat(call("GET", path, auth = "wrong").status).isEqualTo(401)
        }
        val raw = router.handle(Http.Request("GET", "/v1/state", mapOf("authorization" to "Basic $token"), ""))
        assertThat(raw.status).isEqualTo(401)
        val blank = router.handle(Http.Request("GET", "/v1/state", mapOf("authorization" to "Bearer   "), ""))
        assertThat(blank.status).isEqualTo(401)
        val lower = router.handle(Http.Request("GET", "/v1/state", mapOf("authorization" to "bearer $token"), ""))
        assertThat(lower.status).isEqualTo(200)
    }

    @Test fun aBodyIsCheckedOnlyAfterTheToken() {
        assertThat(call("PUT", "/v1/iris", "not json", auth = null, type = "text/plain").status).isEqualTo(401)
    }

    @Test fun pairWithoutCodeShowsTheCode() {
        val r = call("POST", "/v1/pair", "{}", auth = null)
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"code_shown\":true}")
        assertThat(p.calls).containsExactly("notice pair_code ${pairing.pin()}")
        assertThat(call("POST", "/v1/pair", auth = null).status).isEqualTo(200)     // no body at all: the same
    }

    @Test fun pairWithTheCode() {
        val r = call("POST", "/v1/pair", "{\"pin\":\"${pairing.pin()}\",\"client\":\"Home\\tAssistant\"}", auth = null)
        assertThat(r.status).isEqualTo(200)
        val t = Regex("\"token\":\"([^\"]+)\"").find(r.body)!!.groupValues[1]
        assertThat(pairing.client(t)).isEqualTo("Home Assistant")
        assertThat(p.calls).containsExactly("notice paired Home Assistant")
        assertThat(call("GET", "/v1/state", auth = t).status).isEqualTo(200)
    }

    @Test fun pairWithANumberCode() {
        store.m[Pairing.KEY_PIN] = "123456"
        assertThat(call("POST", "/v1/pair", "{\"pin\":123456}", auth = null).status).isEqualTo(200)
    }

    @Test fun wrongCodeAndLock() {
        val wrong = if (pairing.pin() == "000000") "111111" else "000000"
        val r = call("POST", "/v1/pair", "{\"pin\":\"$wrong\"}", auth = null)
        assertThat(r.status).isEqualTo(401)
        assertThat(r.code()).isEqualTo("wrong_code")
        repeat(Pairing.MAX_TRIES) { call("POST", "/v1/pair", "{\"pin\":\"${if (pairing.pin() == "000000") "1" else "0"}\"}", auth = null) }
        val locked = call("POST", "/v1/pair", "{\"pin\":\"${pairing.pin()}\"}", auth = null)
        assertThat(locked.status).isEqualTo(429)
        assertThat(locked.code()).isEqualTo("too_many_attempts")
        assertThat(p.calls).isEmpty()
    }

    @Test fun deletePairForgetsTheCaller() {
        assertThat(call("DELETE", "/v1/pair").status).isEqualTo(200)
        assertThat(call("GET", "/v1/state").status).isEqualTo(401)
        assertThat(call("DELETE", "/v1/pair").status).isEqualTo(401)
        assertThat(call("DELETE", "/v1/pair", auth = null).status).isEqualTo(401)
        assertThat(call("GET", "/v1/pair").status).isEqualTo(405)
    }

    // ---------------------------------------------------------------- shape of requests

    @Test fun bodies() {
        val noType = router.handle(Http.Request("PUT", "/v1/iris", mapOf("authorization" to "Bearer $token"), "{\"value\":\"f4\"}"))
        assertThat(noType.status).isEqualTo(415)
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f4\"}", type = "text/plain").code()).isEqualTo("unsupported_media_type")
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f4\"}", type = "Application/JSON; charset=utf-8").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/iris", "{oops").code()).isEqualTo("bad_request")
        assertThat(call("PUT", "/v1/iris", "[1]").status).isEqualTo(400)
        assertThat(call("PUT", "/v1/iris", "   ", type = null).status).isEqualTo(400)        // blank body: no value
    }

    @Test fun paths() {
        assertThat(call("GET", "/v2/state").status).isEqualTo(404)
        assertThat(call("GET", "/v1/nope").status).isEqualTo(404)
        assertThat(call("GET", "/v1/state/").status).isEqualTo(200)
        assertThat(call("GET", "/nope").code()).isEqualTo("not_found")       // off /v1/: 404 before the token
        assertThat(call("GET", "/nope", auth = null).status).isEqualTo(404)
        assertThat(call("GET", "/v1", auth = null).status).isEqualTo(404)
    }

    @Test fun anExceptionOfTheProjectorIsA500() {
        val bad = Router(object : Projector by p {
            override fun read(): Map<String, String> = throw IllegalStateException("x")
        }, pairing)
        val r = bad.handle(Http.Request("GET", "/v1/settings", mapOf("authorization" to "Bearer $token"), ""))
        assertThat(r.status).isEqualTo(500)
        assertThat(r.code()).isEqualTo("internal")
    }

    // ---------------------------------------------------------------- capabilities and state

    @Test fun capabilities() {
        val r = call("GET", "/v1/capabilities")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).contains("{\"id\":\"picture.mode\",\"kind\":\"choice\",\"options\":[\"standard\",\"cinema\",\"game\"]}")
        assertThat(r.body).contains("{\"id\":\"lamp\",\"kind\":\"slider\",\"min\":1,\"max\":10}")
        assertThat(r.body).contains("{\"id\":\"eye\",\"kind\":\"toggle\"}")
        assertThat(r.body).contains("\"keys\":[\"left\",\"right\",\"up\",\"down\",\"ok\",\"back\"")
        assertThat(r.body).contains("\"inputs\":[\"home\",\"hdmi1\",\"hdmi2\"]")
        assertThat(router.endpoints()).containsExactly("info", "pair", "capabilities", "state", "status", "power", "input", "volume",
            "key", "settings", "picture/mute", "focus/auto", "picture/mode", "iris", "light", "keystone/auto",
            "lens/zoom").inOrder()
        assertThat(call("POST", "/v1/capabilities").status).isEqualTo(405)
    }

    @Test fun endpointsFollowTheFeatures() {
        p.feats.removeIf { it.id in setOf("focus.af_now", "picture.iris", "keystone.ak_now", "zoom") }
        p.picture = null
        assertThat(router.endpoints()).containsNoneOf("focus/auto", "iris", "picture/mute", "keystone/auto", "lens/zoom")
        assertThat(router.endpoints()).containsAtLeast("picture/mode", "light", "settings")
    }

    @Test fun state() {
        val r = call("GET", "/v1/state")
        assertThat(r.body).isEqualTo("{\"power\":\"on\",\"picture_mute\":false,\"input\":\"home\"," +
            "\"volume\":{\"volume\":5,\"max\":15,\"mute\":false},\"settings\":{\"picture.mode\":\"standard\"," +
            "\"picture.iris\":\"f2_8\",\"lamp\":\"7\",\"eye\":\"off\",\"settings.temperature\":\"41\"}}")
        p.picture = null
        p.mute = null
        p.current = null
        p.on = false
        p.values["unknown.row"] = "x"
        assertThat(call("GET", "/v1/state").body).isEqualTo("{\"power\":\"standby\",\"volume\":{\"volume\":5,\"max\":15}," +
            "\"settings\":{\"picture.mode\":\"standard\",\"picture.iris\":\"f2_8\",\"lamp\":\"7\",\"eye\":\"off\"," +
            "\"settings.temperature\":\"41\"}}")
        assertThat(call("PUT", "/v1/state", "{}").status).isEqualTo(405)
    }

    /** What is there and was not said has its name in the state: a client must not take its old value for the one of now. */
    @Test fun theStateNamesWhatWasNotSaid() {
        assertThat(call("GET", "/v1/state").body).doesNotContain("unread")
        p.values.remove("lamp")
        p.unread += "lamp"
        val r = call("GET", "/v1/state").body
        assertThat(r).contains("\"unread\":[\"lamp\"]")
        assertThat(r).doesNotContain("\"lamp\":")
        assertThat(call("GET", "/v1/light").body).isEqualTo("{\"id\":\"lamp\",\"kind\":\"slider\",\"min\":1,\"max\":10}")
    }

    /** The app of the projector starts again: it is not in standby, it has not nothing, and its sound is not at 0. */
    @Test fun aProjectorThatDoesNotAnswerIsNotInStandby() {
        p.ready = false
        for (path in listOf("/v1/state", "/v1/status", "/v1/power", "/v1/capabilities")) {
            val r = call("GET", path)
            assertThat(r.status).isEqualTo(503)
            assertThat(r.code()).isEqualTo("not_ready")
        }
    }

    @Test fun settingsLeaveOutActionsAndScreens() {
        p.values["zoom"] = "x"
        p.values["keystone.ak_now"] = "y"
        assertThat(call("GET", "/v1/settings").body).isEqualTo("{\"picture.mode\":\"standard\",\"picture.iris\":\"f2_8\",\"lamp\":\"7\",\"eye\":\"off\",\"settings.temperature\":\"41\"}")
        assertThat(call("GET", "/v1/settings").body).doesNotContain("zoom")
        assertThat(call("GET", "/v1/settings").body).doesNotContain("ak_now")
    }

    // ---------------------------------------------------------------- settings

    @Test fun namedSettings() {
        assertThat(call("GET", "/v1/picture/mode").body)
            .isEqualTo("{\"id\":\"picture.mode\",\"kind\":\"choice\",\"options\":[\"standard\",\"cinema\",\"game\"],\"value\":\"standard\"}")
        assertThat(call("PUT", "/v1/picture/mode", "{\"value\":\"cinema\"}").body).isEqualTo("{\"id\":\"picture.mode\",\"value\":\"cinema\"}")
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f5_5\"}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/light", "{\"value\":3}").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("set picture.mode cinema", "set picture.iris f5_5", "set lamp 3").inOrder()
        assertThat(call("POST", "/v1/iris", "{\"value\":\"f4\"}").status).isEqualTo(405)
    }

    /** The projector takes the command and has another value then: the answer has the one that is there. */
    @Test fun aWriteAnswersWithTheValueThatIsThere() {
        p.outcome = Projector.Outcome.done("cinema")
        assertThat(call("PUT", "/v1/picture/mode", "{\"value\":\"cinema\"}").body)
            .isEqualTo("{\"id\":\"picture.mode\",\"value\":\"cinema\",\"confirmed\":true}")
        assertThat(call("POST", "/v1/picture/mode/game").body)
            .isEqualTo("{\"id\":\"picture.mode\",\"value\":\"cinema\",\"confirmed\":false}")
    }

    @Test fun valuesAreChecked() {
        assertThat(call("PUT", "/v1/picture/mode", "{\"value\":\"vivid\"}").body).contains("standard, cinema, game")
        assertThat(call("PUT", "/v1/picture/mode", "{}").body).contains("missing field value")
        assertThat(call("PUT", "/v1/light", "{\"value\":0}").body).contains("1..10")
        assertThat(call("PUT", "/v1/light", "{\"value\":11}").status).isEqualTo(400)
        assertThat(call("PUT", "/v1/light", "{\"value\":\"x\"}").body).contains("a whole number")
        assertThat(call("PUT", "/v1/light", "{\"value\":\" 10 \"}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/light", "{\"value\":1}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/settings/eye", "{\"value\":true}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/settings/eye", "{\"value\":false}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/settings/eye", "{\"value\":\"on\"}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/settings/eye", "{\"value\":\"yes\"}").body).contains("on, off")
        assertThat(p.calls).containsExactly("set lamp 10", "set lamp 1", "set eye on", "set eye off", "set eye on").inOrder()
    }

    @Test fun onlySettableFeaturesTakeAValue() {
        assertThat(call("PUT", "/v1/settings/keystone.ak_now", "{\"value\":\"on\"}").status).isEqualTo(405)
        assertThat(call("PUT", "/v1/settings/settings.temperature", "{\"value\":\"1\"}").status).isEqualTo(405)
        assertThat(call("GET", "/v1/settings/settings.temperature").body).contains("\"value\":\"41\"")
        assertThat(call("DELETE", "/v1/settings/eye").status).isEqualTo(405)
    }

    @Test fun aMissingFeatureIsNotSupported() {
        p.feats.removeIf { it.id == "picture.iris" }
        val r = call("GET", "/v1/iris")
        assertThat(r.status).isEqualTo(501)
        assertThat(r.code()).isEqualTo("not_supported")
        assertThat(call("GET", "/v1/settings/no.such").status).isEqualTo(501)
    }

    @Test fun outcomes() {
        p.outcome = Projector.Outcome.refused("panel_ultra120_3d")
        val r = call("PUT", "/v1/iris", "{\"value\":\"f4\"}")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.body).isEqualTo("{\"error\":{\"code\":\"refused\",\"message\":\"the projector does not allow this now\"," +
            "\"reason\":\"panel_ultra120_3d\"}}")
        p.outcome = Projector.Outcome.NOT_READY
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f4\"}").status).isEqualTo(503)
        p.outcome = Projector.Outcome.TIMEOUT
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f4\"}").status).isEqualTo(504)
        p.outcome = Projector.Outcome.FAILED
        assertThat(call("PUT", "/v1/iris", "{\"value\":\"f4\"}").code()).isEqualTo("failed")
    }

    // ---------------------------------------------------------------- actions and screens

    @Test fun actions() {
        assertThat(call("POST", "/v1/keystone/auto").body).isEqualTo("{\"id\":\"keystone.ak_now\",\"done\":true}")
        assertThat(call("POST", "/v1/actions/keystone.ak_now").status).isEqualTo(200)
        assertThat(call("POST", "/v1/actions/eye").status).isEqualTo(405)
        assertThat(call("GET", "/v1/keystone/auto").status).isEqualTo(405)
        assertThat(call("POST", "/v1/actions/no.such").status).isEqualTo(501)
        assertThat(p.calls).containsExactly("run keystone.ak_now", "run keystone.ak_now").inOrder()
    }

    @Test fun autofocus() {
        assertThat(call("POST", "/v1/focus/auto").body).isEqualTo("{\"autofocus\":true}")
        assertThat(p.calls).containsExactly("autofocus")
        p.feats.removeIf { it.id == "focus.af_now" }
        assertThat(call("POST", "/v1/focus/auto").status).isEqualTo(501)
        assertThat(p.calls).containsExactly("autofocus")
    }

    @Test fun screens() {
        assertThat(call("POST", "/v1/lens/zoom").body).isEqualTo("{\"screen\":\"zoom\"}")
        assertThat(call("POST", "/v1/lens/zoom", "{\"key\":\"RIGHT\",\"action\":\"down\"}").body)
            .isEqualTo("{\"key\":\"right\",\"action\":\"down\",\"screen\":\"zoom\"}")
        assertThat(call("POST", "/v1/screens/zoom", "{\"key\":\"left\"}").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("open zoom", "open zoom", "key right down", "open zoom", "key left click").inOrder()
    }

    @Test fun aBadKeyOpensNothing() {
        assertThat(call("POST", "/v1/lens/zoom", "{\"key\":\"warp\"}").status).isEqualTo(400)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aScreenThatDoesNotOpenPressesNothing() {
        p.outcome = Projector.Outcome.refused("cannot_open_now")
        assertThat(call("POST", "/v1/lens/zoom", "{\"key\":\"left\"}").status).isEqualTo(409)
        assertThat(p.calls).containsExactly("open zoom")
    }

    @Test fun screensOnlyForScreens() {
        assertThat(call("POST", "/v1/screens/eye").status).isEqualTo(405)
        assertThat(call("POST", "/v1/lens/shift").status).isEqualTo(501)
        assertThat(call("GET", "/v1/lens/zoom").status).isEqualTo(405)
    }

    // ---------------------------------------------------------------- keys

    @Test fun keys() {
        assertThat(call("POST", "/v1/key", "{\"key\":\"ok\"}").body).isEqualTo("{\"key\":\"ok\",\"action\":\"click\"}")
        assertThat(call("POST", "/v1/key", "{\"key\":\"volume_up\",\"action\":\"UP\"}").status).isEqualTo(200)
        assertThat(call("POST", "/v1/key", "{\"key\":\"ok\",\"action\":\"hold\"}").body).contains("click, down, up")
        assertThat(call("POST", "/v1/key", "{\"key\":\"reboot\"}").status).isEqualTo(400)
        assertThat(call("POST", "/v1/key", "{}").status).isEqualTo(400)
        assertThat(call("GET", "/v1/key").status).isEqualTo(405)
        p.keyOk = false
        assertThat(call("POST", "/v1/key", "{\"key\":\"ok\"}").status).isEqualTo(500)
        assertThat(p.calls).containsExactly("key ok click", "key volume_up up", "key ok click").inOrder()
    }

    // ---------------------------------------------------------------- power, picture mute, input, volume

    @Test fun power() {
        assertThat(call("GET", "/v1/power").body).isEqualTo("{\"power\":\"on\"}")
        assertThat(call("PUT", "/v1/power", "{\"power\":\"on\"}").body).isEqualTo("{\"power\":\"on\"}")
        assertThat(p.calls).isEmpty()
        assertThat(call("PUT", "/v1/power", "{\"power\":\"standby\"}").body).isEqualTo("{\"power\":\"standby\"}")
        assertThat(p.calls).containsExactly("standby")
        assertThat(call("PUT", "/v1/power", "{\"power\":\"off\"}").body).contains("on, standby")
        assertThat(call("POST", "/v1/power", "{\"power\":\"on\"}").status).isEqualTo(405)
        p.on = false
        assertThat(call("GET", "/v1/power").body).isEqualTo("{\"power\":\"standby\"}")
    }

    @Test fun pictureMute() {
        assertThat(call("GET", "/v1/picture/mute").body).isEqualTo("{\"mute\":false}")
        assertThat(call("PUT", "/v1/picture/mute", "{\"mute\":false}").status).isEqualTo(200)
        assertThat(p.calls).isEmpty()                                      // already so: nothing sent
        assertThat(call("PUT", "/v1/picture/mute", "{\"mute\":true}").body).isEqualTo("{\"mute\":true}")
        p.picture = true
        assertThat(call("PUT", "/v1/picture/mute", "{\"mute\":false}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/picture/mute", "{\"mute\":\"yes\"}").status).isEqualTo(400)
        assertThat(call("POST", "/v1/picture/mute", "{\"mute\":true}").status).isEqualTo(405)
        assertThat(p.calls).containsExactly("picture off true", "picture off false").inOrder()
        p.picture = null
        assertThat(call("GET", "/v1/picture/mute").status).isEqualTo(501)
    }

    @Test fun input() {
        assertThat(call("GET", "/v1/input").body).isEqualTo("{\"input\":\"home\",\"inputs\":[\"home\",\"hdmi1\",\"hdmi2\"]}")
        assertThat(call("PUT", "/v1/input", "{\"input\":\"hdmi2\"}").body).isEqualTo("{\"input\":\"hdmi2\"}")
        assertThat(call("PUT", "/v1/input", "{\"input\":\"hdmi3\"}").body).contains("home, hdmi1, hdmi2")
        assertThat(call("POST", "/v1/input", "{\"input\":\"hdmi1\"}").status).isEqualTo(405)
        assertThat(p.calls).containsExactly("input hdmi2")
    }

    @Test fun volume() {
        assertThat(call("GET", "/v1/volume").body).isEqualTo("{\"volume\":5,\"max\":15,\"mute\":false}")
        assertThat(call("PUT", "/v1/volume", "{\"volume\":9}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/volume", "{\"volume\":16}").body).contains("0..15")
        assertThat(call("PUT", "/v1/volume", "{\"volume\":-1}").status).isEqualTo(400)
        assertThat(call("PUT", "/v1/volume", "{\"step\":-2}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/volume", "{\"step\":40}").status).isEqualTo(200)      // held at the top
        assertThat(call("PUT", "/v1/volume", "{\"step\":-40}").status).isEqualTo(200)     // held at 0
        assertThat(call("PUT", "/v1/volume", "{\"volume\":0}").status).isEqualTo(200)
        assertThat(call("PUT", "/v1/volume", "{\"volume\":15}").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("volume 9", "volume 3", "volume 15", "volume 0", "volume 0", "volume 15").inOrder()
    }

    /** A step up from a level that nobody could read used to turn the sound off. */
    @Test fun aVolumeThatIsNotKnownIsNotZero() {
        p.vol = intArrayOf(0, 0)
        assertThat(call("GET", "/v1/volume").body).isEqualTo("{\"mute\":false}")
        for (body in listOf("{\"step\":1}", "{\"volume\":3}")) assertThat(call("PUT", "/v1/volume", body).code()).isEqualTo("not_ready")
        assertThat(call("POST", "/v1/volume/up").status).isEqualTo(503)
        assertThat(p.calls).isEmpty()
        assertThat(call("PUT", "/v1/volume", "{\"mute\":true}").status).isEqualTo(200)
        assertThat(call("GET", "/v1/capabilities").body).doesNotContain("volume/0")
    }

    @Test fun volumeMute() {
        assertThat(call("PUT", "/v1/volume", "{\"mute\":false}").status).isEqualTo(200)
        assertThat(p.calls).isEmpty()
        assertThat(call("PUT", "/v1/volume", "{\"mute\":true}").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("key mute click")
        p.mute = null
        assertThat(call("PUT", "/v1/volume", "{\"mute\":true}").status).isEqualTo(503)
        p.mute = false
        p.keyOk = false
        assertThat(call("PUT", "/v1/volume", "{\"mute\":true}").status).isEqualTo(500)
    }

    @Test fun volumeAsks() {
        assertThat(call("PUT", "/v1/volume", "{}").body).contains("send volume, step or mute")
        assertThat(call("POST", "/v1/volume", "{\"volume\":1}").status).isEqualTo(405)
        p.volumeOk = false
        assertThat(call("PUT", "/v1/volume", "{\"volume\":1}").status).isEqualTo(500)
    }
}
