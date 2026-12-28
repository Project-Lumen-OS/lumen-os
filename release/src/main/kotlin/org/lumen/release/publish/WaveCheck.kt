// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import org.lumen.models.Mark
import org.lumen.models.Model
import org.lumen.models.OtaEngine
import org.lumen.models.ReleaseVersion
import org.lumen.release.NextRelease
import org.lumen.release.ReleaseTags
import org.lumen.release.Way
import org.lumen.release.Wave

/** The table of the next releases against the models, and against what is out. */
class WaveCheck(private val wave: Wave, models: List<Model>) {
    private val known = models.associateBy { it.id }

    /** What is wrong with the table. [out] has the tags on GitHub, null if nobody has asked. */
    fun problems(out: Collection<String>?): List<String> = wave.rows.flatMap { row ->
        val model = known[row.model]
        if (model == null) listOf("${row.model}: there is no such model") else listOfNotNull(
            if (follows(row.last, row.next) { "${row.model} $it" in never }) null else "${row.model}: ${row.next} does not follow ${row.last ?: "nothing"}. After a beta comes the next one or the stable, after a stable the first beta of a higher version",
            if (row.way == Way.OTA && model.engine != OtaEngine.UPDATE_ENGINE) "${row.model}: it takes no updates over the air, so its way is not ota" else null,
            out?.let { tags -> ReleaseTags(known.values.toList()).line(model, tags).firstOrNull()?.version }.let { newest -> if (out != null && newest != row.last) "${row.model}: the newest release is ${newest ?: "none"}, and the table says ${row.last ?: "none"}" else null })
    }

    /** What still has to stand in the files of the models: no version of a release is built without its decision there. */
    fun undecided(): List<String> = wave.rows.filter { row -> row.decision != null && known[row.model]?.let { "${row.next} ${row.decision}" in it.release.candidates } == false }
        .map { "devices/${it.model}/model.toml: candidates = ['${it.next} ${it.decision}']" }

    companion object {
        private val order = compareBy<ReleaseVersion>({ it.major }, { it.minor }, { it.patch })

        /** Betas that the owner has stopped before they were out, and whose numbers never go out. */
        private val never = setOf("g0130 1.0.10-beta42")

        /** The next beta of the same three numbers, up to the 49th, or the release itself, or the first beta of higher ones. A beta that [stopped] names is left out. */
        fun follows(last: ReleaseVersion?, next: ReleaseVersion, stopped: (ReleaseVersion) -> Boolean = { false }): Boolean {
            val beta = next.number.takeIf { next.mark == Mark.BETA && it <= MOST }
            if (next.mark != null && beta == null) return false
            if (last == null) return beta == 1
            return when (order.compare(next, last).coerceIn(-1, 1)) {
                0 -> last.mark == Mark.BETA && (beta == null || beta > last.number && (last.number + 1 until beta).all { stopped(last.copy(number = it)) })
                1 -> beta == 1
                else -> false
            }
        }

        /** A version code has room for so many betas. */
        private const val MOST = 49
    }
}
