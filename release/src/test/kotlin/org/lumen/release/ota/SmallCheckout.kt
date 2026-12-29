// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.packsign.SignLab
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.sha256

/** The checkout that the tests read. */
internal val tree: Path = org.lumen.release.Checkout.root
internal fun treeFile(name: String): ByteArray = Files.readAllBytes(tree.resolve(name))

internal fun refused(words: String, action: () -> Unit) {
    val why = assertThrows(Refused::class.java) { action() }.message.orEmpty()
    assertTrue(words in why) { "refused for another reason than \"$words\": $why" }
}

/** Keys that live as long as the tests. Those of updates have 4096 bits, and it takes a moment to find them. */
internal object Keys {
    val platform = SignKey("platform of the model")
    val foreign = SignKey("platform of another model")
    val aosp = SignKey("platform of AOSP")
    val updates = SignKey("updates", 4096)
    val updatesNext = SignKey("updates, the next one", 4096)
    val otherUpdates = SignKey("updates of another model", 4096)
}

/**
 * The real models with their tables, and certificates of [Keys] in the place of the real ones, whose keys nobody here has: [Keys.platform] and [Keys.updates] belong to [model], the others to another model and to AOSP.
 * Everything can be changed for one test.
 */
internal class SmallCheckout(dir: Path, model: String) {
    val root: Path = dir.resolve("checkout")
    val other = if (model == "g0111") "g0100" else "g0111"

    init {
        for (name in names) Files.copy(tree.resolve(name), root.resolve(name).also { Files.createDirectories(it.parent) })
        val own = if (model == "g0082") "keys/public" else "devices/$model/certs"
        write("$own/platform.x509.pem", Keys.platform.pem)
        for ((place, key) in Models.of(tree)[model].certificates zip listOf(Keys.updates, Keys.updatesNext)) write(place, key.pem)
        write("devices/$other/certs/platform.x509.pem", Keys.foreign.pem)
        write("devices/$other/certs/ota.x509.pem", Keys.otherUpdates.pem)
        write("tools/sign/testcerts/platform.x509.pem", Keys.aosp.pem)
    }

    fun write(name: String, text: String): Path = root.resolve(name).also { Files.createDirectories(it.parent) }.let { Files.writeString(it, text) }
    fun change(name: String, old: String, new: String) { val text = Files.readString(root.resolve(name)); check(old in text) { "$name has no $old" }; write(name, text.replace(old, new)) }
    val models: Models get() = Models.of(root)
    val wave: Wave get() = Wave.read(Files.readString(root.resolve(Wave.FILE)))
    fun facts(model: String, version: String): ReleaseFacts = ReleaseFacts.of(models[model], ReleaseVersion.read(version)!!, wave)
    fun rules(model: String, version: String) = UpdateRules(root, facts(model, version) as ReleaseFacts.Updates)

    private companion object {
        val lists = String(treeFile("image-plan/policy/device_files.tsv")).lines().filter { it.startsWith("list\t") }.map { it.split('\t')[1] }
        /** What the release asks of a checkout. The files of the apps are none of its business. */
        val names: List<String> = lists + listOf("image-plan/policy/rules.tsv", "image-plan/policy/exceptions.tsv", "image-plan/policy/packages.tsv", "image-plan/policy/device_files.tsv", "devices/_image/bare_apps.tsv", "tools/lumen/nogms_remove.txt", "devices/ALIASES.tsv", Wave.FILE) +
            listOf("devices" to "(?:model\\.toml|.*\\.x509\\.pem)", "vendors" to "(?:.*\\.toml|trial\\.sh\\.in)", "keys/public" to ".*\\.x509\\.pem", "tools/sign/testcerts" to ".*\\.x509\\.pem", "apps/sdk/testkeys" to ".*\\.x509\\.pem").flatMap { (folder, shape) ->
                Files.walk(tree.resolve(folder)).use { all -> all.filter { Files.isRegularFile(it) && Regex(shape).matches("${it.fileName}") }.map { "${tree.relativize(it)}" }.toList() }
            }
    }
}

/** A binary manifest: tags with their attributes, a text or a number each, all of them inside of the first one. */
internal fun manifest(vararg tags: Pair<String, Map<String, Any>>): ByteArray {
    val words = mutableListOf<String>()
    fun at(word: String) = words.indexOf(word).takeIf { it >= 0 } ?: words.size.also { words += word }
    fun little(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()
    fun end(tag: String) = little(24) { putShort(0x0103); putShort(16); putInt(24); putInt(1); putInt(-1); putInt(-1); putInt(at(tag)) }
    val body = ByteArrayOutputStream()
    for ((tag, attributes) in tags) {
        body.write(little(36) { putShort(0x0102); putShort(16); putInt(36 + 20 * attributes.size); putInt(1); putInt(-1); putInt(-1); putInt(at(tag)); putShort(20); putShort(20); putShort(attributes.size.toShort()) })
        for ((name, value) in attributes) body.write(little(20) { putInt(-1); putInt(at(name)); putInt(-1); putShort(8); put(0); if (value is String) { put(3); putInt(at(value)) } else { put(0x10); putInt(value as Int) } })
        if (tag != tags.first().first) body.write(end(tag))
    }
    body.write(end(tags.first().first))
    val texts = words.map { word -> word.toByteArray().let { byteArrayOf(it.size.toByte(), it.size.toByte()) + it + 0 } }
    val data = texts.fold(ByteArray(0), ByteArray::plus).let { it.copyOf((it.size + 3) / 4 * 4) }
    val pool = little(28 + 4 * words.size) {
        putShort(1); putShort(28); putInt(28 + 4 * words.size + data.size); putInt(words.size); putInt(0); putInt(0x100); putInt(28 + 4 * words.size); putInt(0)
        texts.fold(0) { place, text -> putInt(place); place + text.size }
    } + data
    return little(8) { putShort(3); putShort(8); putInt(8 + pool.size + body.size()) } + pool + body.toByteArray()
}

/** A package that is signed with [key], or with none. */
internal fun pack(name: String, key: SignKey?, asks: List<String> = emptyList(), declares: Map<String, Int> = emptyMap(), files: List<String> = emptyList()): ByteArray {
    val said = manifest("manifest" to mapOf("package" to name, "versionCode" to 1), *declares.map { (permission, level) -> "permission" to mapOf("name" to permission, "protectionLevel" to level) }.toTypedArray(), *asks.map { "uses-permission" to mapOf("name" to it) }.toTypedArray())
    val zip = SignLab.zip(listOf(SignItem("AndroidManifest.xml", said)) + files.map { SignItem(it, "neutral") })
    return if (key == null) zip else SignLab.sign(zip, key)
}

internal fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for ((name, text) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()) } } }.toByteArray()

/**
 * A small signed image of [model] with its receipt, sound as it is. A test changes [files], [folders], [properties] or [receipt] and writes it. On the disk lie only some bytes that depend on all of it, and
 * [read] gives the tree in the place of the file system, whose readers have tests of their own.
 */
internal class MadeImage(private val dir: Path, private val checkout: SmallCheckout, private val model: String, val version: String, name: String = "system.img") {
    val file: Path = dir.resolve(name)
    private val about = checkout.models[model]
    private val updates = about.engine != org.lumen.models.OtaEngine.NONE
    private val areas = about.engine == org.lumen.models.OtaEngine.TWO_AREAS
    val folders = mutableSetOf("system/etc/empty_dir")
    val files = sortedMapOf<String, ByteArray>()
    val properties = linkedMapOf("ro.lumen.version" to version, "ro.lumen.version_code" to code(), "ro.lumen.build_id" to "lumen-test-$version-202612250000", "ro.lumen.models" to about.codes.joinToString(" "), "ro.lumen.source_commit" to COMMIT,
        "ro.lineage.display.version" to "$version (kmuradoff)", "ro.adb.secure" to "1", "persist.sys.usb.config" to if (about.image("recipe") == "rs30") "mtp" else "none")
    /** The build says neither a decision nor a public commit about a trial. */
    private val released = TrialVersion.read(version) == null
    val receipt = mutableListOf(listOf("image-summary", "1"), listOf("model", model), listOf("base", "b".repeat(64)), listOf("layer-version", version, "202612250000"), listOf("layer-source-commit", COMMIT), listOf("epoch", "1230768000"),
        listOf("uuid", "8b0c3a52-5d0e-4c5e-9a3a-000000000001"), listOf("signed", "d".repeat(64), "e".repeat(64)), listOf("signed-by", "platform", Keys.platform.sha256), listOf("release-candidate", "a decision"))
        .filterTo(mutableListOf()) { released || it[0] !in setOf("release-candidate", "layer-source-commit") }

    init {
        files += mapOf(
            "system/build.prop" to "ro.adb.secure=1\nro.build.date.utc=$BUILT\n".toByteArray(),
            "system/system_ext/etc/build.prop" to "ro.adb.secure=1\n".toByteArray(),
            "system/framework/framework-res.apk" to pack("android", Keys.platform, declares = mapOf(PRIVILEGED to 0x12, "android.permission.INTERNET" to 0)),
            HOME to pack("org.lumen.home", Keys.platform, listOf(PRIVILEGED, "android.permission.INTERNET"), files = listOf("assets/tmdb_key")),
            "system/system_ext/priv-app/Settings/Settings.apk" to pack("com.android.tv.settings", Keys.platform, listOf(PRIVILEGED)),
            VIEWER to pack("com.android.htmlviewer", viewer),
            "system/etc/permissions/privapp-lumen.xml" to words("org.lumen.home", PRIVILEGED),
            "system/system_ext/etc/permissions/privapp-ext.xml" to words("com.android.tv.settings", PRIVILEGED),
            "system/etc/selinux/plat_mac_permissions.xml" to "<policy><signer signature=\"${Keys.platform.certificate.der.hex()}\"/></policy>".toByteArray(),
            "system/etc/init/lumen_compat.rc" to treeFile("release/ota/image/lumen_compat.rc"))
        if (updates) {
            val facts = TrialVersion.read(version)?.let { ReleaseFacts.trial(about, it) } ?: checkout.facts(model, version) as? ReleaseFacts.Updates
            properties += mapOf("ro.lumen.ota.gate" to "1", if (areas) "ro.lumen.ota.spare" to about["ota", "spare"]!! else "ro.product.ab_ota_partitions" to (about["ota", "ab_ota_partitions"]?.replace(' ', ',') ?: about.image("word.AB_OTA")!!))
            if (facts != null) properties += mapOf("ro.lumen.ota.device" to facts.wire, "ro.lumen.ota.manifest_url" to "https://github.com/Project-Lumen-OS/lumen-os/releases/download/${facts.channelTag}/${facts.stable.file}")
            files += mapOf("system/etc/security/otacerts.zip" to if (areas) zip("ota.x509.pem" to Keys.updates.pem) else zip("ota.x509.pem" to Keys.updates.pem, "ota_next.x509.pem" to Keys.updatesNext.pem),
                "system/etc/lumen/ota_gate.conf" to treeFile(if (areas) "devices/g0058/image/ota_gate.conf" else "vendors/xgimi/platforms/mt9681/image/ota_gate.conf"))
            for ((place, name) in listOf("init" to "lumen_ota.rc", "lumen" to "lumen_ota.sh", "lumen" to "lumen_ota_hal.sh", "lumen" to "lumen_ota_escape.sh", "lumen" to "lumen_ota_finish.sh", "init" to "lumen_escape.rc", "lumen" to "lumen_escape.sh") + if (areas) listOf("init" to "lumen_areas.rc") else emptyList()) files["system/etc/$place/$name"] = treeFile("release/ota/image/$name")
            files["system/etc/lumen/blobs_allow.txt"] = "set=neutral-a\n".toByteArray()
        }
        for (path in files.keys.filter { it.endsWith(".apk") && it != VIEWER }) receipt += listOf("signed-file", path, "a".repeat(64), "")
    }

    private fun code() = "${org.lumen.models.VersionCode.ORDERED.inside(version)}"
    fun edit(path: String, old: String, new: String) { val text = files.getValue(path).decodeToString(); check(old in text) { "$path has no $old" }; files[path] = text.replace(old, new).toByteArray() }
    fun without(word: String) { check(receipt.removeAll { it[0] == word }) }

    fun write(): MadeImage {
        val all = files + ("system/product/etc/build.prop" to properties.entries.joinToString("") { (key, value) -> "$key=$value\n" }.toByteArray())
        val reading = ImageTree.Companion.Reading()
        for (folder in folders) reading.other(folder, false)
        for ((path, bytes) in all) { reading.content(path)?.use { it.write(bytes) }; reading.file(path, bytes.size.toLong(), sha256(bytes).hex()) }
        val body = sha256(all.entries.joinToString { "${it.key} ${sha256(it.value).hex()}" }.toByteArray()).let { seed -> ByteArray(SIZE) { seed[it % seed.size] } }
        Files.write(Files.createDirectories(dir).resolve(file), body)
        images[sha256(body).hex()] = reading.tree()
        val rows = receipt.map { row -> if (row[0] == "signed-file" && row.last().isEmpty()) row.dropLast(1) + (all[row[1]]?.let { sha256(it).hex() } ?: "f".repeat(64)) else row } + listOf(listOf("image", sha256(body).hex(), "$SIZE"))
        Files.write(file.resolveSibling(Receipt.FILE), rows.map { it.joinToString("\t") })
        return this
    }

    companion object {
        const val COMMIT = "0123456789abcdef0123456789abcdef01234567"
        const val PRIVILEGED = "android.permission.WRITE_SECURE_SETTINGS"
        const val HOME = "system/priv-app/LumenHome/LumenHome.apk"
        const val VIEWER = "system/app/Viewer/Viewer.apk"
        const val BUILT = 1793000000L
        const val SIZE = 1 shl 20
        private val viewer = SignKey("one that nobody knows")
        /** The trees of the images that were written, by the digest of the file. */
        private val images = HashMap<String, ImageTree>()

        fun read(file: Path): ImageTree = images.getValue(sha256(file).hex())
        fun words(name: String, vararg permissions: String) = "<permissions><!-- <privapp-permissions package=\"x\"> --><privapp-permissions package=\"$name\">${permissions.joinToString("") { "<permission name=\"$it\"/>" }}</privapp-permissions></permissions>".toByteArray()
    }
}
