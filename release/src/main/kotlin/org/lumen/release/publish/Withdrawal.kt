// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.text
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags
import org.lumen.release.need
import org.lumen.release.sha256

/**
 * Takes a bad beta back. [before] has the channel files that it has replaced, which its publication kept in `live_before` of its kit. It is null for a release of Lumen OS Live alone, and
 * for the [first] beta of a model with updates: before that there was no channel file, so the new ones are deleted.
 *
 * The channels go first, so that no updater offers the beta any more. [ChannelGuard] refuses a lower version code on purpose, and this is the one place that puts an earlier file back.
 * Then the release becomes a draft: its links answer with 404, and its files stay for us to look at. An updater that has read the new channel file keeps its offer and finds
 * nothing to download.
 *
 * Whoever has installed the beta stays on it, because an updater takes a higher version code only. What helps him is the next beta with the next number, never this one again.
 */
class Withdrawal(private val facts: ReleaseFacts, private val before: Path?, private val first: Boolean, private val hub: GitHub, private val certificate: Certificate, private val tags: ReleaseTags, private val say: (String) -> Unit) {
    private enum class Now { PUT, DELETE, DONE }

    /** Says every step, and with [really] does it. A run that has stopped is started again and does the rest. */
    fun run(really: Boolean) {
        need(!really || hub.mayWrite) { "GH_TOKEN is not set" }
        // A draft has no page under its tag. Only the list shows it, and only to somebody who may write.
        val all = hub.releases()
        val release = all.singleOrNull { it.tag == facts.tag } ?: throw Refused("GitHub shows no release ${facts.tag}. A draft shows only to an account that may write")
        need(release.tag != hub.latest().tag) { "${facts.tag} is marked Latest, and is not taken back like a beta" }
        need(release.draft || release.beta) { "${facts.tag} is a stable release, and is not taken back like a beta" }
        if (first) demandFirst(all)
        say("ok   ${facts.tag} is a ${if (release.draft) "draft already" else "beta"}")

        val word = if (really) "do" else "would"
        val updates = facts as? ReleaseFacts.Updates
        // Every file is asked before the first one changes.
        val steps = updates?.channels.orEmpty().map { it.file to state(updates!!, it.name, it.file) }
        for ((file, now) in steps) when (now) {
            Now.PUT -> say("$word put $file of ${readJsonObject(Files.readAllBytes(before!!.resolve(file))).text("version")} back on ${updates!!.channelTag}")
            Now.DELETE -> say("$word delete $file with its signature from ${updates!!.channelTag}, there was none before")
            Now.DONE -> say("ok   $file is as it was before ${facts.tag}")
        }
        if (!release.draft) say("$word turn ${facts.tag} into a draft: its links answer with 404, and its files stay")
        if (!really) return

        for ((file, now) in steps) for (name in listOf(file, "$file.sig")) when (now) {
            Now.PUT -> hub.upload(updates!!.channelTag, name, before!!.resolve(name), replace = true)
            Now.DELETE -> hub.remove(updates!!.channelTag, name)
            Now.DONE -> Unit
        }
        for ((file, now) in steps) if (now != Now.DONE) {
            hub.awaits(updates!!.channelTag, file, if (now == Now.PUT) Files.readAllBytes(before!!.resolve(file)) else null)
            say("ok   the public $file")
        }
        if (!release.draft) hub.makeDraft(release)
        say("ok   ${facts.tag} is a draft")
    }

    /** Refuses a beta that was not the first one with updates. */
    private fun demandFirst(all: List<HubRelease>) {
        need(before == null || Files.list(before).use { files -> files.noneMatch { "${it.fileName}".matches(Regex("update-.*[.]json")) } }) { "$before has a channel file, so this was not the first beta with updates" }
        val older = all.firstOrNull { release -> tags.of(release.tag)?.let { it.model.id == facts.model.id && it.version < facts.version } == true && release.files.any { it.name.endsWith("-full-ota.zip") } }
        need(older == null) { "${older!!.tag} had updates already, so this was not the first beta with updates: give its channel files" }
    }

    /** What has to be done with the file of one channel. It names this beta or is the earlier one already. Any other one is newer: somebody has published since, and nothing is taken back. */
    private fun state(facts: ReleaseFacts.Updates, channel: String, file: String): Now {
        val live = hub.file(facts.channelTag, file)
        val signature = hub.file(facts.channelTag, "$file.sig")
        val saved = if (first) null else earlier(facts, channel, file)
        val named = live?.let { readJsonObject(it).text("version") }
        return when {
            named == "${facts.version}" -> if (first) Now.DELETE else Now.PUT
            first -> if (live == null) { if (signature == null) Now.DONE else Now.DELETE } else refuse(file, named)
            live == null -> Now.PUT
            // A run that has stopped can have put the file back and not its signature.
            live.contentEquals(saved!!.first) -> if (signature.contentEquals(saved.second)) Now.DONE else Now.PUT
            else -> refuse(file, named)
        }
    }

    private fun refuse(file: String, named: String?): Nothing = throw Refused("$file names $named, and neither ${facts.version} nor what was saved: somebody has published since")

    /** The saved file with its signature, held to the model, the channel and an earlier version. */
    private fun earlier(facts: ReleaseFacts.Updates, channel: String, file: String): Pair<ByteArray, ByteArray> {
        val (saved, signature) = listOf(file, "$file.sig").map { name ->
            val place = before?.resolve(name)
            need(place != null && Files.isRegularFile(place)) { "$before has no $name. Only the first beta with updates has none before it (-Pfirst=true)" }
            Files.readAllBytes(place!!)
        }
        need(certificate.signed(sha256(saved), signature)) { "$file of $before has no signature of ${facts.model.id}" }
        val said = readJsonObject(saved)
        need(said.text("device") == facts.wire && said.text("channel") == channel && said.number("version_code") in 1 until facts.code) {
            "$file of $before is not an earlier file of this channel: ${listOf("device", "channel", "version").joinToString(" ") { said[it]?.line().orEmpty() }}"
        }
        return saved to signature
    }
}
