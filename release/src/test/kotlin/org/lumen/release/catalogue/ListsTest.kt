// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import org.junit.jupiter.api.Test
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJson
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.release.Checkout
import org.lumen.release.catalogue.LiveList.FIRST
import org.lumen.release.catalogue.LiveList.SECOND
import org.lumen.release.catalogue.LiveList.THIRD
import org.lumen.release.refusal

/** Which app gets which rows, and what no app takes: one such row, and the app throws the whole list away. */
class ListsTest {
    private val made = Recorded().make()
    private val jmgo = StockSystem.all(Checkout.root).getValue("jmgo")
    /** A projector of another maker, whose stock has other versions. */
    private val other = made.row("G0155").let { row -> row.copy(code = "KD11CN", name = "JMGO N5S Ultra Max", system = jmgo, note = mapOf("en" to "x", "ru" to "x"), stocks = listOf(Stock("1.1.52.6", false)), wayBack = null, builds = row.builds.map { it.copy(stocks = listOf("1.1.52.6")) }) }
    private fun with(vararg rows: Row) = Catalogue(7, rows.toList(), made.makers)
    private fun edited(code: String, edit: (Row) -> Row) = Catalogue(7, made.rows.map { if (it.code == code) edit(it) else it }, made.makers)
    private fun JsonObject.models() = tables("models")

    @Test fun `an old app gets the rows that it can take, and the newest one all of them`() {
        assertThat(made.rows(FIRST).map { it.code }).containsExactlyElementsIn(made.rows.map { it.code }.filter { it.startsWith("G") }).inOrder()
        assertThat(made.rows(SECOND)).isEqualTo(made.rows)
        assertThat(LiveList.entries.filter { it.takes(other) }).containsExactly(THIRD)
        val row = made.row("G0155")
        assertThat(LiveList.entries.filter { it.takes(row) }).containsExactly(FIRST, SECOND, THIRD)
        for (new in listOf(row.copy(note = mapOf("en" to "x")), row.copy(system = row.system.copy(root = StockSystem.Root.Adb)), row.copy(stocks = listOf(Stock("1.1.42", false))))) assertThat(LiveList.entries.filter { it.takes(new) }).containsExactly(THIRD)
        for (code in listOf("kd11cn", "Kd11CN", "KD1", "KD11CNKD11CNK")) assertThat(LiveList.entries.filter { it.takes(row.copy(code = code)) }).isEmpty()
    }

    @Test fun `only the newest list says how to recognise a projector`() {
        val (second, third) = listOf(SECOND, THIRD).map { made.json(it) }
        val row = third.models().single { it.text("model") == "G0130" }
        val live = row.asMap() - second.models().single { it.text("model") == "G0130" }.keySet()
        assertThat(jsonObject(live).line()).isEqualTo("""{"match": [{"all": [{"prop": "ro.boot.xgimi.modelname", "equals": "G0130"}]}, {"all": [{"prop": "ro.xgimi.modelname", "equals": "G0130"}]}], "maker": "XGIMI", """ +
            """"stock_prop": "ro.vendor.build.version.incremental", "root": {"route": "service", "cmd_prop": "vendor.xgimi.system.debug.cmd", "service": "debugserver", "trigger_prop": "vendor.xgimi.system.debugserver"}, """ +
            """"product_prop": "ro.vendor.xgimi.product.name", "config_file": "/mnt/vendor/xgimiconfig/G0130/system.ini"}""")
        assertThat(third.models().single { it.text("model") == "G0082" }["config_file"]).isNull()
        assertThat(third.tables("makers").map { it.text("maker") }).containsExactly("JMGO", "XGIMI").inOrder()
        assertThat(second["makers"]).isNull()
        assertThat(with(other).json(THIRD).models().single().run { listOf(this["match"], this["root"], this["product_prop"]).map { it?.line() } })
            .containsExactly("""[{"all": [{"prop": "ro.boot.jmgo.device", "equals": "KD11CN"}]}]""", """{"route": "adb"}""", null).inOrder()
    }

    @Test fun `the apps before 1_0_15 know the stock of XGIMI as its file says it`() {
        assertThat(StockSystem.all(Checkout.root)["xgimi"]).isEqualTo(StockSystem.BUILT_IN)
        fun wrong(edit: (String) -> String) = refusal { StockSystem.read(edit("maker=A\nmodel_props=ro.a.b\nstock_prop=ro.c.d\nroot=service\nroot.cmd_prop=e.f\nroot.service=g\n"), "x/live.conf") }
        assertThat(wrong { it.replace("=service", "=su") }).isEqualTo("x/live.conf: root is service or adb, not su")
        for (key in listOf("maker", "model_props", "stock_prop", "root.cmd_prop", "root.service")) assertThat(wrong { text -> text.lines().filterNot { it.startsWith("$key=") }.joinToString("\n") }).isEqualTo("x/live.conf has no $key")
    }

    @Test fun `a list goes to its signature only if the apps take every word of it`() {
        for (list in LiveList.entries) AppRules.demand(made, list)
        AppRules.demand(with(other), THIRD)
        AppRules.demand(edited("H0063") { it.copy(controller = "2 x TI DLPC8555 (" + "y".repeat(62) + ")") }, SECOND)
        fun Row.build(edit: (Build) -> Build) = copy(builds = builds.map(edit))
        fun Row.system(edit: (StockSystem) -> StockSystem) = copy(system = edit(system))
        fun Row.way(edit: (OfficialFile) -> OfficialFile) = copy(wayBack = wayBack!!.copy(files = wayBack.files.map(edit)))
        val wrong = mapOf<String, (Row) -> Row>("board" to { it.copy(board = "MT 9681") }, "no stock" to { it.copy(stocks = emptyList()) }, "no build" to { it.copy(builds = emptyList()) }, "two betas" to { it.copy(builds = it.builds + it.builds) },
            "no certificate" to { it.copy(certificates = emptyList()) }, "five certificates" to { it.copy(certificates = List(5) { "x" }) }, "size" to { row -> row.build { it.copy(size = 4097) } }, "digest" to { row -> row.build { it.copy(sha256 = "0") } },
            "another stock" to { row -> row.build { it.copy(stocks = it.stocks + "v9.9.9") } }, "a build without a stock" to { row -> row.build { it.copy(stocks = emptyList()) } }, "address" to { row -> row.build { it.copy(image = "../a b.img") } },
            "clears without an installation" to { row -> row.build { it.copy(install = false, clears = true) } }, "installation by a computer" to { row -> row.build { it.copy(delivery = Delivery.COMPUTER, install = true) } },
            "empty controller" to { it.copy(controller = "") }, "controller with HTML" to { it.copy(controller = "<b>TI</b>") }, "controller of two lines" to { it.copy(controller = "TI\nDLPC8455") }, "long controller" to { it.copy(controller = "x".repeat(81)) },
            "note without English" to { it.copy(note = mapOf("ru" to "x")) }, "long note" to { it.copy(note = mapOf("en" to "x".repeat(401))) }, "maker" to { row -> row.system { it.copy(maker = "<b>") } },
            "property" to { row -> row.system { it.copy(modelProperties = listOf("ro boot")) } }, "no property" to { row -> row.system { it.copy(modelProperties = emptyList()) } }, "settings elsewhere" to { row -> row.system { it.copy(settings = "/mnt/../x") } },
            "settings to check and no file" to { row -> row.copy(checksSettings = true).system { it.copy(settings = null) } }, "root" to { row -> row.system { it.copy(root = StockSystem.Root.Service("x", "y", null)) } },
            "way back from elsewhere" to { row -> row.way { it.copy(url = "https://example.com/x/${row.wayBack!!.stick}") } }, "older than its stock" to { row -> row.way { it.copy(version = "v1.0.1") } },
            "stick" to { it.copy(wayBack = it.wayBack!!.copy(stick = "x.bin")) }, "a stock twice" to { it.copy(wayBack = it.wayBack!!.copy(files = it.wayBack.files + it.wayBack.files)) })
        for ((what, edit) in wrong) assertWithMessage(what).that(refusal { AppRules.demand(edited("G0155", edit), THIRD) }).startsWith("catalog-v3.json: G0155: ")
        assertThat(refusal { AppRules.demand(with(other, other), THIRD) }).contains("two of one code")
        assertThat(refusal { AppRules.demand(with(), THIRD) }).contains("without a row")
        assertThat(refusal { AppRules.demand(Catalogue(0, made.rows, made.makers), THIRD) }).contains("the serial 0")
    }

    /** Among them real files of the update channels, whose signatures are about these bytes. */
    @Test fun `a file that is read and written again keeps every byte`() {
        val recorded = Files.walk(Path.of(checkNotNull(ListsTest::class.java.getResource("/catalogue")).toURI())).use { all -> all.filter { it.extension == "json" }.toList() }
        assertThat(recorded.count { it.name.startsWith("update-") }).isEqualTo(9)
        for (file in recorded) assertWithMessage("$file").that(readJson(Files.readAllBytes(file)).pretty(if (file.name.startsWith("update-")) 2 else 1) + "\n").isEqualTo(Files.readString(file))
    }

    @Test fun `a report goes to a server of Lumen alone`() {
        fun check(address: String) = AppRules.demand(Catalogue(7, made.rows, made.makers, listOf(address)), FIRST)
        for (good in listOf("https://lumen-os.net/lumen/v1/report", "https://a-b.c1.lumen-os.net/lumen/v1/report", "https://${"a".repeat(63)}.lumen-os.net/lumen/v1/report")) check(good)
        for (bad in listOf("http://stats.lumen-os.net/lumen/v1/report", "https://foo-.lumen-os.net/lumen/v1/report", "https://-foo.lumen-os.net/lumen/v1/report", "https://a..lumen-os.net/lumen/v1/report", "https://${"a".repeat(64)}.lumen-os.net/lumen/v1/report",
            "https://xlumen-os.net/lumen/v1/report", "https://lumen-os.net.evil.example/lumen/v1/report", "https://u:p@stats.lumen-os.net/lumen/v1/report", "https://evil.example#@stats.lumen-os.net/lumen/v1/report", "https://stats.lumen-os.net:8446/lumen/v1/report",
            "https://STATS.lumen-os.net/lumen/v1/report", "https://st\u0430ts.lumen-os.net/lumen/v1/report", "https://stats.lumen-os.net/lumen/v1/report?x=1", "https://stats.lumen-os.net/lumen/v1/report/", "https://stats.lumen-os.net/lumen/v1/report\n", ""))
            assertWithMessage(bad).that(refusal { check(bad) }).contains("the address of the reports")
    }
}
