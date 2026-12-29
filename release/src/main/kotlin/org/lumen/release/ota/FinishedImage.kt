// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import java.util.zip.ZipInputStream
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.imageplan.imagepolicy.PolicyScope
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.OtaEngine
import org.lumen.models.TrialVersion
import org.lumen.models.words
import org.lumen.release.Refused
import org.lumen.release.Wave
import org.lumen.release.Way
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/** What the build has written about the image that it has packed, the table summary.tsv beside it (image-plan/README.md). It ties the finished file to the reviewed tree and to the order that was signed. */
class Receipt private constructor(private val rows: List<List<String>>) {
    /** The cells behind [word], of each row that begins with it. */
    fun all(word: String): List<List<String>> = rows.filter { it[0] == word }.map { it.drop(1) }
    /** The cell [at] behind [word], null if there is not exactly one such row. */
    fun one(word: String, at: Int = 0): String? = all(word).singleOrNull()?.getOrNull(at)

    companion object {
        const val FILE = "summary.tsv"
        /** That of [image], null if none lies beside it. */
        fun of(image: Path): Receipt? = image.resolveSibling(FILE).takeIf(Files::isRegularFile)?.let { file -> Receipt(Files.readAllLines(file).filter { it.isNotBlank() }.map { it.split('\t') }) }
    }
}

/** Which certificate may be on what in the image of one [model]. */
private class ImageCertificates(root: Path, private val model: Model, models: Models) {
    private val release = root.resolve("keys/public")
    private val own = root.resolve("devices/${model.id}/certs")
    /** A model without a folder for them signs everything with the keys of the project, also what the base has from Android. */
    val everything = !Files.isDirectory(own)
    private val mine = named(if (everything) release else own)
    val platform: SignCertificate = mine["platform"] ?: throw Refused("${model.id} has no platform certificate")
    val test: SignCertificate = named(root.resolve("tools/sign/testcerts")).getValue("platform")
    private val testPlatforms = named(root.resolve("apps/sdk/testkeys")).values.map { it.sha256 } + test.sha256
    private val tests = named(root.resolve("tools/sign/testcerts")).values.map { it.sha256 } + testPlatforms
    /** Those whose updates the system of the model takes, in their order: the updater holds a channel to the first one. */
    val updates: List<String> = model.certificates.map { SignCertificate.pem(Files.readAllBytes(root.resolve(it))).sha256 }
    private val foreign = HashMap<String, String>().also { all ->
        for (folder in listOf("keys/public") + models.all.map { "devices/${it.id}/certs" }) for ((name, certificate) in named(root.resolve(folder)))
            if (mine.values.none { it.sha256 == certificate.sha256 } && certificate.sha256 !in tests) all.putIfAbsent(certificate.sha256, "$name of $folder")
    }

    /** What is wrong with a package that is signed with [signer], null if nothing is. */
    fun wrong(signer: String, name: String?): String? = when {
        signer in testPlatforms || everything && signer in tests -> "has a certificate of the AOSP tests"
        signer in foreign -> "has the certificate ${foreign[signer]}"
        signer != platform.sha256 && (name == "android" || ours.any { name.orEmpty().startsWith(it) }) -> "($name) is not signed with the platform key of the model"
        else -> null
    }

    private companion object {
        val ours = listOf("org.lumen.", "org.z9x.")
        const val PEM = ".x509.pem"
        fun named(folder: Path): Map<String, SignCertificate> = if (!Files.isDirectory(folder)) emptyMap() else Files.list(folder).use { all -> all.filter { "${it.fileName}".endsWith(PEM) }.sorted().toList() }
            .associate { "${it.fileName}".removeSuffix(PEM) to SignCertificate.pem(Files.readAllBytes(it)) }
    }
}

/** An image that was asked everything and may go out. Only [FinishedCheck] makes one, so whoever wants one gets a sound one. */
class FinishedImage internal constructor(val file: Path, val model: Model, val content: Content, internal val tree: ImageTree, val receipt: Receipt?, val notes: List<String>) {
    fun property(name: String): String? = tree.properties[name]
}

/**
 * May this finished, signed system image go out? What has hurt somebody before is asked of the bytes of the image itself, whatever the build has said about it: the receipt, the signatures, the policy
 * of the images, the version, the key of the film database, the way back from a bad start, the lists of the privileged packages and the certificates of the updates.
 */
class FinishedCheck internal constructor(private val root: Path, private val models: Models, private val wave: Wave, private val read: (Path) -> ImageTree) {
    constructor(root: Path, models: Models, wave: Wave) : this(root, models, wave, { ImageTree.read(it) })

    private val policy = ImagePolicy.load { Files.readAllBytes(root.resolve(it)) }
    /** What only the edition with the services of Google has. No image that goes out is one. */
    private val google = GoogleFiles.read(root)

    /**
     * The image at [file], or a refusal with everything that is wrong. A [trial] never goes out, and only OwnUpdates asks for one: it has a version of its own in the place of a decision and names no public
     * commit. Everything else is asked of it too, because somebody uses the projector.
     */
    fun ask(model: Model, file: Path, trial: Boolean = false): FinishedImage {
        val receipt = Receipt.of(file) ?: throw Refused("$file: no ${Receipt.FILE} beside the image. The build writes both, and only together they go out")
        val content = Content(Files.size(file), sha256(file).hex())
        val wrong = mutableListOf<String>()
        if (receipt.one("model") != model.id) wrong += "receipt: it is about ${receipt.one("model") ?: "no model"}, not about ${model.id}"
        if (receipt.one("image") != content.sha256 || receipt.one("image", 1) != "${content.size}") wrong += "receipt: the image is not the one that it was written for"
        val decided = !receipt.one("release-candidate").isNullOrEmpty()
        if (trial && (decided || TrialVersion.read(receipt.one("layer-version").orEmpty()) == null)) wrong += "receipt: ${receipt.one("layer-version")} is no trial"
        if (!trial && !decided) wrong += "receipt: a checking build or a trial (no release-candidate)"
        // With another image every further answer would be about something else.
        refuse(file, wrong)
        val tree = read(file)
        val questions = Questions(model, tree, receipt, trial)
        refuse(file, questions.wrong())
        return FinishedImage(file, model, content, tree, receipt, questions.notes())
    }

    private fun refuse(file: Path, wrong: List<String>) = need(wrong.isEmpty()) { "${file.fileName} may not go out:\n${wrong.joinToString("\n") { "  $it" }}" }

    private inner class Questions(private val model: Model, private val tree: ImageTree, private val receipt: Receipt, private val trial: Boolean) {
        private val properties = tree.properties
        private val version = properties["ro.lumen.version"].orEmpty()
        private val certificates = ImageCertificates(root, model, models)
        private val inits = tree.under("etc/init").filter { it.endsWith(".rc") }.associateWith { tree.text(it).orEmpty() }
        /** It goes out as Lumen OS Live alone, also if the model could take updates. */
        private val live = wave[model.id]?.let { "${it.next}" == version && it.way == Way.LIVE } == true
        /** One that only goes out live may say nothing about a gate and then takes no updates. */
        private val updates = model.engine != OtaEngine.NONE && !(live && "ro.lumen.ota.gate" !in properties)

        fun wrong(): List<String> = buildList {
            addAll(policy.ask(tree, PolicyScope(model.image("recipe").orEmpty(), model.flags)).lines(model.id).map { "POLICY $it" })
            signed(); signers(); version(); filmKey(); emptyFolder(); if (updates) { gate(); updateCertificates() }; privileged(); google(); installer()
        }

        fun notes(): List<String> {
            val known = inits.values.joinToString("\n")
            val vendor = if (updates) health().filterNot { Regex("^\\s*service ${Regex.escape(it)}\\s", RegexOption.MULTILINE).containsMatchIn(known) } else emptyList()
            return listOfNotNull("${tree.nodes.count { it.value != null }} files, ${tree.packages.size} packages", vendor.takeIf { it.isNotEmpty() }?.let { "health services of the vendor, which no image shows: ${it.joinToString(" ")}" })
        }

        /** The files that the computer with the keys has signed are in the image as they came back. */
        private fun MutableList<String>.signed() {
            receipt.all("unsigned").firstOrNull()?.let { add("signed: the receipt says unsigned (${it.joinToString(" ").take(100)})") }
            if (receipt.all("signed").flatten().none(digest::matches)) add("signed: the receipt names no signed table")
            val platform = receipt.all("signed-by").filter { "platform" in it }.flatMap { it.filter(digest::matches) }
            if (platform != listOf(certificates.platform.sha256)) add("signed: the platform certificate of the receipt is $platform, that of the model is ${certificates.platform.sha256}")
            val files = receipt.all("signed-file")
            if (files.isEmpty()) add("signed: the receipt names no signed file")
            for (row in files) {
                val path = row.first()
                val file = tree.nodes[path]
                if (file == null) add("signed: /$path of the receipt is not in the image")
                // before the signature, then behind it
                else if (row.lastOrNull(digest::matches) != file.sha256) add("signed: /$path is not the file that was signed")
            }
        }

        private fun MutableList<String>.signers() {
            for ((path, one) in tree.packages) (if (one.signer == null) one.fault else certificates.wrong(one.signer, one.name))?.let { add("signers: /$path $it") }
            val said = tree.text(MAC).orEmpty().lowercase()
            if (certificates.platform.der.hex() !in said) add("signers: /$MAC does not name the platform certificate of the model")
            if (certificates.test.der.hex() in said) add("signers: /$MAC names the platform certificate of the AOSP tests")
        }

        private fun MutableList<String>.version() {
            if (version != receipt.one("layer-version")) add("version: the image says $version, the receipt ${receipt.one("layer-version")}")
            val commit = receipt.one("layer-source-commit")
            if (!trial && (commit == null || properties["ro.lumen.source_commit"] != commit)) add("version: ro.lumen.source_commit=${properties["ro.lumen.source_commit"]}, the receipt says $commit")
            if (properties["ro.lumen.models"].orEmpty().split(' ', ',').filter { it.isNotEmpty() }.toSet() != model.codes.toSet()) add("version: ro.lumen.models=${properties["ro.lumen.models"]}, the model says ${model.codes.joinToString(" ")}")
        }

        /** The computer with the keys puts the key of the film database into Lumen Home, and it belongs nowhere else. */
        private fun MutableList<String>.filmKey() {
            val (homes, others) = tree.packages.entries.partition { it.key.endsWith("/LumenHome.apk") }
            if (homes.singleOrNull()?.value?.has(FILM) != true) add("film key: Lumen Home has no $FILM, so it shows no posters")
            others.filter { it.value.has(FILM) }.forEach { add("film key: /${it.key} has $FILM, which belongs to Lumen Home alone") }
        }

        /** Without the folder that an init file binds the projector goes back to the other half. */
        private fun MutableList<String>.emptyFolder() {
            val user = inits.entries.firstOrNull { Regex("^[^#\\n]*/$EMPTY\\b", RegexOption.MULTILINE).containsMatchIn(it.value) }
            if (user != null && !tree.isDirectory(EMPTY)) add("empty_dir: /${user.key} binds /$EMPTY, and the image has no such folder")
        }

        /** The gate of the updates: who counts the starts, keeps a good one and goes back from a bad one, and who watches over a start that never completes. */
        private fun MutableList<String>.gate() {
            if (properties["ro.lumen.ota.gate"] != "1") add("gate: ro.lumen.ota.gate=${properties["ro.lumen.ota.gate"]}, not 1")
            fun has(text: String?, shape: String) = text != null && Regex(shape, RegexOption.MULTILINE).containsMatchIn(text)
            val rc = inits[GATE_RC]
            if (rc == null) add("gate: no /$GATE_RC") else {
                for (service in listOf("lumen_ota_watch", "lumen_ota_health", "lumen_ota_mark")) if (!has(rc, "^service $service\\s")) add("gate: /$GATE_RC has no service $service")
                if (!has(rc, "^on post-fs-data") || !has(rc, "^on property:sys\\.boot_completed=1 && property:sys\\.lumen\\.ota=pending")) add("gate: /$GATE_RC does not count the starts or does not wait for the end of the start")
            }
            val script = tree.text(GATE)
            if (script == null) add("gate: no /$GATE") else if (!has(script, "mark-boot-successful|mark_ok") || "restart lumen-ota-rollback" !in script) add("gate: /$GATE does not keep a good start or does not go back from a bad one")
            for (part in parts.findAll(script.orEmpty()).map { it.groupValues[1] }.distinct()) if (tree.text(part) == null) add("gate: no /$part, which /$GATE reads")
            // on a projector with one half nobody else counts a start that ends before the data are there, ends one that hangs there, or knows which system was before
            if (model.engine == OtaEngine.TWO_AREAS && (!has(inits[EARLY_RC], "^on init\\n[ \\t]+exec .* /$GATE early\\n[ \\t]+start lumen_ota_watch$") || !has(tree.text(GATE_CONF), "^hal=areas$"))) add("gate: /$EARLY_RC does not count and watch from init on, or /$GATE_CONF is not for the tables of super (hal=areas)")
            // the first start after an installation for good has no other way back
            if (!has(inits[ESCAPE_RC], "^on post-fs-data\\n(?:[ \\t]+.*\\n)*?[ \\t]+start lumen_escape$") || tree.text(ESCAPE) == null) add("gate: nobody watches a start that never completes: no /$ESCAPE_RC that starts /$ESCAPE")
            if (Regex("^last=(?:fastbootd|restart)$", RegexOption.MULTILINE).findAll(tree.text(GATE_CONF).orEmpty()).count() != 1) add("gate: /$GATE_CONF does not say what ends a start that never completes (last=)")
            if (health().isEmpty()) add("gate: no /$GATE_CONF with its health= services")
        }

        private fun health(): List<String> = Regex("^health=(.+)$", RegexOption.MULTILINE).find(tree.text(GATE_CONF).orEmpty())?.groupValues?.get(1).orEmpty().split(' ', ',').filter { it.isNotBlank() }

        private fun MutableList<String>.updateCertificates() {
            val got = if (tree.nodes[OTACERTS] == null) null else ZipInputStream(ByteArrayInputStream(tree.bytes(OTACERTS))).use { zip -> generateSequence(zip::getNextEntry).map { SignCertificate.pem(zip.readAllBytes()).sha256 }.toList() }
            if (got == null) add("certificates: no /$OTACERTS")
            // The Play 6 has had one since its first image. A second one for later is the matter of an image like any other.
            else (if (model.engine == OtaEngine.TWO_AREAS) model.certificates.size else 2).let { wanted ->
                if (got.size != wanted || got != certificates.updates) add("certificates: /$OTACERTS has not exactly the ${if (wanted == 1) "one update certificate" else "two update certificates"} of the model, the one in use first")
            }
        }

        /** A vendor that enforces the lists restarts for ever if a privileged package asks for a permission that the list of its own partition does not know. A denied one is an answer too. */
        private fun MutableList<String>.privileged() {
            val levels = tree.packages["system/framework/framework-res.apk"]?.declares.orEmpty().filterValues { it and PRIVILEGED != 0 }.keys
            if (levels.isEmpty()) add("privileged: the framework names no privileged permission")
            for (partition in ImageTree.PARTITIONS) {
                val home = "${ImageTree.SYSTEM}/$partition"
                val lists = tree.nodes.keys.filter { it.endsWith(".xml") && (it.startsWith("${home}etc/permissions/") || it.startsWith("${home}etc/sysconfig/")) }.map { comment.replace(tree.text(it).orEmpty(), "") }
                for ((path, one) in tree.packages) if (path.startsWith("${home}priv-app/") && one.name != null && one.name != "android") {
                    val known = lists.flatMap { list -> privileges.findAll(list).filter { it.groupValues[1] == one.name }.flatMap { permission.findAll(it.groupValues[2]).map { word -> word.groupValues[1] } } }
                    val lacks = (one.asks intersect levels) - known.toSet()
                    if (lacks.isNotEmpty()) add("privileged: /$path (${one.name}): the list of its partition has no word about ${lacks.joinToString(" ")}")
                }
            }
        }

        private fun MutableList<String>.google() {
            for ((path, file) in tree.nodes) if (file != null) google.of(path)?.let { add("google: /$path belongs to the services of Google ($it), and no image that goes out has them") }
        }

        /** The app copies the running system into the projector and needs no channel for it, so an image of Lumen OS Live alone must not offer it. */
        private fun MutableList<String>.installer() {
            if (live && properties["ro.lumen.dsu_install"] != "0") tree.packages.filterValues { it.name == INSTALLER }.keys.forEach {
                add("live: /$it offers the installation for good, and ${Wave.FILE} gives $version out as Lumen OS Live alone. An image of it has no such app, or ro.lumen.dsu_install=0")
            }
        }
    }

    private companion object {
        val digest = Regex("[0-9a-f]{64}")
        val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        val privileges = Regex("<privapp-permissions\\s[^>]*?package=\"([^\"]+)\"[^>]*>(.*?)</privapp-permissions>", RegexOption.DOT_MATCHES_ALL)
        val permission = Regex("<(?:deny-)?permission\\s[^>]*?name=\"([^\"]+)\"")
        /** The flag of android.R.attr.protectionLevel for a permission that a package gets by its place. */
        const val PRIVILEGED = 0x10
        const val FILM = "assets/tmdb_key"
        const val INSTALLER = "org.lumen.dsuinstall"
        const val EMPTY = "system/etc/empty_dir"
        const val MAC = "system/etc/selinux/plat_mac_permissions.xml"
        const val OTACERTS = "system/etc/security/otacerts.zip"
        const val GATE_RC = "system/etc/init/lumen_ota.rc"
        const val GATE = "system/etc/lumen/lumen_ota.sh"
        val parts = Regex("(?m)^\\s*\\. \"\\\$R/(system/etc/[^\"]+)\"")
        const val GATE_CONF = "system/etc/lumen/ota_gate.conf"
        const val EARLY_RC = "system/etc/init/lumen_areas.rc"
        const val ESCAPE_RC = "system/etc/init/lumen_escape.rc"
        const val ESCAPE = "system/etc/lumen/lumen_escape.sh"
    }
}

/** What only a system with the services of Google has, tools/lumen/nogms_remove.txt: a path stands for everything below it. */
class GoogleFiles private constructor(private val paths: List<String>) {
    /** The row about [path] of an image, null if it is none of them. */
    fun of(path: String): String? = paths.firstOrNull { path == it || path.startsWith("$it/") }

    companion object {
        const val FILE = "tools/lumen/nogms_remove.txt"
        fun read(root: Path) = GoogleFiles(Files.readAllLines(root.resolve(FILE)).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.also { need(it.isNotEmpty()) { "$FILE names no path" } })
    }
}

/** `<model> <image>`: asks one image by hand. */
class ImageStep : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> = try {
        val (model, image) = words.also { need(it.none(String::isEmpty)) { "checkImage needs -Pmodel=<model> -Pimage=<image>" } }
        val models = Models.of(root.toPath())
        val one = FinishedCheck(root.toPath(), models, Wave.read(Files.readString(root.toPath().resolve(Wave.FILE)))).ask(models[model], root.toPath().resolve(image))
        one.notes.forEach { println("note $it") }
        println("${one.file} may go out as $model ${one.property("ro.lumen.version")}, SHA-256 ${one.content.sha256}")
        emptyList()
    } catch (refused: Refused) { listOf("${refused.message}") }
}
