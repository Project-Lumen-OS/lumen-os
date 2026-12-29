// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.approval

/**
 * The button of a release, `.github/workflows/release.yml` of the public repository, as those know it who have to believe it: the gate of each stage on the computer that publishes, and the
 * computer with the keys. The owner presses it once, and that is his approval of all of it. Two of its jobs start something, each behind an environment that gives its secret to main alone, and the name
 * of a job says what it is about: `build <commit>`, or `build <word>` if the images were made before, and then `publish <word>`. A word is the number of the run that made the images and a digest of
 * the plan and of every image. For which models and which kind he has pressed stands in the title of the run, see [Pressed].
 */
internal object Button {
    const val PUBLIC = "Project-Lumen-OS/lumen-os"
    const val WORKFLOW = ".github/workflows/release.yml"
    /** Before the stages of a release: the images themselves. */
    const val IMAGES = "images"
    /** The first stage. It leaves everything on its computer, so it belongs to the job that builds. */
    const val TAKE = "take"
    val STAGES = listOf(TAKE, "release", "ota", "live-catalogue")

    fun environment(stage: String) = if (builds(stage)) "lumen-build" else "lumen-release"
    /** The names that the job of [stage] may have. [commit] is null for whoever knows that the images are not from this run. */
    fun jobs(stage: String, commit: String?, word: String?): Set<String> = if (builds(stage)) listOfNotNull(commit, word).map { "build $it" }.toSet() else setOfNotNull(word?.let { "publish $it" })
    private fun builds(stage: String) = stage == IMAGES || stage == TAKE

    val word = Regex("[0-9]{1,19}\\.[0-9a-f]{40}")
    val commit = Regex("[0-9a-f]{40}")
}

/**
 * What the owner has filled in when he pressed, as it stands above his run, see `run-name` in release.yml. [models] are the words of the form: models, families, brands or `all`. Whoever goes on with
 * images that were made before fills in the same again, so every run says for which models and which kind it was pressed.
 */
internal data class Pressed(val kind: String, val models: Set<String>, val delivery: String, val version: String) {
    override fun toString() = "$kind ${models.joinToString(" ")}, delivery $delivery, version $version"

    companion object {
        private val TITLE = Regex("release (beta|stable|trial) ([a-z0-9, -]{2,400}), delivery ([a-z_]{2,20}), version ([A-Za-z0-9.-]{1,20}), from [A-Za-z0-9._/-]{1,100}")

        /** The one above a run with this [title], null if no form of the button gives such a title. */
        fun read(title: String): Pressed? = TITLE.matchEntire(title)?.destructured?.let { (kind, models, delivery, version) -> Pressed(kind, words(models), delivery, version) }
        /** The words of the field `models`, with spaces or commas between them. */
        fun words(models: String): Set<String> = models.split(' ', ',').filter(String::isNotEmpty).toSet()
    }
}
