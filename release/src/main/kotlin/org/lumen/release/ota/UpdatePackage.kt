// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.gson.JsonObject
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Base64
import java.util.zip.CRC32
import org.lumen.imageplan.StoredEntry
import org.lumen.imageplan.StoredZip
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.number
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.packsign.SignFile
import org.lumen.imageplan.packsign.SignRefused
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.text
import org.lumen.models.ReleaseVersion
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.publicAddress
import org.lumen.release.sha256

/** A build of the system, as a package that starts from it names it. */
data class Build(val version: ReleaseVersion, val code: Int, val id: String, val sha256: String) {
    constructor(image: UpdateImage) : this(image.version, image.code, image.build, image.content.sha256)
}

/**
 * The update package for one image, in [folder]: whole, or only what is different from an older build. It is made in two steps, because the computer with the keys signs in between.
 *
 *  - [prepare] leaves `payload.hash` and `metadata.hash`, 32 bytes each. That is all that the other computer is asked for.
 *  - [finish] takes `payload.sig` and `metadata.sig`, makes the package and the file with its metadata, and lets the code of update_engine make the image out of it again.
 *
 * What the package installs is proven here and not believed: both digests are worked out of the payload, which says which image it makes.
 */
class UpdatePackage(private val rules: UpdateRules, private val folder: Path, private val programs: OtaPrograms, private val say: (String) -> Unit) {
    private val facts = rules.facts
    private val unsigned = folder.resolve("payload.unsigned.bin")
    private val payload = folder.resolve("payload.bin")
    private val state = folder.resolve("package.json")

    /** Makes the payload for [new]. [time] is the oldest build over which it may be installed, in seconds. */
    fun prepare(new: UpdateImage, old: UpdateImage? = null, time: Long = new.built, threads: Int = THREADS) {
        need(new.name == facts.name) { "the image is ${new.name}, and the release ${facts.name}" }
        if (old != null) {
            need(old.channel == new.channel) { "a package never leads from the channel ${old.channel} to ${new.channel}" }
            need(old.code < new.code) { "${old.version} is not older than ${new.version}" }
        }
        folder.toFile().deleteRecursively()
        Files.createDirectories(folder)
        programs.generate(PayloadOrder(new.file, old?.file, rules.group, rules.compressed, time, threads), unsigned)
        val made = checked(unsigned, time, new.content, old?.content)
        val said = programs.digests(unsigned, SIGNATURE)
        need(made.payload.contentEquals(said.payload) && made.metadata.contentEquals(said.metadata)) { "delta_generator wants a signature over other digests than those of the payload" }
        for ((name, digest) in digests(made)) Files.write(folder.resolve("$name.hash"), digest)
        Files.writeString(state, jsonObject("version" to new.name, "build_id" to new.build, "timestamp" to time, "new_sha256" to new.content.sha256, "from" to old?.let { said(Build(it)) }).pretty(2) + "\n")
        say("ok   the payload of ${name(old?.version)} makes ${new.content.sha256}, ${new.content.size} bytes")
    }

    private fun digests(all: Digests) = mapOf("payload" to all.payload, "metadata" to all.metadata)
    private fun name(from: ReleaseVersion?) = rules.packageName(from)
    private fun said(build: Build) = mapOf("version" to "${build.version}", "version_code" to build.code, "build_id" to build.id, "sha256" to build.sha256)

    /** What [prepare] has written about the package, for the step behind the signature. */
    private inner class State {
        private val said = (if (Files.isRegularFile(state)) readJsonObject(Files.readAllBytes(state)) else throw Refused("$folder has no package that waits for a signature")).also { need(it.text("version") == facts.name) { "$folder has the package of ${it.text("version")}" } }
        val time = said.number("timestamp")
        val new = said.text("new_sha256")
        val from = (said["from"] as? JsonObject)?.let { Build(ReleaseVersion.read(it.text("version")) ?: throw Refused("$state is damaged"), it.number("version_code").toInt(), it.text("build_id"), it.text("sha256")) }
    }

    /** The digests of the payload in [file], after everything about it was held to the rules of the model. */
    private fun checked(file: Path, time: Long, new: Content, old: Content?): Digests {
        val made = Payload(Slice(file))
        rules.hold(made)
        need(made.timestamp == time && made.version == "$time") { "the payload is for a build of ${made.timestamp} and ${made.version}, not of $time" }
        need(made.new == new) { "the payload installs ${made.new}, and the image is $new" }
        need(made.old == old) { if (old == null) "a whole package that starts from a system" else "the payload starts from ${made.old}, and the image before is $old" }
        return made.digests(SIGNATURE)
    }

    /** The package with its two signatures, which have to be by the key of [own] and of none of [others]. [image] is the one that it has to make, and [old] the one that it starts from. */
    fun finish(image: Path, own: Certificate, others: List<Certificate>, old: Path? = null): FinishedPackage {
        val state = State()
        need((old == null) == (state.from == null)) { if (old == null) "the package starts from ${state.from?.version}, whose image is needed to try it" else "a whole package starts from no image" }
        val new = Content(Files.size(image), sha256(image).hex())
        need(new.sha256 == state.new) { "$image is not the image of this package" }
        val digests = checked(unsigned, state.time, new, old?.let { Content(Files.size(it), sha256(it).hex()) })
        for ((name, digest) in digests(digests)) {
            val signature = folder.resolve("$name.sig").let { if (Files.isRegularFile(it)) Files.readAllBytes(it) else throw Refused("there is no $it") }
            need(signature.size == SIGNATURE && own.signed(digest, signature)) { "$name.sig does not verify with ${own.file}" }
            others.firstOrNull { it.signed(digest, signature) }?.let { throw Refused("$name.sig verifies with ${it.file}: a wrong key") }
        }
        programs.sign(unsigned, folder.resolve("payload.sig"), folder.resolve("metadata.sig"), SIGNATURE, payload)
        val public = Files.write(folder.resolve("public.pem"), own.publicKey())
        need(programs.verifies(payload, public)) { "the finished payload does not verify with ${own.file}" }
        say("ok   the payload verifies with ${own.file.fileName} of ${rules.model.id}, and with no other certificate")

        val finished = Payload(Slice(payload))
        need(finished.new == new) { "the finished payload installs another image" }
        val zip = folder.resolve(name(state.from?.version))
        val metadata = finished.metadata()
        val draft = zip.resolveSibling("${zip.fileName}.part")
        val entries = listOf(whole(PAYLOAD, payload), StoredEntry(PROPERTIES, programs.properties(payload).joinToString("") { "$it\n" }.toByteArray()), StoredEntry(METADATA, metadata),
            StoredEntry(ABOUT, rules.metadata(state.time).joinToString("") { "$it\n" }.toByteArray()))
        Files.newOutputStream(draft).buffered(1 shl 20).use { StoredZip.write(entries, it) }
        Files.move(draft, zip, ATOMIC_MOVE, REPLACE_EXISTING)
        Files.write(FinishedPackage.metadataFile(zip), metadata)

        val again = folder.resolve("rebuilt.img")
        try {
            programs.rebuild(payload, old, again)
            need(sha256(again).hex() == new.sha256) { "the payload does not make $image" }
        } finally { Files.deleteIfExists(again) }
        say("ok   the code of update_engine makes the image out of it, byte for byte")
        for (file in listOf(payload, unsigned, public)) Files.deleteIfExists(file)
        return FinishedPackage(zip, state.from)
    }

    /** A file as an entry, read twice: for its checksum and into the package. */
    private fun whole(name: String, file: Path): StoredEntry {
        val crc = CRC32()
        Files.newInputStream(file).use { it.transferTo(object : OutputStream() {
            override fun write(one: Int) = crc.update(one)
            override fun write(bytes: ByteArray, from: Int, count: Int) = crc.update(bytes, from, count)
        }) }
        return StoredEntry(name, Files.size(file), crc.value) { out -> Files.copy(file, out) }
    }

    companion object {
        const val THREADS = 8
        /** The length of a signature by an RSA key of 4096 bits, which every key of updates is. */
        const val SIGNATURE = 512
        internal const val PAYLOAD = "payload.bin"
        internal const val PROPERTIES = "payload_properties.txt"
        internal const val METADATA = "payload_metadata.bin"
        internal const val ABOUT = "META-INF/com/android/metadata"

        /** The key of the certificate alone, as delta_generator takes it. */
        private fun Certificate.publicKey(): ByteArray = SignCertificate.pem(Files.readAllBytes(file)).x509.publicKey.encoded.let { key ->
            ("-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key) + "\n-----END PUBLIC KEY-----\n").toByteArray()
        }
    }
}

/** A finished package with its payload, which update_engine reads at its place in the file. [from] is the build that it starts from, null for a whole one. */
class FinishedPackage(val file: Path, val from: Build?) {
    private val lines: List<String>
    private val properties: List<String>
    private val slice: Slice
    private val metadata: ByteArray
    val payload: Payload

    init {
        try {
            LargeFile.open(file.toRealPath()).use { all ->
                val zip = SignZip(SignFile(all))
                need(zip.entries.map { it.name } == listOf(UpdatePackage.PAYLOAD, UpdatePackage.PROPERTIES, UpdatePackage.METADATA, UpdatePackage.ABOUT)) { "${file.fileName} has other files than an update package" }
                val entry = zip[UpdatePackage.PAYLOAD]
                need(entry.method == 0) { "${file.fileName}: the payload is compressed" }
                slice = Slice(file, entry.data, entry.size)
                properties = zip.content(zip[UpdatePackage.PROPERTIES]).decodeToString().lines().filter { it.isNotBlank() }
                lines = zip.content(zip[UpdatePackage.ABOUT]).decodeToString().lines().filter { it.isNotEmpty() }
                metadata = zip.content(zip[UpdatePackage.METADATA])
            }
        } catch (damaged: SignRefused) { throw Refused("${file.fileName}: ${damaged.why}") }
        payload = Payload(slice)
    }

    /** Refuses a package that is not the one of [image] by these [rules]. */
    fun hold(rules: UpdateRules, image: Content) {
        val name = "${file.fileName}"
        need(name == rules.packageName(from?.version)) { "$name is called ${rules.packageName(from?.version)} in ${rules.facts.tag}" }
        rules.hold(payload)
        need(payload.new == image) { "$name installs ${payload.new}, and the image is $image" }
        need(payload.old?.sha256 == from?.sha256) { "$name starts from ${payload.old}, and not from ${from?.sha256}" }
        need(lines == rules.metadata(payload.timestamp ?: 0)) { "$name says about itself: ${lines.joinToString(" ")}" }
        need(metadata.contentEquals(payload.metadata()) && Files.readAllBytes(metadataFile(file)).contentEquals(metadata)) { "the metadata beside $name are not those of its payload" }
        for (key in listOf("FILE_HASH", "FILE_SIZE", "METADATA_HASH", "METADATA_SIZE")) need(properties.any { it.startsWith("$key=") }) { "$name does not say its $key" }
    }

    /** The row of the package in the file of a channel. Its files lie in the release [tag]. */
    fun row(tag: String): JsonObject {
        val beside = metadataFile(file)
        val start = if (from == null) mapOf("type" to "full") else mapOf("type" to "delta", "from_build_id" to from.id, "from_version" to "${from.version}", "from_version_code" to from.code, "from_sha256" to from.sha256)
        return jsonObject(start + mapOf("url" to publicAddress(tag, "${file.fileName}"), "size" to Files.size(file), "sha256" to sha256(file).hex(), "payload_offset" to slice.start, "payload_size" to slice.size,
            "metadata_url" to publicAddress(tag, "${beside.fileName}"), "metadata_size" to metadata.size, "metadata_sha256" to sha256(metadata).hex(), "payload_properties" to properties))
    }

    /** Which of [keys] has signed the payload and its metadata, null if none has. */
    fun signer(keys: List<Certificate>): Certificate? {
        val digests = payload.digests(UpdatePackage.SIGNATURE)
        val (whole, first) = payload.signatures() ?: return null
        return keys.firstOrNull { it.signed(digests.payload, whole) && it.signed(digests.metadata, first) }
    }

    companion object {
        /** The file beside [pack] that an updater loads before the rest: the beginning of the payload. */
        fun metadataFile(pack: Path): Path = pack.resolveSibling("${pack.fileName}".removeSuffix(UpdateRules.ZIP) + "-payload_metadata.bin")
    }
}
