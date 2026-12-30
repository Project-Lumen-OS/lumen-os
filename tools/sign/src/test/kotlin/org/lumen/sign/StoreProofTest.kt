// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.packsign.SignLab
import org.lumen.imageplan.packsign.SignScheme
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.entry
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.systemlayer.manifest
import org.lumen.sign.Lab.refused

/** What a press for Lumen Store gets signed: only what the approved commit names, with the key of its kind, and lists that differ from those that are out in nothing else. The keys live as long as the test. */
internal class StoreProofTest {
    @TempDir lateinit var t: Path
    private val checkout = Path.of("").toAbsolutePath().let { here -> generateSequence(here) { it.parent }.first { Files.exists(it.resolve("settings.gradle.kts")) } }
    private val lab = StoreLab(checkout)
    private val place by lazy { Files.createDirectories(t.resolve("handover")) }
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    private val rules = SigningRules("model\tkeys\tpackages\tmodules\tbrand\tline\n" + StoreLab.MODELS.joinToString("") { "$it\t$it\tplatform\tmodule\txgimi\t${if (it.startsWith("h")) "titan" else "x50-ultra"}\n" } + "g0170\tg0170\tplatform\tmodule\txgimi\t-\n", "layer-signing\t2\nrecipe\tfound\twhat\trole\tpublic\n")
    private lateinit var modules: Key
    private lateinit var platform: Key
    private lateinit var update: Key

    /** What is out: signed with the key that this test has in the place of the one of the modules. */
    private val pages = HashMap<String, ByteArray>()
    private val live by lazy { lab.live }

    @BeforeEach fun lay() {
        modules = Lab.lay(Lab.closed(keys.resolve("whatever")), "store", Lab.key("modules", 4096))
        platform = Lab.lay(keys.resolve("g0111"), "platform", Lab.key("g0111", 4096))
        update = Lab.lay(Lab.closed(keys.resolve("g0111")).resolve("ota"), "ota", Lab.key("ota", 4096))
        for ((name, list) in listOf("v3" to live.v3, "v4" to live.v4)) pages["${StoreSets.SERVER}/$name/catalog.json"] = list.bytes
        for (name in listOf("v3", "v4")) pages["${StoreSets.SERVER}/$name/catalog.json.sig"] = modules.sign(pages.getValue("${StoreSets.SERVER}/$name/catalog.json"))
        val raw = "https://raw.githubusercontent.com"
        pages["$raw/Project-Lumen-OS/lumen-os/${Pages.COMMIT}/tools/release/store.toml"] = StoreLab.TABLE.encodeToByteArray()
        pages["$raw/Project-Lumen-OS/lumen-os/${Pages.COMMIT}/apps/store/core_permissions.tsv"] = Files.readAllBytes(checkout.resolve("apps/store/core_permissions.tsv"))
        pages["$raw/Project-Lumen-OS/lumen-modules/${StoreLab.COMMIT}/apps/modules/fan/store/entry.json"] = StoreLab.ENTRY.encodeToByteArray()
    }

    private val store by lazy { StoreKeys(modules.certificate.sha256, rules) }
    private fun proof(pages: Pages, bytes: (String) -> ByteArray? = this.pages::get) = Proof(pages::ask, { Pages.NOW }, Groups(rules), bytes, store, modules.certificate.x509) { model -> if (model == "g0111") platform.certificate.sha256 else lab.keys(model) }
    private fun ask(kind: QuestionKind, model: String, key: Key, vararg files: Pair<String, ByteArray>, version: String = "110"): Question {
        val source = Files.createTempDirectory(t, "source")
        for ((name, bytes) in files) Lab.write(source.resolve(name), bytes)
        return Handover(place).ask(kind, model, version, key.certificate.sha256, source, files.map { it.first })
    }
    /** GitHub while the run of the button with this [title] asks [question], with the files that the release of the Store has. */
    private fun pages(table: Asked, title: String, files: List<String> = emptyList()) = Pages(table, title, "build ${Pages.COMMIT}").also { it.other["releases/tags/store"] = if (files.isEmpty()) null else jsonObject("assets" to files.map { name -> jsonObject("name" to name.removePrefix("broken "), "state" to if (name.startsWith("broken ")) "starter" else "uploaded") }) }
    private fun table(vararg questions: Question, stage: String = "take") = Asked(77, Pages.COMMIT, Pages.WORD, stage, questions.associate { it.name to it.sha256 })

    /** One look of the watch at [question]: what it prints, with the reasons that whoever asked gets. */
    private fun look(question: Question, title: String = PRESS, stage: String = "take", files: List<String> = emptyList(), bytes: (String) -> ByteArray? = pages::get): Pair<String, String?> {
        val table = table(question, stage = stage)
        for (name in place.entries().filter(Asked.FILE::matches)) Files.delete(place.resolve(name)) // the tables of the looks before
        Files.writeString(place.resolve("${table.name}${Asked.ENDING}"), table.text)
        val out = ByteArrayOutputStream()
        val tools = Tools(Path.of(System.getenv("ANDROID_HOME"), "build-tools", "36.0.0"), t.resolve("none"))
        val signer = PackageSigner(tools, Finished(Files.createDirectories(t.resolve("finished"))))
        val stream = PrintStream(out)
        val desk = Handover(place)
        Watch(desk, proof(pages(table, title, files), bytes), t.resolve("notes"), stream).look(null) { names, approved, refused -> Answers(desk, place, keys, { _, _, _ -> error("no order") }, stream, approved, refused, { file, key, check -> signer.fresh(file, key, check) }, store).answer(names, false) }
        return out.toString() to desk.refusal(question)
    }
    private fun signs(question: Question, title: String = PRESS, files: List<String> = emptyList()): Path = look(question, title, files = files).let { (said, _) -> assertWithMessage(said).that(Handover(place).answered(question)).isTrue(); Files.createTempDirectory(t, "taken").resolve("answer").also { Handover(place).take(question, it) } }
    private fun refuses(words: String, question: Question, title: String = PRESS, stage: String = "take", files: List<String> = emptyList()) {
        val (said, why) = look(question, title, stage, files)
        assertWithMessage(said).that(why.orEmpty()).contains(words)
        assertThat(Handover(place).answered(question)).isFalse()
    }

    private val fan = Lab.packed("org.lumen.module.fan", code = 1)
    private fun core(name: String = "org.lumen.x50.projector", code: Int = 6, key: SignKey? = null) = Lab.packed(name, key, code = code)

    @Test fun `the packages of a press are signed with the key of their kind`() {
        val one = ask(QuestionKind.PACKAGES, "modules", modules, "fan-1.apk" to fan)
        val signed = signs(one).resolve("fan-1.apk")
        assertThat(signed.zip { SignScheme.verified(it) { 34 }.sha256 }).isEqualTo(modules.certificate.sha256)
        val two = ask(QuestionKind.PACKAGES, "g0111", platform, "core-host-6-g0111.apk" to core())
        assertThat(signs(two).resolve("core-host-6-g0111.apk").zip { SignScheme.verified(it) { 34 }.sha256 }).isEqualTo(platform.certificate.sha256)
    }

    @Test fun `a package that the commit or the press does not name`() {
        refuses("the press does not name night", ask(QuestionKind.PACKAGES, "modules", modules, "night-1.apk" to Lab.packed("org.lumen.module.night", code = 1)))
        refuses("it is org.lumen.module.other, and the commit has org.lumen.module.fan as fan", ask(QuestionKind.PACKAGES, "modules", modules, "fan-1.apk" to Lab.packed("org.lumen.module.other", code = 1)))
        refuses("the press does not name core-host for g0111", ask(QuestionKind.PACKAGES, "g0111", platform, "core-host-6-g0111.apk" to core()), "release store fan core for h0061, version auto, from main")
        refuses("the press does not name core-host", ask(QuestionKind.PACKAGES, "g0111", platform, "core-host-6-g0111.apk" to core(code = 6)), "release store fan for g0111, version auto, from main")
        refuses("the way back needs no new package", ask(QuestionKind.PACKAGES, "modules", modules, "fan-1.apk" to fan), "release store fan for g0111, version back, from main")
        refuses("it is org.lumen.module.fan 1, and its name says something else", ask(QuestionKind.PACKAGES, "modules", modules, "fan-2.apk" to fan))
        refuses("it is signed already", ask(QuestionKind.PACKAGES, "modules", modules, "fan-1.apk" to Lab.packed("org.lumen.module.fan", Lab.key("somebody"), code = 1)))
    }

    /** A package that says the name of the Lumen Core here and another one to Android would get the key of the whole system under that other name. */
    @Test fun `a package with two names`() {
        val code = LayerWord("versionCode", 0x0101021b, 0x10, null, 6)
        fun name(text: String, space: String? = null, raw: String? = null) = LayerWord("package", 0, 3, text, space = space, raw = raw)
        fun packed(vararg tops: List<LayerWord>) = SignLab.zip(Lab.items("x").map { if (it.name == "AndroidManifest.xml") SignItem(it.name, manifest(*tops.map { words -> LayerTag("manifest", words) }.toTypedArray()), stored = false) else it })
        val (core, other) = "org.lumen.x50.projector" to "com.example.other"
        for ((words, file) in listOf("package is there more than once" to packed(listOf(name(core, space = "urn:x"), name(other), code)), "package has a namespace" to packed(listOf(name(core, space = "urn:x"), code)),
            "package says two things" to packed(listOf(name(core, raw = other), code)), "not one element manifest at the top" to packed(listOf(name(other), code), listOf(name(core), code))))
            refuses(words, ask(QuestionKind.PACKAGES, "g0111", platform, "core-host-6-g0111.apk" to file))
        refused("package is there more than once") { store.requireOwn("modules", "fan-1.apk", Lab.write(t.resolve("x.apk"), packed(listOf(name("org.lumen.module.fan", space = "urn:x"), name("org.lumen.module.netapi"), code)))) }
    }

    /** What the program says by itself: a change of main alone cannot give the key of the modules another package, nor a platform key. */
    @Test fun `no key signs a package of another kind`() {
        for (name in listOf("org.lumen.x50.projector", "org.lumen.module.netapi", "com.android.settings")) refused("signs no $name") { store.requireOwn("modules", "fan-1.apk", Lab.write(t.resolve("x.apk"), Lab.packed(name, code = 1))) }
        for (name in listOf("org.lumen.module.fan", "org.lumen.store")) refused("signs no $name") { store.requireOwn("g0111", "core-host-6-g0111.apk", Lab.write(t.resolve("x.apk"), Lab.packed(name, code = 6))) }
        refused("its name says something else") { store.requireOwn("g0111", "core-host-6-g0100.apk", Lab.write(t.resolve("x.apk"), core())) }
        refuses("the key of the modules has the certificate", ask(QuestionKind.PACKAGES, "modules", platform, "fan-1.apk" to fan))
        refuses("none of the", ask(QuestionKind.PACKAGES, "g0111", modules, "core-host-6-g0111.apk" to core()))
        refuses("none of the", ask(QuestionKind.PACKAGES, "g0111", update, "core-host-6-g0111.apk" to core()))
        publish(before())
        refuses("the lists of the Store have the key of the modules", ask(QuestionKind.STORE, "g0111", platform, StoreKeys.V4 to own(lab.next()).v4.bytes))
        assertThat(StoreKeys.packed.module).isEqualTo(StoreLab.MODULE)
    }

    @Test fun `a run asks only what belongs to its kind`() {
        val packages = ask(QuestionKind.PACKAGES, "modules", modules, "fan-1.apk" to fan)
        refuses("does not belong to the stage take", packages, Pages.FORM)
        refuses("is no form of the button", packages, "release ${Pages.WORD}")
        val sums = ask(QuestionKind.SUMS, "g0111", update, "SHA256SUMS" to "x".encodeToByteArray(), version = "1.0.10-beta5")
        refuses("a question of the kind sums does not belong to the stage take of a press for the Store", sums)
        // A signer from before this kind of press refuses the title in one sentence.
        for (title in listOf("release store fan core, version auto, from main", "release store Fan for g0111, version auto, from main", "release store fan for g0111, version 1.0, from main")) refuses("is no form of the button", packages, title)
        refuses("store.toml has no nothing", packages, "release store nothing for g0111, version auto, from main")
    }

    /** [set] with the two keys that lie here in the place of the real ones. */
    private fun own(set: StoreSet): StoreSet = lab.by(set, modules.certificate.sha256, mapOf("g0111" to platform.certificate.sha256))
    private fun before() = own(live)
    /** The lists that are out, as this test signs them: the Core of g0111 has the key that lies here. */
    private fun publish(set: StoreSet) { for ((name, list) in listOf("v3" to set.v3, "v4" to set.v4)) { pages["${StoreSets.SERVER}/$name/catalog.json"] = list.bytes; pages["${StoreSets.SERVER}/$name/catalog.json.sig"] = modules.sign(list.bytes) } }
    @Test fun `lists that hold nothing but this press are signed`() {
        publish(before())
        val good = own(lab.next())
        val signed = signs(ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to good.v4.bytes))
        assertThat(StoreSets(modules.certificate.x509) { null }.signed(good.v4.bytes, Files.readAllBytes(signed.resolve(StoreKeys.V4)))).isTrue()
    }

    @Test fun `lists that have lost or changed something are not`() {
        publish(before())
        fun list(set: StoreSet, version: Long = set.serial) = ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to set.v4.bytes, version = "$version")
        refuses("nobody has named clipguard, and it is gone", list(own(lab.next { said -> said.getAsJsonArray("modules").let { all -> all.remove(all.first { it.asJsonObject.get("id").asString == "clipguard" }) } })))
        refuses("nobody has named netapi", list(own(lab.next { it.entry("netapi").addProperty("developer", "Somebody") })))
        refuses("nobody has named core-host", list(own(lab.next())), "release store fan for ${StoreLab.MODELS.joinToString(" ")}, version auto, from main")
        refuses("is of the version 110, not 111", list(own(lab.next()), 111))
        refuses("there is no ${StoreKeys.V4}", ask(QuestionKind.STORE, "modules", modules, StoreKeys.V3 to live.v3.bytes))
        // Whoever asks says that an older list is the live one. This computer asks the server itself.
        publish(StoreSet(live.v3, lab.list(before().v4, 111)))
        refuses("v4 has the serial 110, and 111 is out", list(own(lab.next())))
    }

    @Test fun `lists that the server has not taken yet count too`() {
        publish(before())
        val first = own(lab.next())
        val names = mutableListOf<String>()
        for ((format, list) in listOf(3 to first.v3, 4 to first.v4)) StoreSets.name(format, 110).let { name -> names += listOf(name, "$name.sig"); pages["${StoreSets.RELEASE}/$name"] = list.bytes; pages["${StoreSets.RELEASE}/$name.sig"] = modules.sign(list.bytes) }
        // The second press has begun from the lists of the server and would lose the fan of the first one.
        refuses("the serial 110, and 110 is out", ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to own(lab.next { it.entry("core-host").addProperty("x", 1) }).v4.bytes), files = names)
        val lost = StoreSet(live.v3, lab.list(before().v4, 111))
        refuses("nobody has named fan, and it is gone", ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to lost.v4.bytes, version = "111"), "release store core for ${StoreLab.MODELS.joinToString(" ")}, version auto, from main", files = names)
        // To take it back is a press of its own, and the state of before is one that was signed.
        for ((format, list) in listOf(3 to live.v3, 4 to before().v4)) StoreSets.name(format, 106).let { name -> names += listOf(name, "$name.sig"); pages["${StoreSets.RELEASE}/$name"] = list.bytes; pages["${StoreSets.RELEASE}/$name.sig"] = modules.sign(list.bytes) }
        signs(ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to lost.v4.bytes, version = "111"), "release store fan core for ${StoreLab.MODELS.joinToString(" ")}, version back, from main", files = names)
    }

    /** An upload that broke off is there under its name and gives nothing. The stage and the server leave it out, and whoever waits for it here waits for ever. */
    @Test fun `half a set on the release is none`() {
        publish(before())
        val half = listOf("v3-110.json", "v3-110.json.sig", "v4-110.json", "broken v4-110.json.sig")
        signs(ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to own(lab.next(111)).v4.bytes, version = "111"), files = half)
    }

    @Test fun `a serial that no later list could follow`() {
        publish(before())
        refuses("v4 has the serial 999999999, more than 1000 above 106", ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to own(lab.next(999_999_999)).v4.bytes, version = "999999999"))
    }

    @Test fun `without an answer nothing is refused`() {
        publish(before())
        val list = ask(QuestionKind.STORE, "modules", modules, StoreKeys.V4 to own(lab.next()).v4.bytes)
        for (gone in listOf("${StoreSets.SERVER}/v4/catalog.json.sig", "raw.githubusercontent.com")) {
            val (said, why) = look(list, bytes = { address -> if (gone in address) throw NotYet("$gone does not answer") else pages[address] })
            assertThat(said).contains("LATER")
            assertThat(why).isNull()
            t.resolve("notes").wipe()
        }
        // In the middle of a swap the signature is that of another list.
        pages["${StoreSets.SERVER}/v4/catalog.json.sig"] = modules.sign("x".encodeToByteArray())
        assertThrows<NotYet> { proof(pages(table(list), PRESS)).of(table(list)) }
    }

    private companion object { val PRESS = "release store fan core for g0111 g0100 family-titan, version auto, from main" }
}
