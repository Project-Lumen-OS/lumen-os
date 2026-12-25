// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.digest
import org.lumen.imageplan.matrix.signOrder
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.packinputs.Desk
import org.lumen.imageplan.packinputs.InputsLab
import org.lumen.imageplan.packinputs.PackAudit
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.packinputs.PackReviewDraft
import org.lumen.imageplan.systemlayer.LayerDesk
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerSigner
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.systemlayer.manifest
import org.lumen.imageplan.systemlayer.sister
import org.lumen.imageplan.teachingModule
import org.lumen.tracks.ext4reader.Ext4Lab
import org.lumen.tracks.paxreader.PaxReaderArray

// From the certificates in a finished tree to the order for the signing computer, and from what comes back to the signed tree, with every way in which it can be wrong. The keys live as long as this
// JVM, the packages and modules are made by SignLab, and the desk around them is the neutral one of PackInputsTest. No package, module or key of an image.
private const val MODEL = "eye000"
private const val PAIR = "eye000-v1.0.1"
private const val MODULE = "neutral.module"
private const val SYSTEM = "u:object_r:system_file:s0"
private const val SEINFO = "system/etc/selinux/plat_mac_permissions.xml"
private const val RES = "system/framework/framework-res.apk"
private const val APEX = "system/apex/$MODULE.apex"
private const val CAPEX = "system/apex/neutral.packed.capex"

/** Those of the base, which everybody has, and those that nobody but this JVM knows. */
private object Keys {
    val platform = SignKey("Neutral base platform")
    val shared = SignKey("Neutral base shared")
    val module = SignKey("Neutral base module")
    val own = SignKey("Neutral platform")
    val ownShared = SignKey("Neutral shared")
    val ownModule = SignKey("Neutral module")
    val foreign = SignKey("Neutral foreign")
}

private class SignCases(val lab: InputsLab, val files: ByteArray) {
    var refused = 0
    fun refuse(word: String, block: () -> Any?) { val e = runCatching(block).exceptionOrNull(); check(e is SignRefused && word in e.why) { "expected '$word', got $e" }; refused++ }

    // Packages
    private val library = ByteArray(5000) { (it * 7).toByte() }
    private val code = ByteArray((2 shl 20) + 77) { (it * 31 shr 3).toByte() }
    fun about(least: Int?) = manifest(LayerTag("manifest", listOf(LayerWord("package", 0, 3, "neutral")), LayerTag("uses-sdk", listOfNotNull(least?.let { LayerWord("minSdkVersion", 0x0101020c, 0x10, null, it) }))))
    fun items(least: Int? = 26) = listOf(SignItem("AndroidManifest.xml", about(least), stored = false), SignItem("classes.dex", code), SignItem("lib/neutral.so", library, step = 4096), SignItem("res/late.xml", "neutral ".repeat(90).toByteArray(), stored = false, late = true), SignItem("res/a.txt", "neutral\n"))
    fun small(text: String) = listOf(SignItem("AndroidManifest.xml", about(26), stored = false), SignItem("a.txt", text))
    fun proven(before: ByteArray, after: ByteArray, key: SignKey = Keys.own, home: Boolean = false) = SignProof.apk(PaxReaderArray(before), PaxReaderArray(after), key.sha256, home)

    // Modules
    fun inner(key: SignKey, text: String = "inner\n") = SignLab.inner(small(text), key)
    fun payload(inner: ByteArray, key: SignKey) = SignLab.seal(SignLab.filesystem(files, inner), key)
    fun container(payload: ByteArray, key: SignKey, name: String = MODULE) = SignLab.sign(SignLab.zip(SignLab.module(payload, key, name)), key)
    fun packed(payload: ByteArray, key: SignKey, name: String) = SignLab.sign(SignLab.zip(SignLab.packed(container(payload, key, name), payload, key, name)), key)
    fun module(before: ByteArray, after: ByteArray, key: SignKey = Keys.module, inner: Map<String, SignKey> = mapOf(SignLab.INNER to Keys.own)) =
        SignProof.apex(SignModule(PaxReaderArray(before)), SignModule(PaxReaderArray(after)), SignKeys(key.sha256, key.payload), inner.mapValues { it.value.sha256 })
    fun capex(before: ByteArray, after: ByteArray, key: SignKey = Keys.ownModule) = SignProof.capex(PaxReaderArray(before), PaxReaderArray(after), SignKeys(key.sha256, key.payload), mapOf(SignLab.INNER to Keys.own.sha256))

    // The desk
    private fun node(bytes: ByteArray) = Node(Payload.Regular(bytes.size.toLong(), digest(bytes)), ImageAttributes("0644", 0, 0, SYSTEM)) to String(bytes, Charsets.ISO_8859_1)
    private val folder = Node(Payload.Directory, ImageAttributes("0755", 0, 0, SYSTEM)) to null
    fun seinfo(vararg signers: Pair<String, SignKey>) = "<policy>\n" + signers.joinToString("") { (name, key) -> "<signer signature=\"${hex(key.certificate.der)}\" ><seinfo value=\"$name\" /></signer>\n" } + "</policy>\n"
    /** The base of the desk with real packages in it. [full] has a packed module too, which only a recipe with keys for every module can have. */
    fun base(full: Boolean): Map<String, ByteArray?> = linkedMapOf(RES to SignLab.sign(SignLab.zip(small("res\n")), Keys.platform), "system/app/Neutral/Neutral.apk" to SignLab.sign(SignLab.zip(small("shared\n")), Keys.shared),
        "system/priv-app/Base/Base.apk" to SignLab.sign(SignLab.zip(items()), Keys.platform), "system/product/priv-app/Own/Own.apk" to SignLab.sign(SignLab.zip(small("own\n")), Keys.platform),
        "system/etc/selinux" to null, SEINFO to seinfo("platform" to Keys.platform, "shared" to Keys.shared).toByteArray(), "system/apex" to null, APEX to container(payload(inner(Keys.platform), Keys.module), Keys.module),
        "system/apex/neutral.quiet.apex" to container(payload(inner(Keys.shared), Keys.module), Keys.module, "neutral.quiet")) + if (full) mapOf(CAPEX to packed(payload(inner(Keys.platform), Keys.module), Keys.module, "neutral.packed")) else emptyMap()
    val tools = object : LayerTools by LayerDesk.Tools { override fun privileged(frameworkRes: Path) = setOf("neutral.A") }

    fun table(full: Boolean) = (listOf(listOf("layer-signing", "2"), LayerSigner.header) + if (!full) listOf(listOf("neutral", "unsigned", "a package", "platform", "devices/{codename}/certs/platform.x509.pem"), listOf("neutral", Keys.platform.sha256, "the platform key of the base", "platform", "devices/{codename}/certs/platform.x509.pem"),
        listOf("neutral", Keys.shared.sha256, "the shared key of the base", "-", "-"), listOf("neutral", "module", "every module", "module", "-"))
    else listOf(listOf("neutral", "unsigned", "a package", "platform", "keys/public/platform.x509.pem"), listOf("neutral", Keys.platform.sha256, "the platform key of the base", "platform", "keys/public/platform.x509.pem"),
        listOf("neutral", Keys.shared.sha256, "the shared key of the base", "shared", "keys/public/shared.x509.pem"), listOf("neutral", "module", "every module", "release", "keys/public/apex/{module}.x509.pem"))).joinToString("") { it.joinToString("\t", postfix = "\n") }

    fun desk(full: Boolean = false, released: Boolean = false, change: (MutableMap<String, ByteArray?>) -> Unit = {}): Desk {
        val own = base(full).toMutableMap().also(change)
        val into = { all: MutableMap<String, Pair<Node, String?>> -> for ((path, bytes) in own) all[path] = bytes?.let(::node) ?: folder }
        val desk = if (released) lab.released(change = into) else lab.desk(change = into)
        val checkout = desk.module.parent
        fun put(name: String, bytes: ByteArray) = checkout.resolve(name).let { Files.createDirectories(it.parent); Files.write(it, bytes) }
        put("image-plan/layer/signing.tsv", table(full).toByteArray())
        for ((name, key) in listOf("devices/$MODEL/certs/platform" to Keys.own, "keys/public/platform" to Keys.own, "keys/public/shared" to Keys.ownShared, "keys/public/apex/$MODULE" to Keys.ownModule, "keys/public/apex/neutral.quiet" to Keys.ownModule, "keys/public/apex/neutral.packed" to Keys.ownModule, "devices/other000/certs/platform" to Keys.foreign)) {
            put("$name.x509.pem", key.pem.toByteArray())
            put("$name.avbpubkey", key.payload)
        }
        return desk
    }

    /** A desk whose model has keys of its own for the modules that change, and leaves every other one alone. */
    fun changed(change: (MutableMap<String, ByteArray?>) -> Unit = {}) = desk(change = change).also { desk ->
        desk.module.resolve("layer/signing.tsv").let { Files.writeString(it, table(false).replace("every module\tmodule\t-", "every module\tchanged\tkeys/public/apex/{module}.x509.pem")) }
    }

    fun ordered(desk: Desk, pairs: String = PAIR): Path = lab.fresh().toRealPath().resolve("order").also { out -> check(signOrder(desk.module, desk.order, out, pairs, tools) {}) { "no order" } }
    fun rows(order: Path) = Files.readAllLines(order.resolve("$MODEL/order.tsv")).map { it.split('\t') }.let { all -> all.drop(all.indexOf(SignOrder.header) + 1) }

    /** What the signing computer does with one file: it knows the keys by their roles and looks at nothing but its row. */
    fun signed(bytes: ByteArray, row: List<String>, keys: Map<String, SignKey>): ByteArray {
        val name = row[0].substringAfterLast('/').substringBeforeLast('.')
        if (row[1] == SignSeen.APK) return SignLab.sign(SignLab.bare(bytes), keys.getValue(row[2]))
        val key = if (row[2] == LayerSigner.RELEASE) Keys.ownModule else Keys.module
        val plain = if (row[1] == SignSeen.CAPEX) SignModule.unpacked(SignZip(PaxReaderArray(bytes))) else SignModule(PaxReaderArray(bytes))
        var own = plain.payload.copy(0, plain.seal.files, "files")
        if (row[5] != SignOrder.NONE) for ((path, role) in row[5].split(',').map { it.split('=') }) own = SignLab.put(own, path, SignLab.innerAgain(plain.open(path).let { it.copy(0, it.size, path) }, keys.getValue(role)))
        val payload = SignLab.seal(own, key)
        return if (row[1] == SignSeen.CAPEX) packed(payload, key, name) else container(payload, key, name)
    }

    /** The whole answer to [order]. [other] gives back something else for a path, [table] changes the rows and [head] the lines above them. */
    fun answer(order: Path, keys: Map<String, SignKey> = mapOf("platform" to Keys.own, "shared" to Keys.ownShared), other: (String, ByteArray) -> ByteArray = { _, bytes -> bytes }, table: (MutableList<List<String>>) -> Unit = {}, head: (List<String>) -> List<String> = { it }): Path {
        val to = lab.fresh().toRealPath()
        val objects = Files.createDirectories(to.resolve("objects"))
        val rows = rows(order).map { row ->
            val bytes = other(row[0], signed(Files.readAllBytes(order.resolve("objects/${row[3]}")), row, keys))
            Files.write(objects.resolve(digest(bytes)), bytes)
            listOf(row[0], row[3], digest(bytes), "${bytes.size}")
        }.toMutableList().also(table)
        val lines = head(listOf("lumen-signed\t1", "order\t${digest(Files.readAllBytes(order.resolve("$MODEL/order.tsv")))}", "path\tunsigned\tsigned\tsize"))
        Files.write(Files.createDirectories(to.resolve(MODEL)).resolve("signed.tsv"), lines + rows.map { it.joinToString("\t") })
        return to
    }

    fun stage(desk: Desk) = lab.stage(desk, tools)
    fun refuse(issue: PackInputsIssue, word: String, desk: Desk) {
        val before = lab.listing(desk.out)
        val e = runCatching { stage(desk) }.exceptionOrNull()
        check(e is PackInputsRefused && e.issue == issue && word in e.where) { "expected $issue '$word', got $e" }
        check(lab.listing(desk.out) == before) { "a refused stage left something behind" }
        refused++
    }
    /** What signOrder says about a tree that nobody can sign. */
    fun unsignable(word: String, desk: Desk) {
        val out = lab.fresh().toRealPath().resolve("order")
        val said = java.io.ByteArrayOutputStream()
        val before = System.err
        System.setErr(java.io.PrintStream(said, true))
        val made = try { signOrder(desk.module, desk.order, out, PAIR, tools) {} } finally { System.setErr(before) }
        check(!made && word in "$said" && Files.list(out).use { all -> all.map { "${it.fileName}" }.toList() } == listOf("objects") && Files.list(out.resolve("objects")).use { it.count() } == 0L) { "expected '$word', got $made $said" }
        refused++
    }
    fun tree(desk: Desk, path: String): ByteArray = Files.readAllBytes(desk.destination.resolve("tree/$path"))
}

private val cases = linkedMapOf<String, SignCases.() -> String>(
    // The form of a package: every byte has a place in it.
    "zip" to {
        fun read(bytes: ByteArray) = SignZip(PaxReaderArray(bytes))
        val whole = SignLab.zip(items(), 64)
        val zip = read(whole)
        for ((item, entry) in items().zip(zip.entries)) check(item.name == entry.name && zip.content(entry).contentEquals(item.bytes)) { item.name }
        check(zip.signatures.isEmpty() && zip.block == zip.directory && read(whole.clone().also { it[it.size - 2] = 5 } + ByteArray(5)).entries.size == zip.entries.size)
        fun wrong(word: String, change: (ByteArray) -> ByteArray) = refuse(word) { read(change(whole.clone())).run { entries.forEach(::content) } }
        val (dex, last) = zip["classes.dex"] to zip.entries.last()
        wrong("the zip has a comment") { it[it.size - 2] = 5; it + "ABCDE".toByteArray() }
        wrong("no zip") { it.copyOf(it.size - 1) }
        wrong("no zip") { it + 0 }
        wrong("bytes that belong to no entry behind the last one") { it.also { bytes -> bytes[(last.data + last.packed + 9).toInt()] = 1 } }
        wrong("the header of classes.dex says something else") { it.also { bytes -> bytes[dex.place.toInt() + 18]++ } }
        wrong("the header of res/late.xml says something else") { it.also { bytes -> bytes[zip["res/late.xml"].place.toInt() + 14]++ } }
        wrong("the header of classes.dex has another name") { it.also { bytes -> bytes[dex.place.toInt() + 30] = 'C'.code.toByte() } }
        wrong("something lies where the data of lib/neutral.so are aligned") { it.also { bytes -> bytes[zip["lib/neutral.so"].data.toInt() - 1] = 1 } }
        wrong("the entry classes.dex is damaged") { it.also { bytes -> bytes[dex.data.toInt() + 5]++ } }
        wrong("the numbers behind res/late.xml say something else") { it.also { bytes -> bytes[zip["res/late.xml"].run { data + packed }.toInt() + 5]++ } }
        refuse("an entry is there twice") { read(SignLab.zip(small("a") + small("b"))) }
        // A zip in another one is the content of an entry and nothing else.
        val inside = SignLab.zip(listOf(SignItem("a", SignLab.zip(listOf(SignItem("b", "neutral"))))))
        check(read(inside).entries.single().name == "a")
        "entries=${zip.entries.size}"
    },
    // One signer, his certificate, both schemes and every digest.
    "scheme" to {
        val plain = SignLab.zip(items())
        fun verified(bytes: ByteArray, least: Int? = 34) = SignScheme.verified(SignZip(PaxReaderArray(bytes))) { least }.sha256
        fun two(change: (ByteArray) -> ByteArray = { it }) = SignLab.scheme(plain, 2, listOf(Keys.own), attributes = SignLab.beside, change = change)
        fun three(androids: IntRange = 28..Int.MAX_VALUE, attributes: ByteArray = ByteArray(0), keys: List<SignKey> = listOf(Keys.own)) = SignLab.scheme(plain, 3, keys, androids, attributes)
        fun block(second: ByteArray? = two(), third: ByteArray? = three(), vararg more: Pair<Int, ByteArray>, fill: Int = 4096) = SignLab.block(plain, listOfNotNull(second?.let { SignLab.SECOND to it }, third?.let { SignLab.THIRD to it }, *more).toMap(), fill)
        for (sound in listOf(block(), block(fill = 0), SignLab.sign(plain, Keys.own, long = true), block(second = null))) check(verified(sound) == Keys.own.sha256)
        check(SignScheme.claimed(SignZip(PaxReaderArray(plain))) == null && SignScheme.claimed(SignZip(PaxReaderArray(block())))!!.sha256 == Keys.own.sha256)
        for (least in listOf(27, null)) refuse("not signed by the second scheme") { verified(block(second = null), least) }
        refuse("not signed by the third scheme") { verified(block(third = null)) }
        refuse("not signed by the third scheme") { verified(plain) }
        refuse("more than one signer in the third scheme") { verified(block(third = three(keys = listOf(Keys.own, Keys.foreign)))) }
        refuse("the two schemes have another certificate") { verified(block(third = three(keys = listOf(Keys.foreign)))) }
        refuse("the third scheme is for Android 35 to 40") { verified(block(third = three(35..40))) }
        refuse("the third scheme has an attribute") { verified(block(third = three(attributes = SignLab.beside))) }
        refuse("which no signature of ours has") { verified(block(more = arrayOf(0x1b93ad61 to ByteArray(4)))) }
        refuse("something lies in the padding") { verified(block(fill = 0, more = arrayOf(0x42726577 to ByteArray(9).also { it[8] = 1 }))) }
        // The digest is the last thing in the part of the digests: 4 lengths and a number in front of 32 bytes.
        refuse("its signature is about another content") { verified(block(second = two { it.also { bytes -> bytes[20]++ } })) }
        refuse("its signature is not one of") { verified(block(second = two().also { it[it.size - Keys.own.encoded.size - 5]++ })) }
        refuse("another key than its certificate") { verified(block(second = two().also { it[it.size - 1]++ })) }
        refuse("its signature is about another content") { verified(block().also { it[4000]++ }) }
        // The first scheme alone is an old signature that nobody may take for none.
        refuse("only signed by the first scheme") { SignScheme.claimed(SignZip(PaxReaderArray(SignLab.zip(small("a") + SignItem("META-INF/CERT.RSA", "neutral"))))) }
        "sound=4"
    },
    // The same package with another signature, and nothing else.
    "package" to {
        val before = SignLab.sign(SignLab.zip(items()), Keys.platform)
        fun after(items: List<SignItem> = items(), key: SignKey = Keys.own) = SignLab.sign(SignLab.zip(items), key)
        proven(before, after())
        proven(SignLab.zip(items()), after())
        proven(SignLab.sign(SignLab.zip(items() + SignItem("META-INF/MANIFEST.MF", "old") + SignItem("META-INF/CERT.SF", "old") + SignItem("META-INF/CERT.RSA", "old")), Keys.platform), after())
        proven(before, after(items().map { if (it.late) SignItem(it.name, it.bytes, it.stored, late = true, twice = true) else it }))
        SignLab.zip(items(34)).let { zip -> proven(zip, SignLab.block(zip, mapOf(SignLab.THIRD to SignLab.scheme(zip, 3, listOf(Keys.own))))) }
        SignLab.zip(items()).let { zip -> refuse("not signed by the second scheme") { proven(zip, SignLab.block(zip, mapOf(SignLab.THIRD to SignLab.scheme(zip, 3, listOf(Keys.own))))) } }
        refuse("it has the certificate ${Keys.foreign.sha256}") { proven(before, after(key = Keys.foreign)) }
        refuse("it has the certificate ${Keys.platform.sha256}") { proven(before, before) }
        fun other(word: String, change: (MutableList<SignItem>) -> Unit) = refuse(word) { proven(before, after(items().toMutableList().also(change))) }
        fun MutableList<SignItem>.put(name: String, make: (SignItem) -> SignItem) { val at = indexOfFirst { it.name == name }; this[at] = make(this[at]) }
        other("the entry res/a.txt is missing") { it.removeLast() }
        other("the entry res/b.txt is one too many") { it += SignItem("res/b.txt", "b") }
        other("the entries stand in another order") { it.add(1, it.removeLast()) }
        other("the entry res/a.txt is another one") { it.put("res/a.txt") { item -> SignItem(item.name, "Neutral\n") } }
        other("the entry res/a.txt is another one") { it.put("res/a.txt") { item -> SignItem(item.name, item.bytes, time = 0x2822) } }
        other("the entry res/late.xml is another one") { it.put("res/late.xml") { item -> SignItem(item.name, item.bytes, stored = false) } }
        other("the entry res/a.txt is packed in another way") { it.put("res/a.txt") { item -> SignItem(item.name, item.bytes, stored = false) } }
        other("the entry lib/neutral.so does not begin at a multiple of 4096 any more") { it.put("lib/neutral.so") { item -> SignItem(item.name, item.bytes) } }
        other("the entry classes.dex does not begin at a multiple of 4 any more") { it.put("classes.dex") { item -> SignItem(item.name, item.bytes, step = 1) } }
        // Lumen Home gets the key of the film database where the other keys are. That one file, that one package, and only if it came without.
        val film = SignItem(SignProof.FILM, "0123456789abcdef")
        proven(before, after(items() + film), home = true)
        proven(before, after(), home = true)
        refuse("the entry ${SignProof.FILM} is one too many") { proven(before, after(items() + film)) }
        refuse("the entry res/b.txt is one too many") { proven(before, after(items() + film + SignItem("res/b.txt", "b")), home = true) }
        refuse("the entry res/a.txt is missing") { proven(before, after(items().dropLast(1) + film), home = true) }
        for (other in listOf("", "too short", "0123456789 abcdef", "0123456789abcdef\n")) refuse("${SignProof.FILM} has something else than a key") { proven(before, after(items() + SignItem(SignProof.FILM, other)), home = true) }
        val with = SignLab.sign(SignLab.zip(items() + film), Keys.platform)
        proven(with, after(items() + film), home = true)
        refuse("the entry ${SignProof.FILM} is another one") { proven(with, after(items() + SignItem(SignProof.FILM, "0123456789abcdeX")), home = true) }
        // The same length and the same checksum in the header, and still another content.
        refuse("the entry classes.dex has another content") { proven(before, after().also { bytes -> val at = SignZip(PaxReaderArray(bytes))["classes.dex"].data.toInt(); bytes[at + 9]++ }) }
        "sound=5"
    },
    // The container, the seal and the files of a module.
    "module" to {
        val before = container(payload(inner(Keys.platform), Keys.module), Keys.module)
        fun after(files: ByteArray = SignLab.filesystem(this.files, inner(Keys.own)), seal: (ByteArray) -> ByteArray = { SignLab.seal(it, Keys.module) }) = container(seal(files), Keys.module)
        module(before, after())
        // With keys of its own name, and with no package that changes: then the files are the same ones, byte for byte.
        module(before, container(payload(inner(Keys.own), Keys.ownModule), Keys.ownModule), Keys.ownModule)
        module(before, container(payload(inner(Keys.platform), Keys.ownModule), Keys.ownModule), Keys.ownModule, emptyMap())
        val quiet = SignLab.filesystem(files, inner(Keys.shared))
        fun bare(key: SignKey) = container(SignLab.seal(quiet, key, tree = false), key)
        module(bare(Keys.module), bare(Keys.ownModule), Keys.ownModule, emptyMap())
        fun other(word: String, after: ByteArray, key: SignKey = Keys.module) = refuse(word) { module(before, after, key) }
        other("the package ab.apk in the module is not signed", before)
        other("the package ab.apk in the module: it has the certificate ${Keys.foreign.sha256}", after(SignLab.filesystem(files, inner(Keys.foreign))))
        other("the package ab.apk in the module: the entry a.txt is another one", after(SignLab.filesystem(files, inner(Keys.own, "INNER\n"))))
        other("the file block in the module has another content", after(SignLab.put(SignLab.filesystem(files, inner(Keys.own)), "block", ByteArray(4096) { 'z'.code.toByte() })))
        refuse("the file ab.apk in the module has another content") { module(before, after(), inner = emptyMap()) }
        refuse("no package bin/none in the module") { module(before, after(), inner = mapOf(SignLab.INNER to Keys.own, "bin/none" to Keys.own)) }
        fun renamed(from: String, to: String) = SignLab.filesystem(files, inner(Keys.own)).also { all -> val at = (0..all.size - from.length).single { start -> from.indices.all { all[start + it] == from[it].code.toByte() } }; to.toByteArray().copyInto(all, at) }
        other("the file unwritten of the module is missing", after(renamed("unwritten", "Unwritten")))
        // The keys: of the container, in apex_pubkey, and behind the seal.
        other("it has the certificate ${Keys.module.sha256}", container(payload(inner(Keys.own), Keys.module), Keys.module), Keys.ownModule)
        other("apex_pubkey is not the key", SignLab.sign(SignLab.zip(SignLab.module(payload(inner(Keys.own), Keys.foreign), Keys.foreign)), Keys.module))
        other("the payload is signed by another key than apex_pubkey has", SignLab.sign(SignLab.zip(SignLab.module(payload(inner(Keys.own), Keys.foreign), Keys.module)), Keys.module))
        // The seal says what it said before, and is right.
        other("the seal of the payload says something else: salt=", after { SignLab.seal(it, Keys.module, salt = ByteArray(8) { 8 }) })
        other("the seal of the payload says something else: property apex.key=other", after { SignLab.seal(it, Keys.module, properties = mapOf("apex.key" to "other")) })
        other("the seal of the payload says something else: rollback=1 0", after { SignLab.seal(it, Keys.module, rollback = 1) })
        other("the seal of the payload says something else: tree=false", after { SignLab.seal(it, Keys.module, tree = false) })
        val size = files.size
        other("the seal of the payload is about other files", after { own -> SignLab.seal(own, Keys.module) { it[size - 1]++ } })
        other("the tree of the payload is damaged", after { own -> SignLab.seal(own, Keys.module) { it[size + 5]++ } })
        other("something lies between the parts of the payload", after { own -> SignLab.seal(own, Keys.module) { it[it.size - 100]++ } })
        other("the signature of the payload is wrong", after { own -> SignLab.seal(own, Keys.module) { bytes -> val start = java.nio.ByteBuffer.wrap(bytes, bytes.size - 64, 64).slice().getLong(20).toInt(); bytes[start + 256 + 40]++ } })
        // The container keeps every other entry, and its payload begins with a page.
        fun around(change: (List<SignItem>) -> List<SignItem>) = SignLab.sign(SignLab.zip(change(SignLab.module(payload(inner(Keys.own), Keys.module), Keys.module))), Keys.module)
        other("the entry AndroidManifest.xml is another one", around { all -> all.map { if (it.name == "AndroidManifest.xml") SignItem(it.name, "Neutral".toByteArray(), stored = false) else it } })
        other("the entry more is one too many", around { it + SignItem("more", "more") })
        other("the entries stand in another order", around { all -> all.take(1) + all.drop(1).reversed() })
        other("apex_payload.img does not begin with a page", around { all -> listOf(SignItem("AndroidManifest.xml", "neutral".toByteArray(), stored = false)) + all.filter { it.name != "AndroidManifest.xml" }.map { SignItem(it.name, it.bytes, it.stored) } })
        // It is put together anew, so another compression of the same content is no change.
        module(before, around { all -> all.map { if (it.name == "AndroidManifest.xml") SignItem(it.name, it.bytes, stored = false, time = 0x2830) else it } })
        "sound=5"
    },
    // The plain module in a packed one, which names its digest.
    "packed" to {
        val (old, new) = payload(inner(Keys.platform), Keys.module) to payload(inner(Keys.own), Keys.ownModule)
        val before = packed(old, Keys.module, MODULE)
        capex(before, packed(new, Keys.ownModule, MODULE))
        fun around(change: (List<SignItem>) -> List<SignItem>, key: SignKey = Keys.ownModule) = SignLab.sign(SignLab.zip(change(SignLab.packed(container(new, Keys.ownModule), new, Keys.ownModule))), key)
        fun put(name: String, bytes: ByteArray) = around({ all -> all.map { if (it.name == name) SignItem(name, bytes, it.stored) else it } })
        // apex_compression_tool puts the entries into an order of its own.
        capex(before, around({ it.reversed() }))
        refuse("the entry apex_build_info.pb is one too many") { capex(before, around({ it + SignItem("apex_build_info.pb", "neutral") })) }
        refuse("names another payload than the one in it") { capex(before, put(SignModule.MANIFEST, SignLab.manifest(MODULE, "0".repeat(64)))) }
        refuse("of the packed module says something else") { capex(before, put(SignModule.MANIFEST, SignLab.manifest("other.module", SignLab.root(new)))) }
        refuse("of the packed module is not the key") { capex(before, put(SignModule.KEY, Keys.module.payload)) }
        refuse("it has the certificate ${Keys.module.sha256}") { capex(before, around({ it }, Keys.module)) }
        refuse("it has the certificate ${Keys.module.sha256}") { capex(before, put(SignModule.ORIGINAL, container(payload(inner(Keys.own), Keys.module), Keys.module))) }
        refuse("the package ab.apk in the module is not signed") { capex(before, packed(payload(inner(Keys.platform), Keys.ownModule), Keys.ownModule, MODULE)) }
        // What an order reads out of it: the certificates of both containers have to be one.
        refuse("the packed module and the plain one in it have another signature") { SignSeen.of("a.capex", PaxReaderArray(SignLab.sign(SignLab.bare(before), Keys.foreign))) }
        "sound=2"
    },
    // The table that says what becomes of a certificate, and the certificates that it names.
    "table" to {
        val sound = table(false).lines().filter { it.isNotEmpty() }.drop(2).map { it.split('\t') }
        fun rows(change: (MutableList<List<String>>) -> Unit) = LayerSigner.rows("signing.tsv", 3, sound.toMutableList().also(change))
        check(rows {}.size == 4 && rows { all -> all.replaceAll { row -> listOf("neutral,other") + row.drop(1) } }.map { it.recipe }.toSet() == setOf("neutral", "other"))
        fun wrong(issue: LayerIssue, where: String, change: (MutableList<List<String>>) -> Unit) { val e = runCatching { rows(change) }.exceptionOrNull(); check(e is LayerRefused && e.issue == issue && where in e.where) { "expected $issue $where, got $e" }; refused++ }
        fun cell(row: Int, column: Int, text: String): (MutableList<List<String>>) -> Unit = { all -> all[row] = all[row].toMutableList().also { it[column] = text } }
        wrong(LayerIssue.CELLS, "line 3") { it[0] = it[0].dropLast(1) }
        for ((row, column, text) in listOf(Triple(0, 0, "Neutral"), Triple(1, 1, "platform"))) wrong(LayerIssue.VALUE, "line ${row + 3}", cell(row, column, text))
        check(rows { cell(3, 3, "changed")(it); cell(3, 4, "keys/public/apex/{module}.x509.pem")(it) }.last().role == LayerSigner.CHANGED)
        wrong(LayerIssue.VALUE, "line 6 public", cell(3, 3, "changed"))
        for ((row, text) in listOf(0 to "-", 1 to "module", 1 to "changed", 3 to "platform", 3 to "-")) wrong(LayerIssue.VALUE, "line ${row + 3} role", cell(row, 3, text))
        for ((row, text) in listOf(0 to "-", 2 to "keys/public/a.x509.pem", 1 to "keys/../a.x509.pem", 1 to "keys/public/a.pem", 1 to "keys/public/{module}.x509.pem", 3 to "keys/public/a.x509.pem")) wrong(LayerIssue.VALUE, "line ${row + 3} public", cell(row, 4, text))
        wrong(LayerIssue.VALUE, "line 4: platform has another certificate in line 3", cell(1, 4, "keys/public/a.x509.pem"))
        wrong(LayerIssue.DUPLICATE, "line 7 for neutral") { it += it[1] }
        for (row in listOf(0 to "unsigned", 3 to "module")) wrong(LayerIssue.ROWS, "no row ${row.second} for neutral") { it.removeAt(row.first) }
        "rows=${sound.size}"
    },
    // Which files get another signature follows from the certificates in the finished tree.
    "order" to {
        val desk = desk()
        val order = ordered(desk)
        val lines = Files.readAllLines(order.resolve("$MODEL/order.tsv"))
        val delta = digest(PackReviewDraft.of(lab.sources(desk, tools)).delta)
        check(lines.takeWhile { it != SignOrder.header.joinToString("\t") } == listOf("lumen-sign-order\t1", "model\t$MODEL", "version\t${desk.version}", "buildId\t${desk.buildId}", "commit\t-", "baseSha256\t${digest(Files.readAllBytes(desk.image))}", "reviewSha256\t$delta", "certificate\tplatform\t${Keys.own.sha256}")) { "$lines" }
        val base = base(false)
        val apps = lab.apks(PAIR).associate { apk -> "system/${lab.layout(PAIR).entries.single { it.app == apk.app }.path}" to apk.pin }
        val wanted = (apps + listOf(RES, "system/priv-app/Base/Base.apk", "system/product/priv-app/Own/Own.apk").associateWith { digest(base.getValue(it)!!) }).mapValues { (_, sha256) -> listOf("apk", "platform", sha256, "-") } + (APEX to listOf("apex", "module", digest(base.getValue(APEX)!!), "${SignLab.INNER}=platform"))
        val rows = rows(order)
        check(rows.associate { it[0] to listOf(it[1], it[2], it[3], it[5]) } == wanted && rows.map { it[0] } == wanted.keys.sorted()) { "$rows" }
        check(Files.list(order.resolve("objects")).use { all -> all.map { "${it.fileName}" to digest(Files.readAllBytes(it)) }.toList() }.let { all -> all.all { it.first == it.second } && all.map { it.first }.toSet() == rows.map { it[3] }.toSet() })
        for (row in rows) check(Files.size(order.resolve("objects/${row[3]}")) == row[4].toLong())
        // With keys for everything every module is in it, and each package in one has its role.
        val full = rows(ordered(desk(full = true)))
        check(full.filter { it[1] != "apk" }.map { listOf(it[0], it[1], it[2], it[5]) } == listOf(listOf(APEX, "apex", "release", "${SignLab.INNER}=platform"), listOf(CAPEX, "capex", "release", "${SignLab.INNER}=platform"), listOf("system/apex/neutral.quiet.apex", "apex", "release", "${SignLab.INNER}=shared")) &&
            full.single { it[0] == "system/app/Neutral/Neutral.apk" }[2] == "shared") { "$full" }
        // With keys for the modules that change the quiet one stays, and a packed one can be sealed again.
        val some = rows(ordered(changed { it[CAPEX] = packed(payload(inner(Keys.platform), Keys.module), Keys.module, "neutral.packed") }))
        check(some.filter { it[1] != "apk" }.map { listOf(it[0], it[1], it[2], it[5]) } == listOf(listOf(APEX, "apex", "release", "${SignLab.INNER}=platform"), listOf(CAPEX, "capex", "release", "${SignLab.INNER}=platform")) &&
            some.none { it[0] == "system/app/Neutral/Neutral.apk" }) { "$some" }
        unsignable("keys/public/apex/$MODULE.x509.pem", changed().also { Files.delete(it.module.resolveSibling("keys/public/apex/$MODULE.x509.pem")) })
        // A certificate that nobody knows, a strange package without any, and a packed module that would have to change.
        unsignable("Neutral.apk: the certificate ${Keys.foreign.sha256}", desk { it["system/app/Neutral/Neutral.apk"] = SignLab.sign(SignLab.zip(small("a")), Keys.foreign) })
        unsignable("Neutral.apk: it has no signature, and it is no package of Lumen OS", desk { it["system/app/Neutral/Neutral.apk"] = SignLab.zip(small("a")) })
        // The build takes the signature away with a fix, so a package of base-fixes.tsv gets the key of the model.
        val repaired = desk { it["system/app/Neutral/Neutral.apk"] = SignLab.zip(small("a")) }.also { Files.writeString(it.module.resolve("layer/base-fixes.tsv"), "layer-base-fixes\t2\npath\tsha256\tfixes\napp/Neutral/Neutral.apk\t${digest("as the base has it")}\ta_fix\n") }
        check(rows(ordered(repaired)).single { it[0] == "system/app/Neutral/Neutral.apk" }.let { it[1] == "apk" && it[2] == "platform" })
        unsignable("Neutral.apk: no zip", desk { it["system/app/Neutral/Neutral.apk"] = "NOT AN APK, NEUTRAL TEXT\n".toByteArray() })
        unsignable("the package ab.apk in the module: the certificate ${Keys.foreign.sha256}", desk { it[APEX] = container(payload(inner(Keys.foreign), Keys.module), Keys.module) })
        unsignable("a packed module with a package that changes", desk { it[CAPEX] = packed(payload(inner(Keys.platform), Keys.module), Keys.module, "neutral.packed") })
        unsignable("has no row for neutral", desk().also { Files.delete(it.module.resolve("layer/signing.tsv")) })
        unsignable("made without -PsignedFiles", desk().also { it.signed = it.root })
        // The version of a release asks all that a release is asked.
        check(rows(ordered(desk(released = true))).size == rows.size)
        unsignable("REVIEW", desk(released = true).also { it.review("delta", digest("another")) })
        "rows=${rows.size} full=${full.size}"
    },
    // What comes back takes the place of the unsigned files, and every process behind the stage works out the same tree.
    "signed" to {
        for (full in listOf(false, true)) {
            val desk = desk(full)
            stage(desk)
            val plain = lab.said(desk)
            val before = Files.readAllBytes(desk.destination.resolve("differences.tsv"))
            val order = ordered(desk)
            val rows = rows(order)
            desk.signed = answer(order)
            desk.destination = desk.out.resolve("signed")
            stage(desk)
            val said = lab.said(desk)
            fun all(name: String) = said.filter { it[0] == name }.map { it.drop(1) }
            check(all("signed") == listOf(listOf(digest(Files.readAllBytes(desk.signed!!.resolve("$MODEL/signed.tsv"))), digest(Files.readAllBytes(order.resolve("$MODEL/order.tsv"))))) && all("unsigned").isEmpty() && plain.any { it[0] == "unsigned" })
            check(all("signed-by") == listOfNotNull(listOf("platform", Keys.own.sha256), listOf("shared", Keys.ownShared.sha256).takeIf { full })) { "${all("signed-by")}" }
            // The receipt names every path with its file before and after, and the tree has exactly those.
            val receipt = all("signed-file")
            check(receipt.map { it[0] } == rows.map { it[0] } + SEINFO && receipt.dropLast(1).map { it[1] } == rows.map { it[3] })
            for ((path, _, after) in receipt) check(digest(tree(desk, path)) == after) { path }
            val expected = seinfo("platform" to Keys.own, "shared" to (if (full) Keys.ownShared else Keys.shared))
            check(tree(desk, SEINFO).decodeToString() == expected)
            // Everything else is the unsigned tree, and the review is about that one.
            fun files(name: String) = desk.out.resolve(name).resolve("tree").let { root -> Files.walk(root).use { all -> all.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }.map { "${root.relativize(it)}" to digest(Files.readAllBytes(it)) }.toList().toMap() } }
            val (was, now) = files("delivery") to files("signed")
            check(was.keys == now.keys && was.keys.filter { was[it] != now[it] }.toSet() == receipt.map { it[0] }.toSet())
            check(Files.readAllBytes(desk.destination.resolve("differences.tsv")).contentEquals(before) && all("review") == plain.filter { it[0] == "review" }.map { it.drop(1) } && all("package") == plain.filter { it[0] == "package" }.map { it.drop(1) })
            // Every returned file is one of the inputs of the image, so a later build sees when it is another one.
            val inputs = Files.readAllLines(desk.destination.resolve("files.tsv")).associate { it.split('\t').let { (file, sha256) -> file to sha256 } }
            check(receipt.dropLast(1).all { "${desk.signed!!.resolve("objects/${it[2]}")}" in inputs } && inputs.all { (file, sha256) -> digest(Files.readAllBytes(Path.of(file))) == sha256 })
            // The process that compares the archive works the signed tree out again. Without the signed files it refuses the very same delivery.
            val archives = archive(desk.destination)
            fun verify() = lab.fresh().resolve("report.tsv").also { report -> PackAudit.run(listOf("verify", "${desk.module}", "${lab.fresh().resolve("order.tsv").also(desk.order::write)}", PAIR, "${desk.destination}", "$archives", "$report"), tools) }
            check(Files.readString(verify()).startsWith("PACKREAD EXACT pair=$PAIR "))
            desk.signed = null
            check(runCatching { verify() }.exceptionOrNull() is PrepackTreeAudit.Mismatch)
            refused++
        }
        // A module that changes comes back with the keys of its own name, and with no others.
        val own = changed().also { it.signed = answer(ordered(it)) }
        stage(own)
        val sealed = SignModule(PaxReaderArray(tree(own, APEX)))
        check(sealed.key.contentEquals(Keys.ownModule.payload) && SignSeen.certificate(sealed).sha256 == Keys.ownModule.sha256 && digest(tree(own, "system/apex/neutral.quiet.apex")) == digest(base(false).getValue("system/apex/neutral.quiet.apex")!!))
        refuse(SIGNED, "$APEX: it has the certificate ${Keys.module.sha256}", changed().also { desk -> desk.signed = answer(ordered(desk), other = { path, bytes -> if (path == APEX) container(payload(inner(Keys.own), Keys.module), Keys.module) else bytes }) })
        // The version of a release stands on the same questions, and the review of the unsigned tree is still good.
        val desk = desk(released = true)
        desk.signed = answer(ordered(desk))
        stage(desk)
        check(lab.said(desk).let { all -> listOf("review", "same", "0", "none", "checking") in all && all.any { it[0] == "release-candidate" } && all.any { it[0] == "signed" } })
        "trees=4"
    },
    // Whatever else comes back is refused before anything is in its place.
    "returned" to {
        val desk = desk()
        val order = ordered(desk)
        fun other(word: String, change: Path.() -> Unit = {}, answer: () -> Path) = refuse(SIGNED, word, desk.also { it.signed = answer().also(change) })
        fun table(word: String, change: (MutableList<List<String>>) -> Unit) = other(word) { answer(order, table = change) }
        val rows = rows(order)
        // Two files that changed their places, by the table and by the order of its rows.
        table("system/framework/framework-res.apk: the entry") { all -> val (a, b) = listOf(RES, "system/priv-app/Base/Base.apk").map { path -> all.indexOfFirst { it[0] == path } }; val (one, two) = all[a] to all[b]; all[a] = one.take(2) + two.drop(2); all[b] = two.take(2) + one.drop(2) }
        table("the rows of the order in another order") { it.add(0, it.removeLast()) }
        table("lacks $RES") { all -> all.removeAll { it[0] == RES } }
        table("signed.tsv has system/more.apk, which nobody ordered") { all -> all += listOf("system/more.apk") + all[0].drop(1) }
        table("in another order, or one of them twice") { all -> all += all[0] }
        table("was made from another file") { it[0] = listOf(it[0][0], digest("other")) + it[0].drop(2) }
        table("or that nobody signed it") { it[0] = listOf(it[0][0], it[0][1], it[0][1], it[0][3]) }
        table("or it has another length") { it[0] = it[0].take(3) + "${it[0][3].toLong() + 1}" }
        for (cells in listOf(rows[0].take(3), listOf(rows[0][0], "-", "-", "1"), listOf(rows[0][0], digest("a"), digest("b"), "0"))) table("signed.tsv line 4") { it[0] = cells }
        for (line in listOf("lumen-signed\t2", "lumen-signed")) other("has another head") { answer(order, head = { listOf(line) + it.drop(1) }) }
        other("answers another order") { answer(order, head = { listOf(it[0], "order\t${digest("other")}", it[2]) }) }
        // The order says the version, the commit and the base too, so an answer is good for no other build.
        refuse(SIGNED, "answers another order", desk().also { it.buildId = "202612220001"; it.signed = answer(order) })
        // Files that nobody asked for, that are gone and that are damaged.
        fun Path.objects() = Files.list(resolve("objects")).use { it.toList() }.sorted()
        other("stands in no signed.tsv", { Files.writeString(resolve("objects/${digest("more")}"), "more") }) { answer(order) }
        other("is not there", { Files.delete(objects().first()) }) { answer(order) }
        other("the returned file is not the one of signed.tsv", { objects().first().let { file -> Files.write(file, Files.readAllBytes(file).also { it[it.size / 2]++ }) } }) { answer(order) }
        other("is no directory with signed files", { Files.move(resolve("objects"), resolve("moved")) }) { answer(order) }
        other("there is no $MODEL/signed.tsv", { Files.move(resolve(MODEL), resolve("other")) }) { answer(order) }
        // Files that are signed and still not the ones that were sent.
        fun given(word: String, path: String, bytes: ByteArray) = other("$path: $word") { answer(order, other = { at, signed -> if (at == path) bytes else signed }) }
        given("it has the certificate ${Keys.foreign.sha256}", RES, SignLab.sign(SignLab.zip(small("res\n")), Keys.foreign))
        given("the entry a.txt is another one", RES, SignLab.sign(SignLab.zip(small("RES\n")), Keys.own))
        given("the entry more is one too many", RES, SignLab.sign(SignLab.zip(small("res\n") + SignItem("more", "more")), Keys.own))
        given("a damaged signing block", RES, SignLab.sign(SignLab.zip(small("res\n")), Keys.own).also { bytes -> val at = SignZip(PaxReaderArray(bytes)).directory.toInt(); bytes[at - 24] = 0; bytes[at - 23] = 0 })
        given("the package ab.apk in the module is not signed", APEX, SignLab.sign(SignLab.bare(base(false).getValue(APEX)!!), Keys.module, long = true))
        given("it has the certificate ${Keys.ownModule.sha256}", APEX, container(payload(inner(Keys.own), Keys.ownModule), Keys.ownModule))
        "rows=${rows.size}"
    },
    // The last questions about the whole tree, and the table by which Android knows the platform.
    "whole" to {
        fun signed(desk: Desk) = desk.also { it.signed = answer(ordered(it)) }
        // A module keeps the certificate of its container, and nobody noticed that it is the one that gives way.
        val container = desk { it[APEX] = SignLab.sign(SignLab.bare(it.getValue(APEX)!!), Keys.platform) }
        container.signed = answer(ordered(container), other = { path, bytes -> if (path == APEX) SignLab.sign(SignLab.bare(bytes), Keys.platform) else bytes })
        refuse(SIGNED, "$APEX: its container is signed by the platform key of the base", container)
        // Another model of the table has a key that a package of this one shows, and a row lets it stay.
        val foreign = desk { it["system/app/Neutral/Neutral.apk"] = SignLab.sign(SignLab.zip(small("a")), Keys.foreign) }
        fun Desk.add(name: String, line: String) = module.resolve("layer/$name").let { Files.writeString(it, Files.readString(it) + line) }
        foreign.add("signing.tsv", "neutral\t${Keys.foreign.sha256}\tneutral\t-\t-\n")
        signed(foreign)
        stage(foreign)
        foreign.destination = foreign.out.resolve("again")
        foreign.add("models.tsv", sister(foreign.module.resolve("layer/models.tsv"), MODEL, "other000", "word.MPROPF" to "old/other.txt").joinToString("") { "$it\n" })
        refuse(SIGNED, "Neutral.apk: it is signed by the key of other000", foreign)
        for ((word, text) in listOf("the platform certificate has to stand in it once" to seinfo("shared" to Keys.shared), "the platform certificate has to stand in it once" to seinfo("platform" to Keys.platform, "again" to Keys.platform), "which layer/signing.tsv does not know" to seinfo("platform" to Keys.platform, "other" to Keys.foreign)))
            refuse(SIGNING, word, signed(desk { it[SEINFO] = text.toByteArray() }))
        // The table of another partition can name somebody else, but nobody who is gone.
        fun beside(key: SignKey) = signed(desk { it["system/product/etc/selinux"] = null; it["system/product/etc/selinux/product_mac_permissions.xml"] = seinfo("neutral" to key).toByteArray() })
        stage(beside(Keys.foreign))
        refuse(SIGNING, "product_mac_permissions.xml: it names the certificate ${Keys.platform.sha256}", beside(Keys.platform))
        refuse(SIGNING, "the tree has no file $SEINFO", signed(desk { it.remove(SEINFO) }))
        "refusals=7"
    },
)

/** Arguments: teaching tables, the real restored-bases.tsv, the small file systems of ext4ReadTest, a private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 5)
    val names = if (args[4] == "all") cases.keys.toList() else args[4].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching sign cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[3]).toRealPath()
    val module = teachingModule(Path.of(args[0]), scratch)
    Files.copy(Path.of(args[1]), module.resolve("restored-bases.tsv"))
    val files = Ext4Lab(Path.of(args[2]).toRealPath(), Files.createDirectory(scratch.resolve("ext4")), scratch).image("plain").raw.clone()
    val lab = SignCases(InputsLab(module, scratch), files)
    val failed = names.filter { name ->
        val result = runCatching { cases.getValue(name)(lab) }
        println("SIGN ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "SignTest" in it.className }.take(4).map { it.lineNumber }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "SIGN failed=$failed" }
    println("SIGN cases=${names.size} refused=${lab.refused} neutral packages and throwaway keys, NOT_GRANTED")
}
