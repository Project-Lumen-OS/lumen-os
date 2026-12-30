// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.lumen.imageplan.line
import org.lumen.imageplan.readJsonObject
import org.lumen.release.Certificate
import org.lumen.release.Certificates
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Waits
import org.lumen.release.need
import org.lumen.release.ota.OwnUpdates
import org.lumen.release.sha256
import org.lumen.sign.Handover
import org.lumen.sign.QuestionKind

/** The computer with the keys has not answered yet. [questions] are the ones that it was asked, their digests by their names. */
class Unsigned(folder: String, val questions: Map<String, String> = emptyMap()) : Waits("the signature: $folder")

/**
 * Asks the computer with the keys, in the folder [place] of [Handover], and takes what it has signed. No key is here. A question that is there already is not asked twice. Without an
 * answer this ends with [Unsigned], and the same call goes on later, in this very run for whoever asks in [patiently]. With one it holds each signature to the public certificate that has to fit, and to those of
 * all other models, which have to refuse it.
 */
class Signatures(private val place: Path, private val certificates: Certificates, private val patience: Patience = Patience.NONE) : OwnUpdates.Sign {
    /** Does [action], and all of it once more when a signature that it lacked has come in the minutes of [patience], see [Patience.through]. */
    fun <T> patiently(action: () -> T): T = patience.through(place, action)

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
            val said = readJsonObject(Files.readAllBytes(kit.resolve(name)))
            val other = (facts as ReleaseFacts.Updates).differs(channel, said).keys
            need(other.isEmpty()) { "$name is not of this release: ${other.joinToString(", ") { "$it ${said[it]?.line()}" }}" }
        }
        sign(QuestionKind.SUMS, facts.model.id, "${facts.version}", certificates.of(facts), kit, listOf(SUMS) + channels.keys)
    }
}

/**
 * The signed files for the images of [models], which have one [version], out of [order], which the task `signOrder` has made. They lie in the new folder [to] as the build takes them with
 * `-PsignedFiles`: `<model>/signed.tsv`, and `objects/<SHA-256 of the signed file>`. The build that packs them judges them, not this. Each model is a question of its own. Those that are not
 * answered yet come back with the name of their question and its SHA-256, and the others are there. What is refused is refused for all models at once: a refusal is said once, and whoever stopped at the
 * first one would hear the next one only when he starts again.
 */
fun signedFiles(place: Path, models: List<String>, version: String, order: Path, to: Path, patience: Patience = Patience.NONE): Map<String, Pair<String, String>> {
    val there = Files.walk(order).use { all -> all.filter { Files.isRegularFile(it) }.map { "${order.relativize(it)}" }.toList() }.toSet()
    val named = models.associateWith { model ->
        val table = "$model/order.tsv"
        need(table in there) { "$order has no order of $model" }
        listOf(table) + Files.readString(order.resolve(table)).split('\t', '\n').map { "objects/$it" }.filter(there::contains).distinct().sorted()
    }
    need(named.values.flatten().toSet() == there) { "$order is not the order of ${models.joinToString(" ")} alone" }
    need(Files.notExists(to)) { "$to is there already" }
    val waits = linkedMapOf<String, Pair<String, String>>()
    val refused = mutableListOf<String>()
    for ((model, names) in named) try {
        patience.through(place) { answered(place, QuestionKind.FILES, model, version, null, order, names, to.toAbsolutePath().parent) { answer ->
            val lines = Files.readAllLines(answer.resolve(names.first())).drop(3).map { it.split('\t') }
            need(lines.all { cells -> cells.size == 4 && cells.subList(1, 3).all(Regex("[0-9a-f]{64}")::matches) }) { "the table of the signed files of $model has a damaged line" }
            val objects = Files.createDirectories(to.resolve("objects"))
            for (cells in lines) objects.resolve(cells[2]).let { if (Files.notExists(it)) Files.copy(answer.resolve("objects").resolve(cells[1]), it) }
            // Last. Without its table a model has no signed files.
            Files.move(answer.resolve(names.first()), Files.createDirectory(to.resolve(model)).resolve("signed.tsv"))
        } }
    } catch (unsigned: Unsigned) { waits[model] = unsigned.questions.entries.single().toPair() } catch (no: Refused) { refused += no.message.orEmpty() }
    need(refused.isEmpty()) { refused.joinToString("\n") }
    return waits
}

/** Whoever asks takes away what is older than a week there. Two models that ask at the same time would take the same old question away. */
private val asking = Any()

/** Asks for [names] of [source] and gives [take] the folder with the answer, which is gone afterwards. It lies in [beside], so that its files can be moved from there. */
internal fun answered(place: Path, kind: QuestionKind, model: String, version: String, certificate: String?, source: Path, names: List<String>, beside: Path = source, take: (Path) -> Unit) {
    val handover = Handover(place)
    val question = synchronized(asking) { handover.ask(kind, model, version, certificate, source, names) }
    handover.refusal(question)?.let { throw Refused("the computer with the keys has refused ${question.name}: $it") }
    // Its table is the last thing that comes, in one move, and each file is held to it.
    if (!handover.answered(question)) throw Unsigned("${handover.folder(question)}", mapOf(question.name to question.sha256))
    val room = Files.createTempDirectory(beside, ".signatures-")
    try { take(room.resolve("answer").also { handover.take(question, it) }) } finally { room.toFile().deleteRecursively() }
}
