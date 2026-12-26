// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.HexFormat
import org.gradle.api.GradleException

/** What the store says about one file. */
enum class InputState { THERE, MISSING, WRONG }

/** Why a file cannot be had, in words for the person who has to do something about it. */
class NotAvailable(message: String) : IOException(message)

/**
 * The files of `inputs.lock` on this computer: one directory, each file under its SHA-256, a packed one unpacked. A name
 * in it exists only for a complete file whose size and SHA-256 were right, everything else has the ending `.part`.
 *
 * [offer] is a directory of the person (`-PlumenInputs`) with the files under their own names or under their SHA-256, for a
 * computer without network. It is only read, and with it nothing is downloaded. The same holds for [offline].
 */
class InputStore(val dir: File, private val offer: File? = null, private val offline: Boolean = false,
    private val download: Download = Download(), private val say: (String) -> Unit = {}) {

    /** Where [file] is or will be. */
    fun place(file: InputFile): File = File(dir, file.used.sha256)

    /** Reads [file] whole, unless [quick] is enough for the caller: then only its size. */
    fun state(file: InputFile, quick: Boolean = false): InputState = place(file).let {
        when {
            !it.isFile -> InputState.MISSING
            it.length() != file.used.size || !quick && sha256(it) != file.used.sha256 -> InputState.WRONG
            else -> InputState.THERE
        }
    }

    /** Brings [files] into the store. Tries all of them, then names every one that is still missing and why. */
    fun fetch(files: List<InputFile>) {
        if (offer != null && !offer.isDirectory) throw GradleException("lumenInputs: $offer is no directory")
        val lacks = alone {
            files.mapNotNull { file ->
                try {
                    bring(file)
                    null
                } catch (e: IOException) {
                    "${file.name}: ${e.message ?: e}\n    ${file.purpose}\n    file ${file.file}, ${file.packed.size} bytes, SHA-256 ${file.packed.sha256}\n" +
                        "    " + file.way
                }
            }
        }
        if (lacks.isNotEmpty()) {
            val byHand = files.any { it.address != null && state(it, quick = true) != InputState.THERE }
            throw GradleException("${lacks.size} of ${files.size} inputs are missing.\n" + lacks.joinToString("\n") { "  $it" } + if (!byHand) "" else
                "\nDownload them by hand if the build cannot, put them into one directory under these names and give it as " +
                "-PlumenInputs=<directory> (docs/ENVIRONMENT.md).")
        }
    }

    /** Whether [file] is here or can come: from its address, or out of the directory of the person. */
    fun reachable(file: InputFile): Boolean = file.address != null || state(file, quick = true) == InputState.THERE || offer != null && given(offer, file).any { it.isFile }

    /** The names under which [file] may lie in [offer]: packed, or its content. */
    private fun given(offer: File, file: InputFile) = listOfNotNull(file.file, file.packed.sha256, file.content?.sha256).map { File(offer, it) }

    private fun bring(file: InputFile) {
        val place = place(file)
        when (state(file)) {
            InputState.THERE -> return say("there       ${file.name}")
            InputState.WRONG -> {
                say("changed     ${file.name}: $place is not the file that was stored. It goes and is fetched again")
                Files.delete(place.toPath())
            }
            InputState.MISSING -> {}
        }
        val part = File(dir, "${file.packed.sha256}.part")
        if (offer != null) {
            val whole = listOf(file.file, file.packed.sha256).map { File(offer, it) }.firstOrNull { it.isFile }
            val unpacked = file.content?.let { File(offer, it.sha256) }?.takeIf { it.isFile }
            when {
                whole != null && file.content != null -> unpack(whole, file)
                whole != null || unpacked != null -> (whole ?: unpacked!!).let { given ->
                    given.inputStream().use { store(it, file.used, place, "$given") }
                }
                else -> throw NotAvailable("not in $offer")
            }
        } else {
            if (file.address == null) throw NotAvailable("not in $dir, and the project does not give this file out")
            if (offline) throw NotAvailable("not in $dir, and this build is offline")
            say("downloading ${file.name}, ${mib(file.packed.size)}")
            download.fetch(file.address, part, file.packed)
            if (file.content != null) {
                unpack(part, file)
                Files.delete(part.toPath())
            } else publish(part, place)
        }
        say("ready       ${file.name}, ${mib(file.used.size)}")
    }

    /** Checks [packed] first, so that zstd never reads a file that nobody has verified. */
    private fun unpack(packed: File, file: InputFile) {
        val found = Fingerprint(packed.length(), if (packed.length() == file.packed.size) sha256(packed) else "")
        demand(found, file.packed, "$packed")
        val process = try {
            ProcessBuilder("zstd", "-d", "-q", "-c", packed.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        } catch (e: IOException) {
            throw NotAvailable("the program zstd is missing, see ./gradlew doctor (${e.message})")
        }
        try {
            process.outputStream.close()
            process.inputStream.use { store(it, file.content!!, place(file), "the content of $packed") }
            if (process.waitFor() != 0) {
                Files.deleteIfExists(place(file).toPath())
                throw NotAvailable("zstd ended with ${process.exitValue()} on $packed")
            }
        } finally {
            process.destroyForcibly()
        }
    }

    /** Writes [input] beside [place] and gives it that name only if it is [wanted]. */
    private fun store(input: InputStream, wanted: Fingerprint, place: File, what: String) {
        val part = File(dir, "${place.name}.new.part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            part.outputStream().use { out ->
                val buffer = ByteArray(1 shl 16)
                while (size <= wanted.size) { // one byte too many is enough to know
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                    size += n
                }
            }
            demand(Fingerprint(size, HexFormat.of().formatHex(digest.digest())), wanted, what)
            publish(part, place)
        } finally {
            part.delete()
        }
    }

    private fun publish(part: File, place: File) {
        part.setReadOnly()
        Files.move(part.toPath(), place.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun <T> alone(action: () -> T): T = alone(dir, action)

    companion object {
        /** One build at a time writes in [dir]. Another one waits, and so does another task of this one, which may have a class of this name from another class loader. */
        fun <T> alone(dir: File, action: () -> T): T = synchronized(dir.path.intern()) {
            if (!dir.isDirectory && !dir.mkdirs()) throw GradleException("cannot make the directory $dir")
            FileChannel.open(File(dir, ".lock").toPath(), CREATE, WRITE).use { channel -> channel.lock().use { action() } }
        }

        /** What helps somebody who lacks a base or the compiler of one. */
        const val OWN = "build a base of your own: docs/BASE.md, and image-plan/SELFBUILD.md for an image on it. The packages need none"

        /** Everything that the build keeps between its runs on this computer: $LUMEN_CACHE, or ~/.cache/lumen. */
        fun cache(environment: String?, home: String): File = if (environment.isNullOrBlank()) File(home, ".cache/lumen") else File(environment)

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return HexFormat.of().formatHex(digest.digest())
        }

        fun sha256(text: String): String =
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

        fun demand(found: Fingerprint, wanted: Fingerprint, what: String) {
            if (found.size != wanted.size) {
                val size = if (found.size > wanted.size) "more than ${wanted.size}" else "${found.size}"
                throw NotAvailable("$what has $size bytes, ${wanted.size} are wanted")
            }
            if (found.sha256 != wanted.sha256) throw NotAvailable("$what has the SHA-256 ${found.sha256}, ${wanted.sha256} is wanted")
        }

        fun mib(size: Long): String = if (size < 1L shl 20) "${(size + 1023) shr 10} KiB" else "${size shr 20} MiB"
    }
}
