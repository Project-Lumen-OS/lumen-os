// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.flag
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.release.Refused
import org.lumen.release.need

/**
 * What goes to the update channels of a model, the release [tag]: [files], each `.json` with its `.sig` behind it, in the order in which they go up.
 *
 * An updater offers the highest version code of the channels that it reads, and keeps a newer offer when a channel answers with an older file. So a channel that goes back would leave
 * every projector on its old offer. It takes no build back: that does [Withdrawal], and then a newer beta follows.
 *
 * What is out decides alone, whoever has made the new file:
 *  - not there, see [GitHub.file]: the first file of this channel. It is only created and never replaces one that has come meanwhile,
 *  - there: the new version code is higher, and `trial_only` says the same. Then the new file replaces it,
 *  - the very same bytes: there is nothing to do, a run before this one has done it. The same version code with other bytes is refused.
 */
class ChannelGuard(private val hub: GitHub, private val tag: String, private val files: List<Path>) {
    private val ours: Map<String, ByteArray> = files.associate { "${it.fileName}" to Files.readAllBytes(it) }

    init {
        val sums = ours.keys.filter { it.endsWith(SIGNATURE) }
        val channels = ours.keys.filter { it.endsWith(".json") }
        val wrong = sums.filter { it.removeSuffix(SIGNATURE) !in channels }.map { "$it has no channel file beside it" } + channels.filter { "$it$SIGNATURE" !in sums }.map { "$it has no signature beside it" } +
            (ours.keys - sums.toSet() - channels.toSet()).map { "$it is neither a channel file nor a signature" } + if (channels.isEmpty()) listOf("there is no channel file, so nothing would be asked") else emptyList()
        need(wrong.isEmpty()) { "the channel files are not complete: ${wrong.joinToString("; ")}" }
    }

    /** Everything that is out under these names. All of it is read before anything is judged or written. */
    fun live(): Map<String, ByteArray?> = ours.keys.associateWith { hub.file(tag, it) }

    fun judge(live: Map<String, ByteArray?>): List<String> = judge(ours, live)

    /**
     * Puts the files up. [first] is what [live] said before anything was written. Before every try all of it is read and judged again. A file that was not there in the beginning, or that a
     * replacement which broke off has left away, is only created from then on: if there is one after all, it is of somebody else, and this stops. A signature goes up only
     * while the file that it belongs to is ours.
     */
    fun put(first: Map<String, ByteArray?>, say: (String) -> Unit) {
        val absent = first.filterValues { it == null }.keys.toMutableSet()
        for (file in files) say(put(file, absent))
    }

    private fun put(file: Path, absent: MutableSet<String>): String {
        val name = "${file.fileName}"
        var failure: HubFailed? = null
        for (n in 1..TRIES) {
            val now = try { seen(name, absent) } catch (stopped: Exception) { throw failure?.let { Refused("${stopped.message}. That has changed since an upload failed (${it.message}), and nothing more goes up") } ?: stopped }
            if (now.contentEquals(ours[name])) return "ok   $tag/$name is out already"
            if (now == null) absent += name
            try {
                hub.upload(tag, name, file, replace = name !in absent)
                return "ok   uploaded $tag/$name, ${if (name in absent) "it was not there" else "in the place of the live file"}"
            } catch (failed: HubFailed) { failure = failed }
            hub.rest(15 * n)
        }
        throw HubFailed("$tag/$name does not go up: ${failure?.message}")
    }

    /** What is out under [name] now, if nothing that is out speaks against going on. */
    private fun seen(name: String, absent: Set<String>): ByteArray? {
        val live = live()
        for (other in absent) need(live[other] == null || live[other].contentEquals(ours[other])) { "$tag/$other has come meanwhile and is not ours. It is not replaced" }
        judge(live)
        val owner = name.removeSuffix(SIGNATURE)
        need(owner == name || live[owner].contentEquals(ours[owner])) { "the live $owner is not ours any more, so its signature does not go up" }
        return live[name]
    }

    /** What an updater decides by. */
    private class Offer(val code: Long, val trialOnly: Boolean?) {
        companion object {
            fun read(bytes: ByteArray, name: String): Offer = try {
                val said = readJsonObject(bytes)
                Offer(said.number("version_code"), if (said["trial_only"] == null) null else said.flag("trial_only"))
            } catch (broken: IllegalArgumentException) { throw Refused("$name cannot be read: ${broken.message}") }
        }
    }

    companion object {
        private const val TRIES = 4
        private const val SIGNATURE = ".sig"

        /** Refuses the channel files among [ours] that may not replace those of [live], and says about each other one what it is. */
        fun judge(ours: Map<String, ByteArray>, live: Map<String, ByteArray?>): List<String> {
            val wrong = mutableListOf<String>()
            val said = ours.keys.filter { it.endsWith(".json") }.mapNotNull { name ->
                val new = Offer.read(ours.getValue(name), name)
                val old = live[name]?.let { Offer.read(it, "the live $name") }
                val why = when {
                    old == null -> null
                    new.code < old.code -> "version_code ${new.code} is below the live ${old.code}"
                    new.code == old.code && !live[name].contentEquals(ours[name]) -> "the same version_code ${new.code} as the live file with other bytes"
                    new.trialOnly != old.trialOnly -> "trial_only ${new.trialOnly ?: "absent"} differs from the live ${old.trialOnly ?: "absent"}. A channel keeps it, so make the kit anew against the live file"
                    else -> null
                }
                when {
                    why != null -> { wrong += "$name: $why"; null }
                    old == null -> "$name is not there yet, version_code ${new.code} is its first"
                    new.code == old.code -> "$name is out already, the very same file"
                    else -> "$name: version_code ${new.code} follows ${old.code}"
                }
            }
            need(wrong.isEmpty()) { "a channel would go back to an older build or change its trial_only: ${wrong.joinToString("; ")}" }
            return said
        }
    }
}
