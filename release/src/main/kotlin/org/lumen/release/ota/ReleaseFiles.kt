// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateKey
import java.time.Instant
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packsign.SignAvb
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.readJson
import org.lumen.imageplan.readJsonObject
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.release.Certificates
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256
import org.lumen.release.source.PublicText
import org.lumen.sign.AvbFooter

/** What the build and the image say about where the image comes from, for everybody who has it. Each word that both know is asked of both. */
internal fun buildRecord(facts: ReleaseFacts, image: FinishedImage): String {
    val receipt = image.receipt!!
    val channel = Regex("/update-([a-z0-9-]+)\\.json$").find(image.property("ro.lumen.ota.manifest_url").orEmpty())?.groupValues?.get(1)
    need(image.property("ro.lumen.version") == "${facts.version}") { "the image is ${image.property("ro.lumen.version")}, and the release ${facts.version}" }
    return linkedMapOf(
        "tag" to facts.tag, "bid" to receipt.one("layer-version", 1), "build_id" to image.property("ro.lumen.build_id"), "version" to "${facts.version}", "version_code" to image.property("ro.lumen.version_code"),
        "ota_channel" to if (facts is ReleaseFacts.Updates) channel.orEmpty() else "", "codename" to facts.model.id, "model" to facts.model.codes.first(), "source_commit" to receipt.one("layer-source-commit"),
        "base_sha256" to receipt.one("base"), "base_build_id" to image.property("ro.lumen.base_build_id").orEmpty(), "image" to if (facts is ReleaseFacts.Live) "system.img" else facts.image,
        "size" to "${image.content.size}", "sha256" to image.content.sha256, "source_date_epoch" to receipt.one("epoch"), "uuid" to receipt.one("uuid"),
    ).entries.filter { it.value != "" }.joinToString("") { (key, value) -> "$key=${value ?: throw Refused("neither the receipt nor the image says $key")}\n" }
}

/**
 * The files of a release, out of a signed image that the build has left with its receipt. A model with updates goes through [unsigned], a signature, [finish] and [kit], one of Lumen OS Live alone has [kit]
 * alone. Each step asks the image itself again and believes no file of the step before. `notes` is the folder with what the release tells its users, notes.md and changelog.json.
 */
class ReleaseFiles internal constructor(private val root: Path, private val models: Models, private val wave: Wave, private val certificates: Certificates, private val read: (Path) -> ImageTree, private val programs: () -> OtaPrograms,
    private val live: (tag: String, name: String) -> ByteArray?) {
    /** [live] gives what a file of the release `tag` says to everybody now, null if there is none. */
    constructor(root: Path, models: Models, wave: Wave, certificates: Certificates, live: (tag: String, name: String) -> ByteArray?) : this(root, models, wave, certificates, { ImageTree.read(it) }, { AndroidOtaPrograms.find(root) }, live)

    private val finished by lazy { FinishedCheck(root, models, wave, read) }
    private val public by lazy { PublicText.of(root) }

    private fun updates(facts: ReleaseFacts) = facts as? ReleaseFacts.Updates ?: throw Refused("${facts.tag} has no updates over the air")
    private fun ask(facts: ReleaseFacts, image: Path, say: (String) -> Unit): FinishedImage = finished.ask(facts.model, image).also { one -> one.notes.forEach { say("note $it") }; say("ok   the image of ${facts.model.id} is finished, ${one.content.sha256}") }

    /** Asks the image whether it may go out, and gives its SHA-256. */
    fun finished(facts: ReleaseFacts, image: Path, say: (String) -> Unit): String = ask(facts, image, say).content.sha256

    /** Makes the payload of the update and leaves its two digests in [out]. */
    fun unsigned(facts: ReleaseFacts, image: Path, out: Path, say: (String) -> Unit) {
        val rules = UpdateRules(root, updates(facts))
        val new = rules.accept(ask(facts, image, say))
        need(!rules.facts.areas) { "the package of ${facts.tag} is its image, and nothing in it waits for a signature" }
        // Nothing older than the payload can be under it. The Z9X has units whose build is younger than that of the image, because its images once had the day on which they were packed.
        UpdatePackage(rules, out, programs(), say).prepare(new, time = if (rules.facts.hasTable) new.built else Instant.now().epochSecond)
    }

    /** Makes the package with the signatures in [out], or that of a projector with one half, and the files of the channels that an updater reads. */
    fun finish(facts: ReleaseFacts, image: Path, out: Path, notes: Path, say: (String) -> Unit) {
        val rules = UpdateRules(root, updates(facts))
        val new = rules.accept(ask(facts, image, say))
        val (pack, built) = if (rules.facts.areas) AreaPackage.make(image, out.resolve(rules.facts.fullPackage)) to new.built else {
            val own = certificates.of(facts)
            UpdatePackage(rules, out, programs(), say).finish(image, own, certificates.others(own)).let { it to it.payload.timestamp!! }
        }
        val said = ChannelFile(rules, new, built, ChannelFile.news(notes.resolve(NEWS)))
        for (channel in rules.facts.channels.filter { it.packages }) {
            ChannelFile.write(said.packages(channel, pack), out.resolve(CHANNELS).resolve(channel.file))
            say("ok   ${channel.file} offers ${pack.file.fileName}, unsigned")
        }
    }

    /**
     * Makes a package that holds only what differs from an older build, beside the whole one in [out], and names it in the files of the channels. [from] has the image of that build as it was published, with
     * its signed sums. [sign] brings the signatures of the two digests in a folder, or refuses as long as there are none: the same call goes on later.
     */
    fun delta(facts: ReleaseFacts, image: Path, out: Path, from: Path, sign: (Path) -> Unit, say: (String) -> Unit) {
        val rules = UpdateRules(root, updates(facts))
        need(!rules.facts.areas) { "${facts.model.id} writes a whole system with every update, so there is no package for the difference" }
        val new = rules.accept(ask(facts, image, say))
        val own = certificates.of(facts)
        val published = OwnUpdates.published(from, own)
        val old = rules.accept(published, Content(Files.size(published), sha256(published).hex()), read(published), published = true)

        val folder = out.resolve("from-${old.version}")
        val pack = UpdatePackage(rules, folder, programs(), say)
        if (Files.notExists(folder)) pack.prepare(new, old, FinishedPackage(out.resolve(rules.facts.fullPackage), null).payload.timestamp!!)
        sign(folder)
        val made = pack.finish(image, own, certificates.others(own), published)
        for (channel in rules.facts.channels.filter { it.packages }) {
            val file = out.resolve(CHANNELS).resolve(channel.file)
            ChannelFile.write(ChannelFile.with(readJsonObject(Files.readAllBytes(file)), made, rules.facts), file)
            say("ok   ${channel.file} offers ${made.file.fileName} too, unsigned")
        }
        for (one in listOf(made.file, FinishedPackage.metadataFile(made.file))) Files.move(one, out.resolve(one.fileName), REPLACE_EXISTING)
        folder.toFile().deleteRecursively()
    }

    /** The new folder [kit] with everything that goes out but the signature of the sums. Large files are links, so it has to be on the file system of the image. */
    fun kit(facts: ReleaseFacts, image: Path, out: Path, notes: Path, kit: Path, say: (String) -> Unit) {
        val one = ask(facts, image, say)
        val place = kit.resolve(facts.image)
        need(!Files.exists(place) || !Files.isSameFile(image, place)) { "$image lies in the kit that is made anew" }
        kit.toFile().deleteRecursively()
        Files.createDirectories(kit)
        val sums = when (facts) {
            is ReleaseFacts.Live -> { live(facts, one, place); listOf(place, script(facts, one, place)) }
            is ReleaseFacts.Updates -> { Files.createLink(place, image); updates(facts, one, out, notes, kit); listOf(place) }
        }
        Files.writeString(kit.resolve(SUMS), sums.joinToString("") { "${if (it == place && facts !is ReleaseFacts.Live) one.content.sha256 else sha256(it).hex()}  ${it.fileName}\n" })
        Files.copy(notes.resolve(NOTES), kit.resolve(NOTES))
        Files.writeString(kit.resolve("BUILD_INFO.txt"), buildRecord(facts, one))
        val texts = Files.walk(kit).use { all -> all.filter { Files.isRegularFile(it) && Files.size(it) <= PublicText.MOST && "$it".substringAfterLast('.') in setOf("md", "json", "sh", "txt", SUMS) || it.fileName.toString() == SUMS }.sorted().toList() }
        val wrong = texts.flatMap { text -> public.personal(Files.readAllBytes(text)).map { "${kit.relativize(text)}: $it" } }
        need(wrong.isEmpty()) { "the kit of ${facts.tag} says something that nobody else should read:\n${wrong.joinToString("\n") { "  $it" }}" }
        say("ok   the kit of ${facts.tag} is in $kit")
    }

    /** The package with those that start from an older build, and a file for each channel. */
    private fun updates(facts: ReleaseFacts.Updates, image: FinishedImage, out: Path, notes: Path, kit: Path) {
        val rules = UpdateRules(root, facts)
        val whole = out.resolve(facts.fullPackage).takeIf(Files::isRegularFile) ?: throw Refused("$out has no ${facts.fullPackage}")
        if (facts.areas) Files.createLink(kit.resolve(whole.fileName), whole)
        else for (pack in listOf(whole) + Files.newDirectoryStream(out, "*-from-*${UpdateRules.ZIP}").use { it.sorted() }) for (file in listOf(pack, FinishedPackage.metadataFile(pack))) Files.createLink(kit.resolve(file.fileName), file)
        val said by lazy { rules.accept(image).let { ChannelFile(rules, it, if (facts.areas) it.built else FinishedPackage(whole, null).payload.timestamp!!, ChannelFile.news(notes.resolve(NEWS))) } }
        for (channel in facts.channels) {
            val file = Files.createDirectories(kit.resolve(CHANNELS)).resolve(channel.file)
            if (channel.packages) Files.copy(out.resolve(CHANNELS).resolve(channel.file), file)
            else ChannelFile.write(said.image(channel, image.tree, live(facts.channelTag, channel.file)?.let { readJson(it) as? JsonObject ?: throw Refused("${channel.file} is out and has no form that anybody knows") }), file)
        }
    }

    /** The image with the seal that the stock wants of one that it starts: a tree of hashes behind the file system. Nobody asks whose key it is, so one is made here and thrown away. */
    internal fun live(facts: ReleaseFacts, image: FinishedImage, to: Path) {
        Files.copy(image.file, to)
        Files.setPosixFilePermissions(to, PosixFilePermissions.fromString("rw-r--r--"))
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(4096) }.generateKeyPair().private as RSAPrivateKey
        // Room for the tree, which is less than a hundredth of the image, and for the seal.
        AvbFooter.append(to, key, ByteArray(32).also(SecureRandom()::nextBytes), Payload.SYSTEM, size = image.content.size + (image.content.size / 40 / BLOCK + 64) * BLOCK)
        LargeFile.open(to.toRealPath()).use { SignAvb(PaxReaderFile(it)).verify(AvbFooter.publicKey(key)) }
        need(Slice(to, 0, image.content.size).sha256() == image.content.sha256) { "the image of ${facts.tag} does not begin with ${image.file}" }
    }

    /** The script that starts it on a projector, out of the one of its vendor. */
    internal fun script(facts: ReleaseFacts, image: FinishedImage, sealed: Path): Path {
        val model: Model = facts.model
        val size = Files.size(sealed)
        val code = model.codes.first()
        val words = mapOf("LABEL" to "${model.name} ($code)", "NAME" to model.name.removePrefix("XGIMI "), "MODEL" to code, "VERSION" to facts.name, "SHA256" to sha256(sealed).hex(),
            "BUILD_ID" to image.property("ro.lumen.build_id").orEmpty(), "SIZE" to "$size", "SIZE_KIB" to "${(size + 1023) / 1024}")
        val form = "vendors/${model.vendor}/trial.sh.in"
        val text = Regex("@([A-Z0-9_]+)@").replace(root.resolve(form).takeIf(Files::isRegularFile)?.let(Files::readString) ?: throw Refused("no $form, the start of Lumen OS Live on the stock of this vendor")) { word ->
            words[word.groupValues[1]] ?: throw Refused("$form asks for ${word.value}, and nobody knows it")
        }
        need("MODEL=$code" in text.lines()) { "$form does not ask which model it runs on" }
        return Files.writeString(sealed.resolveSibling("trial.sh"), text)
    }

    companion object {
        const val CHANNELS = "channel"
        const val NOTES = "notes.md"
        const val NEWS = "changelog.json"
        private const val BLOCK = 4096L
    }
}
