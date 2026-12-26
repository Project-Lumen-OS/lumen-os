// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.lumen.release.Certificate
import org.lumen.release.Certificates
import org.lumen.models.Json
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Waits
import org.lumen.release.need
import org.lumen.release.ota.OwnUpdates
import org.lumen.release.sha256
import org.lumen.sign.Handover
import org.lumen.sign.QuestionKind

/** The computer with the keys has not answered yet. */
class Unsigned(folder: String) : Waits("the signature: $folder")

/**
 * Asks the computer with the keys, in the folder [place] of [Handover], and takes what it has signed. No key is here. A question that is there already is not asked twice. Without an
 * answer this ends with [Unsigned], and the same call goes on later. With one it holds each signature to the public certificate that has to fit, and to those of all other
 * models, which have to refuse it.
 */
class Signatures(private val place: Path, private val certificates: Certificates) : OwnUpdates.Sign {
    /** Puts the signature of each of [names] beside it in [source]. Nothing is written there before all of them are right. */
    fun sign(kind: QuestionKind, model: String, version: String, own: Certificate, source: Path, names: List<String>) = answered(Files.createDirectories(place), kind, model, version, own.sha256, source, names) { answer ->
        val others = certificates.others(own)
        for (name in names) {
            val (file, signature) = source.resolve(name) to Files.readAllBytes(answer.resolve(name))
            // An update package gives its digests themselves, everything else is a file.
            val digest = if (kind == QuestionKind.DIGESTS) Files.readAllBytes(file) else sha256(file)
            need(own.signed(digest, signature)) { "the signature of $name does not verify with ${own.file}" }
            others.firstOrNull { it.signed(digest, signature) }?.let { throw Refused("the signature of $name also verifies with ${it.file}: a wrong key") }
        }
        for (name in names) Files.move(answer.resolve(name), source.resolve(if (name.endsWith(".hash")) name.removeSuffix("hash") + "sig" else "$name.sig"), REPLACE_EXISTING)
    }

    /** The two digests of an update package in [folder]. */
    override fun digests(facts: ReleaseFacts, folder: Path) = sign(QuestionKind.DIGESTS, facts.model.id, facts.name, certificates.of(facts), folder, listOf("payload.hash", "metadata.hash"))

    override fun channel(facts: ReleaseFacts, folder: Path, name: String) = sign(QuestionKind.SUMS, facts.model.id, facts.name, certificates.of(facts), folder, listOf(name))

    /** The sums of a [kit] and its channel files. One that is not of this release is not asked for. */
    fun sums(facts: ReleaseFacts, kit: Path) {
        val channels = (facts as? ReleaseFacts.Updates)?.channels.orEmpty().associate { "channel/${it.file}" to it.name }
        for ((name, channel) in channels) {
            val said = Json.parse(Files.readAllBytes(kit.resolve(name))) as Json.Table
            val wanted = Json.table("device" to (facts as ReleaseFacts.Updates).wire, "channel" to channel, "version" to "${facts.version}", "version_code" to facts.code)
            val other = wanted.of.filter { (key, value) -> said[key] != value }.keys
            need(other.isEmpty()) { "$name is not of this release: ${other.joinToString(", ") { "$it ${said[it]?.line()}" }}" }
        }
        sign(QuestionKind.SUMS, facts.model.id, "${facts.version}", certificates.of(facts), kit, listOf(SUMS) + channels.keys)
    }
}

/**
 * The signed files for the image of one [model], out of [order], which the task `signOrder` has made. They lie in the new folder [to] as the build takes them with `-PsignedFiles`:
 * `<model>/signed.tsv`, and `objects/<SHA-256 of the signed file>`. The build that packs them judges them, not this.
 */
fun signedFiles(place: Path, model: String, version: String, order: Path, to: Path) {
    val table = "$model/order.tsv"
    val names = listOf(table) + Files.list(order.resolve("objects")).use { all -> all.map { "objects/${it.fileName}" }.sorted().toList() }
    val there = Files.walk(order).use { all -> all.filter { Files.isRegularFile(it) }.map { "${order.relativize(it)}" }.toList() }
    need(there.toSet() == names.toSet()) { "$order is not the order of $model alone" }
    need(Files.notExists(to)) { "$to is there already" }
    answered(place, QuestionKind.FILES, model, version, null, order, names, to.toAbsolutePath().parent) { answer ->
        val draft = answer.resolveSibling("signed")
        val objects = Files.createDirectories(draft.resolve("objects"))
        for (line in Files.readAllLines(answer.resolve(table)).drop(3)) {
            val cells = line.split('\t')
            need(cells.size == 4 && cells.subList(1, 3).all(Regex("[0-9a-f]{64}")::matches)) { "the table of the signed files has a damaged line" }
            objects.resolve(cells[2]).let { if (Files.notExists(it)) Files.copy(answer.resolve("objects").resolve(cells[1]), it) }
        }
        Files.move(answer.resolve(table), Files.createDirectory(draft.resolve(model)).resolve("signed.tsv"))
        Files.move(draft, to)
    }
}

/** Asks for [names] of [source] and gives [take] the folder with the answer, which is gone afterwards. It lies in [beside], so that its files can be moved from there. */
private fun answered(place: Path, kind: QuestionKind, model: String, version: String, certificate: String?, source: Path, names: List<String>, beside: Path = source, take: (Path) -> Unit) {
    val handover = Handover(place)
    val question = handover.ask(kind, model, version, certificate, source, names)
    if (!handover.answered(question)) throw Unsigned("${handover.folder(question)}")
    val room = Files.createTempDirectory(beside, ".signatures-")
    try { take(room.resolve("answer").also { handover.take(question, it) }) } finally { room.toFile().deleteRecursively() }
}
