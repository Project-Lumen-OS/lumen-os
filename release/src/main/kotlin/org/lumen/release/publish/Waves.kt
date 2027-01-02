// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.lumen.models.Models
import org.lumen.release.Guides
import org.lumen.release.Refused
import org.lumen.release.ReleaseTags
import org.lumen.release.Wave
import org.lumen.release.need
import org.lumen.release.notes.Member
import org.lumen.release.notes.Notes
import org.lumen.release.notes.WavePage
import org.lumen.release.pageAddress

/**
 * The page of each wave, a pre-release `wave-<n>` without a file: one place where people see what has come out together ([WavePage]). No program reads it but this one, so it can be deleted at any time, and a
 * release is never stopped by it.
 *
 * **Nobody types the number.** GitHub has every page, and the last line of a page names its releases. A press whose releases are on a page already has made it, and makes the same one again. Else its releases go on the
 * newest page, as long as that one is younger than [OPEN] and has no other version of their models. Else they begin the next one. So some presses fill one page, a press that was red goes on with its own, and a release
 * is never on two of them.
 *
 * **The page is made anew each time**, out of what is out now and of the files of the commit that each release was made from, and never written on at its end. What is taken back is not on it any more. Each run looks
 * right before it writes whether the page is still the one that it has read, and behind that whether its own text has stayed, and begins again if not. GitHub has no lock: of two runs at the same moment one can still
 * write over the other, and that other one has to be started once more. [file] reads a file as it was at a commit, or says why it cannot.
 */
internal class Waves(private val hub: GitHub, private val models: Models, private val guides: Guides, private val file: (commit: String, name: String) -> String, private val say: (String) -> Unit, private val now: () -> Instant = Instant::now) {
    private val tags = ReleaseTags(models.all)
    /** What is out and what was told, by the commit. */
    private val told = HashMap<String, Pair<Wave, Notes>>()

    private class Page(val number: Int, val release: HubRelease, val tags: List<String>)

    /** What GitHub has at one moment, the newest page first. */
    private inner class Seen {
        val out = hub.releases().filter { !it.draft }.associateBy { it.tag }
        val pages = out.values.mapNotNull { release -> number(release.tag)?.let { Page(it, release, WavePage.tags(release.text)) } }.sortedByDescending { it.number }
        val commits by lazy { hub.commits() }
    }

    /** What the page [tag] has to be: a new one on [commit], or [page] with another [text]. Without a release on it there is no [text]. */
    class Plan(val tag: String, val commit: String?, val page: HubRelease?, val text: String?)

    /** The newest release of each of these models that is out, with the page for them as it would be written now. */
    fun newest(chosen: List<String>): Pair<List<String>, Plan> = Seen().run {
        chosen.map { name -> (tags.line(models[name], out.keys).firstOrNull() ?: throw Refused("no release of ${models[name].id} is out")).tag }.let { it to plan(it) }
    }

    /** Writes the page for the releases [press], and answers with its address. */
    fun put(press: List<String>): String = write { Seen().plan(press) }!!.let { pageAddress(it.tag, hub.repository) }

    private fun Seen.plan(press: List<String>): Plan {
        val left = press.filter { tag -> pages.none { tag in it.tags } }
        val own = left.map(::owner)
        // Nobody knows what a page without its last line is about.
        val fit = pages.filter { page -> page.tags.isNotEmpty() && page.tags.none { owner(it) in own } }
        val page = fit.firstOrNull { page -> press.any(page.tags::contains) } ?: pages.firstOrNull()?.takeIf { it in fit && young(it.release) }
        return made(page, page?.tags.orEmpty() + left).also { need(it.text != null) { "nothing of ${press.joinToString(" ")} is out" } }
    }

    /** Makes the page that has the release [tag] anew behind its withdrawal. A page that has no other release becomes a draft like it. Without [really] it only says so. */
    fun without(tag: String, really: Boolean) {
        fun rest() = Seen().run { pages.firstOrNull { tag in it.tags }?.let { made(it, it.tags - tag) } }
        val plan = (if (really) write(::rest) else rest()) ?: return say("ok   no page of a wave names $tag")
        val what = if (plan.text == null) "into a draft, because $tag was alone on it" else "anew without $tag"
        say(if (really) "ok   the page ${plan.tag} was made $what" else "would make the page ${plan.tag} $what")
    }

    /** The address of the newest page with the releases [press], null if one of them is on none. */
    fun of(press: List<String>): String? = Seen().pages.filter { page -> press.any(page.tags::contains) }.let { pages ->
        pages.firstOrNull()?.takeIf { pages.flatMap { it.tags }.containsAll(press) }?.let { pageAddress(it.release.tag, hub.repository) }
    }

    private fun owner(tag: String): String? = tags.of(tag)?.model?.id
    private fun young(page: HubRelease) = page.published?.let { Duration.between(it, now()) < OPEN } == true

    private fun Seen.made(page: Page?, has: List<String>): Plan {
        val there = has.mapNotNull { tag -> out[tag].also { if (it == null) say("$tag is not out, and the page does without it") } }
        val text = if (there.isEmpty()) null else WavePage(models, guides).text(there.map { member(it) })
        if (page != null) return Plan(page.release.tag, null, page.release, text)
        // A page that was deleted by hand or is a draft has left its tag, and its number is not given twice until releasePrune takes the tag too.
        val last = commits.keys.mapNotNull(::number).maxOrNull() ?: 0
        return Plan("$TAG${last + 1}", there.maxByOrNull { it.published ?: Instant.EPOCH }?.let { commit(it) }, null, text)
    }

    private fun Seen.commit(release: HubRelease): String = commits[release.tag] ?: throw Refused("GitHub has no tag ${release.tag}")

    private fun Seen.member(release: HubRelease): Member {
        // A run of an older commit does not know a model that has come since, and takes nobody off the page.
        val (tag, model, version) = tags.of(release.tag) ?: throw Refused("${release.tag} is no release of a model that this checkout has")
        val commit = commit(release)
        val (wave, notes) = told.getOrPut(commit) { Wave.read(file(commit, Wave.FILE)).let { it to Notes.read(file(commit, Notes.FILE), models, it, guides) } }
        val row = wave[model.id]?.takeIf { it.next == version } ?: throw Refused("${Wave.FILE} of $commit does not give out $tag, so nobody knows what is new in it")
        // By what it is: the name of the file follows from that of the model, which can have changed since.
        val image = release.files.singleOrNull { it.name.endsWith(".img") } ?: throw Refused("$tag has no image, or more than one")
        return Member(tag, row, notes.has(row), release.published ?: Instant.EPOCH, image.address, image.size)
    }

    /** Does what [plan] says until GitHub shows it. Each try asks anew what is out. */
    private fun write(plan: () -> Plan?): Plan? {
        var why = ""
        var opened: String? = null
        repeat(TRIES) { n ->
            if (n > 0) hub.rest(20)
            try {
                val next = plan() ?: return null
                // Another run can have written while this one was asking, and its releases would go.
                if (next.page != null && hub.release(next.tag)?.text != next.page.text) throw HubFailed("${next.tag} has changed meanwhile")
                when {
                    next.text == null -> return next.also { hub.makeDraft(next.page!!) }
                    next.page == null -> {
                        // GitHub can have made it without an answer, and another one would be a second page for the same releases.
                        if (opened != null && opened != next.tag) throw HubFailed("GitHub does not show $opened yet")
                        opened = next.tag
                        hub.create(next.tag, next.commit!!, "Lumen OS \u00b7 wave ${number(next.tag)} \u00b7 ${DAY.format(LocalDate.ofInstant(now(), ZoneOffset.UTC))}", next.text)
                    }
                    !same(next.page.text, next.text) -> hub.rewrite(next.page, next.text)
                }
                if (hub.release(next.tag)?.let { same(it.text, next.text) } == true) return next
                why = "${next.tag} has another text than the one that was written"
            } catch (failed: HubFailed) { why = "${failed.message}" }
        }
        throw HubFailed("the page of the wave cannot be written, $why")
    }

    companion object {
        private const val TAG = "wave-"
        private const val TRIES = 4
        /** So long a wave takes the releases of another press. */
        private val OPEN = Duration.ofDays(3)
        private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
        private val FORM = Regex("$TAG([1-9][0-9]{0,8})")

        /** The number in the [tag] of a page, null for any other tag. A tag of a version has dots in it, so neither is ever taken for the other one. */
        fun number(tag: String): Int? = FORM.matchEntire(tag)?.groupValues?.get(1)?.toInt()

        private fun same(one: String, other: String) = one.replace("\r\n", "\n").trim() == other.trim()
    }
}
