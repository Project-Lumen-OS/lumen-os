// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import com.google.common.truth.Truth.assertThat
import java.security.SecureRandom
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * What a client that watches the projector (Home Assistant) reads: the
 * API's own id (random, kept), the quick status without the device read of every setting, and the signal on screen
 * as the signal panel reads it.
 */
class StatusSignalTest {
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
        token = pairing.pair(pairing.pin(), "Home Assistant").token
    }

    private fun get(path: String, auth: String? = token): Http.Response {
        val h = linkedMapOf<String, String>()
        if (auth != null) h["authorization"] = "Bearer $auth"
        return router.handle(Http.Request("GET", path, h, ""))
    }

    // ---------------------------------------------------------------- the API's own id

    @Test fun theIdIsRandomHexAndStays() {
        val id = pairing.id()
        assertThat(id).matches("[0-9a-f]{32}")
        assertThat(pairing.id()).isEqualTo(id)
        assertThat(store.m[Pairing.KEY_ID]).isEqualTo(id)
        val other = Pairing(object : Pairing.Store {
            val m = HashMap<String, String>()
            override fun get(key: String): String? = m[key]
            override fun put(key: String, value: String) { m[key] = value }
        }, SecureRandom(), { 0L })
        assertThat(other.id()).isNotEqualTo(id)
    }

    @Test fun turningTheApiOffKeepsTheId() {
        val id = pairing.id()
        pairing.reset()
        assertThat(pairing.count()).isEqualTo(0)
        assertThat(pairing.id()).isEqualTo(id)
    }

    @Test fun aBrokenStoredIdIsMadeAgain() {
        for (bad in listOf("", "xyz", "00112233445566778899AABBCCDDEEFF", "0011223344556677", "00112233445566778899aabbccddeeff0")) {
            store.m[Pairing.KEY_ID] = bad
            val id = pairing.id()
            assertThat(id).matches("[0-9a-f]{32}")
            assertThat(id).isNotEqualTo(bad)
        }
        store.m[Pairing.KEY_ID] = "00112233445566778899aabbccddeeff"
        assertThat(pairing.id()).isEqualTo("00112233445566778899aabbccddeeff")
    }

    @Test fun infoCarriesTheIdWithoutAToken() {
        val r = get("/v1/info", auth = null)
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).contains("\"id\":\"${pairing.id()}\"")
    }

    // ---------------------------------------------------------------- status

    @Test fun statusIsTheQuickPartOfTheStateWithoutTheDeviceRead() {
        p.current = "hdmi2"
        p.vol = intArrayOf(15, 6)
        p.mute = true
        p.picture = false
        val r = get("/v1/status")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"power\":\"on\",\"picture_mute\":false,\"input\":\"hdmi2\"," +
            "\"volume\":{\"volume\":6,\"max\":15,\"mute\":true}}")
        assertThat(p.reads).isEqualTo(0)
        assertThat(p.calls).isEmpty()
        val state = get("/v1/state")
        assertThat(state.body).startsWith(r.body.removeSuffix("}") + ",\"settings\":{")
        assertThat(p.reads).isEqualTo(1)
    }

    @Test fun statusLeavesOutWhatTheUnitDoesNotKnow() {
        p.picture = null
        p.current = null
        p.on = false
        val r = get("/v1/status")
        assertThat(r.body).startsWith("{\"power\":\"standby\",\"volume\":")
        assertThat(r.body).doesNotContain("picture_mute")
        assertThat(r.body).doesNotContain("input")
    }

    @Test fun statusNeedsAToken() {
        assertThat(get("/v1/status", auth = null).status).isEqualTo(401)
        assertThat(get("/v1/signal", auth = null).status).isEqualTo(401)
    }

    // ---------------------------------------------------------------- signal

    @Test fun theSignalInTheApisWords() {
        p.current = "hdmi1"
        p.sig = mapOf("port" to 1, "width" to 3840, "height" to 2160, "rate_centi" to 2397, "hdr_type" to 1,
            "hdr" to "hdr_hdr10", "interlaced" to false, "vrr" to false, "allm" to true, "range" to "limited", "dvi" to false)
        val r = get("/v1/signal")
        assertThat(r.status).isEqualTo(200)
        assertThat(r.body).isEqualTo("{\"active\":true,\"input\":\"hdmi1\",\"width\":3840,\"height\":2160,\"refresh\":23.97," +
            "\"hdr\":\"hdr10\",\"interlaced\":false,\"vrr\":false,\"allm\":true,\"range\":\"limited\"}")
        assertThat(p.reads).isEqualTo(0)
    }

    @Test fun theRefreshRateIsTheNominalOneInFull() {
        p.sig = mapOf("port" to 1, "width" to 3840, "height" to 2160, "rate_centi" to 2397, "rate_milli" to 23976)
        assertThat(get("/v1/signal").body).contains("\"refresh\":23.976")
        p.sig = mapOf("port" to 1, "width" to 3840, "height" to 2160, "rate_centi" to 5994, "rate_milli" to 59940)
        assertThat(get("/v1/signal").body).contains("\"refresh\":59.94")
        // a film of an app is no input's rate: the API names none
        p.sig = mapOf("port" to 0, "width" to 0, "height" to 0, "rate_centi" to 0, "video_milli" to 24000)
        assertThat(get("/v1/signal").body).doesNotContain("refresh")
    }

    @Test fun everyHdrKindLosesOnlyItsPrefix() {
        for ((token, kind) in listOf("hdr_sdr" to "sdr", "hdr_dolby" to "dolby", "hdr_hlg" to "hlg",
                "hdr_hdr10_plus" to "hdr10_plus", "hdr_vivid" to "vivid", "hdr_other" to "other")) {
            p.sig = mapOf("port" to 2, "width" to 1920, "height" to 1080, "rate_centi" to 6000, "hdr" to token)
            assertThat(get("/v1/signal").body).contains("\"hdr\":\"$kind\"")
        }
        p.sig = mapOf("port" to 2, "width" to 1920, "height" to 1080, "hdr" to "strange")
        assertThat(get("/v1/signal").body).doesNotContain("\"hdr\"")
        p.sig = mapOf("port" to 2, "width" to 1920, "height" to 1080, "hdr" to 1)
        assertThat(get("/v1/signal").body).doesNotContain("\"hdr\"")
    }

    @Test fun noPictureIsAnInactiveSignal() {
        p.current = "home"
        p.sig = mapOf("port" to 0, "width" to 1920, "height" to 1080, "rate_centi" to 6000)
        assertThat(get("/v1/signal").body).isEqualTo("{\"active\":false,\"input\":\"home\",\"width\":1920,\"height\":1080,\"refresh\":60.0}")
        p.sig = mapOf("port" to 1, "width" to 0, "height" to 0, "rate_centi" to 0)
        assertThat(get("/v1/signal").body).isEqualTo("{\"active\":false,\"input\":\"home\"}")
        p.sig = mapOf("port" to 1, "width" to 3840, "height" to 0)
        assertThat(get("/v1/signal").body).isEqualTo("{\"active\":false,\"input\":\"home\"}")
        p.sig = mapOf("port" to 1, "width" to 0, "height" to 2160)
        assertThat(get("/v1/signal").body).isEqualTo("{\"active\":false,\"input\":\"home\"}")
    }

    @Test fun numbersMayComeAsText() {
        p.sig = mapOf("port" to "1", "width" to " 1280 ", "height" to "720", "rate_centi" to "5000")
        assertThat(get("/v1/signal").body).contains("\"active\":true")
        assertThat(get("/v1/signal").body).contains("\"width\":1280,\"height\":720,\"refresh\":50.0")
        assertThat(StatePaths.num("x")).isEqualTo(0)
        assertThat(StatePaths.num(null)).isEqualTo(0)
        assertThat(StatePaths.num(7L)).isEqualTo(7)
    }

    @Test fun theSignalIsListedOnlyWhereTheUnitReadsIt() {
        p.sig = null
        assertThat(router.endpoints()).contains("status")
        assertThat(router.endpoints()).doesNotContain("signal")
        p.sig = mapOf("port" to 0)
        assertThat(router.endpoints()).contains("signal")
    }

    @Test fun aUnitWithoutASignalReaderAnswers501() {
        p.sig = null
        val r = get("/v1/signal")
        assertThat(r.status).isEqualTo(501)
        assertThat(r.body).contains("not_supported")
        p.stock = true
        assertThat(get("/v1/signal").status).isEqualTo(501)
    }
}
