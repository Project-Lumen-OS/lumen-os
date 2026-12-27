// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

enum class Mark { BETA, RC }

/** The version of a release: three numbers, and a mark with its number if something comes before the release itself. */
data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int, val mark: Mark?, val number: Int) : Comparable<ReleaseVersion> {
    /** Without the mark. */
    val base: String get() = "$major.$minor.$patch"

    /** A beta comes before a candidate, and both before the release itself. */
    override fun compareTo(other: ReleaseVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch }, { it.mark?.ordinal ?: Mark.entries.size }, { it.number })
    override fun toString(): String = if (mark == null) base else "$base-${mark.name.lowercase()}$number"

    companion object {
        private val form = Regex("([0-9]{1,3})[.]([0-9]{1,2})[.]([0-9]{1,2})(?:-(beta|rc)([1-9][0-9]?))?")

        /** Null for anything else, such as a local build with a word behind its version. */
        fun read(text: String): ReleaseVersion? = form.matchEntire(text)?.destructured?.let { (major, minor, patch, mark, number) ->
            ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt(), mark.ifEmpty { null }?.let { Mark.valueOf(it.uppercase()) }, number.ifEmpty { "0" }.toInt())
        }
    }
}

/**
 * A build for our own projectors that tries the version [tries] before it goes out: 1.0.12-beta3-trial2 is the second try of 1.0.12-beta3. It takes no number of a release away.
 * [ReleaseVersion.read] does not know its name, so no step of a release takes one, and whatever goes out after it is newer, see [VersionCode.inside].
 */
data class TrialVersion(val tries: ReleaseVersion, val number: Int) {
    override fun toString(): String = "$tries$MARK$number"

    companion object {
        private const val MARK = "-trial"
        private val form = Regex("(.+)$MARK([1-9][0-9]?)")

        /** Null for anything else, a release too. */
        fun read(text: String): TrialVersion? = form.matchEntire(text)?.destructured?.let { (tries, number) -> ReleaseVersion.read(tries)?.let { TrialVersion(it, number.toInt()) } }
    }
}

/**
 * How a version becomes the number that an installed system compares. `version_code` in the table image of a model names its rule if it is not the usual one, and the contract
 * of the layer holds it to the texts of its recipe. Null where a rule has no number for a version: a beta goes to 49 and a candidate to 48.
 */
enum class VersionCode {
    /** A beta before a candidate before the release itself. */
    ORDERED,
    /** The same for every image that is made now. The releases of this model up to 1.0.11-beta1 went out [before] with smaller numbers. */
    ORDERED_LATE,
    /** The mark does not count, a beta has the number of its release. So no release can follow another mark of the same version. */
    UNMARKED;

    /** What an image of [version] that is made now has inside. A release has the number of its image. */
    fun inside(version: ReleaseVersion): Int? = if (this == UNMARKED) plain(version) else ordered(version)

    /** The number below that of the version that it tries: this one is newer then, and the release before is not. All trials of one version have the same. */
    fun inside(trial: TrialVersion): Int? = inside(trial.tries)?.minus(1)

    /** The same for a name, of a release or of a trial. Null for any other one. */
    fun inside(name: String): Int? = ReleaseVersion.read(name)?.let(::inside) ?: TrialVersion.read(name)?.let(::inside)

    /** The smaller number that [version] went out with, before images had the one of today. Null for every other version. */
    fun before(version: ReleaseVersion): Int? = if (this != ORDERED_LATE) null else plain(version).let { old ->
        if (version == ReleaseVersion(1, 0, 11, Mark.BETA, 1)) 10013
        else if (old >= 10011) null
        else old + if (old >= 10008) 2 else 1
    }

    private fun plain(version: ReleaseVersion) = version.major * 10_000 + version.minor * 100 + version.patch

    private fun ordered(version: ReleaseVersion): Int? = when (version.mark) {
        null -> 99
        Mark.BETA -> version.number.takeIf { it <= 49 }
        Mark.RC -> version.number.takeIf { it <= 48 }?.plus(50)
    }?.let { last -> version.major * 1_000_000 + version.minor * 10_000 + version.patch * 100 + last }
}
