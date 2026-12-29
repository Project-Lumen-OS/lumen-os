// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import org.junit.jupiter.api.Test
import org.lumen.control.Projector
import org.lumen.core.ControlCap
import org.lumen.core.CoreCalls
import org.lumen.moduleapi.CoreProtocol
import org.lumen.moduleapi.CorePort

/**
 * The network API in its own app (netapi of lumen-modules) answers exactly as it did inside the projector app: every
 * operation of the router through CoreProjector -> Lumen Core (CoreCalls with its capability control, the projector
 * app's side) -> the same menu engine gives the same status, the same body and the same calls on the projector as the
 * router on the engine itself. The port keeps only what a Bundle carries across the provider (lumen-core Bundles).
 */
class ThroughCoreTest {
    private class Side(val p: FakeProjector, projector: (FakeProjector) -> Projector) {
        private val store = object : Pairing.Store {
            val m = HashMap<String, String>()
            override fun get(key: String): String? = m[key]
            override fun put(key: String, value: String) { m[key] = value }
        }
        private val pairing = Pairing(store.apply { m[Pairing.KEY_ID] = "00112233445566778899aabbccddeeff" }, SecureRandom(), { 0L })
        val router = Router(projector(p), pairing) { null }
        val token: String = pairing.pair(pairing.pin(), "test").token

        fun call(method: String, path: String, body: String?): Http.Response {
            val h = linkedMapOf("authorization" to "Bearer $token")
            if (body != null) h["content-type"] = "application/json"
            return router.handle(Http.Request(method, path, h, body ?: ""))
        }
    }

    /** What a Bundle carries (lumen-core Bundles.toMap / fromMap): anything else is dropped on the way. */
    private fun bundled(m: Map<String, Any?>): MutableMap<String, Any> {
        val out = HashMap<String, Any>()
        for ((k, v) in m) {
            if (v is String || v is Boolean || v is Int || v is Long || v is Array<*> && v.isArrayOf<String>() || v is IntArray) {
                out[k] = v!!
            }
        }
        return out
    }

    private fun fake() = FakeProjector().apply {
        lens = Projector.LensMemory(listOf(Projector.LensSlot(1, "Scope"), Projector.LensSlot(3, "Flat")), 3, false)
        motors = linkedSetOf(Projector.FOCUS, Projector.ZOOM, Projector.SHIFT, Projector.SHIFT_FINE)
        keystone = FakeProjector.corners()
    }

    private fun throughCore(p: FakeProjector): Projector {
        val signal = object : CoreCalls.Capability {          // lumen-core ReadingCaps.Signal: the reader's answer
            override fun verbs() = arrayOf(CoreProjector.SIGNAL_INFO)
            override fun call(verb: String, args: Map<String, Any>, client: Any): Map<String, Any>? =
                if (verb == CoreProjector.SIGNAL_INFO) p.sig?.let { HashMap(it) } else null
        }
        val caps = linkedMapOf(CoreProtocol.CAP_CONTROL to ControlCap { p }, CoreProtocol.CAP_SIGNAL to signal)
        val core = CoreCalls({ p }, { "" }, { 0L }, caps)
        val app = CoreCalls.Caller(false, true, "netapi", 10123, Projector.MODULE)
        val port = CorePort { op, args -> bundled(core.call(app, op, bundled(args))) }
        return CoreProjector(port)
    }

    private val requests = listOf(
        "GET /v1/info" to null, "GET /v1/capabilities" to null, "GET /v1/state" to null, "GET /v1/power" to null,
        "GET /v1/status" to null, "GET /v1/signal" to null,
        "PUT /v1/power" to "{\"power\":\"standby\"}", "POST /v1/power/standby" to null, "GET /v1/input" to null,
        "PUT /v1/input" to "{\"input\":\"hdmi2\"}", "POST /v1/input/home" to null, "GET /v1/volume" to null,
        "PUT /v1/volume" to "{\"level\":7}", "POST /v1/volume/up" to null, "POST /v1/volume/mute" to null,
        "POST /v1/key" to "{\"key\":\"ok\"}", "POST /v1/key" to "{\"key\":\"left\",\"action\":\"down\"}",
        "GET /v1/settings" to null, "GET /v1/settings/picture.mode" to null,
        "PUT /v1/settings/picture.mode" to "{\"value\":\"cinema\"}", "GET /v1/picture/mute" to null,
        "PUT /v1/picture/mute" to "{\"mute\":true}", "POST /v1/picture/mute/off" to null, "POST /v1/focus/auto" to null,
        "GET /v1/picture/mode" to null, "PUT /v1/picture/mode" to "{\"mode\":\"game\"}", "POST /v1/picture/mode/cinema" to null,
        "GET /v1/iris" to null, "PUT /v1/iris" to "{\"iris\":\"f4\"}", "POST /v1/iris/f5_5" to null, "GET /v1/light" to null,
        "PUT /v1/light" to "{\"light\":5}", "POST /v1/light/9" to null, "POST /v1/keystone/auto" to null,
        "POST /v1/focus/manual" to null, "POST /v1/lens/zoom" to "{\"key\":\"right\"}", "POST /v1/lens/shift" to null,
        "POST /v1/keystone/manual" to null, "GET /v1/lens/memory" to null, "POST /v1/lens/memory/1/recall" to null,
        "POST /v1/lens/memory/7/recall" to null, "POST /v1/focus/near" to "{\"steps\":3}", "POST /v1/focus/far" to null,
        "POST /v1/lens/zoom/bigger" to null, "POST /v1/lens/zoom/smaller" to null, "POST /v1/lens/shift/up" to null,
        "POST /v1/lens/shift/down" to null, "POST /v1/lens/shift/left" to null, "POST /v1/lens/shift/right" to null,
        "POST /v1/lens/shift/fine/left" to "{\"steps\":2}", "GET /v1/keystone/corners" to null,
        "POST /v1/keystone/corner/bottom_left_right" to "{\"steps\":12}", "POST /v1/keystone/corner/middle_up" to null,
        "POST /v1/actions/keystone.ak_now" to null, "POST /v1/screens/zoom" to null, "GET /v1/settings/nope" to null,
    )

    private fun compare(setup: FakeProjector.() -> Unit) {
        for ((req, body) in requests) {
            val (method, path) = req.split(" ", limit = 2)
            val direct = Side(fake().apply(setup)) { it }
            val viaCore = Side(fake().apply(setup)) { throughCore(it) }
            val a = direct.call(method, path, body)
            val b = viaCore.call(method, path, body)
            assertThat("$req ${b.status} ${b.body}").isEqualTo("$req ${a.status} ${a.body}")
            assertThat(viaCore.p.calls).isEqualTo(direct.p.calls)
        }
    }

    @Test fun everyOperationAnswersTheSameThroughCore() = compare {}

    @Test fun theSignalAnswersTheSameThroughCore() {
        compare { sig = mapOf("port" to 1, "width" to 3840, "height" to 2160, "rate_centi" to 2397, "hdr" to "hdr_dolby",
            "hdr_type" to 2, "vrr" to false, "allm" to true, "range" to "limited", "interlaced" to false) }
        compare { sig = mapOf("port" to 0, "width" to 0, "height" to 0) }
    }

    @Test fun refusalsAndFailuresTooThroughCore() {
        compare { outcome = Projector.Outcome.refused("lumen_n_3d_on") }
        compare { outcome = Projector.Outcome.TIMEOUT }
        compare { outcome = Projector.Outcome.NOT_READY }
        compare { outcome = Projector.Outcome.FAILED; keyOk = false; volumeOk = false }
    }

    @Test fun unknownStatesThroughCore() {
        compare { picture = null; mute = null; current = null; on = false; lensReadable = false; cornersReadable = false; busy = "screen_open" }
        compare { busy = "eye_protection" }
        compare { stock = true }
    }

    @Test fun aModuleSignedCallerIsDeniedTheRemote() {
        val p = fake()
        val core = CoreCalls({ p }, { "" }, { 0L }, linkedMapOf<String, CoreCalls.Capability>(CoreProtocol.CAP_CONTROL to ControlCap { p }))
        val module = CoreCalls.Caller(true, false, "module", 10200, "org.lumen.module.x")
        val r = core.call(module, "control.key", hashMapOf<String, Any>(CoreProtocol.KEY_ID to "ok", CoreProtocol.KEY_VALUE to "click"))
        assertThat(r[CoreProtocol.KEY_OK]).isEqualTo(false)
        assertThat(r[CoreProtocol.KEY_ERROR]).isEqualTo(CoreProtocol.ERR_DENIED)
        assertThat(p.calls).isEmpty()
    }

    @Test fun aCoreThatIsNotThereIsAProjectorNotReady() {
        val gone = CoreProjector { _, _ -> hashMapOf(CoreProtocol.KEY_OK to false, CoreProtocol.KEY_ERROR to CoreProtocol.ERR_NOT_READY) }
        assertThat(gone.ready()).isFalse()
        assertThat(gone.features()).isEmpty()
        assertThat(gone.read()).isEmpty()
        assertThat(gone.set("eye", "on").kind).isEqualTo(Projector.Outcome.Kind.NOT_READY)
        assertThat(gone.awake()).isFalse()
        assertThat(gone.muted()).isNull()
        assertThat(gone.pictureOff()).isNull()
        assertThat(gone.input()).isNull()
        assertThat(gone.inputs()).isEmpty()
        assertThat(gone.volume()).isEqualTo(intArrayOf(0, 0))
        assertThat(gone.lensBusy()).isEqualTo(CoreProtocol.ERR_NOT_READY)
        assertThat(gone.hasLensMemory()).isFalse()
        assertThat(gone.lensMemory()).isNull()
        assertThat(gone.lensMotors()).isEmpty()
        assertThat(gone.hasCorners()).isFalse()
        assertThat(gone.corners()).isNull()
        assertThat(gone.cornerStep("top_left", "up", 1).kind).isEqualTo(Projector.Outcome.Kind.NOT_READY)
        assertThat(gone.key("ok", "click")).isFalse()
    }

    /** A read of the vendor can wait seconds behind a move. Only who wants to know where the corners stand waits for it, once. */
    @Test fun whetherTheCornersAreThereIsAskedWithoutAReadOfTheVendor() {
        val side = Side(fake()) { throughCore(it) }
        assertThat(side.call("GET", "/v1/capabilities", null).body).contains("keystone/corner/")
        assertThat(side.call("POST", "/v1/keystone/corner/top_left_up", null).status).isEqualTo(200)
        assertThat(side.p.cornerReads).isEqualTo(0)
        assertThat(side.call("GET", "/v1/keystone/corners", null).status).isEqualTo(200)
        assertThat(side.p.cornerReads).isEqualTo(1)
    }

    /** The network API comes from the Store and meets images whose Core is older: what that Core does not know is not on this projector, and the lens still moves. */
    @Test fun aCoreOfBeforeTheCornersSaysThatTheyAreNotThere() {
        val p = fake().apply { motors = linkedSetOf(Projector.FOCUS, Projector.SHIFT) }
        val now = ControlCap { p }
        val older = object : CoreCalls.Capability {
            override fun verbs() = now.verbs().filterNot { it.startsWith("corner") }.toTypedArray()
            override fun call(verb: String, args: Map<String, Any>, client: Any): Map<String, Any>? = if (verb in verbs()) now.call(verb, args, client) else null
        }
        val core = CoreCalls({ p }, { "" }, { 0L }, linkedMapOf<String, CoreCalls.Capability>(CoreProtocol.CAP_CONTROL to older))
        val app = CoreCalls.Caller(false, true, "netapi", 10123, Projector.MODULE)
        val side = Side(p) { CoreProjector { op, args -> bundled(core.call(app, op, bundled(args))) } }
        for (r in listOf(side.call("GET", "/v1/keystone/corners", null), side.call("POST", "/v1/keystone/corner/top_left_up", null), side.call("POST", "/v1/lens/shift/fine/up", null))) {
            assertThat(r.status).isEqualTo(501)
            assertThat(r.body).contains("not_supported")
        }
        assertThat(p.calls).isEmpty()
        assertThat(side.router.endpoints()).containsNoneOf("keystone/corners", "lens/shift/fine/up")
        assertThat(side.router.commands().filter { it.startsWith("keystone/corner") }).isEmpty()
        assertThat(side.call("POST", "/v1/lens/shift/up", null).status).isEqualTo(200)
        assertThat(p.calls).containsExactly("step shift up 1")
    }

    @Test fun featuresAreAskedOnceWhenCoreAnswered() {
        var asked = 0
        val core = CorePort { op, _ ->
            val m = HashMap<String, Any>()
            m[CoreProtocol.KEY_OK] = op == CoreProtocol.OP_FEATURES
            if (op == CoreProtocol.OP_FEATURES) {
                asked++
                m[CoreProtocol.KEY_IDS] = arrayOf("eye")
                m[CoreProtocol.KEY_KINDS] = arrayOf("toggle")
                m[CoreProtocol.KEY_OPTIONS] = arrayOf("")
                m[CoreProtocol.KEY_MIN] = intArrayOf(0)
                m[CoreProtocol.KEY_MAX] = intArrayOf(0)
            }
            m
        }
        val c = CoreProjector(core)
        assertThat(c.features().map { it.id }).containsExactly("eye")
        assertThat(c.features()).hasSize(1)
        assertThat(asked).isEqualTo(1)
    }

    /** A Core that answers with lists of different lengths: what is missing is empty, nothing breaks. */
    @Test fun listsOfDifferentLengths() {
        val answers = mapOf(
            CoreProtocol.OP_FEATURES to mapOf(CoreProtocol.KEY_IDS to arrayOf("mode", "eye", "last"), CoreProtocol.KEY_KINDS to arrayOf("choice", "toggle"),
                CoreProtocol.KEY_OPTIONS to arrayOf("a|b", ""), CoreProtocol.KEY_MIN to intArrayOf(1, 2), CoreProtocol.KEY_MAX to intArrayOf(5, 6)),
            CoreProtocol.OP_READ to mapOf(CoreProtocol.KEY_IDS to arrayOf("mode", "eye"), CoreProtocol.KEY_VALUES to arrayOf("a")),
            "control.lens_memory" to mapOf(CoreProtocol.KEY_SLOTS to intArrayOf(1, 2), CoreProtocol.KEY_NAMES to arrayOf("Sofa")))
        val c = CoreProjector { op, _ -> HashMap<String, Any>(answers[op] ?: emptyMap()).apply { put(CoreProtocol.KEY_OK, op in answers) } }
        assertThat(c.features().map { "${it.id} ${it.kind} ${it.options} ${it.min} ${it.max}" })
            .containsExactly("mode choice [a, b] 1 5", "eye toggle [] 2 6", "last ${Projector.INFO} [] 0 0").inOrder()
        assertThat(c.read()).containsExactly("mode", "a")
        assertThat(c.lensMemory()!!.slots.map { "${it.id} ${it.name}" }).containsExactly("1 Sofa", "2 ").inOrder()
        for (points in listOf(intArrayOf(), IntArray(7), IntArray(9))) {
            val half = CoreProjector { _, _ -> hashMapOf(CoreProtocol.KEY_OK to true, CoreProtocol.KEY_ON to true, CoreProtocol.KEY_POINTS to points) }
            assertThat(half.hasCorners()).isTrue()
            assertThat(half.corners()).isNull()
        }
        val more = CoreProjector { _, _ -> hashMapOf(CoreProtocol.KEY_OK to true, CoreProtocol.KEY_IDS to arrayOf("mode"), CoreProtocol.KEY_VALUES to arrayOf("a", "b")) }
        assertThat(more.read()).containsExactly("mode", "a")
    }

    @Test fun aNoticeGoesToTheProjectorWithItsArgument() {
        val sent = mutableListOf<String>()
        val c = CoreProjector { op, args -> sent += "$op ${args[CoreProtocol.KEY_ID]} '${args[CoreProtocol.KEY_VALUE]}'"; hashMapOf<String, Any>() }
        c.notice("paired", "HTWebRemote")
        c.notice("paired", null)
        assertThat(sent).containsExactly("control.notice paired 'HTWebRemote'", "control.notice paired ''").inOrder()
    }

    // ---------------------------------------------------------------- the app's own state in Core

    /** A store in Core for the app (lumen-core ModuleSettings and rows.value in miniature). */
    private class AppStore : CorePort {
        val settings = linkedMapOf<String, String>()
        var row: String? = "on"
        val ops = mutableListOf<String>()
        override fun call(op: String, args: MutableMap<String, Any>): MutableMap<String, Any> {
            ops += op
            val key = args[CoreProtocol.KEY_KEY] as String?
            val r = HashMap<String, Any>()
            r[CoreProtocol.KEY_OK] = true
            when (op) {
                "settings.get" -> settings[key]?.let { r[CoreProtocol.KEY_VALUE] = it }
                "settings.put" -> settings[key!!] = args[CoreProtocol.KEY_VALUE] as String
                "settings.remove" -> settings.remove(key)
                "rows.value" -> {
                    if (args[CoreProtocol.KEY_ID] != Projector.ROW) r[CoreProtocol.KEY_OK] = false
                    row?.let { r[CoreProtocol.KEY_VALUE] = it } ?: run { r[CoreProtocol.KEY_OK] = false }
                }
                else -> r[CoreProtocol.KEY_OK] = false
            }
            return r
        }
    }

    @Test fun theHandOverIsTakenOnceAndRemoved() {
        val s = AppStore()
        assertThat(CoreProjector.takeHandover(s)).isNull()
        s.settings[Projector.HANDOVER_PIN] = "123456"
        s.settings[Projector.HANDOVER_CLIENTS] = "h|name|1"
        assertThat(CoreProjector.takeHandover(s)).asList().containsExactly("123456", "h|name|1").inOrder()
        assertThat(s.settings).isEmpty()
        assertThat(CoreProjector.takeHandover(s)).isNull()
        s.settings[Projector.HANDOVER_CLIENTS] = "h|name|1"
        assertThat(CoreProjector.takeHandover(s)).asList().containsExactly(null, "h|name|1").inOrder()
    }

    @Test fun onlyTheRowTurnedOffForgetsTheClients() {
        val s = AppStore()
        assertThat(CoreProjector.rowOn(s)).isTrue()
        s.row = "off"
        assertThat(CoreProjector.rowOn(s)).isFalse()
        s.row = null                                       // Core does not answer: forget nothing
        assertThat(CoreProjector.rowOn(s)).isTrue()
    }

    @Test fun theLineUnderTheRowIsOfTheRowOfTheApp() {
        val s = AppStore()
        s.note(Projector.ROW, "Pairing code 123456. Address 192.0.2.9")
        assertThat(s.settings).containsExactly("note.network_control", "Pairing code 123456. Address 192.0.2.9")
        s.note(Projector.ROW, null)
        assertThat(s.settings).isEmpty()
    }

    @Test fun theAppKeepsThePairingUnderTheNamesTheProjectorAppUsed() {
        // the hand-over carries the projector app's own preference values into the app's pairing as they are
        assertThat(Pairing.KEY_PIN).isEqualTo(Projector.OLD_PIN)
        assertThat(Pairing.KEY_CLIENTS).isEqualTo(Projector.OLD_CLIENTS)
    }
}
