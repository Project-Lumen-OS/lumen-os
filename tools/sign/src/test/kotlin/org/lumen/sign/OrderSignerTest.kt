// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.security.interfaces.RSAPrivateKey
import java.util.HexFormat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.Ext4Lab
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.packsign.SignLab
import org.lumen.imageplan.packsign.SignModule
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.packsign.SignProof
import org.lumen.imageplan.packsign.SignRefused
import org.lumen.imageplan.packsign.SignScheme
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.paxreader.PaxReaderArray

/**
 * What becomes of the files of an order: small packages and modules, keys that live as long as the test, and the real zipalign and apksigner. Three made-up models stand for the three ways in which the
 * modules of a model are signed. That a payload is rebuilt as the base has it needs the programs of AOSP and a real module, [RealModuleTest] asks it.
 */
internal class OrderSignerTest {
    @TempDir lateinit var t: Path
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    private val home by lazy { Files.createDirectories(t.resolve("home")) }
    private val finished by lazy { Files.createDirectories(t.resolve("finished")) }
    private val tools by lazy { Tools(Path.of(System.getenv("ANDROID_HOME"), "build-tools", "36.0.0"), home.resolve("apex-tools")) }
    private val rules = SigningRules("model\tkeys\tpackages\tmodules\tbrand\tline\nkeeps\tk\tplatform\tmodule\tb\t-\nfull\t.\tplatform,shared\trelease\tb\t-\nown\to\tplatform\tchanged\tb\t-\n",
        "layer-signing\t2\nrecipe\tfound\twhat\trole\tpublic\nfull\t${aosp.sha256}\t-\tplatform\t-\nfull\t${shared.sha256}\t-\tshared\t-\nfull\t${quiet.sha256}\t-\t-\t-\n")
    private var orders = 0

    @BeforeEach fun lay() {
        for ((folder, key) in listOf("k" to ours, "." to full, "o" to own)) Lab.lay(keys.resolve(folder).normalize(), "platform", key)
        Lab.lay(keys, "shared", Lab.key("full shared"))
    }

    private class File(val path: String, val bytes: ByteArray, val role: String = "platform", val inner: String = "-")
    private fun apk(name: String, bytes: ByteArray, role: String = "platform") = File("system/app/$name.apk", bytes, role)
    private val certificates = mapOf("keeps" to mapOf("platform" to ours), "full" to mapOf("platform" to full, "shared" to Lab.key("full shared")), "own" to mapOf("platform" to own))

    private fun order(model: String, vararg files: File, version: String = "1.2.3-beta4", certificates: Map<String, SignKey> = this.certificates.getValue(model)): Path {
        val folder = t.resolve("order${orders++}")
        val rows = files.sortedBy { it.path }.map { file ->
            Lab.write(folder.resolve("objects").resolve(digest(file.bytes)), file.bytes)
            val inner = if (file.inner == "-") emptyMap() else file.inner.split(',').associate { it.substringBefore('=') to it.substringAfter('=') }
            SignOrderRow(file.path, file.path.substringAfterLast('.'), file.role, digest(file.bytes), file.bytes.size.toLong(), inner)
        }
        val head = listOf("version" to version, "buildId" to "1", "commit" to "a".repeat(40), "baseSha256" to "b".repeat(64), "reviewSha256" to "c".repeat(64))
        Lab.write(folder.resolve(model).resolve("order.tsv"), SignOrder(model, head, certificates.mapValues { it.value.certificate }, rows).text)
        return folder
    }
    private fun signer(keys: Path = this.keys) = OrderSigner(keys, tools, home.resolve("module-keys"), Finished(finished), rules)
    private fun sign(model: String, order: Path, keys: Path = this.keys): Map<String, Path> = checkNotNull(signer(keys).sign(order, model)).first.mapKeys { it.key.path }
    /** Refused, and nothing is signed that a later run could take. */
    private fun refused(words: String, model: String, order: Path, keys: Path = this.keys) = finished.entries().let { before -> Lab.refused(words) { sign(model, order, keys) }; assertThat(finished.entries()).isEqualTo(before) }

    /** What apksigner says, which has no part in the check of the signer itself. */
    private fun said(file: Path) = run(listOf("${System.getProperty("java.home")}/bin/java", "-jar", "${System.getenv("ANDROID_HOME")}/build-tools/36.0.0/lib/apksigner.jar", "verify", "-v", "--print-certs", "$file")).also { assertWithMessage(it.second).that(it.first).isEqualTo(0) }.second
    private fun schemes(file: Path) = Regex("^Verified using v([123]) scheme .*: true$", RegexOption.MULTILINE).findAll(said(file)).map { it.groupValues[1] }.joinToString("")

    // ---- packages

    @Test fun `every package has the key of its model and is otherwise the same`() {
        val files = arrayOf(apk("base", Lab.packed("org.base", aosp)), apk("own", Lab.packed("org.own")), apk("crooked", Lab.packed("org.crooked", step = 1)))
        assertThat(tools.aligned(Lab.write(t.resolve("crooked"), Lab.packed("org.crooked", step = 1)))).isFalse()
        for ((model, key) in listOf("keeps" to ours, "own" to own, "full" to full)) {
            val order = order(model, *files)
            assertThat(signer().sign(order, model, check = true)).isNull()
            val (signed, table) = checkNotNull(signer().sign(order, model))
            for (file in files) {
                val made = signed.entries.single { it.key.path == file.path }.value
                assertThat(said(made)).contains("Signer #1 certificate SHA-256 digest: ${key.sha256}")
                assertThat(made.zip { it.signatures.keys }).containsAtLeast(SignLab.SECOND, SignLab.THIRD)
                assertThat(made.zip { it.old }).isFalse()
                assertThat(tools.aligned(made)).isTrue()
            }
            val rows = files.sortedBy { it.path }.map { file -> signed.entries.single { it.key.path == file.path }.value.let { "${file.path}\t${digest(file.bytes)}\t${FileFact.of(it).sha256}\t${Files.size(it)}" } }
            assertThat(table.lines()).isEqualTo(listOf("lumen-signed\t1", "order\t${FileFact.of(order.resolve(model).resolve("order.tsv")).sha256}", "path\tunsigned\tsigned\tsize") + rows + "")
        }
    }

    @Test fun `a package for an old Android keeps the first scheme too`() {
        fun old(name: String, least: Int) = tools.sign(Lab.write(t.resolve(name), Lab.packed("org.old", least = least)), t.resolve("$name.signed"), Lab.lay(t.resolve("base"), "platform", aosp), first = true).let(Files::readAllBytes)
        val signed = sign("keeps", order("keeps", apk("old", old("old", 21)), apk("new", old("new", 26))))
        assertThat(schemes(signed.getValue("system/app/old.apk"))).isEqualTo("123")
        assertThat(schemes(signed.getValue("system/app/new.apk"))).isEqualTo("23")
    }

    @Test fun `a file is signed once`() {
        val order = order("keeps", apk("a", Lab.packed("org.a")), apk("b", Lab.packed("org.b", aosp)))
        val first = sign("keeps", order)
        val times = finished.names().associateWith { Files.getLastModifiedTime(finished.resolve(it)) }
        assertThat(sign("keeps", order)).isEqualTo(first)
        assertThat(finished.names().associateWith { Files.getLastModifiedTime(finished.resolve(it)) }).isEqualTo(times)
        assertThat(finished.names().map { Files.readAllBytes(finished.resolve(it)) }.filter { file -> listOf(ours, full, own).any { String(file, Charsets.ISO_8859_1).contains(String(it.pair.private.encoded, Charsets.ISO_8859_1)) } }).isEmpty()
        val hurt = first.getValue("system/app/a.apk")
        Files.writeString(hurt, "other")
        assertWithMessage("a damaged finished file is made anew").that(FileFact.of(sign("keeps", order).getValue("system/app/a.apk")).sha256).isEqualTo("${hurt.fileName}")
    }

    @Test fun `a package of somebody else is refused`() {
        refused("system/app/a.apk: the certificate ${foreign.sha256}", "keeps", order("keeps", apk("a", Lab.packed("org.a", foreign))))
        refused("which is not the one that platform replaces", "keeps", order("keeps", apk("a", Lab.packed("org.a", shared))))
        refused("which is not the one that platform replaces", "full", order("full", apk("a", Lab.packed("org.a", quiet))))
        val broken = Lab.packed("org.a", aosp).also { it[it.size / 2 % 200 + 40]++ }
        assertThat(runCatching { SignScheme.held(SignZip(PaxReaderArray(broken))) }.exceptionOrNull()).isInstanceOf(SignRefused::class.java)
        refused("system/app/a.apk: ", "keeps", order("keeps", apk("a", broken)))
    }

    @Test fun `an order whose files are not those that it names is refused`() {
        fun spoiled(words: String, change: (Path) -> Unit) = refused(words, "keeps", order("keeps", apk("a", Lab.packed("org.a"))).also { change(it.resolve("objects")) })
        spoiled("does not name dddd") { Lab.write(it.resolve("d".repeat(64)), "stray") }
        spoiled("is missing") { objects -> Files.delete(objects.resolve(objects.entries().single())) }
        spoiled("is not the file that its name says") { objects -> objects.resolve(objects.entries().single()).let { Files.write(it, Files.readAllBytes(it).also { all -> all[50]++ }) } }
        val size = order("keeps", apk("a", Lab.packed("org.a")))
        size.resolve("keeps/order.tsv").let { table -> Files.writeString(table, Files.readString(table).replace(Regex("\t(\\d+)\t-\n"), "\t1$1\t-\n")) }
        refused("is not the file that its name says", "keeps", size)
    }

    // ---- keys

    @Test fun `every key is held to the order before the first signature`() {
        val order = order("keeps", apk("a", Lab.packed("org.a")))
        refused("the order wants the certificate ${own.sha256} for platform", "keeps", order("keeps", apk("a", Lab.packed("org.a")), certificates = mapOf("platform" to own)))
        fun with(words: String, order: Path = order("keeps", apk("a", Lab.packed("org.a"))), change: (Path) -> Unit) {
            val folder = Lab.closed(t.resolve("keys${orders++}"))
            Lab.lay(folder.resolve("k"), "platform", ours)
            change(folder.resolve("k"))
            refused(words, "keeps", order, folder)
        }
        with("must have the mode 600") { Lab.mode(it.resolve("platform.pk8"), "rw-r--r--") }
        with("its mode must be 700") { Lab.mode(it, "rwxr-xr-x") }
        with("does not belong to") { Files.write(it.resolve("platform.pk8"), own.pair.private.encoded) }
        with("is no RSA key") { Files.writeString(it.resolve("platform.pk8"), "x") }
        with("no key file") { Files.delete(it.resolve("platform.pk8")) }
        with("is a public AOSP key", order("keeps", apk("a", Lab.packed("org.a")), certificates = mapOf("platform" to aosp))) { Lab.lay(it, "platform", aosp) }
        assertThat(sign("keeps", order)).hasSize(1)
    }

    // ---- the key of the film database

    private val lumenHome = "system/priv-app/LumenHome/LumenHome.apk"
    private fun entry(file: Path, name: String) = file.zip { zip -> if (name in zip) zip.content(zip[name]).decodeToString() else null }

    @Test fun `Lumen Home gets the key of the film database, and nobody else does`() {
        val files = arrayOf(apk("own", Lab.packed("org.own")), File(lumenHome, Lab.packed("org.home")))
        refused("Lumen Home has no key of the film database, and there is none in $keys/tmdb_key", "keeps", order("keeps", *files))
        assertThat(entry(sign("keeps", order("keeps", *files, version = "0.0.0")).getValue(lumenHome), SignProof.FILM)).isNull()

        val film = Lab.write(keys.resolve("tmdb_key"), "$FILM\n").also { Lab.mode(it, "rw-------") }
        val signed = sign("keeps", order("keeps", *files))
        assertThat(entry(signed.getValue(lumenHome), SignProof.FILM)).isEqualTo(FILM)
        assertThat(signed.getValue(lumenHome).zip { zip -> zip.entries.map { it.name } }).isEqualTo(Lab.items("org.home").map { it.name } + SignProof.FILM)
        assertThat(entry(signed.getValue("system/app/own.apk"), SignProof.FILM)).isNull()
        assertThat(said(signed.getValue(lumenHome))).contains(ours.sha256)
        val with = SignLab.zip(Lab.items("org.home") + SignItem(SignProof.FILM, "another-key-of-somebody"))
        assertThat(entry(sign("keeps", order("keeps", File(lumenHome, with))).getValue(lumenHome), SignProof.FILM)).isEqualTo("another-key-of-somebody")

        refused("this is no plain package without a signature", "keeps", order("keeps", File(lumenHome, Lab.packed("org.home", aosp))))

        Lab.mode(film, "rw-r--r--")
        refused("must have the mode 600", "keeps", order("keeps", *files))
        Lab.write(film, "two\nlines of something\n")
        Lab.mode(film, "rw-------")
        refused("is no file with a key in one line", "keeps", order("keeps", *files))
    }

    // ---- modules

    /** A file system with the package [SignLab.INNER], which has the signature of [inner]. */
    private fun system(inner: SignKey) = SignLab.filesystem(raw, SignLab.inner(listOf(SignItem("AndroidManifest.xml", Lab.about("org.inner", 34), stored = false)), inner))
    private fun payload(name: String, files: ByteArray, key: SignKey): Path = Lab.write(t.resolve("payload"), files).also { AvbFooter.append(it, key.pair.private as RSAPrivateKey, HexFormat.of().parseHex(digest(SignLab.manifest(name))), properties = mapOf("apex.key" to name)) }
    private fun module(name: String, files: ByteArray, container: SignKey = theirs, payload: SignKey = theirPayload): ByteArray = SignLab.sign(SignLab.zip(listOf(SignItem("AndroidManifest.xml", Lab.about(name, 34), stored = false),
        SignItem(SignModule.PAYLOAD, Files.readAllBytes(payload(name, files, payload)), step = 4096), SignItem(SignModule.KEY, payload.payload, stored = false), SignItem(SignModule.MANIFEST, SignLab.manifest(name), stored = false), SignItem("apex_build_info.pb", "info"))), container)
    private fun packed(name: String, module: ByteArray, files: ByteArray, container: SignKey = theirs): ByteArray = SignLab.sign(SignLab.zip(listOf(SignItem("AndroidManifest.xml", Lab.about(name, 34), stored = false), SignItem(SignModule.MANIFEST, SignLab.manifest(name, SignLab.root(Files.readAllBytes(payload(name, files, theirPayload)))), stored = false),
        SignItem(SignModule.KEY, theirPayload.payload, stored = false), SignItem(SignModule.ORIGINAL, module, stored = false))), container)

    @Test fun `a module gets the two keys of its name, packed or not`() {
        val files = system(quiet)
        val payload = Lab.key("module payload", 4096)
        for (name in listOf("neutral.module", "neutral.packed")) Lab.lay(keys.resolve("apex"), name, Lab.key(name), payload)
        val signed = sign("full", order("full", File("system/apex/neutral.module.apex", module("neutral.module", files), "release"), File("system/apex/neutral.packed.capex", packed("neutral.packed", module("neutral.packed", files), files), "release"), certificates = emptyMap()))
        for ((path, file) in signed) {
            val name = path.substringAfterLast('/').substringBeforeLast('.')
            assertThat(said(file)).contains("Signer #1 certificate SHA-256 digest: ${Lab.key(name).sha256}")
            assertThat(Files.size(file) % 4096).isEqualTo(0)
            assertThat(file.zip { it.content(it[SignModule.KEY]) }).isEqualTo(payload.payload)
        }
    }

    @Test fun `a module that is not the one of its row is refused`() {
        val files = system(quiet)
        for (name in listOf("neutral.module", "other.module")) Lab.lay(keys.resolve("apex"), name, Lab.key(name), Lab.key("module payload", 4096))
        fun wrong(words: String, bytes: ByteArray, path: String = "system/apex/neutral.module.apex") = refused(words, "full", order("full", File(path, bytes, "release"), certificates = emptyMap()))
        val good = module("neutral.module", files)
        wrong("it is the module neutral.module", good, "system/apex/other.module.apex")
        wrong("it is no apex", packed("neutral.module", good, files))
        wrong("it is no capex", good, "system/apex/neutral.module.capex")
        wrong("no key file", module("third.module", files), "system/apex/third.module.apex")
        wrong("the packed module and the plain one in it have another signature", packed("neutral.module", good, files, foreign), "system/apex/neutral.module.capex")
        wrong("the packed module does not name the payload in it", packed("neutral.module", good, system(shared)), "system/apex/neutral.module.capex")
        wrong("the package ${SignLab.INNER} in it has the AOSP certificate that platform replaces, and the order does not name it", module("neutral.module", system(aosp)))
        wrong("the package ${SignLab.INNER} in it: the certificate ${foreign.sha256}", module("neutral.module", system(foreign)))
        Lab.lay(keys.resolve("apex"), "neutral.module", Lab.key("neutral.module"), Lab.key("short payload"))
        wrong("or no RSA key of 4096 bits", good)
        Lab.lay(keys.resolve("apex"), "neutral.module", Lab.key("neutral.module"), theirPayload)
        Files.write(keys.resolve("apex/neutral.module.avbpubkey"), Lab.key("module payload", 4096).payload)
        wrong("is not the public half of", good)
        Files.delete(keys.resolve("apex/neutral.module.pem"))
        wrong("no key file", good)
        Lab.lay(keys.resolve("apex"), "neutral.module", Lab.key("neutral.module"), Lab.key("module payload", 4096))
        Lab.mode(keys.resolve("apex/neutral.module.pem"), "rw-r--r--")
        wrong("must have the mode 600", good)
        Lab.mode(keys.resolve("apex/neutral.module.pem"), "rw-------")
        val salted = Lab.write(t.resolve("payload"), files).also { AvbFooter.append(it, theirPayload.pair.private as RSAPrivateKey, ByteArray(32)) }
        wrong("it has no payload as apexer makes it", SignLab.sign(SignLab.zip(listOf(SignItem("AndroidManifest.xml", Lab.about("neutral.module", 34), stored = false), SignItem(SignModule.PAYLOAD, Files.readAllBytes(salted), step = 4096),
            SignItem(SignModule.KEY, theirPayload.payload, stored = false), SignItem(SignModule.MANIFEST, SignLab.manifest("neutral.module"), stored = false))), theirs))
    }

    @Test fun `a module with a changed package needs programs that make the payload of the base`() {
        val files = system(aosp)
        val row = File("system/apex/neutral.module.apex", module("neutral.module", files), "module", "${SignLab.INNER}=platform")
        fun wrong(words: String, inner: String = row.inner, model: String = "keeps") = refused(words, model, order(model, File(row.path, row.bytes, if (model == "keeps") "module" else "release", inner)))
        wrong("no folder of keys ${keys.toRealPath()}/o/apex", model = "own")
        wrong("no key file")
        Lab.lay(home.resolve("module-keys"), "neutral.module", theirs, theirPayload)
        wrong("has no apexer")
        // They write what lies beside them.
        for (name in Tools.APEX) Lab.write(home.resolve("apex-tools/bin").resolve(name), "#!/bin/sh\nfor to; do :; done\ncp \"\${0%/*}/system.img\" \"\$to\"\n").let { Lab.mode(it, "rwxr-xr-x") }
        val made = Lab.write(home.resolve("apex-tools/bin/system.img"), files.clone().also { it[it.size - 1]++ })
        wrong("do not make the payload that the base has")
        Files.write(made, files)
        wrong("it has no app/none.apk", "app/none.apk=platform,${SignLab.INNER}=platform")
        wrong("in it has the AOSP certificate that platform replaces, and the order does not name it", "app/none.apk=platform")
        // These programs cannot put the signed package in, and the last check sees that.
        Lab.refused("the package ${SignLab.INNER} in the module is not signed") { sign("keeps", order("keeps", row)) }
        Lab.lay(home.resolve("module-keys"), "neutral.module", theirs, Lab.key("module payload", 4096))
        wrong("it has other keys than neutral.module")
        Lab.lay(home.resolve("module-keys"), "neutral.module", foreign, theirPayload)
        wrong("it has other keys than neutral.module")
    }

    private companion object {
        /** Those of the base, which everybody has, and one of a package that stays as it is. */
        val aosp = Lab.key("base platform")
        val shared = Lab.key("base shared")
        val quiet = Lab.key("base quiet")
        val theirs = Lab.key("base module")
        val theirPayload = Lab.key("base module payload", 4096)
        val ours = Lab.key("ours")
        val full = Lab.key("full")
        val own = Lab.key("own")
        val foreign = Lab.key("foreign")
        const val FILM = "0123456789abcdef0123456789abcdef"
        /** The small file system of the reader of ext4. */
        val raw: ByteArray by lazy {
            val scratch = Files.createTempDirectory("signer-ext4").toRealPath()
            try { Ext4Lab(Path.of("../../image-plan/test/fixtures/ext4").toRealPath(), Files.createDirectory(scratch.resolve("ext4"))).image("plain").raw.clone() } finally { scratch.wipe() }
        }
    }
}
