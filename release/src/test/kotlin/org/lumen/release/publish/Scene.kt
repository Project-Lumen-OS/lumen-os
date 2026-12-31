// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.pretty
import org.lumen.release.Certificates
import org.lumen.release.Checkout
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.publicAddress
import org.lumen.release.sha256
import org.lumen.release.version

/** Neutral releases of real models, and the one test key that Android itself publishes. */
internal object Neutral {
    const val COMMIT = "0123456789abcdef0123456789abcdef01234567"
    /** An X50 Ultra with updates, one version of it as a stable, an RS30 Ultra as Lumen OS Live alone, and a MIRA 4K, which has no other way. */
    val wave = Wave.read("""
        g0111	1.0.10-beta4	2026-12-19	1.0.10-beta5	ota	2	yes
        g0114	1.0.10-beta1	2026-12-13	1.0.10-beta2	live	1	open
        g0109	1.0.10-beta1	2026-12-13	1.0.10-beta2	live	3	yes
    """.trimIndent())
    fun facts(model: String, version: String): ReleaseFacts = ReleaseFacts.of(Checkout.models[model], version(version), wave)

    private val key by lazy { KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Files.readAllBytes(Checkout.root.resolve("apps/sdk/testkeys/platform.pk8")))) }
    fun signature(bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withRSA").run { initSign(key); update(bytes); sign() }
    val certificate: Path = Checkout.root.resolve("apps/sdk/testkeys/platform.x509.pem")
}

/** What the person at the computer with the keys does: every open question in [place] gets its answer, whose files [make] makes of those that were asked. */
internal fun answerAll(place: Path, make: (String, ByteArray) -> ByteArray = { _, bytes -> Neutral.signature(bytes) }) {
    for (folder in Files.list(place).use { it.toList() }.filter { Files.isDirectory(it) && Files.notExists(it.resolve("answer.tsv")) }) {
        val asked = folder.resolve("ask")
        val rows = Files.walk(asked).use { it.toList() }.filter { Files.isRegularFile(it) }.map { "${asked.relativize(it)}" }.sorted().map { name ->
            val made = make(name, Files.readAllBytes(asked.resolve(name)))
            Files.write(folder.resolve("answer/$name").also { Files.createDirectories(it.parent) }, made)
            "file\t$name\t${sha256(made).hex()}\t${made.size}"
        }
        Files.writeString(folder.resolve("answer.tsv"), (listOf("lumen-sign-answer\t1", "job\t${sha256(folder.resolve("job.tsv")).hex()}") + rows + "END\t${rows.size}").joinToString("") { "$it\n" })
    }
}

/** What the run before leaves: the table of all questions in [place] for the [press], whose name the public run has hung out before the next one began. */
internal fun hangOut(place: Path, press: Long = 7) {
    val questions = Files.list(place).use { it.toList() }.filter { Files.isDirectory(it) }.associate { "${it.fileName}" to sha256(it.resolve("job.tsv")).hex() }
    Asked(press, Neutral.COMMIT, "42.${"ab".repeat(20)}", "take", questions).let { Files.writeString(place.resolve(it.name + Asked.ENDING), it.text) }
}

/** A place for one test, with a checkout that has nothing but certificates: the test key is that of [owner]. */
internal class Scene(val dir: Path, owner: String = "g0111") {
    private val root = dir.resolve("checkout")
    val said = mutableListOf<String>()
    val certificates: Certificates

    init {
        val other = Checkout.models.all.first { it.id != owner && Files.exists(Checkout.root.resolve("devices/${it.id}/certs/ota.x509.pem")) }
        for ((place, from) in listOf(Checkout.models[owner].certificates.first() to Neutral.certificate, "devices/${other.id}/certs/ota.x509.pem".let { it to Checkout.root.resolve(it) }))
            Files.copy(from, root.resolve(place).also { Files.createDirectories(it.parent) })
        certificates = Certificates(root, Checkout.models.all)
    }

    fun write(name: String, text: String): Path = dir.resolve(name).also { Files.createDirectories(it.parent) }.let { Files.writeString(it, text) }
    fun signed(name: String, text: String): Path = write(name, text).also { Files.write(it.resolveSibling("${it.fileName}.sig"), Neutral.signature(text.encodeToByteArray())) }
    fun read(name: String): String? = dir.resolve(name).takeIf { Files.exists(it) }?.let(Files::readString)
    fun say(line: String) { said += line }

    /** The file of one channel as the kit of [facts] has it. */
    fun offer(facts: ReleaseFacts.Updates, channel: String, version: String = "${facts.version}", code: Int = facts.code, more: Map<String, Any> = emptyMap()): String {
        fun file(name: String) = dir.resolve("kit/$name").let { mapOf("url" to publicAddress(facts.tag, name), "size" to Files.size(it), "sha256" to sha256(it).hex()) }.map { it.key to it.value }.toTypedArray()
        val packaged = facts.channels.singleOrNull { it.name == channel }?.packages ?: true
        val said = mapOf("schema" to 1, "device" to facts.wire, "channel" to channel, "version" to version, "version_code" to code,
            *if (packaged) arrayOf("packages" to listOf(jsonObject("type" to "full", *file(facts.fullPackage)))) else arrayOf("image" to jsonObject(*file(facts.image)), "trial_only" to false, "packages" to emptyList<Any>()))
        return jsonObject(said + more).pretty(2) + "\n"
    }

    /** A whole and signed kit in `kit`, as small as it can be. */
    fun kit(facts: ReleaseFacts): Path {
        val kit = dir.resolve("kit")
        for (name in facts.assets.drop(2)) write("kit/$name", "neutral $name of ${facts.version}\n")
        if (facts is ReleaseFacts.Live) write("kit/trial.sh", kit.resolve(facts.image).let { "SUM=${sha256(it).hex()}\nSIZE=${Files.size(it)}\nMODEL=${facts.model.codes.first()}\n" })
        signed("kit/$SUMS", (if (facts is ReleaseFacts.Live) facts.assets.drop(2) else listOf(facts.image)).joinToString("") { "${sha256(kit.resolve(it)).hex()}  $it\n" })
        if (facts is ReleaseFacts.Updates) for (channel in facts.channels) signed("kit/channel/${channel.file}", offer(facts, channel.name))
        write("kit/notes.md", "the notes\n")
        write("kit/BUILD_INFO.txt", "tag=${facts.tag}\nsource_commit=${Neutral.COMMIT}\nhost=nobody asks\n")
        return kit
    }
}
