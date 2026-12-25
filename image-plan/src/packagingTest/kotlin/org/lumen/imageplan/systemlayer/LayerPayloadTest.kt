// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.tracks.ext4reader.Ext4Lab
import org.lumen.tracks.gateproof.GateReceipt

// Modules that are zips around the small neutral file systems of the ext4 reader, and rows of the HB family on a tree of a few neutral
// nodes. No module and no file of a base.
private class PayloadLab(fixtures: Path, private val scratch: Path) {
    private val images = Ext4Lab(fixtures, scratch, scratch)
    private var serial = 0
    var refused = 0
    fun image(name: String) = images.image(name).raw.clone()

    fun module(vararg entries: Pair<String, ByteArray>): Path = Files.createDirectory(scratch.resolve("module${serial++}")).resolve("neutral.apex").also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { zip -> for ((name, bytes) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }

    fun refuse(cause: String, module: Path, path: String) = refuse(cause) { LayerPayload.file(module, path) }

    fun refuse(cause: String, action: () -> Any) {
        val e = runCatching(action).exceptionOrNull()
        check(e is LayerEditRefused && cause in e.message!!) { "expected a refusal about $cause, got $e" }
        refused++
    }
}

private const val ENTRY = "apex_payload.img"
private const val PRODUCT = "product/etc/build.prop"
private const val RULES = "/(.*)? u:object_r:any:s0\n/system/etc(/.*)? u:object_r:etc:s0\n/system/link -l u:object_r:link:s0\n"
private val labels = mapOf("" to "any", "system" to "any", "system/etc" to "etc", "system/etc/a" to "etc", "system/link" to "link")

/** What a row gets: a tree of [files] below the system directory, or of the nodes in [whole]. */
private fun call(path: String, value: String?, files: Map<String, String> = emptyMap(), sources: Map<String, String> = emptyMap(), whole: Map<String, Node> = emptyMap(), module: Path? = null): LayerCall {
    val tree = object : LayerTree {
        override val prefix = "system"
        override val whole = whole
        override fun nodes() = emptyMap<String, Node>()
        override fun bytes(path: String) = files.getValue(path).encodeToByteArray()
        override fun file(path: String) = checkNotNull(module)
        override fun directory(path: String) = Unit
    }
    return LayerCall(path, sources.values.map { it.encodeToByteArray() }, sources.keys.toList(), value, LayerTools.Real, emptyMap(), tree)
}
private fun nodes(change: Map<String, String> = emptyMap()) = (labels + change).mapValues { (path, type) ->
    Node(when (path) { "system/link" -> Payload.Symlink("etc"); "system/etc/a" -> Payload.Regular(1, "0".repeat(64)); else -> Payload.Directory }, ImageAttributes("0755", 0, 0, "u:object_r:$type:s0"))
}
private val cases = linkedMapOf<String, (PayloadLab) -> Unit>(
    "read" to { lab ->
        // The digests are the ones of the reader's own fixtures.
        for ((image, path, sha) in listOf(Triple("plain", "bin/first", "dc8ffdbf2736dbdf39508017ac594e0d069f3eee9b0f29ece256aa7d831f9ef6"),
            Triple("plain", "block", "5389688abf55bc46639385085bfaf1fda3552f63303e4d4a55d664d0f515d6ac"), Triple("shared", "b", "fb2aa56e692237739ab3f51cff052fa260e686e6dc0704c3c1747d40173e683b"))) {
            val module = lab.module("apex_manifest.pb" to ByteArray(3), ENTRY to lab.image(image))
            check(digest(LayerPayload.file(module, path)) == sha) { "$image $path" }
        }
    },
    "rows" to { lab ->
        val recipe = "rel\tline\t{tag} {vcode} {stats_apps}\n*\trows\t{PROPF}\nusb\trows\t{LPROPF}\n*\temit\twrite\t{out}\n"
        val words = LayerWords(neutralModel(setOf("rel"), mapOf("PROPF" to "devices/x/one.txt", "LPROPF" to "devices/x/two.txt")), LayerValues("neutral", "1.2.3", "202612170949", "a.b,c.d"))
        val made = LayerEditors["props-block"]!!.run(call(PRODUCT, "tag=t-1 vname=1", mapOf(PRODUCT to "a=1\n"), linkedMapOf("props.tsv" to recipe, "one.txt" to "# note\nb=2\n", "two.txt" to "c=3\n")), words)
        check(made.keys == setOf(PRODUCT) && (made.getValue(PRODUCT) as LayerMade.File).content.decodeToString() == "a=1\nt-1 1020399 a.b,c.d\nb=2\n")

        fun contexts(change: Map<String, String> = emptyMap()) = LayerEditorsHb.contexts(call(".", "one two", mapOf("one" to RULES, "two" to ""), whole = nodes(change)))
        check(contexts().isEmpty())
        for ((path, type) in listOf("" to "etc", "system/etc" to "any", "system/etc/a" to "any", "system/link" to "any")) lab.refuse("1 nodes with another label") { contexts(mapOf(path to type)) }

        val module = lab.module(ENTRY to lab.image("plain"))
        fun library(sha256: String) = LayerEditorsHb.module(call("any.apex", "bin/first $sha256", module = module))
        check(library("dc8ffdbf2736dbdf39508017ac594e0d069f3eee9b0f29ece256aa7d831f9ef6").isEmpty())
        lab.refuse("bin/first is another build") { library("0".repeat(64)) }
        lab.refuse("not a name and a digest") { library("a b") }
        lab.refuse("no lib/libbluetooth_jni.so in it") { LayerEditorsHb.bluetooth(call("lib/x.so", null, module = module)) }
    },
    // The packages that need a fix, out of the image of a base, each by its path in the image.
    "packages" to { lab ->
        val image = lab.module().resolveSibling("base.img").also { Files.write(it, lab.image("plain")) }
        val sha = "dc8ffdbf2736dbdf39508017ac594e0d069f3eee9b0f29ece256aa7d831f9ef6"
        fun read(path: String, sha256: String = sha, recorded: Boolean = true) = Files.createTempDirectory(image.parent, "out-").resolve("new").also { LayerBasePackages.read(image, listOf(LayerUnfixed(path, sha256, "neutral")), recorded, it) }
        for (out in listOf(read("bin/first"), read("bin/first", "0".repeat(64), recorded = false))) Files.walk(out).use { all -> check(all.filter { Files.isRegularFile(it) }.toList().single().let { out.relativize(it).toString() == "system/bin/first" && digest(Files.readAllBytes(it)) == sha }) }
        lab.refuse("bin/first is another one than in base-fixes.tsv") { read("bin/first", "0".repeat(64)) }
        lab.refuse("the base has no bin/none") { read("bin/none") }
        lab.refuse("bin is no package of the base") { read("bin") }
        lab.refuse("is there already") { LayerBasePackages.read(image, emptyList(), true, image.parent) }
    },
    "refused" to { lab ->
        val image = lab.image("plain")
        val module = lab.module(ENTRY to image)
        for (path in listOf("bin/none", "/bin/first", ".")) lab.refuse("no $path in it", module, path)
        for (path in listOf("", "bin", "etc/one", "empty")) lab.refuse("$path is no file", module, path)
        lab.refuse("not one $ENTRY", lab.module("other" to image), "bin/first")
        lab.refuse("a payload of 0 bytes", lab.module(ENTRY to ByteArray(0)), "bin/first")
        lab.refuse("MAGIC in its file system", lab.module(ENTRY to image.clone().also { it[1024 + 0x38] = 0 }), "bin/first")
        val whole = Files.readAllBytes(module)
        lab.refuse("not a readable module", module.resolveSibling("cut.apex").also { Files.write(it, whole.copyOf(whole.size / 2)) }, "bin/first")
        lab.refuse("not a readable module", module.resolveSibling("none.apex"), "bin/first")
        // The digest of the entry is in the directory of the zip, so a changed one does not agree with the bytes.
        val sum = whole.indices.last { at -> at + 4 < whole.size && whole.slice(at until at + 4) == listOf<Byte>(0x50, 0x4b, 1, 2) } + 16
        lab.refuse("neutral.apex", module.also { Files.write(it, whole.clone().also { bytes -> bytes[sum] = (bytes[sum] + 1).toByte() }) }, "bin/first")
    },
)

/** Arguments: the directory of the neutral file systems, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching payload cases" }
    val lab = PayloadLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    for (name in names) {
        cases.getValue(name)(lab)
        println("LAYER PAYLOAD PASS $name")
    }
    println("LAYER PAYLOAD cases=${names.size} refused=${lab.refused}")
    GateReceipt.asked()?.write(cases.keys, names)
}
