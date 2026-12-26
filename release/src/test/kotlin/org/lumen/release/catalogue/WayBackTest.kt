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

    private fun of(name: String, files: String, stocks: String, codes: String = "G0001", versions: String = "v6.15.58 v6.15.62 v6.15.19 v6.15.9"): Map<String, WayBack> {
        val text = "[facts]\ncode = 'G0001'\n[device]\nmodels = '$codes'\nvendor_firmware = '$versions'\n[catalog]\nrestore_file = '$name'\nrestore_files = '$files'\nrestore_stock = '$stocks'\n"
        return WayBack.of(Models(listOf("g0001"), { if (it == "devices/g0001/model.toml") text else null })["g0001"])
    }

    @Test fun `a stock goes back with its own version, or with a newer one`() {
        assertThat(of(stick, "v6.15.62:5:$url", "G0001:v6.15.58>v6.15.62")).containsExactly("G0001", WayBack(stick, listOf(OfficialFile("v6.15.58", "v6.15.62", 5, url))))
        assertThat(of(stick, "v6.15.19:5:$url19 v6.15.62:6:$url", "G0001:v6.15.19>v6.15.19,v6.15.62>v6.15.62").getValue("G0001").files.map { it.version }).containsExactly("v6.15.19", "v6.15.62").inOrder()
        assertThat(of(stick, "v6.15.10:5:${at("6.15.10", "20260101-000000")}", "G0001:v6.15.9>v6.15.10")).hasSize(1)
        assertThat(of("", "", "")).isEmpty()
    }

    @Test fun `a file that the stick may refuse, or of another place, is not written down`() {
        val files = "v6.15.62:5:$url"
        val stock = "G0001:v6.15.58>v6.15.62"
        val both = "v6.15.19:5:$url19 v6.15.62:6:$url"
        for ((name, said, stocks) in listOf(
            Triple(stick, files, ""), Triple("../XGIMI_X.bin", files, stock), Triple("update.bin", "v6.15.62:5:${at("6.15.62", "20260325-154151", "update.bin")}", stock),
            Triple(stick, files.replace("XR03D", "XR04E"), stock), Triple(stick, "v6.15.62:5:https://example.com/X_6.15.62_20260325-154151/$stick", stock), Triple(stick, files.replace("/A/", "/../"), stock),
            Triple(stick, "v6.15.62:0:$url", stock), Triple(stick, "v6.15.62:$url", stock), Triple(stick, "$files v6.15.62:6:$url", stock), Triple(stick, files, "G0130:v6.15.58>v6.15.62"), Triple(stick, files, "$stock $stock"),
            Triple(stick, files, "G0001:v6.15.50>v6.15.62"), Triple(stick, files, "G0001:v6.15.58>v6.15.19"), Triple(stick, files, "G0001:v6.15.58>v6.15.62,v6.15.58>v6.15.62"), Triple(stick, files, "G0001:v6.15.58"),
            Triple(stick, "v6.15.19:5:$url19", "G0001:v6.15.58>v6.15.19"), Triple(stick, both, "G0001:v6.15.19>v6.15.62"), Triple(stick, "v6.15.62:5:$url19", stock), Triple(stick, files.replace("_20260325-154151", ""), stock),
            Triple(stick, "v6.15.19:5:${at("6.15.19", "20260401-000000")} v6.15.62:6:$url", "G0001:v6.15.19>v6.15.19"))) assertThat(refusal { of(name, said, stocks) }).startsWith("devices/g0001/model.toml: [catalog] restore_")
    }

    /** XGIMI builds some codes of a model on a line of their own, and their stick has another name. */
    @Test fun `a code with a name of its own gets the files of this name`() {
        val (one, two) = "XGIMI_DRAGONHEALTHY_XN03C.bin" to "XGIMI_DRAGONHEALTHY_XN03C01.bin"
        val (u116, u127, u110) = listOf(at("1.7.116", "20251125-162039", one), at("1.8.127", "20260410-175145", one), at("1.1.10", "20250516-135436", two))
        val files = "v1.7.116:5:$u116 v1.8.127:6:$u127 v1.1.10:7:$u110"
        fun made(name: String = "$one G0080:$two", said: String = files, stocks: String = "G0001:v1.7.116>v1.7.116,v1.8.127>v1.8.127 G0080:v1.1.10>v1.1.10") = of(name, said, stocks, "G0001 G0080", "v1.7.116 v1.8.127 v1.1.10")
        assertThat(made()["G0080"]).isEqualTo(WayBack(two, listOf(OfficialFile("v1.1.10", "v1.1.10", 7, u110))))
        assertThat(made().getValue("G0001").stick).isEqualTo(one)
        // The times are compared in each line alone.
        assertThat(made(said = files.replace("20250516-135436", "20261201-000000"))).hasSize(2)
        for (wrong in listOf("$one G0130:$two", "$one G0080:$two G0080:$two", "$one G0080:$one", "$one G0080:update.bin", one)) assertThat(refusal { made(name = wrong) }).contains("restore_file")
        for (wrong in listOf("G0001:v1.7.116>v1.7.116 G0080:v1.1.10>v1.7.116", "G0001:v1.1.10>v1.1.10")) assertThat(refusal { made(stocks = wrong) }).contains("there is no file of this version with its name")
        assertThat(refusal { made(said = "$files v1.9.1:8:${at("1.9.1", "20260601-000000", "XGIMI_DRAGONHEALTHY_XN03D.bin")}") }).contains("on the server of XGIMI")
    }

    @Test fun `what the models say can be used`() {
        assertThat(Checkout.models.all.sumOf { model -> WayBack.of(model).values.onEach { way -> assertThat(way.files).isNotEmpty() }.size }).isGreaterThan(20)
    }
}
