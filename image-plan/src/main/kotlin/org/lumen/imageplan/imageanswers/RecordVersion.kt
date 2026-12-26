// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imageanswers

import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.models.VersionCode

/**
 * The rules for the version of a release: which names there are, and which of them a model can have. An image has one inside only if `candidates` of its model in
 * registry.toml names it with a decision. Any other image is a local one: 0.0.0 or 0.0.0-<word>, which looks like no release, or a trial of one, see [TrialVersion], which nobody has to decide about.
 * registry.toml is asked for its entries, the stage for its image, and the image workflow before it plans anything.
 */
object RecordVersion {
    private val text = Regex("(?!-$)(?! ).+(?<! )")

    /** A decision is free text, but neither empty nor "-". */
    fun stated(decision: String) = text.matches(decision)

    /** Why [version] is no release that the model [id] with this [rule] could have, null if it is one. registry.toml asks the same about its entries. */
    fun uncounted(version: String, id: String, rule: VersionCode): String? {
        val read = release(version) ?: return "$version is no version of a release"
        val code = rule.inside(read) ?: return "$version has no code: a beta goes to 49 and a candidate to 48"
        return rule.before(read)?.let { "$id had the code $it for $version, and an image that is made now has $code" }
    }

    /** Why [trial] is none that the model [id] with this [rule] could have: the version that it tries has to be one. */
    fun untried(trial: TrialVersion, id: String, rule: VersionCode): String? = uncounted("${trial.tries}", id, rule)

    /** Only the one way to write it: no zero in front, and not the numbers of a local image. */
    fun release(version: String): ReleaseVersion? = ReleaseVersion.read(version)?.takeIf { read ->
        version == read.run { "$major.$minor.$patch" + (mark?.let { "-${it.name.lowercase()}$number" } ?: "") } && read.run { major + minor + patch } > 0
    }
}
