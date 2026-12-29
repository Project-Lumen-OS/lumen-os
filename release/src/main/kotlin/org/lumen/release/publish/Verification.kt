// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.table
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.release.Certificate
import org.lumen.release.Certificates
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.hex
import org.lumen.release.ota.AreaPackage
import org.lumen.release.publicAddress
import org.lumen.release.sha256

/**
 * What every release has to pass, twice: its kit before anything goes up, and the files that came back from the public page. [folder] has the files and [channels] those of the update
 * channels.
 *
 *  - `SHA256SUMS` names exactly the files that people start from, and they are those. The key of the model has signed it, and no key of another model,
 *  - the script of Lumen OS Live asks for this image on this model,
 *  - the file of each channel is signed in the same way, says this model, channel and version, and names the files of this release,
 *  - the package of an update has the signature of the model inside, or on a projector with one half the image of the release.
 */
class Verification(private val facts: ReleaseFacts, private val folder: Path, private val channels: Path, private val certificates: Certificates, private val packages: Packages, private val say: (String) -> Unit) {
    private val faults = mutableListOf<String>()
    private val digests = HashMap<Path, String>()
    private val own = certificates.of(facts)
    private val others = certificates.others(own)

    private fun check(good: Boolean, what: String, otherwise: String) { if (good) say("ok   $what") else { say("FAIL $otherwise"); faults += otherwise } }
    private fun digest(file: Path) = digests.getOrPut(file) { sha256(file).hex() }

    /** Refuses the release with everything that is wrong with it. */
    fun demand() {
        faults.clear()
        sums()
        when (facts) {
            is ReleaseFacts.Live -> script()
            is ReleaseFacts.Updates -> updates(facts)
        }
        if (faults.isNotEmpty()) throw Refused("${facts.tag} does not pass: ${faults.joinToString("; ")}")
        say("ok   ${facts.tag} passes")
    }

    private fun sums() {
        val listed = Files.readAllLines(folder.resolve(SUMS)).filter { it.isNotBlank() }.associate { line -> (LINE.matchEntire(line) ?: throw Refused("$SUMS has the damaged line \"$line\"")).destructured.let { (sha, name) -> name to sha } }
        val wanted = if (facts is ReleaseFacts.Live) facts.assets.drop(2) else listOf(facts.image)
        check(listed.keys == wanted.toSet(), "$SUMS names ${wanted.joinToString(" ")}", "$SUMS names ${listed.keys.joinToString(" ")}, and not ${wanted.joinToString(" ")}")
        for ((name, sha) in listed) folder.resolve(name).let { file -> check(Files.isRegularFile(file) && digest(file) == sha, "$name is the file of $SUMS", "$name is missing or another file than $SUMS says") }
        signed(folder.resolve(SUMS))
    }

    private fun signed(file: Path) {
        val signature = file.resolveSibling("${file.fileName}.sig")
        val name = "${signature.fileName}"
        if (!Files.isRegularFile(signature)) return check(false, "", "there is no $name")
        val wrong = others.firstOrNull { it.signed(file, signature) }
        check(own.signed(file, signature) && wrong == null, "$name is by the key of ${facts.model.id} and by no other one", if (wrong == null) "$name is not by the key of ${facts.model.id}" else "$name is by the key of ${wrong.file}")
    }

    private fun script() {
        val (script, image) = listOf("trial.sh", facts.image).map(folder::resolve)
        if (!Files.isRegularFile(script) || !Files.isRegularFile(image)) return
        val text = Files.readString(script)
        check(listOf(digest(image), "${Files.size(image)}", facts.model.codes.first()).all { it in text }, "trial.sh asks for this image on ${facts.model.codes.first()}", "trial.sh does not name this image or ${facts.model.codes.first()}")
    }

    private fun updates(facts: ReleaseFacts.Updates) {
        for (channel in facts.channels) {
            val file = channels.resolve(channel.file)
            if (!Files.isRegularFile(file)) { check(false, "", "there is no ${channel.file}"); continue }
            signed(file)
            val wrong = try { offer(facts, channel.name, channel.packages, readJsonObject(Files.readAllBytes(file))) } catch (broken: IllegalArgumentException) { "it cannot be read, ${broken.message}" }
            check(wrong == null, "${channel.file} offers the files of ${facts.tag}", "${channel.file} is wrong: $wrong")
        }
        val full = folder.resolve(facts.fullPackage)
        if (facts.areas) return check(packages.system(full) == digest(folder.resolve(facts.image)), "the update package has the image of ${facts.tag}", "the update package has another system than ${facts.image}")
        val signer = packages.signer(full, listOf(own) + others)
        check(signer == own, "the update package is signed by the key of ${facts.model.id}", "the update package is signed by ${signer?.file ?: "no key of ours"}")
    }

    /** What is wrong with [said], the file of a channel, null if nothing is. */
    private fun offer(facts: ReleaseFacts.Updates, channel: String, packaged: Boolean, said: JsonObject): String? {
        facts.differs(channel, said).entries.firstOrNull()?.let { (key, value) -> return "$key is ${said[key]?.line()} and not ${value.line()}" }
        if (!packaged) return names(facts, facts.image, said.table("image"))
        val full = said.tables("packages").singleOrNull() ?: return "it has not one package"
        if (full.text("type") != "full") return "its package is no full one"
        names(facts, facts.fullPackage, full)?.let { return it }
        // Those that change only what is different, each from one older build. See delta in docs/RELEASE.md.
        for (delta in if (said.has("incremental")) said.tables("incremental") else emptyList()) {
            if (delta.text("type") != "delta" || delta.text("from_build_id").isEmpty() || delta.number("from_version_code") !in 1 until facts.code) return "a delta is not from an older build"
            names(facts, delta.text("url").substringAfterLast('/'), delta)?.let { return it }
            val metadata = delta.text("metadata_url").substringAfterLast('/')
            if (delta.text("metadata_url") != publicAddress(facts.tag, metadata) || "-from-" !in metadata) return "the metadata of a delta is ${delta.text("metadata_url")}"
            folder.resolve(metadata).let { if (Files.isRegularFile(it) && digest(it) != delta.text("metadata_sha256")) return "$metadata has another SHA-256" }
        }
        return null
    }

    /** A row about the file [name] of this release: its address, its size and its digest. */
    private fun names(facts: ReleaseFacts, name: String, row: JsonObject): String? {
        val file = folder.resolve(name)
        return when {
            row.text("url") != publicAddress(facts.tag, name) -> "it names ${row.text("url")}"
            Files.isRegularFile(file) && (row.number("size") != Files.size(file) || row.text("sha256") != digest(file)) -> "it names another $name"
            else -> null
        }
    }

    private companion object { val LINE = Regex("([0-9a-f]{64}) [ *](\\S+)") }
}

/** What only the one who makes a package can say about it. */
fun interface Packages {
    /** Which of [keys] has signed the payload in an update package and its metadata, null if none has. */
    fun signer(pack: Path, keys: List<Certificate>): Certificate?
    /** The digest of the whole system in the package of a projector with one half. */
    fun system(pack: Path): String = AreaPackage(pack).image.sha256
}
