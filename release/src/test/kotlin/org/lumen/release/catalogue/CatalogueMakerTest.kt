// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.models.Model
import org.lumen.models.Verdict
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.hex
import org.lumen.release.publish.HubRelease
import org.lumen.release.refusal
import org.lumen.release.sha256
import org.lumen.release.version

/** On a day whose releases are recorded with their real signatures. */
class CatalogueMakerTest {
    private val day = Recorded()
    private fun codes(catalogue: Catalogue) = catalogue.rows.map { it.code }
    private fun HubRelease.with(files: List<org.lumen.release.publish.HubFile> = this.files, draft: Boolean = this.draft) = HubRelease(id, tag, draft, beta, files)

    @Test fun `every model gets its newest beta, and a stable where no beta takes the stock`() {
        val made = day.make()
        assertThat(made.rows.flatMap { row -> row.builds.map { "${row.code} ${it.channel} ${it.tag} ${it.image} ${it.delivery} ${if (it.install) "install" else "-"} ${if (it.clears) "clears" else "-"} ${it.stocks.joinToString(",")}" } }).containsExactly(
            "G0058 stable play6-1.0.10 lumen-os-play6-1.0.10-nogms-system.img COMPUTER - - v1.7.116,v1.8.127",
            "G0082 beta z9x-1.0.11-beta9 lumen-os-1.0.11-beta9-nogms-system.img TRIAL install clears v6.15.58,v6.15.62,v6.15.19",
            "G0100 beta x50max-1.0.10-beta8 lumen-os-x50max-1.0.10-beta8-nogms-system.img TRIAL install - v1.2.64,v1.2.54",
            "G0111 beta x50-1.0.10-beta8 lumen-os-x50-1.0.10-beta8-nogms-system.img TRIAL install - v1.2.64,v1.2.54",
            "G0130 beta z9x-hb-1.0.10-beta16 lumen-os-hb-1.0.10-beta16-nogms-system.img TRIAL install clears v6.16.24,v6.17.12",
            "G0148 beta z9x-hb-1.0.10-beta16 lumen-os-hb-1.0.10-beta16-nogms-system.img TRIAL install clears v6.17.12",
            "G0155 beta rs30-1.0.10-beta6 system_dsu.img TRIAL - - v1.2.28,v1.1.42,v1.1.78,v1.1.66",
            "H0061 beta titannoir-1.0.10-beta15 lumen-os-titannoir-1.0.10-beta15-nogms-system.img TRIAL install clears v1.2.99,v1.2.54,v1.3.38",
            "H0062 beta titanpro-1.0.10-beta16 lumen-os-titanpro-1.0.10-beta16-nogms-system.img TRIAL install clears v1.2.99,v1.2.54,v1.3.38",
            "H0063 beta titanmax-1.0.10-beta16 lumen-os-titanmax-1.0.10-beta16-nogms-system.img TRIAL install clears v1.2.99,v1.2.54,v1.3.38")
        assertThat(day.said).containsAtLeast("G0082: a trial starts from the beta, and z9x-1.0.10 is for no stock", "G0118: z9x-hb-1.0.10-beta16 is an image for G0130 G0148", "G0114: there is no build, so it is not in the lists")
        for (list in LiveList.entries) AppRules.demand(made, list)
    }

    /** The next build takes them along, and with one that is too long nothing of its release would reach the app. */
    @Test fun `the app takes the note that each model has today`() {
        for (model in Checkout.models.all) for (key in model.keys(Model.CATALOG)) if (key.startsWith("note."))
            assertWithMessage("${model.id} $key").that(model.need(Model.CATALOG, key).length in 1..AppRules.NOTE).isTrue()
    }

    @Test fun `a row says what the files of its model say`() {
        val made = day.make()
        made.row("G0082").let { assertThat(it.stocks).containsExactly(Stock("v6.15.58", true), Stock("v6.15.62", true), Stock("v6.15.19", false)).inOrder(); assertThat(it.product).isEqualTo("Product_dapeng"); assertThat(it.checksSettings).isFalse() }
        made.row("G0148").let { assertThat(it.name).isEqualTo("XGIMI Z9X HB (G0148)"); assertThat(it.checksSettings).isTrue(); assertThat(it.refused.first().version).isEqualTo("v6.16.24"); assertThat(it.refused.first().en).contains("6.17.12") }
        made.row("H0062").let { assertThat(listOf(it.name, it.board, it.platform, it.product, it.controller)).containsExactly("XGIMI TITAN Noir Pro", "mt9681", "mt5877", "Product_dianahypro", "TI DLPC8455").inOrder()
            assertThat(it.certificates).containsExactly(Checkout.text("devices/h0062/certs/ota.x509.pem"), Checkout.text("devices/h0062/certs/ota_next.x509.pem")).inOrder() }
        assertThat(made.rows.associate { it.code to it.controller }.filterValues { it != null }.keys).containsExactly("G0100", "G0111", "H0061", "H0062", "H0063")
    }

    /**
     * Only the list of the newest apps has the row. Among them are those up to 1.0.17, which do not know the start: they show the row and refuse to begin. The release of that day was one for a
     * computer.
     */
    @Test fun `a stock that cannot start a trial says how it is started`() {
        val old = day.make().row("G0058")
        assertThat(old.start).isNull()
        assertThat(LiveList.entries.filter { it.takes(old) }).hasSize(3)
        val row = old.copy(start = Jump.of(Checkout.models["g0058"]), builds = old.builds.map { it.copy(delivery = Delivery.TRIAL) })
        assertThat(LiveList.entries.filter { it.takes(row) }).containsExactly(LiveList.THIRD)
        val said = row.json(LiveList.THIRD).getAsJsonObject("start")
        assertThat(said.keySet()).containsExactly("route", "module", "size", "sha256", "args", "kernels", "keep", "metadata")
        assertThat("${said["route"]} ${said["keep"]} ${said["metadata"]}").isEqualTo("\"jump\" [\"debugserver\",\"gmpf_main\"] \"cache\"")
        assertThat(said["args"].asJsonArray.map { it.asString }).contains("mma_keep=1")
        assertThat(Jump.of(Checkout.models["g0111"])).isNull()
        for ((good, bad) in listOf("route = 'jump'" to "route = 'walk'", "wdt=60" to "wdt=60;reboot", "metadata = 'cache'" to "metadata = '../x'", "size = '" to "size = '-", "keep = '" to "keep = '/bin/x ", "[start]" to "[start]\nmore = 'x'",
            // The app throws its whole list away for any of these.
            "prepare=keepmmc" to "prepare=keep_mmc", "prepare=keepmmc" to "prepare=keep.mmc", "wdt=60" to "wdt=${"6".repeat(25)}", "wdt=60" to "_wdt=60", "wdt=60" to "Wdt=60", "keep = 'debugserver" to "keep = 'DebugServer",
            "metadata = 'cache'" to "metadata = '0cache'", "metadata = 'cache'" to "metadata = 'c'", "size = '89508'" to "size = '4194305'", "build-inputs-1/" to "build..1/"))
            assertWithMessage(bad).that(refusal { Jump.of(Checkout.with(PLAY6) { text -> text.also { assertThat(it).contains(good) }.replace(good, bad) }["g0058"]) }).contains("[start]")
    }

    /** The two decisions about a stock do not follow from each other: where nobody may install yet, people start Lumen OS Live all the same (AURA 3 Max and both MIRA). */
    @Test fun `every projector can start what its model opens, and install what its model says, and nothing else`() {
        val maker = day.maker()
        var started = 0
        for (model in Checkout.models.built) for (code in model.codes) {
            val opened = model.release.starts.filter { it.code == code }.map { it.stock }
            val row = maker.row(model, code)
            assertWithMessage(code).that(row?.stocks.orEmpty().map { it.version }).isEqualTo(opened)
            assertWithMessage(code).that(row?.stocks.orEmpty().filter { it.install }.map { it.version }).containsExactlyElementsIn(model.release.install.filter { it.code == code && it.verdict == Verdict.LIVE }.map { it.stock })
            assertWithMessage(code).that(row?.refused.orEmpty().map { it.version }.filter { it in opened }).isEmpty()
            started += opened.size
        }
        assertThat(started).isAtLeast(60)
        assertThat(listOf("g0104", "g0109", "g0110").flatMap { id -> maker.row(Checkout.models[id], id.uppercase())!!.stocks }).containsNoneOf(Stock("v1.3.1", true), Stock("v1.4.3", true))
    }

    /** The module lies on a release beside the images. Without it, or with another one there, every owner would be offered a start that ends in an error. */
    @Test fun `a start is offered only while its module answers with the size and the digest of the model`() {
        val module = "a module".encodeToByteArray()
        val models = Checkout.with(PLAY6) { text -> text.replace("size = '89508'", "size = '${module.size}'").replace(Regex("(?m)^sha256 = '[0-9a-f]{64}'$"), "sha256 = '${sha256(module).hex()}'") }
        // That release as one that Lumen OS Live starts.
        day.change("play6-1.0.10") { it.with(files = it.files.filterNot { file -> file.name.endsWith("-installer.zip") }) }
        day.images["ef0e349d937194efed50528bfb45dfe7d1b19d40796f0da08d33d1a0b1d65407"] = ImageFacts(installer = true, readsStock = true, models = listOf("G0058", "G0066", "G0080"))
        val asked = mutableListOf<String>()
        fun made(others: Boolean = false, answer: ByteArray?): Catalogue {
            day.files["build-inputs-1/lumen_kexec.ko"] = answer
            val published = object : Published by day { override fun file(tag: String, name: String) = day.file(tag, name).also { if (name.endsWith(".ko")) asked += "$tag/$name" } }
            return CatalogueMaker(Checkout.root, models, published, day.said::add).make(1, others)
        }
        val offered = made(answer = module)
        assertThat(offered.rows.filter { it.start != null }.map { it.code }).containsAtLeast("G0058", "G0066", "G0080")
        assertWithMessage("once for all codes").that(asked).containsExactly("build-inputs-1/lumen_kexec.ko")
        assertThat(refusal { made(answer = null) }).isEqualTo("build-inputs-1/lumen_kexec.ko is not there, and a trial starts with it")
        for (other in listOf("a modulE", "a module of another length")) assertThat(refusal { made(answer = other.encodeToByteArray()) }).startsWith("build-inputs-1/lumen_kexec.ko has ${other.length} bytes")
        // The other models do not wait for it.
        val rest = made(others = true, answer = null)
        assertThat(rest.stay).containsExactly("G0058", "G0066", "G0080")
        assertThat(codes(rest)).contains("G0082")
        // Nobody asks for it while no build starts by a jump.
        asked.clear()
        Recorded().let { CatalogueMaker(Checkout.root, models, object : Published by it { override fun file(tag: String, name: String) = it.file(tag, name).also { asked += name } }) {}.make(1) }
        assertThat(asked.filter { it.endsWith(".ko") }).isEmpty()
    }

    /** What a computer wrote has no update, and its channel is not there. */
    @Test fun `the releases before the first update are offered by themselves`() {
        assertThat(Checkout.models["g0058"]["catalog", "updates_from"]).isEqualTo("1.0.11-beta1")
        assertThat(day.make().row("G0058").builds.map { it.tag }).containsExactly("play6-1.0.10")
        assertThat(refusal { CatalogueMaker(Checkout.root, Checkout.with("devices/g0058/model.toml") { it.replace("updates_from = '1.0.11-beta1'\n", "") }, day) {}.make(1) }).contains("update-play6-nogms.json is not there")
    }

    @Test fun `a stock that was opened after the build is not in the row yet`() {
        assertThat(Checkout.models["g0111"].stocks).contains("v1.3.38")
        assertThat(day.make().row("G0111").stocks.map { it.version }).containsExactly("v1.2.64", "v1.2.54")
        assertThat(day.said).contains("G0111: no build is for v1.3.38 yet")
    }

    @Test fun `what a build cannot do yet is said by its own sources and not by those of today`() {
        val file = "devices/g0082/model.toml"
        fun said(edit: (String) -> String): Map<String, String> = Recorded().also { it.sources["z9x-1.0.11-beta9/$file"] = edit(Checkout.text(file)) }.make().row("G0082").note
        assertThat(said { it.replace("[catalog]\n", "[catalog]\n'note.ru' = 'Пока без звука.'\n'note.en' = 'No sound yet.'\n") }).containsExactly("en", "No sound yet.", "ru", "Пока без звука.").inOrder()
        assertThat(said { it }).isEmpty()
        // A file of the time before the families, which no program reads as a whole any more.
        assertThat(said { "[facts]   # given by more than one kind\n[device]\ncodename = { fact = 'codename' }\n[catalog]\n'note.en' = \"It's quiet.\"\n" }).containsExactly("en", "It's quiet.")
        assertThat(refusal { said { "'note.en' = [ 'No' ]\n" } }).isEqualTo("g0082: a note of z9x-1.0.11-beta9 cannot be read: 'note.en' = [ 'No' ]")
    }

    @Test fun `nobody is offered a start on a stock that nobody here has read, and its owner reads what helps`() {
        // A newer one than all that is known stands in no file now.
        val made = CatalogueMaker(Checkout.root, Checkout.with(HB) { it.replace(LEFTOVERS, "$LEFTOVERS\nunread = 'v6.18.3'") }, day) {}.make(1)
        fun words(code: String, stock: String) = made.row(code).let { row -> assertThat(row.stocks.map { it.version }).doesNotContain(stock); row.refused.single { it.version == stock } }
        words("G0111", "v1.1.38").let { assertThat(it.en).startsWith("Lumen OS needs XGIMI firmware 1.2.64, and this projector has 1.1.38. Update"); assertThat(it.ru).contains("нужна прошивка XGIMI 1.2.64, а на проекторе стоит 1.1.38") }
        // 1.3.38 is opened, but the build that is out does not take it yet: nobody is sent there.
        assertThat(words("G0111", "v1.2.80").en).startsWith("Lumen OS does not know XGIMI firmware 1.2.80 yet.")
        // No advice to go back to an older one.
        for (code in listOf("G0130", "G0148")) words(code, "v6.18.3").let { assertThat(it.en).containsMatch("^Lumen OS does not know XGIMI firmware 6.18.3 yet. It works with 6[.]17[.][0-9]+[.] Please do not put an older"); assertThat(it.ru).contains("не знает прошивку XGIMI 6.18.3") }
        for (row in made.rows) for (one in row.refused) for (text in listOf(one.en, one.ru)) { assertThat(text.length).isAtMost(400); assertThat(text).doesNotContainMatch("[\u2014\u2013;]") }
    }

    @Test fun `nobody is offered an installation of a release of Lumen OS Live alone, whatever its image has inside`() {
        day.say("G0155") { it.copy(installer = true) }
        val made = day.make()
        assertThat(made.row("G0155").stocks.any { it.install }).isFalse()
        assertThat(made.row("G0155").builds.single().run { install || clears }).isFalse()
        assertThat(made.row("G0082").builds.single().install).isTrue()
    }

    @Test fun `a release counts only with the signatures of its model`() {
        fun wrong(edit: (Recorded) -> Unit) = refusal { Recorded().also(edit).make() }
        assertThat(wrong { it.files["z9x-1.0.11-beta9/SHA256SUMS.sig"] = it.file("play6-1.0.10", "SHA256SUMS.sig") }).isEqualTo("z9x-1.0.11-beta9/SHA256SUMS is not there or has no signature of its model")
        assertThat(wrong { it.files["rs30-1.0.10-beta6/SHA256SUMS"] = "${"0".repeat(64)}  system_dsu.img\n".encodeToByteArray() }).startsWith("rs30-1.0.10-beta6/SHA256SUMS")
        assertThat(wrong { for (name in listOf("SHA256SUMS", "SHA256SUMS.sig")) it.files["titannoir-1.0.10-beta15/$name"] = it.file("titanpro-1.0.10-beta16", name) }).startsWith("titannoir-1.0.10-beta15/SHA256SUMS")
        assertThat(wrong { it.files["x50/update-x50-beta.json"] = null }).startsWith("g0111: update-x50-beta.json is not there, and x50-1.0.10-beta8 is not the first release with updates")
        assertThat(wrong { it.files["x50/update-x50-beta.json.sig"] = null }).isEqualTo("x50/update-x50-beta.json has no signature of its model")
    }

    @Test fun `the lists say what the channels say, and one that offers a release that is not there stops them`() {
        day.out += day.out.single { it.tag == "z9x-hb-1.0.10-beta16" }.let { HubRelease(0, "z9x-hb-1.0.10-beta17", false, true, it.files.map { file -> Recorded.file(file.name.replace("beta16", "beta17"), file.size) }) }
        assertThat(day.make().row("G0130").builds.single().tag).isEqualTo("z9x-hb-1.0.10-beta16")
        assertThat(day.said).contains("g0130: z9x-hb-1.0.10-beta17 is out, and update-hb-test.json still offers 1.0.10-beta16, so the lists stay at what the channels offer")
        day.out.removeIf { it.tag == "z9x-hb-1.0.10-beta16" }
        val why = "g0130: update-hb-test.json offers 1.0.10-beta16, and there is no such release that people can take"
        assertThat(refusal { day.make() }).isEqualTo(why)
        // The rows of this one projector stay as they are, and nobody else waits for it.
        val before = Recorded().make().json(LiveList.THIRD)
        val made = day.maker().make(2, others = true)
        assertThat(made.stay).containsExactly("G0130", "G0148", "G0118")
        assertThat(day.said).contains("STAYS G0130 G0148 G0118: $why")
        assertThat(ListChanges.of(before, made.json(LiveList.THIRD, before))).isEmpty()
        assertThat(ListChanges.of(before, made.json(LiveList.THIRD))).containsExactly("G0130: is gone", "G0148: is gone")
    }

    @Test fun `whoever asks for one model leaves the rows of all others as they are`() {
        val before = Recorded().make().json(LiveList.THIRD)
        // Something else is out now for two models.
        for (release in day.out.toList()) if (release.tag.startsWith("rs30-") || release.tag.startsWith("x50-")) day.change(release.tag) { it.with(draft = true) }
        day.files["x50/update-x50-beta.json"] = null
        fun changed(only: Set<String>?): Set<String> = day.maker().make(2, others = true, only = only).let { ListChanges.of(before, it.json(LiveList.THIRD, before)) }.map { it.substringBefore(':') }.toSet()
        assertThat(changed(null)).containsExactly("G0111", "G0155")
        assertThat(changed(setOf("g0111"))).containsExactly("G0111")
        assertThat(changed(setOf("g0082"))).isEmpty()
    }

    /** The S9 of Dangbei stands only in the list of the new apps: an older list has none of its rows, and keeps all that it has. */
    @Test fun `a list that has nothing of the model that is asked for stays as it is`() {
        val all = Recorded().make()
        val none = Catalogue(2, emptyList(), all.makers, stay = codes(all).toSet())
        for (list in LiveList.entries) {
            val before = all.json(list)
            AppRules.demand(none, list, before)
            assertThat(ListChanges.of(before, none.json(list, before))).isEmpty()
            assertThat(refusal { AppRules.demand(none, list) }).contains("a list without a row")
        }
    }

    @Test fun `a row keeps its place in the list when it alone is renewed`() {
        val before = Recorded().make().json(LiveList.THIRD)
        val made = day.maker().make(2, others = true, only = setOf("g0111")).json(LiveList.THIRD, before)
        assertThat(ListChanges.rows(made).keys.toList()).isEqualTo(ListChanges.rows(before).keys.toList())
    }

    @Test fun `a release without its image or a draft is no build, and an image has whole blocks`() {
        for (release in day.out.toList()) if (release.tag.startsWith("rs30-")) day.change(release.tag) { it.with(files = it.files.filter { file -> file.name != "system_dsu.img" }) }
        for (release in day.out.toList()) if (release.tag.startsWith("x50-")) day.change(release.tag) { it.with(draft = true) }
        day.files["x50/update-x50-beta.json"] = null
        assertThat(codes(day.make())).containsNoneOf("G0155", "G0111")
        assertThat(day.said).contains("g0155: rs30-1.0.10-beta6 has no lumen-os-rs30ultramaxflagship-1.0.10-beta6-nogms-system.img with its signed sums, so it is no build")
        day.change("z9x-1.0.11-beta9") { it.with(files = it.files.map { file -> if (file.name.endsWith(".img")) Recorded.file(file.name, file.size + 512) else file }) }
        assertThat(refusal { day.make() }).contains("an image has whole blocks")
    }

    @Test fun `a trial needs an image that can be read and that reads the files of the stock`() {
        fun wrong(edit: (ImageFacts) -> ImageFacts?) = refusal { Recorded().also { it.say("G0082", edit) }.make() }
        assertThat(wrong { it.copy(readsStock = false) }).startsWith("G0082: a trial of z9x-1.0.11-beta9 does not read the files of the stock")
        assertThat(wrong { null }).startsWith("z9x-1.0.11-beta9/lumen-os-1.0.11-beta9-nogms-system.img cannot be read")
        assertThat(refusal { Recorded().also { it.images.clear() }.make() }).startsWith("nobody has looked into")
    }

    @Test fun `an image is offered to the models that it names and to nobody else`() {
        day.say("G0148") { it.copy(models = listOf("G0130", "G0118")) }
        val made = day.make()
        assertThat(codes(made)).containsAtLeast("G0130", "G0118")
        assertThat(codes(made)).doesNotContain("G0148")
        assertThat(made.row("G0118").name).isEqualTo("XGIMI Z9X Flagship (G0118)")
        day.say("G0082") { it.copy(models = emptyList()) }
        assertThat(codes(day.make())).doesNotContain("G0082")
        assertThat(day.said).contains("G0082: z9x-1.0.11-beta9 is an image for no model")
    }

    @Test fun `a trial starts from the beta, and a stable only where no beta goes`() {
        fun build(beta: Boolean, delivery: Delivery, vararg stocks: String) = Build(version("1.0.10"), beta, delivery, if (beta) "b" else "s", "i", 4096, "x", false, false, stocks.toList())
        val maker = CatalogueMaker(Checkout.root, Checkout.models, object : Published by day { override fun look(tag: String, image: String, size: Long, sha256: String) = ImageFacts(false, true, listOf("G0001")) }) {}
        fun kept(vararg builds: Build) = maker.trials("G0001", builds.toList()).map { "${it.tag} ${it.stocks.joinToString(",")}" }
        val (trial, computer) = Delivery.entries
        assertThat(kept(build(false, trial, "1", "2"), build(true, trial, "1", "2"))).containsExactly("b 1,2")
        assertThat(kept(build(false, trial, "1", "2", "3"), build(true, trial, "2"))).containsExactly("s 1,3", "b 2").inOrder()
        assertThat(kept(build(false, trial, "1"))).containsExactly("s 1")
        assertThat(kept(build(false, computer, "1"), build(true, computer, "1"))).containsExactly("s 1", "b 1").inOrder()
        assertThat(kept(build(false, trial, "1"), build(true, computer, "1"))).containsExactly("s 1", "b 1").inOrder()
    }

    @Test fun `what stands in the files of a model has to be known`() {
        fun wrong(edit: (String) -> String) = refusal { CatalogueMaker(Checkout.root, Checkout.with(HB, edit), day) {}.make(1) }
        assertThat(wrong { it.replace("[catalog]\n", "[catalog]\nnotes = 'x'\n") }).isEqualTo("devices/g0130/model.toml: [catalog] notes is no key")
        assertThat(wrong { it.replace(LEFTOVERS, "$LEFTOVERS\nunread = 'v6.17.12'") }).contains("[catalog] unread has v6.17.12, and vendor_firmware has it too")
        assertThat(wrong { it.replace(LEFTOVERS, "$LEFTOVERS\nunread = 'newest'") }).contains("[catalog] unread has the versions of stocks, not newest")
        assertThat(wrong { it.replace("config_check = 'yes'", "config_check = 'no'") }).contains("config_check is yes or left out, not no")
        assertThat(wrong { it.replace("leftovers_cleared_from = '1.0.10-beta12'", "leftovers_cleared_from = 'beta12'") }).contains("leftovers_cleared_from is a version, not beta12")
        assertThat(wrong { it.replace("[installer]\n", "[installer]\nstatus = 'open'\n") }).contains("status is supported or not_yet, not open")
        assertThat(wrong { text -> text.lines().filterNot { it.startsWith("refused_G0148_") || it.startsWith("'refused_G0148_") }.joinToString("\n") }).contains("refused_G0148_v6.16.24_en")
        assertThat(wrong { it.replace(Regex("(refused_G0148_v6.16.24_en'? = ')"), "$1One; ") }).contains("has a long dash or a semicolon")
    }

    @Test fun `the guides link the files that a projector goes back with`() {
        val guides = Guides.of(Checkout.root)
        for (row in day.make().rows) {
            val page = guides.of(Checkout.models.built.single { row.code in it.codes }) ?: continue
            // Some pages only lead to another one.
            val text = Checkout.text("${Guides.FOLDER}/$page/en.md").takeIf { WayBack.SERVER in it } ?: continue
            for (file in checkNotNull(row.wayBack).files) assertWithMessage(row.code).that(text).contains(file.url)
        }
    }

    private companion object {
        const val HB = "devices/g0130/model.toml"
        const val PLAY6 = "devices/g0058/model.toml"
        const val LEFTOVERS = "leftovers_cleared_from = '1.0.10-beta12'"
    }
}
