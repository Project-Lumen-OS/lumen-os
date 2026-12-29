// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/** This version is out already, from another press of the button for the same model. Nothing is wrong with it, and nothing of this one goes out any more. */
class Overtaken(message: String) : Refused(message)

/**
 * One release out of its [kit]: the files of [ReleaseFacts.assets], the deltas beside them, `notes.md`, `BUILD_INFO.txt` and, for a model with updates, `channel/`.
 *
 * It goes out in two halves. [release] makes the pre-release on the commit that the image was built from, puts the files on it and gets all of them back from the public page.
 * After it nobody is offered anything yet. [channel] gets the files back once more and then changes the update channels, so an installed system hears of the release only when every
 * file of it is there. Both begin with the same questions, and a second run leaves alone what is done already. [store] says what the Store lacks for a model, see [StoreGate], and
 * [verified] is the [Verification] of a folder with the files and one with the files of the channels.
 *
 * **What is out stays what it is.** Somebody may have it, and a channel names its digest. An update package has the time of its making inside, so when the button was pressed twice for one version the
 * two runs have other bytes. The first one wins, and the second one is refused before it changes anything ([Overtaken]). The other models of that press go on, see [Stages].
 *
 * A stable channel is not touched here, see [Stable], and neither is the release that is marked Latest: nothing new reads that mark.
 */
class Publication(private val facts: ReleaseFacts, private val kit: Path, private val hub: GitHub, private val store: (String) -> List<String>, private val verified: (Path, Path) -> Unit, private val say: (String) -> Unit) {
    private val deltas = Files.list(kit).use { all -> all.map { "${it.fileName}" }.filter(DELTA::matches).sorted().toList() }
    private val assets = facts.assets + deltas
    private val updates = facts as? ReleaseFacts.Updates
    private val offers = updates?.channels.orEmpty().flatMap { listOf(it.file, "${it.file}.sig") }.map { kit.resolve("channel").resolve(it) }

    /** What the questions before a change have found. */
    private class Seen(val commit: String, val out: HubRelease?, val latest: String, val guard: ChannelGuard?, val live: Map<String, ByteArray?>)

    /** The files of the release by their names, the public record of the build among them. */
    private fun files(): List<Pair<String, Path>> = listOf(RECORD to Files.writeString(kit.resolve("BUILD_INFO.public.txt"), SourceGate.open(kit))) + assets.map { it to kit.resolve(it) }

    /** Whether [out] has [file] as [name]. A file that did not come whole is none, and a whole one with other bytes is refused. */
    private fun has(out: HubRelease?, name: String, file: Path, why: (String) -> Refused = ::Refused): Boolean {
        val there = out?.file(name)?.takeIf { it.whole } ?: return false
        if (there.size != Files.size(file) || there.sha256 != null && there.sha256 != sha256(file).hex()) throw why("${facts.tag}/$name is out with other bytes, and what is out is never replaced. Another run has published this version first")
        return true
    }

    /** Everything that can be asked without a change. */
    fun rehearse() {
        look()
        say("ok   the kit of ${facts.tag} may go out, nothing was changed")
    }

    fun release() {
        val seen = look()
        val notes = kit.resolve("notes.md")
        need(hub.mayWrite) { "GH_TOKEN is not set" }
        need(Files.isRegularFile(notes)) { "the kit has no notes.md" }
        val files = files()
        if (seen.out == null) hub.create(facts.tag, seen.commit, facts.title, Files.readString(notes))
        sameCommit(seen.commit)
        for ((name, file) in files) upload(name, file)
        back()
        unchanged(seen.latest)
        say("ok   https://github.com/${hub.repository}/releases/tag/${facts.tag} is out" + if (updates == null) "" else ", and no channel offers it yet")
    }

    fun channel() {
        need(updates != null) { "${facts.tag} has no update channel" }
        val seen = look(begun = true)
        need(hub.mayWrite) { "GH_TOKEN is not set" }
        need(seen.out != null) { "${facts.tag} is not out yet, and its files come before its channels" }
        sameCommit(seen.commit)
        back {
            seen.guard!!.put(seen.live, say)
            for (file in offers) {
                hub.awaits(updates!!.channelTag, "${file.fileName}", Files.readAllBytes(file))
                say("ok   public ${updates.channelTag}/${file.fileName}")
            }
        }
        unchanged(seen.latest)
        say("ok   the channels of ${facts.model.id} offer ${facts.version}")
    }

    /** The questions, in the order in which they cost more. Each of them comes before any change. With [begun] the files of this run are out, and a strange one among them is a fault. */
    private fun look(begun: Boolean = false): Seen {
        for (name in assets) need(Files.isRegularFile(kit.resolve(name))) { "the kit has no $name" }
        val commit = SourceGate.commit(kit, hub)
        say("ok   the image names the public commit $commit")
        val out = hub.release(facts.tag)
        need(out == null || !out.draft) { "${facts.tag} is out already, as a draft" }
        if (out != null && !out.beta) throw Overtaken("${facts.tag} is out already, as a normal release")
        // Before the channels, which may offer the files of that other run by now.
        if (!begun) for ((name, file) in files()) has(out, name, file, ::Overtaken)
        say("ok   ${facts.tag} ${if (out == null) "has no release yet" else "is a pre-release already"}")
        verified(kit, kit.resolve("channel"))
        val latest = hub.latest().tag
        say("ok   $latest is the one marked Latest, and stays it")
        val lacks = store(facts.model.id)
        need(lacks.isEmpty()) { "Lumen Store does not serve the apps that the image leaves out: ${lacks.joinToString("; ")}" }
        say("ok   Lumen Store serves the apps that the image leaves out")
        val guard = updates?.let { ChannelGuard(hub, it.channelTag, offers) }
        val live = guard?.live().orEmpty()
        if (guard != null) {
            guard.judge(live).forEach { say("ok   $it") }
            keep(live)
        }
        return Seen(commit, out, latest, guard, live)
    }

    /** What the channels said before this release, for [Withdrawal]. After a run that has changed a channel already our own file is there, and that is none of before. */
    private fun keep(live: Map<String, ByteArray?>) {
        val place = Files.createDirectories(kit.resolve(BEFORE))
        for ((name, bytes) in live) if (bytes != null && !bytes.contentEquals(Files.readAllBytes(kit.resolve("channel").resolve(name)))) Files.write(place.resolve(name), bytes)
    }

    private fun sameCommit(commit: String) {
        val on = hub.commitOf(facts.tag)
        need(on == commit) { "the tag ${facts.tag} is on ${on ?: "nothing"} and not on $commit, from which the image was built" }
    }

    private fun upload(name: String, file: Path) {
        // Asked again before every change: what goes away for a new one is only what did not come whole.
        fun there() = has(hub.release(facts.tag), name, file)
        if (there()) return say("ok   ${facts.tag}/$name is there already")
        var why = "it did not arrive whole"
        repeat(4) {
            try {
                hub.upload(facts.tag, name, file, replace = true)
                if (there()) return say("ok   uploaded ${facts.tag}/$name")
            } catch (failed: HubFailed) { why = "${failed.message}" }
            hub.rest(20)
        }
        throw HubFailed("${facts.tag}/$name does not go up, $why. The next run goes on here")
    }

    /** Gets every file from the public page, compares it with the kit, does what comes [then], and lets all of them pass once more, together with the files of the channels that offer them. */
    private fun back(then: () -> Unit = {}) {
        val place = kit.resolve("back")
        place.toFile().deleteRecursively()
        try {
            Files.createDirectories(place)
            for (name in assets) {
                hub.download(facts.tag, name, place.resolve(name))
                val (came, ours) = listOf(place, kit).map { sha256(it.resolve(name)).hex() }
                need(came == ours) { "${facts.tag}/$name came back as another file, $came and not $ours" }
                say("ok   $name came back, $ours")
            }
            then()
            verified(place, kit.resolve("channel"))
        } finally { place.toFile().deleteRecursively() }
    }

    private fun unchanged(latest: String) = hub.latest().tag.let { now -> need(now == latest) { "the release marked Latest was $latest and is $now now" } }

    companion object {
        /** The channel files that a release has replaced, below its kit. */
        const val BEFORE = "live_before"
        private const val RECORD = "BUILD_INFO.txt"
        private val DELTA = Regex(".*-nogms-from-.*(-ota[.]zip|-payload_metadata[.]bin)")
    }
}

/**
 * Every image names the public commit that it was built from, and its release is tagged on that commit. So what is out can be compared with its sources.
 */
object SourceGate {
    /** What everybody may read about the build. The record of the kit has nothing else that is meant for the public. */
    private val keys = ("tag bid build_id version version_code ota_channel codename model source_commit base_sha256 base_build_id stock_model_sha256 inputs_sha256 image size sha256 source_date_epoch uuid").split(' ')

    fun facts(kit: Path): Map<String, String> = kit.resolve("BUILD_INFO.txt").let { file ->
        need(Files.isRegularFile(file)) { "the kit has no BUILD_INFO.txt" }
        val rows = Files.readAllLines(file).filter { it.isNotBlank() }.map { it.substringBefore('=') to it.substringAfter('=') }
        rows.groupBy { it.first }.values.firstOrNull { it.size > 1 }?.let { throw Refused("BUILD_INFO.txt says ${it[0].first} twice") }
        rows.toMap()
    }

    /** The commit of the image, if the branch main of the public repository has it. */
    fun commit(kit: Path, hub: GitHub): String {
        val commit = facts(kit)["source_commit"].orEmpty()
        need(commit.matches(Regex("[0-9a-f]{40}"))) { "BUILD_INFO.txt names no full commit: \"$commit\"" }
        need(hub.mainHas(commit)) { "$commit is not on main of ${hub.repository}" }
        open(kit)
        return commit
    }

    /** The record as it goes out. A value that says something about a computer of ours stops the release. */
    fun open(kit: Path): String = facts(kit).let { all ->
        keys.filter { !all[it].isNullOrEmpty() }.joinToString("") { key ->
            need(PRIVATE.none { it in all.getValue(key) }) { "BUILD_INFO.txt: $key has a path or an address" }
            "$key=${all[key]}\n"
        }
    }

    private val PRIVATE = listOf("/home/", "/Users/", "/tmp/", "/root/", "@")
}
