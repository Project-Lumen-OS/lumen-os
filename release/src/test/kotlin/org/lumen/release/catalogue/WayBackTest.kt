// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.lumen.models.Models
import org.lumen.release.Checkout
import org.lumen.release.refusal

/** Somebody writes the file of this list on a stick and hopes for the projector to come back with it. */
class WayBackTest {
    private val stick = "XGIMI_HORSEPOPULAR_XR03D.bin"
    private fun at(version: String, built: String, name: String = stick) = "${WayBack.SERVER}release/A/B/X_${version}_$built/$name"
    private val url = at("6.15.62", "20260325-154151")
    private val url19 = at("6.15.19", "20251014-012201")

    private fun of(files: String, stocks: String?, codes: String = "G0001", versions: String = "v6.15.58 v6.15.62 v6.15.19 v6.15.9"): Map<String, WayBack> {
        val text = "[facts]\ncode = 'G0001'\n[device]\nmodels = '$codes'\nvendor_firmware = '$versions'\n[catalog]\nrestore_files = '$files'\n" + if (stocks == null) "" else "restore_stock = '$stocks'\n"
        return WayBack.of(Models(listOf("g0001"), { if (it == "devices/g0001/model.toml") text else null })["g0001"])
    }

    @Test fun `a stock goes back with its own version, or with a newer one`() {
        assertThat(of("v6.15.62:5:$url", "G0001:v6.15.58>v6.15.62")).containsExactly("G0001", WayBack(stick, listOf(OfficialFile("v6.15.58", "v6.15.62", 5, url))))
        assertThat(of("v6.15.10:5:${at("6.15.10", "20260101-000000")}", "G0001:v6.15.9>v6.15.10")).hasSize(1)
        assertThat(of("", null)).isEmpty()
    }

    @Test fun `without a word about it each stock goes back with its own version, and one without a file has no way`() {
        val ways = of("v6.15.19:5:$url19 v6.15.62:6:$url", null, "G0001 G0002")
        assertThat(ways.keys).containsExactly("G0001", "G0002")
        for (way in ways.values) assertThat(way.files).containsExactly(OfficialFile("v6.15.62", "v6.15.62", 6, url), OfficialFile("v6.15.19", "v6.15.19", 5, url19)).inOrder()
    }

    @Test fun `a file that the stick may refuse, or of another place, is not written down`() {
        val files = "v6.15.62:5:$url"
        val stock = "G0001:v6.15.58>v6.15.62"
        val both = "v6.15.19:5:$url19 v6.15.62:6:$url"
        for ((said, stocks) in listOf(
            "" to stock, "v6.15.62:5:${at("6.15.62", "20260325-154151", "update.bin")}" to stock, "$files v6.15.19:5:${at("6.15.19", "20251014-012201", "XGIMI_HORSEPOPULAR_XR04E.bin")}" to stock,
            "v6.15.62:5:https://example.com/X_6.15.62_20260325-154151/$stick" to stock, files.replace("/A/", "/../") to stock, "v6.15.62:0:$url" to stock, "v6.15.62:$url" to stock, "$files v6.15.62:6:$url" to stock,
            files to "G0130:v6.15.58>v6.15.62", files to "$stock $stock", files to "G0001:v6.15.50>v6.15.62", files to "G0001:v6.15.58>v6.15.19", files to "G0001:v6.15.58>v6.15.62,v6.15.58>v6.15.62", files to "G0001:v6.15.58",
            "v6.15.19:5:$url19" to "G0001:v6.15.58>v6.15.19", both to "G0001:v6.15.19>v6.15.62", "v6.15.62:5:$url19" to stock, files.replace("_20260325-154151", "") to stock,
            "v6.15.10:5:${at("6.15.10", "20260101-000000")}" to null, "v6.15.19:5:${at("6.15.19", "20260401-000000")} v6.15.62:6:$url" to "G0001:v6.15.19>v6.15.19")) assertThat(refusal { of(said, stocks) }).startsWith("devices/g0001/model.toml: [catalog] restore_")
    }

    @Test fun `what the models say can be used`() {
        assertThat(Checkout.models.all.sumOf { model -> WayBack.of(model).values.onEach { way -> assertThat(way.files).isNotEmpty() }.size }).isGreaterThan(20)
    }
}
