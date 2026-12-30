// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import org.lumen.release.Refused
import org.lumen.release.publicAddress
import org.lumen.release.stockOrder

/** What the apps ask of a list (Catalog.java of Lumen OS Live). One row against these rules, and an app throws the whole list away. So no list goes to its signature before it passes here. */
object AppRules {
    /** The longest note of a model. */
    const val NOTE = 400
    private val property = Regex("[a-z][a-z0-9_]*([.][a-z0-9_]+){1,8}")
    private val service = Regex("[a-z0-9_.-]{1,40}")
    /** No control character, and nothing of HTML. */
    private val name = Regex("[^\\x00-\\x1f\\x7f<>]{1,80}")
    private val board = Regex("[a-z0-9_]{1,32}")
    private val file = Regex("/[A-Za-z0-9._/-]{1,200}")
    private val language = Regex("[a-z]{2}(-r[A-Z]{2})?")
    private val sha256 = Regex("[0-9a-f]{64}")
    private val address = Regex("https://[^\\s\"'<>\\\\]{1,292}")
    /** The report of a stock system goes to a server of Lumen and to nobody else. */
    private val report = Regex("https://([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?[.])*lumen-os[.]net/lumen/v1/report")

    /** [out] is the list that everybody gets now: a row that stays in it has been here before. */
    fun demand(catalogue: Catalogue, list: LiveList, out: JsonObject? = null) {
        fun need(ok: Boolean, what: String) { if (!ok) throw Refused("${list.file}: $what is nothing that the app takes") }
        val rows = catalogue.rows(list)
        need(catalogue.serial > 0, "the serial ${catalogue.serial}")
        need(catalogue.reports.size in 1..4 && catalogue.reports.all(report::matches), "the address of the reports")
        need((rows.isNotEmpty() || catalogue.staying(out).isNotEmpty()) && rows.distinctBy { it.code }.size == rows.size, "a list without a row or with two of one code")
        for (maker in catalogue.makers) need(sound(maker), "the maker ${maker.maker}")
        for (row in rows) {
            fun row(ok: Boolean, what: String) = need(ok, "${row.code}: $what")
            row(board.matches(row.board), "the board")
            row(row.stocks.isNotEmpty(), "a row without a stock")
            row(sound(row.system) && (!row.checksSettings || row.system.settings != null), "the stock system")
            row(row.note.isEmpty() || "en" in row.note && row.note.all { (key, text) -> language.matches(key) && text.length in 1..NOTE }, "the note")
            row(row.certificates.size in 1..4, "the certificates")
            row(row.controller == null || name.matches(row.controller), "the controller")
            row(row.builds.isNotEmpty() && row.builds.distinctBy { it.beta }.size == row.builds.size, "the builds, one for each channel")
            for (build in row.builds) {
                row(publicAddress(build.tag, build.image).let { address.matches(it) && ".." !in it }, "the address of ${build.tag}")
                row(sha256.matches(build.sha256) && build.size in 1..CatalogueMaker.LARGEST && build.size % CatalogueMaker.BLOCK == 0L, "the image of ${build.tag}")
                row(build.stocks.isNotEmpty() && row.stocks.map { it.version }.containsAll(build.stocks), "the stocks of ${build.tag}")
                row(!build.install || build.delivery == Delivery.TRIAL, "an installation out of ${build.tag}")
                row(!build.clears || build.install, "what ${build.tag} clears")
            }
            row.wayBack?.let { way ->
                row(WayBack.stickName.matches(way.stick) && way.files.isNotEmpty() && way.files.distinctBy { it.stock }.size == way.files.size, "the way back")
                for (one in way.files) row(WayBack.version.matches(one.stock) && WayBack.version.matches(one.version) && one.size in 1..WayBack.LARGEST && WayBack.isOfficial(one.url, way.stick) && stockOrder.compare(one.version, one.stock) >= 0, "the way back of ${one.stock}")
            }
        }
    }

    private fun sound(system: StockSystem): Boolean = name.matches(system.maker) && system.modelProperties.size in 1..4 && (system.modelProperties + system.versionProperty + listOfNotNull(system.productProperty)).all(property::matches) &&
        (system.settings == null || file.matches(system.settings.replace("{code}", "CODE")) && ".." !in system.settings) && when (val root = system.root) {
            null, StockSystem.Root.Adb -> true
            is StockSystem.Root.Service -> property.matches(root.command) && service.matches(root.service) && (root.trigger == null || property.matches(root.trigger))
        }
}
