// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.releasepick

import org.lumen.imageplan.Profile
import org.lumen.models.ReleaseVersion

data class ModelStock(val model: String, val stock: String)

/**
 * The code of the release [name] of this model: the one that it went out with, or the one that its image gets now. An installed system compares
 * codes, betas and Stable versions on one scale. Null for what is no version or has no code.
 */
internal fun Profile.codeOf(name: String): Int? = ReleaseVersion.read(name)?.let { parts.versionCode.before(it) ?: parts.versionCode.inside(it) }

/** A release version such as 1.0.10. Parts compare as numbers: 1.0.9 precedes 1.0.10. */
data class StableVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<StableVersion> {
    override fun compareTo(other: StableVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
    override fun toString(): String = "$major.$minor.$patch"
    /** The three numbers after these. A part of a version has two digits, see ReleaseVersion. */
    val next: StableVersion get() = if (patch < 99) copy(patch = patch + 1) else if (minor < 99) StableVersion(major, minor + 1, 0) else StableVersion(major + 1, 0, 0)

    companion object {
        private val pattern = Regex("(0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})")
        /** Null for anything else, including a beta such as 1.0.10-beta35. */
        fun parse(text: String): StableVersion? = pattern.matchEntire(text)?.destructured
            ?.let { (major, minor, patch) -> StableVersion(major.toInt(), minor.toInt(), patch.toInt()) }
    }
}
