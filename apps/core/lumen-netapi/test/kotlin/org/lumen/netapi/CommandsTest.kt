// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.lumen.control.Projector

/**
 * The one-call commands for home theater controllers: a POST with no body and the value in
 * the path, the lens steps of one motor, the link token a controller without headers sends in the address, and the
 * capabilities' list of every command of this unit.
 */
class CommandsTest {
    private val store = object : Pairing.Store {
        val m = HashMap<String, String>()
        override fun get(key: String): String? = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }
    private val pairing = Pairing(store, SecureRandom(), { 0L })
    private val p = FakeProjector()
    private val router = Router(p, pairing, { null }, 60_000)            // an answer waits for the end of a move as long as only a hang takes
    private lateinit var token: String

    @BeforeEach fun pair() {
        token = pairing.pair(pairing.pin(), "test").token
    }

    private fun call(method: String, target: String, auth: String? = token, body: String = "", r: Router = router): Http.Response {
        val h = linkedMapOf<String, String>()
        if (auth != null) h["authorization"] = "Bearer $auth"
        if (body.isNotEmpty()) h["content-type"] = "application/json"
        return r.handle(Http.Request(method, target, h, body))
    }

    private fun post(target: String, auth: String? = token) = call("POST", target, auth)

    private fun Http.Response.code(): String = Regex("\"code\":\"([a-z_]+)\"").find(body)!!.groupValues[1]
    private fun Http.Response.reason(): String = Regex("\"reason\":\"([a-z_]+)\"").find(body)!!.groupValues[1]

    // ------------------------------------------------------------------ the query

    @Test fun theRequestKeepsItsQueryDecoded() {
        val r = Http.Request("POST", "/v1/focus/near?steps=3&token=a%2Bb&x&steps=9&name=two+words", linkedMapOf(), "")
        assertThat(r.path).isEqualTo("/v1/focus/near")
        assertThat(r.query).containsExactly("steps", "3", "token", "a+b", "x", "", "name", "two words").inOrder()
        assertThat(r.param("steps")).isEqualTo("3")
        assertThat(r.param("none")).isNull()
        assertThat(Http.Request("GET", "/v1/state", linkedMapOf(), "").query).isEmpty()
        assertThat(Http.Request("GET", "/v1/state?", linkedMapOf(), "").query).isEmpty()
        assertThat(Http.Request("GET", "/v1/state?bad=%zz&ok=1", linkedMapOf(), "").query).containsExactly("ok", "1")
    }

    @Test fun queryEdges() {
        assertThat(Http.Request("GET", "?a=1", linkedMapOf(), "").path).isEqualTo("")
        assertThat(Http.Request("GET", "?a=1", linkedMapOf(), "").query).containsExactly("a", "1")
        assertThat(Http.query("=v&a=1&&b")).containsExactly("", "v", "a", "1", "b", "").inOrder()
        assertThat(Pairing.name("x".repeat(40))).hasLength(40)
        assertThat(Pairing.name("x".repeat(41))).hasLength(40)
    }

    @Test fun theInterfaceDefaultsStepNothing() {
        val plain = FakeProjector().apply { stock = true }
        assertThat(plain.lensMotors()).isEmpty()
        assertThat(plain.lensStep(Projector.FOCUS, "near", 1)).isSameInstanceAs(Projector.Outcome.FAILED)
        assertThat(plain.hasCorners()).isFalse()
        assertThat(plain.corners()).isNull()
        assertThat(plain.cornerStep("top_left", "up", 1)).isSameInstanceAs(Projector.Outcome.FAILED)
    }

    @Test fun theServerReadsTheQueryFromTheRequestLine() {
        val raw = "POST /v1/lens/zoom/bigger?steps=2&token=abc HTTP/1.1\r\nHost: p\r\n\r\n"
        val r = Http.read(raw.byteInputStream())!!
        assertThat(r.path).isEqualTo("/v1/lens/zoom/bigger")
        assertThat(r.query).containsExactly("steps", "2", "token", "abc").inOrder()
    }

    // ------------------------------------------------------------------ the link token

    @Test fun aLinkTokenIsTakenInTheAddress() {
        store.m[Pairing.KEY_PIN] = "123456"
        val r = call("POST", "/v1/pair", null, "{\"pin\":\"123456\",\"client\":\"HTWebRemote\",\"link\":true}")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).contains("\"link\":true")
        val link = Regex("\"token\":\"([^\"]+)\"").find(r.body)!!.groupValues[1]
        assertThat(p.calls).contains("notice paired_link HTWebRemote")
        assertThat(post("/v1/power/standby?token=$link", null).status).isEqualTo(200)
        assertThat(call("GET", "/v1/state?token=$link", null).status).isEqualTo(200)
        assertThat(post("/v1/power/standby", link).status).isEqualTo(200)                // the header takes it too
        assertThat(call("DELETE", "/v1/pair?token=$link", null).status).isEqualTo(200)  // and forgets it
        assertThat(post("/v1/power/standby?token=$link", null).status).isEqualTo(401)
    }

    @Test fun aHeaderTokenIsNeverTakenInTheAddress() {
        assertThat(post("/v1/power/standby?token=$token", null).status).isEqualTo(401)
        assertThat(call("DELETE", "/v1/pair?token=$token", null).status).isEqualTo(401)
        assertThat(post("/v1/power/standby?token=nonsense", null).status).isEqualTo(401)
        assertThat(post("/v1/power/standby?token=", null).status).isEqualTo(401)
        assertThat(p.calls).isEmpty()
        assertThat(pairing.client(token)).isEqualTo("test")                              // still paired
    }

    @Test fun aWrongHeaderIsNotRescuedByTheAddress() {
        store.m[Pairing.KEY_PIN] = "123456"
        val link = pairing.pair("123456", "remote", true).token
        assertThat(post("/v1/power/standby?token=$link", "wrong").status).isEqualTo(401)
    }

    @Test fun pairingWithoutLinkGivesAHeaderToken() {
        store.m[Pairing.KEY_PIN] = "123456"
        val r = call("POST", "/v1/pair", null, "{\"pin\":\"123456\",\"client\":\"HA\",\"link\":false}")
        assertThat(r.body).doesNotContain("link")
        assertThat(p.calls).contains("notice paired HA")
        val t = Regex("\"token\":\"([^\"]+)\"").find(r.body)!!.groupValues[1]
        assertThat(pairing.linkClient(t)).isNull()
        assertThat(pairing.client(t)).isEqualTo("HA")
        store.m[Pairing.KEY_PIN] = "123456"
        assertThat(call("POST", "/v1/pair", null, "{\"pin\":\"123456\",\"link\":\"yes\"}").status).isEqualTo(400)
    }

    @Test fun clientsPairedBeforeLinkTokensStillCount() {
        store.m[Pairing.KEY_CLIENTS] = Pairing.hash("old") + "\tOld client\t5"
        assertThat(pairing.client("old")).isEqualTo("Old client")
        assertThat(pairing.linkClient("old")).isNull()
        store.m[Pairing.KEY_CLIENTS] = Pairing.hash("new") + "\tNew\t5\tlink"
        assertThat(pairing.linkClient("new")).isEqualTo("New")
        store.m[Pairing.KEY_CLIENTS] = Pairing.hash("odd") + "\tOdd\t5\tsomething"
        assertThat(pairing.client("odd")).isEqualTo("Odd")
        assertThat(pairing.linkClient("odd")).isNull()
        assertThat(pairing.linkClient(null)).isNull()
        assertThat(pairing.linkClient("")).isNull()
    }

    // ------------------------------------------------------------------ power, picture, input, volume

    @Test fun powerByPath() {
        assertThat(post("/v1/power/on").body).isEqualTo("{\"power\":\"on\"}")
        assertThat(p.calls).isEmpty()
        assertThat(post("/v1/power/standby").body).isEqualTo("{\"power\":\"standby\"}")
        assertThat(p.calls).containsExactly("standby")
        val r = post("/v1/power/off")
        assertThat(r.status).isEqualTo(404)
        assertThat(r.body).contains("on, standby")
    }

    @Test fun pictureMuteByPath() {
        assertThat(post("/v1/picture/mute/on").body).isEqualTo("{\"mute\":true}")
        assertThat(p.calls).containsExactly("picture off true")
        p.picture = true
        assertThat(post("/v1/picture/mute/off").body).isEqualTo("{\"mute\":false}")
        assertThat(p.calls).containsExactly("picture off true", "picture off false").inOrder()
        assertThat(post("/v1/picture/mute/maybe").status).isEqualTo(404)
        p.picture = null
        assertThat(post("/v1/picture/mute/on").status).isEqualTo(501)
    }

    @Test fun inputByPath() {
        assertThat(post("/v1/input/hdmi2").body).isEqualTo("{\"input\":\"hdmi2\"}")
        assertThat(p.calls).containsExactly("input hdmi2")
        val r = post("/v1/input/hdmi9")
        assertThat(r.status).isEqualTo(404)
        assertThat(r.body).contains("home, hdmi1, hdmi2")
    }

    @Test fun anInputBehindTheChildLockIsNotDone() {
        p.outcome = Projector.Outcome.refused("child_lock")
        val r = post("/v1/input/hdmi2")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.body).contains("\"reason\":\"child_lock\"")
    }

    @Test fun volumeByPath() {
        assertThat(post("/v1/volume/up").status).isEqualTo(200)
        assertThat(post("/v1/volume/down").status).isEqualTo(200)
        assertThat(post("/v1/volume/9").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("volume 6", "volume 4", "volume 9").inOrder()
        assertThat(post("/v1/volume/mute").status).isEqualTo(200)
        assertThat(p.calls.last()).isEqualTo("key mute click")
        p.mute = true
        assertThat(post("/v1/volume/unmute").status).isEqualTo(200)
        assertThat(p.calls.last()).isEqualTo("key mute click")
        assertThat(p.calls).hasSize(5)
        assertThat(post("/v1/volume/16").status).isEqualTo(400)
        assertThat(post("/v1/volume/loud").status).isEqualTo(404)
        assertThat(p.calls).hasSize(5)
    }

    // ------------------------------------------------------------------ settings by path

    @Test fun pictureModeNextAndPreviousGoRound() {
        p.values["picture.mode"] = "game"
        assertThat(post("/v1/picture/mode/next").body).isEqualTo("{\"id\":\"picture.mode\",\"value\":\"standard\"}")
        p.values["picture.mode"] = "standard"
        assertThat(post("/v1/picture/mode/previous").body).contains("\"value\":\"game\"")
        assertThat(post("/v1/picture/mode/next").body).contains("\"value\":\"cinema\"")
        assertThat(post("/v1/picture/mode/cinema").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("set picture.mode standard", "set picture.mode game", "set picture.mode cinema",
            "set picture.mode cinema").inOrder()
        val r = post("/v1/picture/mode/vivid")
        assertThat(r.status).isEqualTo(404)
        assertThat(r.body).contains("next, previous, standard, cinema, game")
        p.values.remove("picture.mode")
        assertThat(post("/v1/picture/mode/next").status).isEqualTo(503)
        assertThat(p.calls).hasSize(4)
    }

    @Test fun irisByPath() {
        assertThat(post("/v1/iris/f4").body).isEqualTo("{\"id\":\"picture.iris\",\"value\":\"f4\"}")
        assertThat(post("/v1/iris/next").body).contains("\"value\":\"f4\"")       // from f2_8
        assertThat(p.calls).containsExactly("set picture.iris f4", "set picture.iris f4").inOrder()
    }

    @Test fun lightStepsHoldAtTheEnds() {
        assertThat(post("/v1/light/up").body).isEqualTo("{\"id\":\"lamp\",\"value\":\"8\"}")
        assertThat(post("/v1/light/down").body).contains("\"value\":\"6\"")
        assertThat(post("/v1/light/3").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("set lamp 8", "set lamp 6", "set lamp 3").inOrder()
        p.values["lamp"] = "10"
        assertThat(post("/v1/light/up").body).isEqualTo("{\"id\":\"lamp\",\"value\":\"10\"}")
        p.values["lamp"] = "1"
        assertThat(post("/v1/light/down").body).contains("\"value\":\"1\"")
        assertThat(p.calls).hasSize(3)                                                  // nothing written at an end
        assertThat(post("/v1/light/11").status).isEqualTo(400)
        assertThat(post("/v1/light/0").status).isEqualTo(400)
        assertThat(post("/v1/light/bright").status).isEqualTo(404)
        p.values["lamp"] = "x"
        assertThat(post("/v1/light/up").status).isEqualTo(503)
        assertThat(p.calls).hasSize(3)
    }

    @Test fun aSettingTheUnitLacksIsNotSupported() {
        p.feats.removeIf { it.id == "picture.iris" }
        assertThat(post("/v1/iris/f4").status).isEqualTo(501)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aRefusedWriteIsA409() {
        p.outcome = Projector.Outcome.refused("game_mode")
        val r = post("/v1/picture/mode/cinema")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.reason()).isEqualTo("game_mode")
    }

    // ------------------------------------------------------------------ lens steps

    @Test fun aLensStepMovesOneMotorWithNoScreen() {
        p.motors = setOf(Projector.FOCUS, Projector.ZOOM, Projector.SHIFT)
        assertThat(post("/v1/focus/near").body).isEqualTo("{\"motor\":\"focus\",\"direction\":\"near\",\"steps\":1,\"done\":true}")
        assertThat(post("/v1/focus/far?steps=3").status).isEqualTo(200)
        assertThat(post("/v1/lens/zoom/bigger?steps=10").status).isEqualTo(200)
        assertThat(post("/v1/lens/zoom/smaller").status).isEqualTo(200)
        for (d in listOf("up", "down", "left", "right")) assertThat(post("/v1/lens/shift/$d").status).isEqualTo(200)
        assertThat(call("POST", "/v1/focus/near", body = "{\"steps\":2}").status).isEqualTo(200)
        assertThat(post("/v1/focus/far?steps=1").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("step focus near 1", "step focus far 3", "step zoom bigger 10",
            "step zoom smaller 1", "step shift up 1", "step shift down 1", "step shift left 1", "step shift right 1",
            "step focus near 2", "step focus far 1").inOrder()
        assertThat(router.endpoints()).containsAtLeast("focus/near", "lens/zoom/smaller", "lens/shift/right")
        p.motors = setOf(Projector.ZOOM)
        assertThat(router.endpoints()).containsNoneOf("focus/near", "focus/far", "lens/shift/up")
        assertThat(router.endpoints()).contains("lens/zoom/bigger")
    }

    @Test fun aSmallStepOfTheShiftIsACommandOfItsOwn() {
        p.motors = setOf(Projector.SHIFT, Projector.SHIFT_FINE)
        assertThat(post("/v1/lens/shift/fine/up").body).isEqualTo("{\"motor\":\"shift_fine\",\"direction\":\"up\",\"steps\":1,\"done\":true}")
        for (d in listOf("down", "left", "right")) assertThat(post("/v1/lens/shift/fine/$d?steps=2").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("step shift_fine up 1", "step shift_fine down 2", "step shift_fine left 2", "step shift_fine right 2").inOrder()
        p.motors = setOf(Projector.SHIFT)
        assertThat(post("/v1/lens/shift/fine/up").status).isEqualTo(501)
        assertThat(router.commands()).doesNotContain("lens/shift/fine/up")
        assertThat(p.calls).hasSize(4)
    }

    // ------------------------------------------------------------------ the four corners

    @Test fun theCornersAreReadInPixelsOfThePanel() {
        p.keystone = FakeProjector.corners()
        assertThat(call("GET", "/v1/keystone/corners").body).isEqualTo("{\"width\":3840,\"height\":2160,\"corners\":{\"top_left\":{\"x\":24,\"y\":5}," +
            "\"top_right\":{\"x\":3839,\"y\":0},\"bottom_right\":{\"x\":3839,\"y\":2159},\"bottom_left\":{\"x\":0,\"y\":2159}}}")
        p.cornersReadable = false
        val r = call("GET", "/v1/keystone/corners")
        assertThat(r.status).isEqualTo(503)
        assertThat(r.code()).isEqualTo("not_ready")
        p.keystone = null
        assertThat(call("GET", "/v1/keystone/corners").status).isEqualTo(501)
    }

    @Test fun aCornerGoesSoManyPixelsOneWay() {
        p.keystone = FakeProjector.corners()
        assertThat(post("/v1/keystone/corner/top_left_up").body).isEqualTo("{\"corner\":\"top_left\",\"direction\":\"up\",\"steps\":1,\"done\":true}")
        assertThat(post("/v1/keystone/corner/bottom_right_left?steps=100").status).isEqualTo(200)
        assertThat(call("POST", "/v1/keystone/corner/top_right_right", body = "{\"steps\":7}").status).isEqualTo(200)
        assertThat(p.calls).containsExactly("corner top_left up 1", "corner bottom_right left 100", "corner top_right right 7").inOrder()
        for (bad in listOf("0", "101", "-1", "many")) assertThat(post("/v1/keystone/corner/top_left_up?steps=$bad").status).isEqualTo(400)
        for (word in listOf("top_left", "up", "middle_up", "top_left_in", "top_left/up")) assertThat(post("/v1/keystone/corner/$word").status).isEqualTo(404)
        assertThat(p.calls).hasSize(3)
        assertThat(router.endpoints()).contains("keystone/corners")
        assertThat(router.commands().filter { it.startsWith("keystone/corner/") }).hasSize(16)
        p.keystone = null
        assertThat(post("/v1/keystone/corner/top_left_up").status).isEqualTo(501)
        assertThat(router.endpoints()).doesNotContain("keystone/corners")
        assertThat(router.commands().filter { it.startsWith("keystone/corner") }).isEmpty()
        assertThat(p.calls).hasSize(3)
    }

    @Test fun aCornerStaysWhileSomebodyElseHasThePicture() {
        p.keystone = FakeProjector.corners()
        for (why in listOf("screen_open", "eye_protection")) {
            p.busy = why
            val r = post("/v1/keystone/corner/top_left_up")
            assertThat(r.status).isEqualTo(409)
            assertThat(r.reason()).isEqualTo(why)
        }
        assertThat(p.calls).isEmpty()
        p.busy = null
        p.step = { _, _, _ -> Projector.Outcome.refused("at_end") }
        assertThat(post("/v1/keystone/corner/top_left_up").reason()).isEqualTo("at_end")
    }

    /** The corners and the lens are one picture: the second move waits for the first. */
    @Test fun aCornerAndTheLensDoNotMoveTogether() {
        p.keystone = FakeProjector.corners()
        p.motors = setOf(Projector.SHIFT)
        val release = CountDownLatch(1)
        p.step = { _, _, _ -> release.await(60, TimeUnit.SECONDS); Projector.Outcome.DONE }
        val slow = Router(p, pairing, { null }, 50)
        val r = call("POST", "/v1/keystone/corner/top_left_up?steps=4", r = slow)
        assertThat(r.status).isEqualTo(202)
        assertThat(r.body).isEqualTo("{\"corner\":\"top_left\",\"direction\":\"up\",\"steps\":4,\"moving\":true}")
        assertThat(call("POST", "/v1/lens/shift/up", r = slow).reason()).isEqualTo("lens_moving")
        assertThat(call("POST", "/v1/keystone/corner/top_left_up", r = slow).reason()).isEqualTo("lens_moving")
        release.countDown()
    }

    @Test fun aRecallOfSlotZeroIsKeptAsTheLastRecall() {
        p.motors = setOf(Projector.FOCUS)
        p.feats.add(Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0))
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(0, "Wall")), 0, false)
        assertThat(post("/v1/lens/memory/0/recall").status).isEqualTo(200)
        assertThat(call("GET", "/v1/lens/memory").body).endsWith("\"recall\":{\"slot\":0,\"state\":\"done\"}}")
        assertThat(post("/v1/focus/far").status).isEqualTo(200)
        assertThat(call("GET", "/v1/lens/memory").body).endsWith("\"recall\":{\"slot\":0,\"state\":\"done\"}}")
    }

    @Test fun stepsOutsideTheirRangeAreRefusedBeforeAnythingMoves() {
        p.motors = setOf(Projector.FOCUS)
        for (s in listOf("0", "11", "-1", "many", "")) assertThat(post("/v1/focus/near?steps=$s").status).isEqualTo(400)
        assertThat(call("POST", "/v1/focus/near", body = "{\"steps\":0}").status).isEqualTo(400)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aMotorTheUnitLacksIsNotSupported() {
        p.motors = setOf(Projector.FOCUS)
        assertThat(post("/v1/lens/zoom/bigger").status).isEqualTo(501)
        assertThat(post("/v1/lens/shift/up").status).isEqualTo(501)
        p.stock = true
        assertThat(post("/v1/focus/near").status).isEqualTo(501)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aStepAtTheEndOrRefusedIsA409() {
        p.motors = setOf(Projector.ZOOM)
        p.step = { _, _, _ -> Projector.Outcome.refused("at_end") }
        val r = post("/v1/lens/zoom/bigger")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.reason()).isEqualTo("at_end")
        p.step = { _, _, _ -> Projector.Outcome.FAILED }
        assertThat(post("/v1/lens/zoom/bigger").status).isEqualTo(500)
        p.step = { _, _, _ -> throw IllegalStateException("hal") }
        assertThat(post("/v1/lens/zoom/bigger").status).isEqualTo(500)
    }

    @Test fun aStepWaitsForAScreenThatHoldsTheMotors() {
        p.motors = setOf(Projector.FOCUS)
        p.busy = "screen_open"
        val r = post("/v1/focus/far")
        assertThat(r.status).isEqualTo(409)
        assertThat(r.reason()).isEqualTo("screen_open")
        assertThat(p.calls).isEmpty()
    }

    /** No lens of [r] moves any more. */
    private fun rests(r: Router) {
        for (i in 0 until 3_000) {
            if (call("GET", "/v1/lens/memory", r = r).body.contains("\"moving\":false")) return
            Thread.sleep(20)
        }
        throw AssertionError("the lens still moves")
    }

    @Test fun oneLensMoveAtATimeAndA202WhileItStillMoves() {
        p.motors = setOf(Projector.FOCUS, Projector.ZOOM)
        p.feats.add(Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0))
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa")), 1, false)
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        p.step = { _, _, _ -> started.countDown(); release.await(60, TimeUnit.SECONDS); Projector.Outcome.DONE }
        val slow = Router(p, pairing, { null }, 50)
        val r = call("POST", "/v1/focus/near?steps=4", r = slow)
        assertThat(r.status).isEqualTo(202)
        assertThat(r.body).isEqualTo("{\"motor\":\"focus\",\"direction\":\"near\",\"steps\":4,\"moving\":true}")
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue()
        val busy = call("POST", "/v1/lens/zoom/smaller", r = slow)
        assertThat(busy.status).isEqualTo(409)
        assertThat(busy.reason()).isEqualTo("lens_moving")
        assertThat(call("POST", "/v1/lens/memory/1/recall", r = slow).reason()).isEqualTo("lens_moving")
        val list = call("GET", "/v1/lens/memory", r = slow).body
        assertThat(list).contains("\"moving\":true")
        assertThat(list).doesNotContain("recall")                                        // a step is no recall
        release.countDown()
        rests(slow)
        assertThat(call("POST", "/v1/lens/zoom/smaller", r = slow).status).isAnyOf(200, 202)       // not refused: a busy computer needs its 50 ms
        rests(slow)
        assertThat(p.calls).containsExactly("step focus near 4", "step zoom smaller 1").inOrder()
    }

    @Test fun theLastRecallStaysAfterAStep() {
        p.motors = setOf(Projector.FOCUS)
        p.feats.add(Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0))
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Sofa")), 1, false)
        assertThat(post("/v1/lens/memory/1/recall").status).isEqualTo(200)
        assertThat(post("/v1/focus/near").status).isEqualTo(200)
        assertThat(call("GET", "/v1/lens/memory").body).endsWith("\"recall\":{\"slot\":1,\"state\":\"done\"}}")
    }

    // ------------------------------------------------------------------ capabilities

    @Test fun capabilitiesListEveryCommandOfThisUnit() {
        p.motors = setOf(Projector.FOCUS, Projector.ZOOM)
        p.vol = intArrayOf(3, 1)
        val body = call("GET", "/v1/capabilities").body
        val commands = Regex("\"commands\":\\[([^\\]]*)\\]").find(body)!!.groupValues[1].split(",").map { it.trim('"') }
        assertThat(commands).containsExactly("power/on", "power/standby", "picture/mute/on", "picture/mute/off",
            "input/home", "input/hdmi1", "input/hdmi2", "volume/up", "volume/down", "volume/mute", "volume/unmute",
            "volume/0", "volume/1", "volume/2", "volume/3",
            "picture/mode/next", "picture/mode/previous", "picture/mode/standard", "picture/mode/cinema", "picture/mode/game",
            "iris/next", "iris/previous", "iris/f2_8", "iris/f4", "iris/f5_5",
            "light/up", "light/down", "light/1", "light/2", "light/3", "light/4", "light/5", "light/6", "light/7", "light/8",
            "light/9", "light/10", "focus/auto", "keystone/auto", "focus/near", "focus/far", "lens/zoom/bigger",
            "lens/zoom/smaller").inOrder()
        assertThat(body).contains("\"motors\":[\"focus\",\"zoom\"]")
        assertThat(body).contains("\"focus/near\",\"focus/far\",\"lens/zoom/bigger\",\"lens/zoom/smaller\"")
        assertThat(body).doesNotContain("lens/shift/up")
    }

    @Test fun capabilitiesOfAPlainUnit() {
        p.stock = true
        p.picture = null
        p.feats.clear()
        p.vol = intArrayOf(0, 0)
        val body = call("GET", "/v1/capabilities").body
        assertThat(body).contains("\"commands\":[\"power/on\",\"power/standby\",\"input/home\",\"input/hdmi1\",\"input/hdmi2\",\"volume/up\",\"volume/down\",\"volume/mute\",\"volume/unmute\"]")
        assertThat(body).contains("\"motors\":[]")
    }

    /** The reader goes down with each bracket, and any host of the LAN may send some thousands of them. */
    @Test fun aBodyThatIsNestedTooDeepIsRefused() {
        p.motors = setOf(Projector.FOCUS)
        val field = "{\"steps\":1,\"x\":"
        for (deep in listOf("[".repeat(4000), "[".repeat(2000) + "]".repeat(2000), "$field${"[".repeat(1900)}${"]".repeat(1900)}}", "{\"a\":".repeat(600) + "1" + "}".repeat(600))) {
            val r = call("POST", "/v1/focus/near", body = deep)
            assertThat(r.status).isEqualTo(400)
            assertThat(r.body).isEqualTo("{\"error\":{\"code\":\"bad_request\",\"message\":\"the body is not JSON\"}}")
        }
        assertThat(p.calls).isEmpty()
        assertThat(call("POST", "/v1/focus/near", body = "$field${"[1],".repeat(500).let { "[${it}1]" }}}").status).isEqualTo(200)
    }

    @Test fun everyCommandOfTheListIsTaken() {
        p.motors = setOf(Projector.FOCUS, Projector.ZOOM, Projector.SHIFT, Projector.SHIFT_FINE)
        p.keystone = FakeProjector.corners()
        p.feats.add(Projector.Feature("zoom.memory", Projector.SCREEN, emptyList(), 0, 0))
        p.lens = Projector.LensMemory(listOf(Projector.LensSlot(2, "Wide")), 2, false)
        val r = Router(p, pairing)
        val commands = (Http.parse(call("GET", "/v1/capabilities", r = r).body) as Map<*, *>)["commands"] as List<*>
        assertWithMessage("what has a place for a number stands behind all that a button can send as it is").that(commands.last()).isEqualTo("lens/memory/{id}/recall")
        for (c in commands) {
            val res = call("POST", "/v1/" + c.toString().replace("{id}", "2"), r = r)
            assertThat(res.status).isEqualTo(200)
        }
    }
}
