// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.approval

/**
 * The button of a release, `.github/workflows/release.yml` of the public repository, as those know it who have to believe it: the gate of each stage on the computer that publishes, and the
 * computer with the keys. The owner lets two of its jobs go, each behind an environment that asks him. The name of a job says what he has let go: `build <commit>`, or `build <word>` if the images
 * were made before, and then `publish <word>`. A word is the number of the run that made the images and a digest of the plan and of every image.
 */
internal object Button {
    const val PUBLIC = "Project-Lumen-OS/lumen-os"
    const val WORKFLOW = ".github/workflows/release.yml"
    /** Before the stages of a release: the images themselves. */
    const val IMAGES = "images"
    /** The first stage. It leaves everything on its computer, so the approval of the build is enough for it. */
    const val TAKE = "take"
    val STAGES = listOf(TAKE, "release", "ota", "live-catalogue")

    fun environment(stage: String) = if (builds(stage)) "lumen-build" else "lumen-release"
    /** The names that the job of [stage] may have. [commit] is null for whoever knows that the images are not from this run. */
    fun jobs(stage: String, commit: String?, word: String?): Set<String> = if (builds(stage)) listOfNotNull(commit, word).map { "build $it" }.toSet() else setOfNotNull(word?.let { "publish $it" })
    private fun builds(stage: String) = stage == IMAGES || stage == TAKE

    val word = Regex("[0-9]{1,19}\\.[0-9a-f]{40}")
    val commit = Regex("[0-9a-f]{40}")
}
