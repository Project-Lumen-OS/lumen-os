// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.words
import org.lumen.release.ReleaseTags
import org.lumen.release.SUMS
import org.lumen.release.need
import org.lumen.release.publish.HubRelease

/**
 * A release that people can take: its [image] and the signed sums are there. One that is [alone] is of Lumen OS Live alone. No update channel names it, so nobody is offered an
 * installation for good out of it.
 */
class Whole(val version: ReleaseVersion, val release: HubRelease, val image: String, val alone: Boolean)

/** What a model is offered now. A [beta] is there only if it is newer than the [stable]. [halfway] says what a publication that broke off has left. */
class Offered(val stable: Whole?, val beta: Whole?, val halfway: List<String>)

/**
 * What is out of a [model]. The releases on GitHub are the one place that knows it, and no table of this repository says it a second time: the lists of Lumen OS Live and the check of what
 * users get ask this class.
 *
 * [gone] are the versions whose tag is there without a release that everybody sees: somebody has taken them back, or they were cleared away. Nobody may be offered one of them.
 */
class Released(val model: Model, out: List<Pair<ReleaseVersion, HubRelease>>, val gone: List<ReleaseVersion> = emptyList()) {
    /** Every release that is out, the newest first, also one that lacks something. */
    val out: List<Pair<ReleaseVersion, HubRelease>> = out.sortedByDescending { it.first }
    /** Those that people can take, the newest first. */
    val whole: List<Whole>
    /** What the other ones lack. */
    val broken: List<Pair<ReleaseVersion, String>>

    init {
        val whole = mutableListOf<Whole>()
        val first = model[Model.CATALOG, UPDATES_FROM]?.let { ReleaseVersion.read(it) ?: model.refuse(Model.CATALOG, UPDATES_FROM, "is a version, not $it") }
        val broken = mutableListOf<Pair<ReleaseVersion, String>>()
        for ((version, release) in this.out) {
            val (own, before) = (listOf(model.need(Model.CATALOG, "image")) + words(model[Model.CATALOG, "images_before"].orEmpty())).map { it.replace("{version}", "$version") }.let { it.first() to it.drop(1) }
            fun there(name: String) = release.file(name)?.whole == true
            // A release from before its model had updates has the image under an older name.
            val image = (listOf(own) + before).firstOrNull(::there)
            if (image == null || !there(SUMS) || !there("$SUMS.sig")) broken += version to "${release.tag} has no $own with its signed sums, so it is no build"
            else whole += Whole(version, release, image, image != own || first != null && version < first)
        }
        this.whole = whole
        this.broken = broken
    }

    /**
     * Which of them people are offered, once as the stable and once as the beta. A model with update channels is offered what they name, and [channel] answers for the address of one, null
     * if there is no such file. So Lumen OS Live and an installed system never hear two things. The release comes first and its channel after it, and a beta that is taken back leaves the
     * channel first. If one of these breaks off between the two, everybody stays at the version that the channel names, and [Offered.halfway] says what is left to do.
     *
     * A release without a channel is offered by itself: one of a model that takes no updates, or one of Lumen OS Live alone if it is newer than what the channel names.
     */
    fun offered(channel: (String) -> ReleaseVersion?): Offered {
        val halfway = mutableListOf<String>()
        fun newest(beta: Boolean): Whole? {
            val own = whole.filter { it.release.beta == beta }
            val address = model[Model.CATALOG, if (beta) BETA else STABLE] ?: return own.firstOrNull()
            val (alone, updates) = own.partition { it.alone }
            val file = address.substringAfterLast('/')
            val said = channel(address)
            // A beta that has become the stable stays in the beta channel, so its mark on GitHub does not count here.
            val named = said?.let { version -> whole.firstOrNull { it.version == version && !it.alone } }
            need(said == null || named != null) { "${model.id}: $file offers $said, and there is no such release that people can take${if (said in gone) ". It was taken back, and its channel was not" else ""}" }
            val latest = updates.firstOrNull()
            if (latest != null && (named == null || latest.version > named.version)) {
                // GitHub has no file for a moment while somebody replaces it. Only the very first one can be missing for longer.
                need(named != null || updates.size == 1) { "${model.id}: $file is not there, and ${latest.release.tag} is not the first release with updates" }
                halfway += "${latest.release.tag} is out, and $file ${if (said == null) "is not there yet" else "still offers $said"}"
            }
            return listOfNotNull(named, alone.firstOrNull()).maxByOrNull { it.version }
        }
        val stable = newest(false)
        val beta = newest(true)?.takeIf { stable == null || it.version > stable.version }
        // The very first release of a model waits for its channel. Any other model has one.
        need(whole.size <= 1 || stable != null || beta != null) { "${model.id}: ${whole.first().release.tag} is out, and no channel offers a version of this model" }
        val offered = (beta ?: stable)?.version
        return Offered(stable, beta, halfway + broken.filter { (version, _) -> offered == null || version > offered }.map { it.second })
    }

    companion object {
        const val BETA = "beta_manifest"
        const val STABLE = "stable_manifest"
        const val UPDATES_FROM = "updates_from"

        /** What is out of each of the [models] that has a name for releases, by its id. [tags] are all tags of the repository, also those without a release. */
        fun of(models: Models, releases: List<HubRelease>, tags: Collection<String> = emptyList()): Map<String, Released> {
            val known = models.all.filter { it[Model.CATALOG, "tag"] != null }
            val names = ReleaseTags(known)
            val out = releases.filter { !it.draft }.mapNotNull { release -> names.of(release.tag)?.let { it to release } }.groupBy({ it.first.model.id }, { it.first.version to it.second })
            val there = releases.filter { !it.draft }.mapTo(HashSet()) { it.tag }
            val gone = tags.filter { it !in there }.mapNotNull(names::of).groupBy({ it.model.id }, { it.version })
            return known.associate { it.id to Released(it, out[it.id].orEmpty(), gone[it.id].orEmpty()) }
        }
    }
}
