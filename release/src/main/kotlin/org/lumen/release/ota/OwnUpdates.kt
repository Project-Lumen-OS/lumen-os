// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.jsonObject
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.release.Certificate
import org.lumen.release.Certificates
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/**
 * An update for one of our own projectors, as the folder `lumen-os` of a USB stick: "Install from a USB stick" on the update screen takes it. Nothing of it goes out, and no step of a release takes it.
 * [live] is the other way onto a projector: the image with the script that starts it beside the stock.
 *
 *  - [trial] is the way there, out of the image of a trial such as 1.1.0-beta21-trial1.
 *  - [back] is the way back from it to the release before, 1.1.0-beta20, out of the image that everybody has. No byte of that one is another, so the projector goes on like every other one.
 *
 * Both are offered with the number of the version that is tried, here that of 1.1.0-beta21. A trial has the number below it inside, and so has the release before at most. So an updater of any age takes a trial over a
 * release, the next trial over a trial and the way back over a trial, and after each of them it takes 1.1.0-beta21 itself once that is out.
 *
 * Android takes no package that is older than the running system. So each one is made for everything that was built until now, whatever day its image has.
 */
class OwnUpdates internal constructor(private val root: Path, private val models: Models, private val certificates: Certificates, private val read: (Path) -> ImageTree, private val programs: () -> OtaPrograms, private val sign: Sign, private val say: (String) -> Unit) {
    constructor(root: Path, models: Models, certificates: Certificates, sign: Sign, say: (String) -> Unit) : this(root, models, certificates, { ImageTree.read(it) }, { AndroidOtaPrograms.find(root) }, sign, say)

    /** Brings the signatures of the computer with the keys, or refuses as long as there are none: the same call goes on later. */
    interface Sign {
        /** Those of the two digests of an update package in [folder]. */
        fun digests(facts: ReleaseFacts, folder: Path)
        /** That of the file [name] of a channel in [folder]. */
        fun channel(facts: ReleaseFacts, folder: Path, name: String)
    }

    // The table of the next releases says nothing about a trial.
    private val finished = FinishedCheck(root, models, Wave(emptyList()), read)

    private fun asked(model: Model, image: Path): Pair<FinishedImage, TrialVersion> {
        val one = finished.ask(model, image, trial = true)
        one.notes.forEach { say("note $it") }
        return one to (TrialVersion.read(one.property("ro.lumen.version").orEmpty()) ?: throw Refused("$image is no trial"))
    }

    /** The two files that start the trial in [image] on the stock of a projector, in the new folder [work]. Nothing is installed: a restart brings the stock back. So there is nothing to sign. */
    fun live(model: Model, image: Path, work: Path): Path {
        val (one, trial) = asked(model, image)
        val facts = ReleaseFacts.trialLive(model, trial)
        val sealed = Files.createDirectories(work).resolve(facts.image)
        need(Files.notExists(sealed)) { "$work has a trial already, give a new -Pwork" }
        val files = ReleaseFiles(root, models, Wave(emptyList()), certificates, read, programs) { _, _ -> null }
        files.live(facts, one, sealed)
        val script = files.script(facts, one, sealed)
        say("ok   ${facts.image} and ${script.fileName} in $work start ${facts.name}, build ${one.property("ro.lumen.build_id")}, on a ${model.name}. The first lines of ${script.fileName} say how")
        return work
    }

    /** The stick with the trial in [image], which the build has left with its receipt. [follows] refuses a version that does not come next. */
    fun trial(model: Model, image: Path, work: Path, follows: (Model, ReleaseVersion) -> Unit): Path {
        val (one, trial) = asked(model, image)
        val facts = ReleaseFacts.trial(model, trial)
        follows(model, facts.version)
        val rules = UpdateRules(root, facts)
        return stick(rules, rules.accept(one), facts.code, work, "Trial ${facts.name}. It is not published.", "Пробная сборка ${facts.name}. Она не опубликована.")
    }

    /** The stick that leads from the trial [over] back to the release whose published image lies in [from], with its signed sums. */
    fun back(model: Model, over: TrialVersion, from: Path, work: Path): Path {
        val tried = ReleaseFacts.trial(model, over)
        val image = published(from, certificates.of(tried))
        val tree = read(image)
        val version = ReleaseVersion.read(tree.properties["ro.lumen.version"].orEmpty()) ?: throw Refused("$image is no release")
        need(version < over.tries) { "$version is no way back from $over" }
        val rules = UpdateRules(root, ReleaseFacts.of(model, version, Wave(emptyList())) as ReleaseFacts.Updates)
        val old = rules.accept(image, Content(Files.size(image), sha256(image).hex()), tree, published = true)
        return stick(rules, old, tried.code, work, "The way back from $over to $version. Apps and settings stay.", "Возврат с $over на $version. Приложения и настройки остаются.")
    }

    private fun stick(rules: UpdateRules, image: UpdateImage, offered: Int, work: Path, english: String, russian: String): Path {
        val facts = rules.facts
        val own = certificates.of(facts)
        val made = Files.createDirectories(work).resolve(PACKAGE)
        val file = made.resolve(facts.fullPackage)
        val before = made.resolve(OF)
        need(Files.notExists(before) || Files.readString(before) == image.content.sha256) { "$work is about another image, give a new -Pwork" }
        if (Files.notExists(file)) if (facts.areas) {
            Files.writeString(before, image.content.sha256)
            AreaPackage.make(image.file, file)
        } else {
            val pack = UpdatePackage(rules, made, programs(), say)
            if (Files.notExists(before)) {
                pack.prepare(image, time = Instant.now().epochSecond)
                Files.writeString(before, image.content.sha256)
            }
            sign.digests(facts, made)
            pack.finish(image.file, own, certificates.others(own))
        }
        val (whole, built) = if (facts.areas) AreaPackage(file) to image.built else FinishedPackage(file, null).let { it to it.payload.timestamp!! }
        val channel = facts.channels.single { it.packages }
        val name = "${ReleaseFiles.CHANNELS}/${channel.file}"
        val offer = work.resolve(name)
        // Once more it would be another file, which waits for another signature.
        if (Files.notExists(offer)) ChannelFile.write(ChannelFile(rules, image, built, jsonObject("en" to english, "ru" to russian), offered = offered).packages(channel, whole), offer)
        sign.channel(facts, work, name)
        val stick = work.resolve(STICK)
        stick.toFile().deleteRecursively()
        for (one in listOf(offer, offer.resolveSibling("${channel.file}.sig"), file)) Files.createLink(Files.createDirectories(stick).resolve("${one.fileName}"), one)
        say("ok   $stick is the folder lumen-os of the stick. It installs ${facts.name}, build ${image.build}, on a ${facts.model.name}")
        return stick
    }

    companion object {
        private const val PACKAGE = "package"
        /** The digest of the image that the files beside it are about. */
        private const val OF = "image.sha256"
        const val STICK = "lumen-os"

        /** The image of a release in [from], as it was published: the one that the sums there name, which [own] has signed. */
        internal fun published(from: Path, own: Certificate): Path {
            val sums = from.resolve(SUMS)
            need(Files.isRegularFile(sums) && Files.isRegularFile(from.resolve("$SUMS.sig")) && own.signed(sums, from.resolve("$SUMS.sig"))) { "$sums is not signed with ${own.file}" }
            val (wanted, name) = Files.readAllLines(sums).map { it.split("  ", limit = 2) }.singleOrNull { it.last().endsWith("-system.img") } ?: throw Refused("$sums names no image, or more than one")
            return from.resolve(name).also { need(sha256(it).hex() == wanted) { "$it is not the file of $SUMS" } }
        }
    }
}
