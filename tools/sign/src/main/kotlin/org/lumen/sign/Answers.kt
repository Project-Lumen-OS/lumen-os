// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.gson.JsonPrimitive
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.readJsonObject

/** What a question of a kind may hold, and where the key for it may lie below the folder of all keys: a pair of names, of which `*` is any folder or key. So no question gets a signature of a package with the key of an update, nor the other way round. */
private enum class Allowed(val kind: QuestionKind, files: String, vararg val keys: String) {
    DIGESTS(QuestionKind.DIGESTS, "(payload|metadata)\\.hash", "ota", "*/ota", "*/ota/ota"),
    SUMS(QuestionKind.SUMS, "SHA256SUMS|channel/update-[a-z0-9-]+\\.json", "ota", "*/ota", "*/ota/ota"),
    STABLE(QuestionKind.STABLE, "channel/update-[a-z0-9-]+\\.json", "ota", "*/ota", "*/ota/ota"),
    CATALOGUE(QuestionKind.CATALOGUE, "catalog(-v[0-9])?\\.json", "installer-index/*"),
    // Where their keys lie is said by StoreKeys.
    PACKAGES(QuestionKind.PACKAGES, StoreKeys.FILE),
    STORE(QuestionKind.STORE, "v[34]/catalog\\.json"),
    FILES(QuestionKind.FILES, "objects/[0-9a-f]{64}|[a-z0-9]+/order\\.tsv");

    val files = Regex(files)
}

/**
 * Answers the questions of [place]. It shows each one that has no answer yet and signs it, with the key whose certificate the question names. A wrong question stops itself and none of the others. The
 * files of an order are signed by [orders], the packages of the Store by [packages], every other one here. Without a person [approved] holds each question to what the owner has pressed the button for, and [refused] gets the reasons.
 */
internal class Answers(private val place: Handover, private val root: Path, private val keys: Path, private val orders: (folder: Path, model: String, check: Boolean) -> Pair<Map<SignOrderRow, Path>, String>?, private val out: PrintStream = System.out,
    private val approved: (Question, Path) -> Unit = { _, _ -> }, private val refused: (name: String, why: String) -> Unit = { _, _ -> },
    private val packages: (file: Path, key: Key, check: Boolean) -> Path? = { _, _, _ -> error("no package") }, private val store: StoreKeys = StoreKeys.packed) {
    /** Answers the questions with these [names], or all. With [check] it stops before the first signature. [far] brings what lies on another computer. True if nothing was refused. */
    fun answer(names: List<String>, check: Boolean, far: FarPlace? = null): Boolean {
        val there = far?.questions() ?: place.questions()
        for ((name, why) in far?.unread.orEmpty()) if (names.isEmpty() || name in names) out.println("UNREAD   $name: $why")
        (names - there.toSet()).let { need(it.isEmpty()) { "there is no question ${it.joinToString(" ")}" } }
        var (answered, wrong) = 0 to 0
        fun attempt(name: String, block: () -> Unit) { try { block() } catch (failure: Exception) {
            wrong++
            out.println("REFUSED  $name: ${failure.message ?: failure}")
            // A line that breaks or a disk that is full says nothing about the question.
            if (failure is IllegalArgumentException && failure !is LineBroken) refused(name, "${failure.message}")
        } }
        val asked = mutableListOf<Question>()
        for (name in names.ifEmpty { there }.filterNot(place::answered)) attempt(name) { asked += place.read(name).also { out.println("ASKED    $name: $it") } }
        val ready = if (far == null) asked else mutableListOf<Question>().also { whole ->
            var taken = 0
            for (question in asked) attempt(question.name) { taken += far.fetch(question); whole += question }
            if (asked.isNotEmpty()) out.println("$taken files taken")
        }
        for (question in ready) attempt(question.name) {
            answer(question, check)
            if (!check) far?.bring(question)
            out.println("${if (check) "CHECKED " else "SIGNED  "} ${question.name}")
            answered++
        }
        out.println("SIGN_JOBS_${if (wrong > 0) "RED" else "OK"} ${if (check) "checked" else "signed"}=$answered refused=$wrong")
        return wrong == 0
    }

    private fun answer(question: Question, check: Boolean) {
        requireRight(question)
        val asked = place.folder(question).resolve("ask")
        approved(question, asked)
        val key = if (question.kind == QuestionKind.FILES) null else key(question)
        root.scratch { work ->
            val made = Files.createDirectory(work.resolve("answer"))
            fun put(name: String) = made.resolve(name).also { Files.createDirectories(it.parent) }
            if (key == null) {
                val (signed, table) = orders(asked, question.model, check) ?: return
                for ((row, file) in signed) put("${SignOrder.OBJECTS}/${row.sha256}").let { to ->
                    if (Files.notExists(to)) Files.copy(file, to) else need(FileFact.of(to).sha256 == "${file.fileName}") { "${row.sha256} is signed in two ways" }
                }
                Files.writeString(put("${question.model}/${SignOrder.NAME}"), table)
            } else if (question.kind == QuestionKind.PACKAGES) {
                for (name in question.files.keys) packages(asked.resolve(name), key, check)?.let { Files.copy(it, put(name)) }
                if (check) return
            } else {
                if (check) return
                for (name in question.files.keys) key.sign(Files.readAllBytes(asked.resolve(name)), digest = question.kind == QuestionKind.DIGESTS).let { said ->
                    need(said.size == SIGNATURE) { "$name: the signature has ${said.size} bytes, not $SIGNATURE" }
                    Files.write(put(name), said)
                }
            }
            place.answer(question, made)
        }
    }

    /** That a question has the files of its kind, all of the version that it names. */
    private fun requireRight(question: Question) {
        place.requireAsked(question)
        val names = question.files.keys
        names.firstOrNull { !allowed(question).files.matches(it) }?.let { throw Refused("$it does not belong to a question of the kind ${question.kind.word}") }
        if (question.kind == QuestionKind.DIGESTS) need(names == setOf("payload.hash", "metadata.hash") && question.files.values.all { it.size == 32L }) { "the digests are not two of 32 bytes" }
        if (question.kind == QuestionKind.FILES) need(names.filter { it.endsWith(SignOrder.NAME) } == listOf("${question.model}/${SignOrder.NAME}")) { "there is not the one order of ${question.model}" }
        if (question.kind == QuestionKind.PACKAGES) for (name in names) naming(name) { store.requireOwn(question.model, name, place.folder(question).resolve("ask").resolve(name)) }
        if (question.kind == QuestionKind.STORE) need(StoreKeys.V4 in names) { "there is no ${StoreKeys.V4}" }
        for (name in names.filter { it.endsWith(".json") }) {
            // The serial of a press for the Store is that of v4, and v3 has one of its own.
            if (question.kind == QuestionKind.STORE && name == StoreKeys.V3) continue
            val word = if (question.kind == QuestionKind.CATALOGUE || question.kind == QuestionKind.STORE) "serial" else "version"
            val said = try { readJsonObject(Files.readAllBytes(place.folder(question).resolve("ask").resolve(name)))[word] } catch (_: IllegalArgumentException) { null }
            val version = (said as? JsonPrimitive)?.asString ?: throw Refused("$name says no version")
            need(version == question.version) { "$name is of the version $version, not ${question.version}" }
        }
    }

    private fun key(question: Question): Key {
        val top = keyFolder(keys)
        val ofStore = question.kind == QuestionKind.PACKAGES || question.kind == QuestionKind.STORE
        if (ofStore) store.requireKey(question)
        val seen = (if (ofStore) store.places(question.model) else allowed(question).keys.toList()).flatMap { matching(top, it.split('/')) }
        val pem = seen.firstOrNull { certificate(it).sha256 == question.certificate } ?: throw Refused("none of the ${seen.size} keys for ${question.kind.word} has the certificate ${question.certificate}")
        return Key(keyFolder(pem.parent), "${pem.fileName}".removeSuffix(Key.CERTIFICATE))
    }

    private fun matching(folder: Path, words: List<String>): List<Path> {
        val last = words.size == 1
        val names = if (words.first() != "*") listOf(words.first() + if (last) Key.CERTIFICATE else "") else folder.entries().filter { !last || it.endsWith(Key.CERTIFICATE) }
        val found = names.map(folder::resolve)
        return if (last) found.filter { Files.isRegularFile(it) } else found.filter { Files.isDirectory(it) }.flatMap { matching(it, words.drop(1)) }
    }

    private fun allowed(question: Question) = Allowed.entries.single { it.kind == question.kind }

    private companion object {
        /** Every key of an update or a list is an RSA key of 4096 bits. */
        const val SIGNATURE = 512
    }
}
