// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.storelist

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.nio.file.Files
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.lumen.imageplan.Here
import org.lumen.imageplan.approval.CoreTable
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.approval.StoreTable
import org.lumen.imageplan.storelist.StoreLab.Companion.build
import org.lumen.imageplan.storelist.StoreLab.Companion.entry
import org.lumen.imageplan.storelist.StoreLab.Companion.texts

/** The judge of the lists, asked with the real ones. The fault that counts most: a list that has lost or changed something that nobody has named, which every projector would believe. */
internal class StoreChangeTest {
    private val lab = StoreLab(Here.checkout)
    private val live = lab.live
    private fun problems(next: StoreSet, press: StorePress = lab.press(), before: StoreSet = live, older: List<StoreSet> = emptyList(), images: List<StoreSeen>? = null, sealed: Boolean = true) =
        StoreChange(before, next, press, StoreLab.MODULE, lab.keys, { older.asSequence() }, images, sealed).problems()
    /** That exactly this is wrong when [edit] has spoiled the good lists. */
    private fun wrong(words: String, press: StorePress = lab.press(), edit: (JsonObject) -> Unit) = problems(lab.next(edit = edit), press).let { said -> assertWithMessage("$said").that(said.any { words in it }).isTrue() }

    @Test fun `a real list is read and written with the same bytes`() {
        for (list in listOf(live.v3, live.v4)) assertThat(StoreList.write(list.said).encodeToByteArray()).isEqualTo(list.bytes)
        assertThat(live.v3.serial to live.v4.serial).isEqualTo(13L to 106L)
    }

    @Test fun `the lists of a press may go out`() {
        assertThat(problems(lab.next())).isEmpty()
        assertThat(problems(lab.next(), images = StoreLab.MODELS.flatMap { listOf(StoreSeen(it, 1_001_034, 7), StoreSeen(it, 1_001_037, 16)) })).isEmpty()
        // a list in which nothing changes may only keep its bytes, and v4 has to change
        assertThat(problems(live)).containsExactly("v4 has the serial 106, and 106 is out")
    }

    @Test fun `what nobody has named stays as it is`() {
        fun JsonObject.drop(id: String) = getAsJsonArray("modules").let { all -> all.remove(all.first { it.asJsonObject.get("id").asString == id }) }
        wrong("v4: nobody has named airplay, and it is gone") { it.drop("airplay") }
        wrong("v4: nobody has named airplay, and it is another one") { it.entry("airplay").addProperty("developer", "Somebody") }
        wrong("v4: nobody has named netapi, and it is another one") { it.build("netapi", "g0111").addProperty("size", 7) }
        wrong("v4: nobody has named fan, and it is new", lab.press("core")) { }
        wrong("v4: nobody has named core-host, and it is another one", lab.press("fan")) { }
        wrong("the entries of v4 stand in another order") { said -> said.getAsJsonArray("modules").let { all -> all.add(all.remove(0)) } }
        wrong("v4 has another head") { it.addProperty("format", 3) }
        wrong("v4 has another head") { it.addProperty("more", 1) }
        // of a named entry the other projectors
        wrong("v4: core-host: nobody has named g0170, and its builds are other ones") { it.build("core-host", "g0170").addProperty("size", 7) }
        wrong("v4: core-host: nobody has named h0061, and its builds are other ones", lab.press("fan core", "g0111", "g0100")) { }
        wrong("v4: core-host has another head") { it.entry("core-host").add("summary", texts("Something else.")) }
        val v3 = StoreSet(lab.list(live.v3, 20) { it.entry("clipguard").addProperty("icon", "x") }, lab.next().v4)
        assertThat(problems(v3)).containsExactly("v3: nobody has named clipguard, and it is another one")
    }

    @Test fun `the serials only grow`() {
        assertThat(problems(lab.next(106))).containsAtLeast("v4 has another content and the serial 106, and 106 is out", "v4 has the serial 106, and 106 is out")
        assertThat(problems(lab.next(105)).first()).contains("the serial 105, and 106 is out")
        assertThat(problems(StoreSet(lab.list(live.v3, 110), lab.next().v4))).containsExactly("the serial of v4, 110, is not above the one of v3, 110")
        assertThat(problems(StoreSet(lab.list(live.v3, 12), lab.next().v4))).containsExactly("v3 has another content and the serial 12, and 13 is out")
        // A Store never goes back, so a serial that is far too high would be the last one that it takes.
        assertThat(problems(lab.next(1106))).isEmpty()
        assertThat(problems(lab.next(1107))).containsExactly("v4 has the serial 1107, more than 1000 above 106")
        assertThat(problems(lab.next(999_999_999))).containsExactly("v4 has the serial 999999999, more than 1000 above 106")
        assertThat(problems(StoreSet(lab.list(live.v3, 1014), lab.next(1106).v4))).containsExactly("v3 has the serial 1014, more than 1000 above 13")
        val loose = StoreList(lab.next().v4.said.toString().encodeToByteArray())
        assertThat(problems(StoreSet(live.v3, loose))).containsExactly("v4 is not written as the lists before it")
    }

    @Test fun `a new build is one of the fixed form, with the key of its kind`() {
        fun fan(words: String, edit: (JsonObject) -> Unit) = wrong(words) { edit(it.build("fan", "g0111")) }
        fun core(words: String, edit: (JsonObject) -> Unit) = wrong(words) { edit(it.build("core-host", "g0111")) }
        fan("has the signer ") { it.addProperty("signer", lab.keys("g0111")) }
        core("has the signer ") { it.addProperty("signer", StoreLab.MODULE) }
        core("has the signer ") { it.addProperty("signer", lab.keys("g0100")) }
        for (url in listOf("https://api.lumen-os.net/store/v3/apk/fan/../x.apk", "https://example.org/store/v3/apk/fan/fan-1.apk", "https://api.lumen-os.net/store/v3/apk/fan/fan-2.apk")) fan("has the address $url") { it.addProperty("url", url) }
        core("has the address") { it.addProperty("url", "${StoreChange.PLACE}/apk/core-host/core-host-6-g0100.apk") }
        fan("no digest") { it.addProperty("sha256", "x") }
        fan("other keys than a build") { it.addProperty("colour", "red") }
        fan("other keys than a build") { it.remove("min_core") }
        fan("min_os_code is no number") { it.addProperty("min_os_code", "1") }
        core("has the version 4, and 4 is out") { it.addProperty("version_code", 4) }
        core("no Lumen Core of one model") { it.add("permissions", JsonArray()) }
        fan("a picture that is none") { it.add("art", org.lumen.imageplan.jsonObject("url" to "https://example.org/a.png", "sha256" to "0".repeat(64), "size" to 1)) }
        wrong("is app org.lumen.other, and it has to be the module") { said -> said.entry("fan").let { it.addProperty("kind", "app"); it.addProperty("package", "org.lumen.other") } }
        wrong("other keys than an entry") { it.entry("fan").addProperty("access", "free") }
        wrong("g0111 gets 2 new builds") { it.entry("fan").getAsJsonArray("builds").add(lab.fan(listOf("g0111"), code = 2)) }
        wrong("v4: core-host: g0111 loses its last build") { said -> said.entry("core-host").getAsJsonArray("builds").let { all -> all.filter { "g0111" in it.asJsonObject.getAsJsonArray("models").map { m -> m.asString } }.forEach(all::remove) } }
        // a version that a chosen projector cannot see any more may go
        assertThat(problems(lab.next { said -> said.entry("core-host").getAsJsonArray("builds").let { all -> all.remove(all.last { "g0111" in it.asJsonObject.getAsJsonArray("models").map { m -> m.asString } }) } })).isEmpty()
        assertThat(problems(StoreSet(live.v3, lab.next { it.build("fan", "g0111").addProperty("url", "${StoreChange.PLACE}/apk/clipguard/clipguard-6.apk") }.v4))).contains("${StoreChange.PLACE}/apk/clipguard/clipguard-6.apk has two different files")
    }

    @Test fun `a text that the Store would refuse`() {
        fun fan(words: String, said: JsonObject) = wrong(words) { it.build("fan", "g0111").add("changes", said) }
        fan("changes in ru has 401 signs", texts("a", "б".repeat(401)))
        // 390 letters and six signs of two units each
        fan("changes in en has 402 signs", texts("a".repeat(390) + "\uD83C\uDF00".repeat(6)))
        fan("changes in en has a long dash", texts("one \u2014 two"))
        fan("changes in en has 1 signs", texts(" "))
        fan("changes has not both languages", org.lumen.imageplan.jsonObject("en" to "a"))
        wrong("fan summary has not both languages") { it.entry("fan").add("summary", org.lumen.imageplan.jsonObject("ru" to "а")) }
        assertThat(problems(lab.next { it.build("fan", "g0111").add("changes", texts("a".repeat(400))) })).isEmpty()
    }

    @Test fun `the first Store gets no new Lumen Core`() {
        val v3 = lab.list(live.v3, 20) { said -> said.entry("core-host").getAsJsonArray("builds").add(lab.core("g0111")) }
        assertThat(problems(StoreSet(v3, lab.next().v4))).containsExactly("v3: core-host is new there, and the first Store installs a Lumen Core without asking")
    }

    @Test fun `the way back is a state that somebody has signed before`() {
        val out = lab.next()
        val back = StoreSet(live.v3, lab.list(live.v4, 111))
        fun problems(next: StoreSet, words: String = "fan core", older: List<StoreSet> = listOf(out, live), images: List<StoreSeen>? = null, vararg models: String = StoreLab.MODELS) = problems(next, lab.press(words, *models, back = true), out, older, images)
        assertThat(problems(back)).isEmpty()
        assertThat(problems(back, older = listOf(out)).first()).contains("no signed list has had these builds for g0100")
        assertThat(problems(back, "fan").first()).contains("nobody has named core-host")
        assertThat(problems(back, models = arrayOf("g0111")).first()).isEqualTo("v4: fan is gone for g0100 h0061 h0062 h0063 too")
        val images = StoreLab.MODELS.map { StoreSeen(it, 1_001_037, 16) }
        val core = StoreSet(live.v3, lab.list(out.v4, 111) { it.entry("core-host").add("builds", live.v4.said.deepCopy().entry("core-host").get("builds")) })
        assertThat(problems(core, "core", images = images)).containsExactly("v4: fan needs Lumen Core 17, and ${StoreLab.MODELS.joinToString(" ")} can get none. Take fan back too")
        // a list that is not the one of before
        assertThat(problems(StoreSet(live.v3, lab.list(live.v4, 111) { it.build("core-host", "g0111").addProperty("size", 7) })).first()).contains("no signed list has had these builds for g0111")
    }

    @Test fun `a module without the Lumen Core that it needs`() {
        val images = StoreLab.MODELS.map { StoreSeen(it, 1_001_037, 16) }
        val alone = StoreSet(live.v3, lab.list(live.v4, 110) { said -> said.getAsJsonArray("modules").let { all -> all.add(lab.entry()) } })
        assertThat(problems(alone, lab.press("fan"), images = images)).containsExactly("v4: fan needs Lumen Core 17, and ${StoreLab.MODELS.joinToString(" ")} can get none. Bring core too")
    }

    // ---- where the lists come from

    private val certificate = CertificateFactory.getInstance("X.509").generateCertificate(Files.newInputStream(Here.checkout.resolve("keys/public/lumen-module.x509.pem"))) as X509Certificate
    private val out = HashMap<String, ByteArray>().also { all ->
        for ((name, list, said) in listOf(Triple("v3", live.v3, live.signatures!!.first), Triple("v4", live.v4, live.signatures.second))) { all["S/$name/catalog.json"] = list.bytes; all["S/$name/catalog.json.sig"] = said }
    }
    private fun sets() = StoreSets(certificate, "S", "R", out::get)
    private fun lay(serial: Long, set: StoreSet) = listOf(3 to (set.v3 to live.signatures!!.first), 4 to (set.v4 to live.signatures.second)).forEach { (format, both) -> StoreSets.name(format, serial).let { out["R/$it"] = both.first.bytes; out["R/$it.sig"] = both.second } }
    private fun names(vararg serials: Long) = serials.flatMap { serial -> listOf(3, 4).flatMap { listOf(StoreSets.name(it, serial), "${StoreSets.name(it, serial)}.sig") } }

    @Test fun `only what the key of the modules has signed counts`() {
        assertThat(sets().live().same(live)).isTrue()
        assertThat(sets().newest(emptyList()).serial).isEqualTo(106)
        lay(106, live)
        assertThat(sets().newest(names(106)).same(live)).isTrue()
        assertThat(sets().all(names(106)).map { it.serial }.toList()).containsExactly(106L)
        // Another list under the same signature, on the release and on the server.
        lay(110, lab.next())
        assertThrows<StoreUnread> { sets().newest(names(106, 110)) }
        out["S/v4/catalog.json"] = lab.next().v4.bytes
        assertThrows<StoreUnread> { sets().live() }
        out -= "S/v4/catalog.json"
        assertThrows<StoreUnread> { sets().live() }
    }

    @Test fun `a set that is not whole yet is none`() {
        assertThat(StoreSets.serials(names(106, 110) + "fan-1.apk")).containsExactly(110L, 106L).inOrder()
        for (name in names(110)) assertWithMessage(name).that(StoreSets.serials(names(106, 110) - name)).containsExactly(106L)
    }

    // ---- what a press means

    private fun refused(words: String, block: () -> Unit) = assertThat(assertThrows<IllegalArgumentException>(block)).hasMessageThat().contains(words)

    @Test fun `the words of a press are entries for its projectors`() {
        fun said(press: StorePress) = press.offers.map { "${it.item.id} ${it.models.joinToString(" ")}" }
        assertThat(said(lab.press())).containsExactly("fan ${StoreLab.MODELS.joinToString(" ")}", "core-host ${StoreLab.MODELS.joinToString(" ")}").inOrder()
        assertThat(said(lab.press("core", "g0111", "g0063", "g0130"))).containsExactly("core g0063 g0130", "core-host g0111").inOrder()
        assertThat(lab.press("fan").cores).isEmpty()
        refused("fan is not for g0063") { lab.press("fan", "g0111", "g0063") }
        refused("has no Lumen Core for g0058") { lab.press("core", "g0111", "g0058") }
        refused("has no core-host. It may bring out fan core") { lab.press("core-host") }
        refused("has no airplay") { lab.press("airplay") }
        refused("names what goes out, each once") { lab.press("fan fan") }
        refused("names what goes out, each once") { lab.press(" ") }
        // The way back may take all of them, and each entry those that it can be for.
        assertThat(said(lab.press("fan core", "g0111", "g0063", "g0058", back = true))).containsExactly("fan g0111", "core g0063", "core-host g0111").inOrder()
    }

    @Test fun `the table of the checkout`() {
        val table = StoreTable.read(Files.readString(Here.checkout.resolve(StoreTable.FILE)))
        val recipes = CoreTable(Files.readString(Here.checkout.resolve(CoreTable.FILE))).recipes.values.toSet()
        assertThat(recipes).containsAtLeastElementsIn(table.items.values.flatMap { it.recipes })
        for ((old, new, words) in listOf(Triple("kind = \"module\"", "kind = \"app\"", "has a kind"), Triple("modules = \"1", "modules = \"x", "a full commit"), Triple("[\"host\"]", "[\"core\"]", "two Lumen Cores"), Triple("[\"host\"]", "[]", "names no recipe"),
            Triple("package = \"org.lumen.module.fan\"", "package = \"org.lumen.module.fan\"\nkey = \"x\"", "says")))
            refused(words) { StoreTable.read(StoreLab.TABLE.replace(old, new)) }
    }
}
