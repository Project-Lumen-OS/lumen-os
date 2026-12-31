// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import org.lumen.imageplan.approval.Asked

/** What the computer with the keys can be asked for, and what its answer has under the name of each file. */
enum class QuestionKind {
    /** The order of signOrder. objects/<sha256> becomes the signed file, <model>/order.tsv the table signed.tsv. */ FILES,
    /** payload.hash and metadata.hash of an update package: the signature of each digest. */ DIGESTS,
    /** SHA256SUMS and the channel files of a release: the signature of each file. */ SUMS,
    /** The file of a stable channel: its signature. */ STABLE,
    /** The lists of Lumen OS Live: the signature of each. */ CATALOGUE,
    /** Packages of Lumen Store, `<id>-<code>.apk` or for a Lumen Core `<id>-<code>-<model>.apk`: the signed package. */ PACKAGES,
    /** The two lists of Lumen Store, or v4 alone if v3 stays as it is: the signature of each. */ STORE;

    val word = name.lowercase()
}

/**
 * One question. [model] is its name in the registry, "live" for a catalogue, "modules" for what has the key of the modules, and [version] that of the release, the serial of a catalogue. [certificate] is the SHA-256 of the certificate whose key has
 * to sign, null for [QuestionKind.FILES], whose order names all of them. The name ends with the first 16 signs of the digest of the question: the same question has the same folder whoever asks it
 * again, and a file that has changed is another question.
 */
class Question(val kind: QuestionKind, val model: String, val version: String, val certificate: String?, val files: Map<String, FileFact>) {
    val text: String
    val sha256: String
    val name: String

    init {
        need(word.matches(model) && word.matches(version)) { "$model $version is no model with a version" }
        need(if (kind == QuestionKind.FILES) certificate == null else certificate != null && sha.matches(certificate)) { "a question of the kind ${kind.word} names ${if (kind == QuestionKind.FILES) "no" else "its"} certificate" }
        need(files.isNotEmpty() && files.keys.all(path::matches)) { "a question without a file, or with a name that no file has" }
        text = table(listOf(listOf(HEAD, "1"), listOf("kind", kind.word), listOf("model", model), listOf("version", version), listOf("certificate", certificate ?: NONE)) + rows(files))
        sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()))
        name = "${kind.word}-$model-${sha256.take(16)}"
    }

    override fun toString() = "${kind.word} $model $version, ${files.size} file${if (files.size == 1) "" else "s"}"

    internal companion object {
        const val HEAD = "lumen-sign-job"
        const val NONE = "-"
        private val word = Regex("[A-Za-z0-9][A-Za-z0-9.-]{0,40}")
        private val sha = Regex("[0-9a-f]{64}")
        private val path = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*(/[A-Za-z0-9_][A-Za-z0-9_.-]*)*")
        private val size = Regex("[0-9]{1,15}")
        private const val LONGEST = 4L shl 20

        fun rows(files: Map<String, FileFact>) = files.toSortedMap().map { (path, fact) -> listOf("file", path, fact.sha256, "${fact.size}") } + listOf(listOf("END", "${files.size}"))

        /** The words behind [words], which come in this order, the files, and the SHA-256 of the whole table. */
        fun read(file: Path, head: String, vararg words: String): Triple<List<String>, Map<String, FileFact>, String> {
            need(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) < LONGEST) { "$file is missing or no table" }
            val bytes = Files.readAllBytes(file)
            need(bytes.all { it >= 0 }) { "$file has other signs than a table" }
            val said = bytes.decodeToString()
            need(said.endsWith("\n") && '\r' !in said) { "$file is cut off" }
            val lines = said.dropLast(1).split('\n').map { it.split('\t') }
            need(lines.first() == listOf(head, "1") && lines.last() == listOf("END", "${lines.size - 2 - words.size}")) { "$file is not a whole $head" }
            val facts = lines.subList(1, 1 + words.size)
            need(facts.map { it.first() } == words.toList() && facts.all { it.size == 2 }) { "$file says something else than ${words.joinToString(" ")}" }
            val files = linkedMapOf<String, FileFact>()
            for (cells in lines.subList(1 + words.size, lines.size - 1)) {
                need(cells.size == 4 && cells[0] == "file" && path.matches(cells[1]) && sha.matches(cells[2]) && size.matches(cells[3]) && cells[1] !in files) { "$file has a damaged line: ${cells.joinToString(" ").take(120)}" }
                files[cells[1]] = FileFact(cells[2], cells[3].toLong())
            }
            need(files.isNotEmpty() && files.keys.toList() == files.keys.sorted()) { "$file names no file, or not in their order" }
            return Triple(facts.map { it[1] }, files, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))
        }
    }
}

/**
 * What a build computer asks of the computer with the keys, and what comes back, as folders of plain files in [place].
 *
 *     <kind>-<model>-<16 signs>/job.tsv       what is asked for. The folder gets its name when all of it is there
 *                               ask/          the files of the question
 *                               answer/       one file for each of them, under the same name
 *                               answer.tsv    written last: the answer is there
 *                               refused.tsv   in its place: why there is none
 *     asked-<sha256>.tsv        what one run of the button asks, see [Asked]
 *     signer-seen               when the computer with the keys has looked here by itself, see [Watch]
 *
 *     job.tsv      lumen-sign-job  1
 *                  kind         files, digests, sums, stable, catalogue, packages or store
 *                  model, version, certificate, "-" for files
 *                  file         path  sha256  size, one line for each file, sorted
 *                  END          the number of files
 *     answer.tsv   lumen-sign-answer  1
 *                  job          sha256 of job.tsv
 *                  file, END    as above
 *     refused.tsv  lumen-sign-refused  1
 *                  why          one line
 *
 * The computer with the keys is never connected to a build. It opens the connection itself, takes the questions and brings the answers ([Answers]). Nobody can call it: whoever asks looks whether the
 * answer is there, and goes on later. Nothing here believes the folder: each file is compared with its digest, and whoever asked holds the answer to the public certificates.
 */
class Handover(private val place: Path) {
    fun folder(question: Question): Path = place.resolve(question.name)
    /** Whether the answer is there. Whether it is right is asked by [take]. */
    fun answered(question: Question): Boolean = answered(question.name)
    internal fun answered(name: String) = Files.isRegularFile(place.resolve(name).resolve(ANSWER))
    internal fun refused(name: String) = Files.isRegularFile(place.resolve(name).resolve(REFUSED))
    /** Whether the computer with the keys is done with the question [name]: its answer is there, or why there is none. */
    fun settled(name: String): Boolean = answered(name) || refused(name)

    /** Why the computer with the keys gives no answer to [question], null if it has not refused it. It is said once: whoever asks again after that asks for another look. */
    fun refusal(question: Question): String? {
        val file = folder(question).resolve(REFUSED)
        if (answered(question) || !Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > 4096) return null
        val why = Files.readAllLines(file).singleOrNull { it.startsWith("why\t") }?.substringAfter('\t')
        Files.delete(file)
        return why ?: "without a reason"
    }

    internal fun refuse(name: String, why: String) = place.resolve(name).resolve(REFUSED).writeWhole(table(listOf(listOf(REFUSES, "1"), listOf("why", why.replace(Regex("\\s+"), " ").take(400)))))
    /** The tables of the runs that ask, without those that are not what their names say. */
    internal fun asked(): List<Asked> = place.entries().filter(Asked.FILE::matches).mapNotNull { name -> place.resolve(name).let { file -> try { if (Files.size(file) > 1L shl 20) null else Asked.read(name, Files.readString(file)) } catch (_: Exception) { null } } }
    internal fun seen() { Files.writeString(place.resolve(SEEN), "") }
    internal fun questions(): List<String> = place.entries().filter { Files.isRegularFile(place.resolve(it).resolve(JOB)) }

    internal fun read(name: String): Question {
        val (words, files, sha256) = Question.read(place.resolve(name).resolve(JOB), Question.HEAD, "kind", "model", "version", "certificate")
        val kind = QuestionKind.entries.firstOrNull { it.word == words[0] } ?: throw Refused("${words[0]} is no kind of a question")
        val question = Question(kind, words[1], words[2], words[3].takeIf { it != Question.NONE }, files)
        need(question.sha256 == sha256 && question.name == name) { "$name has another name than its question" }
        return question
    }

    /** Lays the files [names] of [source] down as a question. One that is there already stays as it is. One that is older than a week is taken away when a new one comes, answered or not. */
    fun ask(kind: QuestionKind, model: String, version: String, certificate: String?, source: Path, names: Collection<String>): Question {
        need(Files.isDirectory(place)) { "there is no folder $place for the questions to the signing computer" }
        val question = Question(kind, model, version, certificate, names.associateWith { FileFact.of(source.resolve(it)) })
        val folder = folder(question)
        if (!Files.isDirectory(folder)) {
            tidy()
            val draft = Files.createTempDirectory(place, ".ask-")
            try {
                for (name in question.files.keys) draft.resolve("ask").resolve(name).let { to -> Files.createDirectories(to.parent); Files.copy(source.resolve(name), to) }
                requireWhole(draft.resolve("ask"), question.files)
                draft.resolve(JOB).writeWhole(question.text)
                open(draft)
                // Two stocks of one model ask the same, and the other computer may be faster.
                try { Files.move(draft, folder, ATOMIC_MOVE) } catch (failure: FileSystemException) { need(Files.isDirectory(folder)) { "$folder cannot be written: ${failure.reason}" } }
            } finally { draft.wipe() }
        }
        need(read(question.name).sha256 == question.sha256) { "$folder is about something else" }
        return question
    }

    /**
     * Whoever carries the questions is another person than the one who asks, with the group of the folder, and a job writes for itself alone (umask 077 of step.sh). So all of a question is there to be read, and
     * its folder to be written into. Nothing in it is secret: what is asked goes out.
     */
    private fun open(draft: Path) {
        Files.walk(draft).use { it.toList() }.forEach { Files.setPosixFilePermissions(it, PosixFilePermissions.fromString(if (Files.isDirectory(it)) "rwxrwxr-x" else "rw-r--r--")) }
    }

    private fun tidy() {
        val old = Instant.now() - KEEP
        fun past(file: Path) = Files.isRegularFile(file) && Files.getLastModifiedTime(file).toInstant() < old
        // What another account of the build computer has laid there it takes away itself.
        fun Path.away() = try { wipe() } catch (_: IOException) { } catch (_: UncheckedIOException) { }
        for (name in place.entries().filter(NAME::matches)) place.resolve(name).let { if (past(it.resolve(JOB))) it.away() }
        for (name in place.entries().filter(Asked.FILE::matches)) place.resolve(name).let { if (past(it)) it.away() }
    }

    /** That exactly the files of the question lie there, each with its digest. */
    internal fun requireAsked(question: Question) = requireWhole(folder(question).resolve("ask"), question.files)

    /** Puts the files of [made] there as the whole answer. */
    internal fun answer(question: Question, made: Path) {
        val files = question.files.keys.associateWith { FileFact.of(made.resolve(it)) }
        requireWhole(made, files)
        val folder = folder(question)
        folder.resolve("answer").wipe()
        Files.move(made, folder.resolve("answer"), ATOMIC_MOVE)
        folder.resolve(ANSWER).writeWhole(table(listOf(listOf(ANSWERED, "1"), listOf("job", question.sha256)) + Question.rows(files)))
    }

    /** Copies the answer into the new folder [to] and compares the copies, since others may write where the answer lies. */
    fun take(question: Question, to: Path) {
        val folder = folder(question)
        val (job, files, _) = Question.read(folder.resolve(ANSWER), ANSWERED, "job")
        need(job.single() == question.sha256 && files.keys == question.files.keys) { "${folder.resolve(ANSWER)} answers another question" }
        need(Files.notExists(to, NOFOLLOW_LINKS)) { "$to is there already" }
        val draft = Files.createTempDirectory(to.toAbsolutePath().parent, ".answer-")
        try {
            for ((name, fact) in files) {
                val copy = draft.resolve(name).also { Files.createDirectories(it.parent) }
                Files.copy(folder.resolve("answer").resolve(name), copy)
                need(FileFact.of(copy) == fact) { "${folder.resolve("answer").resolve(name)} is not the file of its table" }
            }
            Files.move(draft, to, ATOMIC_MOVE)
        } finally { draft.wipe() }
    }

    internal companion object {
        const val JOB = "job.tsv"
        const val ANSWER = "answer.tsv"
        const val REFUSED = "refused.tsv"
        /** The builds look at its time, see Questions.kt of image-plan. */
        const val SEEN = "signer-seen"
        private const val REFUSES = "lumen-sign-refused"
        private const val ANSWERED = "lumen-sign-answer"
        private val NAME = Regex("(${QuestionKind.entries.joinToString("|") { it.word }})-[A-Za-z0-9.-]+-[0-9a-f]{16}")
        /** A model has 170 MB of files in a question and as many in the answer. Whoever builds the same again after that asks again. */
        private val KEEP = Duration.ofDays(7)

        private fun requireWhole(folder: Path, files: Map<String, FileFact>) {
            val there = if (Files.isDirectory(folder)) folder.names().toSet() else emptySet()
            need(there == files.keys) { "$folder has other files than its table: ${((there - files.keys) + (files.keys - there)).sorted().take(5).joinToString(" ")}" }
            for ((name, fact) in files) need(FileFact.of(folder.resolve(name)) == fact) { "${folder.resolve(name)} is not the file of its table" }
        }
    }
}
