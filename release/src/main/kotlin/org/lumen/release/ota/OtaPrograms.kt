// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import kotlin.io.path.deleteRecursively
import kotlin.io.path.ExperimentalPathApi
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/** What a payload is made of: the system [new], and [old] if it starts from another one. */
class PayloadOrder(val new: Path, val old: Path?, val group: Group, val compressed: Boolean, val timestamp: Long, val threads: Int)

/** The two programs of Android that make a payload and read one, `delta_generator` and `ota_extractor`. The tests have others in their place. */
interface OtaPrograms {
    /** Makes the payload without its signatures. */
    fun generate(order: PayloadOrder, to: Path)
    /** What the two signatures have to be made over, as the program says it. */
    fun digests(unsigned: Path, length: Int): Digests
    /** Puts the signatures into the payload. */
    fun sign(unsigned: Path, payload: Path, metadata: Path, length: Int, to: Path)
    /** Whether both signatures in the payload are those of the key in the file [public]. */
    fun verifies(payload: Path, public: Path): Boolean
    /** The lines that UpdateEngine.applyPayload wants beside the payload. */
    fun properties(payload: Path): List<String>
    /** The system that the payload makes, out of [old] if it starts from one, by the code that runs on the projector. */
    fun rebuild(payload: Path, old: Path?, to: Path)
}

/** Those of this computer: the input `ota-tools` of inputs.lock, or the files that DELTA_GENERATOR and OTA_EXTRACTOR name. */
class AndroidOtaPrograms private constructor(private val generator: Path, private val extractor: Path) : OtaPrograms {
    override fun generate(order: PayloadOrder, to: Path) {
        val group = to.resolveSibling("dynamic_partitions_info.txt")
        Files.writeString(group, groupText(order.group, order.compressed))
        // The word partial_update is not optional: without it update_engine takes every partition of the other half away that the payload does not name, and the files of the projector with them.
        run(listOfNotNull("$generator", "--out_file=$to", "--partition_names=${Payload.SYSTEM}", "--new_partitions=${order.new}", order.old?.let { "--old_partitions=$it" }, "--is_partial_update=true",
            "--dynamic_partition_info_file=$group", "--major_version=2", "--minor_version=$MINOR", "--max_timestamp=${order.timestamp}", "--partition_timestamps=${Payload.SYSTEM}:${order.timestamp}", "--max_threads=${order.threads}"))
    }

    override fun digests(unsigned: Path, length: Int): Digests = inside(unsigned) { folder ->
        val (payload, metadata) = listOf("payload", "metadata").map(folder::resolve)
        run(listOf("$generator", "--in_file=$unsigned", "--signature_size=$length", "--out_hash_file=$payload", "--out_metadata_hash_file=$metadata"))
        Digests(Files.readAllBytes(payload), Files.readAllBytes(metadata))
    }

    override fun sign(unsigned: Path, payload: Path, metadata: Path, length: Int, to: Path) {
        run(listOf("$generator", "--in_file=$unsigned", "--signature_size=$length", "--payload_signature_file=$payload", "--metadata_signature_file=$metadata", "--out_file=$to"))
    }

    override fun verifies(payload: Path, public: Path): Boolean = start(listOf("$generator", "--in_file=$payload", "--public_key=$public")).first == 0

    override fun properties(payload: Path): List<String> = inside(payload) { folder ->
        val file = folder.resolve("properties")
        run(listOf("$generator", "--in_file=$payload", "--properties_file=$file"))
        Files.readAllLines(file)
    }

    override fun rebuild(payload: Path, old: Path?, to: Path) {
        if (old != null) {
            Files.write(to, ByteArray(0))
            run(listOf("$generator", "--in_file=$payload", "--partition_names=${Payload.SYSTEM}", "--old_partitions=$old", "--new_partitions=$to"))
        } else inside(to) { folder ->
            run(listOf("$extractor", "--payload", "$payload", "--output_dir", "$folder", "--partitions", Payload.SYSTEM))
            Files.move(folder.resolve("${Payload.SYSTEM}.img"), to, ATOMIC_MOVE)
        }
    }

    /** A new folder beside [file], which goes when [work] is done. It can become as large as an image, so it is not in a /tmp in the memory. */
    private fun <T> inside(file: Path, work: (Path) -> T): T = Files.createTempDirectory(file.toAbsolutePath().parent, ".ota-").let { folder -> try { work(folder) } finally { discard(folder) } }

    private fun run(command: List<String>) {
        val (code, said) = start(command)
        need(code == 0) { "${Path.of(command.first()).fileName} ended with $code: ${said.trim().lines().takeLast(5).joinToString(" | ")}" }
    }

    private fun start(command: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.outputStream.close()
        val said = process.inputStream.use { it.readAllBytes() }.decodeToString()
        return process.waitFor() to said
    }

    companion object {
        private const val INPUT = "ota-tools"
        /** What the update_engine of the images speaks. A partial payload needs 7 at least. */
        private const val MINOR = 9

        /** The groups of super as delta_generator reads them. The system is in one, for update_engine resizes only what the payload names in a group. */
        internal fun groupText(group: Group, compressed: Boolean): String = listOfNotNull("virtual_ab=true", "virtual_ab_compression=$compressed", "virtual_ab_compression_method=lz4".takeIf { compressed },
            "super_partition_groups=${group.name}", "${group.name}_size=${group.size}", "${group.name}_partition_list=${group.partitions.joinToString(" ")}").joinToString("") { "$it\n" }

        /** [root] is the checkout, whose inputs.lock says which file they are, and [environment] that of the build. */
        fun find(root: Path, environment: Map<String, String> = System.getenv()): AndroidOtaPrograms {
            val input by lazy { unpacked(root, environment) }
            fun program(name: String) = (environment[name.uppercase()]?.takeIf { it.isNotBlank() }?.let(Path::of) ?: input.resolve("bin/$name")).also { need(Files.isExecutable(it)) { "$it is no program" } }
            return AndroidOtaPrograms(program("delta_generator"), program("ota_extractor"))
        }

        /** The programs with their libraries beside them, unpacked once for this computer out of the store of the build. */
        private fun unpacked(root: Path, environment: Map<String, String>): Path {
            val rows = Files.readAllLines(root.resolve("inputs.lock")).filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            val content = rows.firstOrNull { it[0] == INPUT }?.getOrNull(rows.first().indexOf("content-sha256")) ?: throw Refused("inputs.lock has no input $INPUT")
            val cache = environment["LUMEN_CACHE"]?.takeIf { it.isNotBlank() }?.let(Path::of) ?: Path.of(System.getProperty("user.home"), ".cache/lumen")
            val place = cache.resolve("$INPUT/$content")
            if (Files.isDirectory(place)) return place
            val archive = cache.resolve("inputs/$content")
            val way = "./gradlew fetchInputs -Pinputs=$INPUT brings it, with -PlumenInputs=<directory> out of a directory that has the file. docs/RELEASE.md says where it is and how it is made"
            need(Files.isRegularFile(archive)) { "the input $INPUT of inputs.lock is not in ${archive.parent}. $way" }
            need(sha256(archive).hex() == content) { "$archive is not the input $INPUT of inputs.lock. $way" }
            Files.createDirectories(place.parent)
            val fresh = Files.createTempDirectory(place.parent, ".new-")
            try {
                val code = ProcessBuilder("tar", "--extract", "--file", "$archive", "--directory", "$fresh").inheritIO().start().waitFor()
                need(code == 0) { "tar ended with $code on $archive" }
                fresh.toFile().setExecutable(true, false)
                fresh.toFile().setReadable(true, false)
                try { Files.move(fresh, place, ATOMIC_MOVE) } catch (e: IOException) { if (e !is FileAlreadyExistsException && !Files.isDirectory(place)) throw e } // another process was faster
            } finally { discard(fresh) }
            return place
        }

        @OptIn(ExperimentalPathApi::class)
        internal fun discard(folder: Path) { if (Files.exists(folder)) folder.deleteRecursively() }
    }
}
