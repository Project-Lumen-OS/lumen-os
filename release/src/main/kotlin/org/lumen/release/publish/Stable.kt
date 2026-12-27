// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.number
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.text
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.need
import org.lumen.release.sha256

/**
 * Makes a release that is out the stable of its model. That is a decision about this model and this build, which keeps its name and its files.
 *
 *  1. It asks: the release is out. The channel of its updater offers exactly this version, with the signature of the model. The stable channel is [open], and what it offers now is older.
 *  2. The file of the stable channel is that of the beta channel, in which only `channel` is another word. `live_before` of [work] keeps the one that it replaces.
 *  3. The computer with the keys signs it. Without the signature this ends, and the same call goes on.
 *  4. The release becomes a normal one, never the one marked Latest, and then the file goes to the channel.
 *  5. The release marked Latest gets the same file if it has one of that name: the images of the Z9X up to 1.0.7 read it there.
 *
 * A release of Lumen OS Live alone has the first question about the release and then the fourth step. A second run does what is left.
 */
class Stable(private val facts: ReleaseFacts, private val work: Path, private val hub: GitHub, private val certificate: Certificate, private val open: (ReleaseFacts.Updates) -> Unit, private val sign: (Path, String) -> Unit, private val say: (String) -> Unit) {
    fun run(really: Boolean) {
        need(!really || hub.mayWrite) { "GH_TOKEN is not set" }
        val release = hub.release(facts.tag)?.takeIf { !it.draft } ?: throw Refused("${facts.tag} is not out")
        val latest = hub.latest()
        say("ok   ${facts.tag} is ${if (release.beta) "a pre-release" else "a normal release already"}")
        val offer = (facts as? ReleaseFacts.Updates)?.let(::offer)
        val word = if (really) "do" else "would"
        val places = offer?.let { listOf(it.facts.channelTag) + if (latest.file(it.name) != null) listOf(latest.tag) else emptyList() }.orEmpty()
        if (release.beta) say("$word make ${facts.tag} a normal release")
        for (place in places) say("$word put ${offer!!.name} on $place${if (place == latest.tag) ", the one marked Latest" else ""}")
        if (!really) return

        if (release.beta) {
            hub.makeNormal(release)
            need(hub.release(facts.tag)?.beta == false) { "${facts.tag} is still a pre-release" }
        }
        if (offer != null) {
            offer.guard.put(offer.live, say)
            for (place in places) for (file in offer.files) {
                val (name, bytes) = "${file.fileName}" to Files.readAllBytes(file)
                if (place != offer.facts.channelTag && !hub.file(place, name).contentEquals(bytes)) hub.upload(place, name, file, replace = true)
                hub.awaits(place, name, bytes)
                say("ok   public $place/$name")
            }
        }
        need(hub.latest().tag == latest.tag) { "the release marked Latest has changed" }
    }

    /** The new file with its signature, and what the channel says now. */
    private class Offer(val facts: ReleaseFacts.Updates, val files: List<Path>, val guard: ChannelGuard, val live: Map<String, ByteArray?>) { val name = "${files.first().fileName}" }

    private fun offer(facts: ReleaseFacts.Updates): Offer {
        open(facts)
        val file = Files.createDirectories(work.resolve("channel")).resolve(facts.stable.file)
        Files.writeString(file, offered(facts).apply { addProperty("channel", facts.stable.name) }.pretty(2) + "\n")
        val names = listOf(facts.stable.file, "${facts.stable.file}.sig")
        val live = names.associateWith { hub.file(facts.channelTag, it) }
        // After a run that was stopped our own file is out already, and that is none of before.
        if (!live[facts.stable.file].contentEquals(Files.readAllBytes(file)))
            for ((name, bytes) in live) if (bytes != null) Files.write(Files.createDirectories(work.resolve(Publication.BEFORE)).resolve(name), bytes)
        ChannelGuard.judge(mapOf(facts.stable.file to Files.readAllBytes(file)), live)
        sign(work, "channel/${facts.stable.file}")
        say("ok   ${facts.stable.file} offers ${facts.version}, signed by the key of ${facts.model.id}")
        val files = names.map(file::resolveSibling)
        return Offer(facts, files, ChannelGuard(hub, facts.channelTag, files), live)
    }

    /** What the updater of an installed system reads in the beta channel, held to the model and this version. */
    private fun offered(facts: ReleaseFacts.Updates): JsonObject {
        val channel = facts.channels.single { it.packages }
        val (bytes, signature) = listOf(channel.file, "${channel.file}.sig").map { hub.file(facts.channelTag, it) ?: throw Refused("${facts.channelTag}/${channel.file} is not out with its signature") }
        need(certificate.signed(sha256(bytes), signature)) { "the live ${channel.file} has no signature of ${facts.model.id}" }
        val said = readJsonObject(bytes)
        need(said.text("device") == facts.wire && said.text("channel") == channel.name) { "the live ${channel.file} is one of ${said.text("device")}, channel ${said.text("channel")}" }
        need(said.text("version") == "${facts.version}" && said.number("version_code") == facts.code.toLong()) { "the beta channel offers ${said.text("version")}, not ${facts.version}" }
        return said
    }
}
