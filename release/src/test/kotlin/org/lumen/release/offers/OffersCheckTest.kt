// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonObject
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.pretty
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.catalogue.LiveList
import org.lumen.release.catalogue.Published
import org.lumen.release.catalogue.Recorded
import org.lumen.release.publish.HubFile
import org.lumen.release.publish.HubRelease
import org.lumen.release.publish.Neutral
import org.lumen.release.version
import org.lumen.release.with

/** The recorded day with a site and with lists that were made of it. Then something goes wrong. */
class OffersCheckTest {
    private val day = Recorded()
    private val now = Instant.parse("2026-11-20T00:00:00Z")
    private val tags = day.out.mapTo(mutableListOf()) { it.tag }
    private val stops = mutableMapOf<String, String>()
    private val lists = HashMap<String, ByteArray>()
    private var leads = true
    private var page: String? = page("z9x-1.0.10", "z9x-1.0.11-beta9", "z9x-hb-1.0.9", "z9x-hb-1.0.10-beta16", "rs30-1.0.10-beta6", "play6-1.0.10")
    private val outside = object : Outside, Published by day {
        override fun tags() = tags
        override fun latest() = "z9x-1.0.10"
        override fun former(tag: String, name: String) = if (leads) file(tag, name) else null
        override fun list(name: String) = lists[name]
        override fun site() = page
        override fun stops(tag: String, name: String) = stops["$tag/$name"]
    }

    init {
        for (end in listOf("", ".sig")) {
            day.files["z9x-1.0.10/update-public-nogms.json$end"] = day.file("z9x", "update-public-nogms.json$end")
            day.files["hb/update-hb-nogms.json$end"] = day.file("z9x-hb", "update-hb-nogms.json$end")
        }
        publish()
    }

    private fun page(vararg shown: String) = "<ul class=\"rl\">${shown.joinToString("") { "<li><a href=\"https://github.com/Project-Lumen-OS/lumen-os/releases/tag/$it\" aria-label=\"x\"></a></li>" }}</ul><ul class=\"rl\"></ul>"
    /** Puts the lists of today out. */
    private fun publish(edit: (LiveList, JsonObject) -> JsonObject = { _, said -> said }) {
        val made = day.make(7)
        for (list in LiveList.entries) (edit(list, made.json(list)).pretty(1) + "\n").encodeToByteArray().let { lists[list.file] = it; lists["${list.file}.sig"] = Neutral.signature(it) }
    }

    private fun answers(source: Source, vararg models: String) = OffersCheck(Checkout.root, Checkout.models, outside, now, Certificate(Neutral.certificate)).answers(setOf(source), models.toSet())
    private fun said(source: Source, vararg models: String, state: State = State.WRONG) = OffersCheck.lines(answers(source, *models), state)

    @Test fun `on a good day everything is right for every program`() {
        for (source in Source.entries) assertWithMessage("$source").that(said(source, "g0082", "g0130", "g0155", "g0058")).isEmpty()
        assertThat(answers(Source.OTA, "g0082").map { "${it.asker}: ${it.choice} ${it.gets}" }).containsExactly("updater without Beta: stable 1.0.10", "updater with Beta: beta 1.0.11-beta9", "older updater, asks the release marked Latest: stable 1.0.10",
            "older updater, asks the former address of the repository: stable 1.0.10").inOrder()
        val live = answers(Source.LIVE, "g0082")
        assertThat(live.map { "${it.asker}: ${it.choice} ${it.gets} on ${it.stocks} for good on ${it.install}" }).containsExactlyElementsIn(listOf("1.0.3", "1.0.4 to 1.0.14", "1.0.15 and later").map { "Lumen OS Live $it: beta 1.0.11-beta9 on [v6.15.58, v6.15.62, v6.15.19] for good on [v6.15.58, v6.15.62]" }).inOrder()
        assertThat(answers(Source.OTA, "g0155", "g0058").map { it.why }).containsExactly("it has no release with updates yet", "it has no release with updates yet")
        assertThat(answers(Source.LIVE, "h0061").first { it.asker.endsWith(" 1.0.3") }.run { "$gets, $why" }).isEqualTo("nothing, these apps cannot read the row of this projector")
    }

    @Test fun `a list that nobody has renewed`() {
        publish { _, said -> said.with("models", said.tables("models").filter { it.text("model") != "G0130" }.map { row ->
            if (row.text("model") != "G0082") row else row.with("builds", row.tables("builds").map { it.with("version", "1.0.11-beta8") }).with("stock", listOf(jsonObject("version" to "v6.15.58", "install" to false), jsonObject("version" to "v6.15.62", "install" to true), jsonObject("version" to "v6.15.19", "install" to true)))
        }) }
        assertThat(said(Source.LIVE, "g0082").single()).isEqualTo("XGIMI Z9X (G0082), Lumen OS Live 1.0.3, Lumen OS Live 1.0.4 to 1.0.14, Lumen OS Live 1.0.15 and later: 1.0.11-beta8 and not 1.0.11-beta9. " +
            "the list is behind: beta 1.0.11-beta9 in place of 1.0.11-beta8, can be installed for good on v6.15.58, can be installed for good no more on v6.15.19")
        assertThat(said(Source.LIVE, "g0130").first { "(G0130)" in it }).contains("nothing and not 1.0.10-beta16. the list is behind: is new, beta 1.0.10-beta16, starts on v6.16.24 v6.17.12")
        publish { list, said -> if (list == LiveList.FIRST) said.with("serial", 6) else said }
        assertThat(said(Source.LIVE).single()).endsWith("the lists have different serials, so their publication has broken off")
        publish()
        lists["catalog-v2.json.sig"] = lists.getValue("catalog.json.sig")
        assertThat(said(Source.LIVE).single()).contains("catalog-v2.json has no right signature")
    }

    @Test fun `a publication that broke off between the release and the channel`() {
        val newest = day.out.single { it.tag == "z9x-hb-1.0.10-beta16" }
        day.out += HubRelease(0, "z9x-hb-1.0.10-beta17", false, true, newest.files.map { HubFile(0, it.name.replace("beta16", "beta17"), it.size, true, null, "") })
        // A stock that is younger than this release may stand behind it.
        assertThat(said(Source.OTA, "g0130").single()).startsWith("XGIMI Z9X HB (G0130 G0148 G0118), updater with Beta: 1.0.10-beta16 and not 1.0.10-beta17. z9x-hb-1.0.10-beta17 is out, and update-hb-test.json offers 1.0.10-beta16")
        // Lumen OS Live says what an installed system hears.
        assertThat(said(Source.LIVE, "g0130")).isEmpty()
        assertThat(said(Source.SITE, "g0130").single()).endsWith("1.0.10-beta16 and not 1.0.10-beta17. the site shows 1.0.10-beta16")
    }

    @Test fun `a beta that was taken back, and its channel was not`() {
        day.out.removeIf { it.tag == "z9x-hb-1.0.10-beta16" }
        assertThat(said(Source.GITHUB, "g0130")).isEmpty()
        assertThat(answers(Source.GITHUB, "g0130").last().run { "$gets. $why" }).isEqualTo("1.0.10-beta15. 1.0.10-beta16 was taken back")
        assertThat(said(Source.OTA, "g0130").single()).contains("1.0.10-beta16 was taken back, and update-hb-test.json still offers it. z9x-hb-1.0.10-beta16/lumen-os-hb-1.0.10-beta16-nogms-full-ota.zip is not out")
        assertThat(said(Source.LIVE, "g0130").single()).endsWith("It was taken back, and its channel was not")
        assertThat(said(Source.SITE, "g0130").single()).endsWith("the site shows 1.0.10-beta16, which was taken back")
    }

    @Test fun `a file that does not come, or that is another one`() {
        stops["z9x-1.0.11-beta9/lumen-os-1.0.11-beta9-nogms-full-ota.zip"] = "it does not come"
        assertThat(said(Source.OTA, "g0082").single()).isEqualTo("XGIMI Z9X (G0082), updater with Beta: 1.0.11-beta9. it does not come")
        day.change("z9x-1.0.10") { release -> HubRelease(0, release.tag, false, false, release.files.map { if (it.name.endsWith("-full-ota.zip")) HubFile(0, it.name, 1, true, null, "") else it }) }
        assertThat(said(Source.OTA, "g0082").first()).contains("z9x-1.0.10/lumen-os-1.0.10-nogms-full-ota.zip is another file than the channel says")
    }

    @Test fun `older systems still find their channel`() {
        day.files["hb/update-hb-nogms.json"] = null
        day.files["z9x-1.0.10/update-public-nogms.json"] = null
        assertThat(said(Source.OTA, "g0130", "g0082")).containsExactly(
            "XGIMI Z9X (G0082), older updater, asks the release marked Latest: nothing and not 1.0.10. update-public-nogms.json is not on z9x-1.0.10, and systems of that time find no update any more",
            "XGIMI Z9X HB (G0130 G0148 G0118), older updater, asks hb: nothing and not 1.0.9. update-hb-nogms.json is not on hb, and systems of that time find no update any more")
        leads = false
        assertThat(said(Source.OTA, "g0082").last()).endsWith("asks the former address of the repository: nothing and not 1.0.10. kmuradoff/lumen-os does not lead to this repository any more. Nobody may make a new one of this name")
    }

    @Test fun `an image that is no release is not public`() {
        assertThat(said(Source.GITHUB)).containsExactly("play6-1.0.7-diag2, releases: play6-1.0.7-diag2 and not nothing. it is public, and its name is no version of a release",
            "play6-1.0.7-kst1, releases: play6-1.0.7-kst1 and not nothing. it is public, and its name is no version of a release")
    }

    @Test fun `a model that the owner has closed is nowhere`() {
        val models = Checkout.with("devices/g0082/model.toml") { it.replace("decision = 'OPEN'", "decision = 'NEVER_PUBLISHED'") }
        val said = OffersCheck.lines(OffersCheck(Checkout.root, models, outside, now, Certificate(Neutral.certificate)).answers(setOf(Source.GITHUB), setOf("g0082")), State.WRONG)
        assertThat(said.single()).isEqualTo("XGIMI Z9X (G0082), releases: 1.0.10 and not nothing, 1.0.11-beta9 and not nothing. the owner has not opened this model (NEVER_PUBLISHED)")
    }

    @Test fun `the site may be a day late, and has to answer`() {
        val shown = page("z9x-1.0.10", "z9x-1.0.11-beta8")
        fun made(hours: Long) = day.change("z9x-1.0.11-beta9") { HubRelease(0, it.tag, false, true, it.files, now - Duration.ofHours(hours)) }
        page = shown
        made(3)
        assertThat(said(Source.SITE, "g0082")).isEmpty()
        assertThat(said(Source.SITE, "g0082", state = State.LATE).single()).endsWith("1.0.11-beta8 and not 1.0.11-beta9. the site shows 1.0.11-beta8, and it is made anew within a day")
        made(30)
        assertThat(said(Source.SITE, "g0082")).hasSize(1)
        page = page("z9x-1.0.11-beta9")
        assertThat(said(Source.SITE, "g0082").single()).endsWith("nothing and not 1.0.10. the site does not show it")
        page = null
        assertThat(said(Source.SITE).single()).endsWith("the site does not answer")
        page = "<html></html>"
        assertThat(said(Source.SITE).single()).endsWith("the page has no list of the newest releases")
    }

    @Test fun `the table has a cell for everything`() {
        val lines = OffersCheck.table(answers(Source.LIVE, "g0082")).lines()
        assertThat(lines.first().split('\t')).hasSize(11)
        assertThat(lines[1]).isEqualTo("right\tlive\tG0082\tXGIMI Z9X\tLumen OS Live 1.0.3\tbeta\t1.0.11-beta9\t1.0.11-beta9\tv6.15.58 v6.15.62 v6.15.19\tv6.15.58 v6.15.62\t-")
        assertThat(version("1.0.11-beta9")).isGreaterThan(version("1.0.10"))
    }
}
