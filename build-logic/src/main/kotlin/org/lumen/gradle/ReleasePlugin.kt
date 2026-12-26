// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * `lumen.release` (the root build): the steps of a release behind the signed images, each one a program of tools/release as it is (docs/RELEASE.md).
 * `./gradlew tasks --group release` shows them. Nothing here signs, and nothing is published without the word of a person: [GO] names the tag and the
 * commit, and the publication also wants GH_TOKEN.
 *
 *   ./gradlew releaseCheck [-Ptags=FILE]
 *   ./gradlew releaseRun -Pwork=DIR -Pimages=DIR [-Phandover=DIR] [-Pmodels=g0111,g0063] [-Puntil=dry] [-PfreeGib=15]
 *   ./gradlew releaseStatus -Pwork=DIR [-Pmodels=...]
 *   ./gradlew releaseGo -Pwork=DIR -Pmodel=g0111 -Ptag=TAG -Pcommit=COMMIT
 *   ./gradlew releasePublish -Pwork=DIR [-Phandover=DIR] [-Pmodels=...] [-Puntil=release]
 *   ./gradlew releaseAgain -Pwork=DIR -Pmodel=g0111 -Pstep=kit
 *   ./gradlew releaseStable -Pmodel=g0111 -PimageVersion=1.0.10-beta5 -Pwork=DIR -Phandover=DIR [-Preally=TAG]
 *   ./gradlew liveCatalogue -Pwork=DIR -Phandover=DIR [-Preally=true]
 *   ./gradlew releaseWithdraw -Pmodel=g0111 -PimageVersion=1.0.10-beta5 -Pbefore=DIR/g0111/kit/live_before [-Pfirst=true] [-Preally=TAG]
 */
class ReleasePlugin : Plugin<Project> {
    override fun apply(p: Project) {
        if (p != p.rootProject) throw GradleException("lumen.release belongs to the root project")
        for (step in steps) p.tasks.register(step.name, LumenTask::class.java) {
            group = "release"
            description = step.what
            root.set(p.rootDir)
            val given = step.properties.mapNotNull { name -> p.providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }?.let { name to it } }.toMap()
            command.set(step.command(given))
            val refusal = step.refusal(given)
            doFirst { if (refusal != null) throw GradleException(refusal) }
        }
    }

    /** One program with its words. It cannot do without the properties [needs], and takes [more] if somebody gives them. */
    internal class Step(val name: String, val what: String, private val needs: List<String>, private val more: List<String>, private val words: (Map<String, String>) -> List<String>) {
        val properties get() = needs + more

        /** What is missing in [given], null if nothing is. */
        fun refusal(given: Map<String, String>): String? = (needs - given.keys).takeIf { it.isNotEmpty() }?.let { lacks -> "$name needs ${lacks.joinToString(" ") { "-P$it=..." }} (docs/RELEASE.md)" }

        fun command(given: Map<String, String>): List<String> = if (refusal(given) == null) words(given) else emptyList()
    }

    internal companion object {
        private fun wave(vararg words: String) = listOf("python3", "-B", "tools/release/wave.py") + words
        private fun Map<String, String>.models() = this["models"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        private fun Map<String, String>.option(option: String, name: String) = this[name]?.let { listOf(option, it) }.orEmpty()
        private fun Map<String, String>.queue() = option("--handover", "handover") + option("--until", "until") + option("--free-gib", "freeGib")

        val steps = listOf(
            Step("releaseCheck", "Compare tools/release/wave.tsv with the registry, and with -Ptags=<file of tag names> with what is out.", emptyList(), listOf("tags")) { given ->
                wave("check") + given.option("--tags", "tags")
            },
            Step("releaseRun", "Take the signed images of -Pimages through the steps of a release in -Pwork, as far as each model of -Pmodels gets. Publishes nothing.", listOf("work", "images"), listOf("models", "freeGib", "handover", "until")) { given ->
                wave("run", "--work", given.getValue("work"), "--images", given.getValue("images")) + given.queue() + given.models()
            },
            Step("releaseStatus", "Show how far each model of the release in -Pwork is, and what it waits for.", listOf("work"), listOf("models")) { given ->
                wave("status", "--work", given.getValue("work")) + given.models()
            },
            Step("releaseGo", "Let one model go after its dry run: -Pwork, -Pmodel, -Ptag and -Pcommit as releaseRun names them.", listOf("work", "model", "tag", "commit"), emptyList()) { given ->
                wave("go", "--work") + listOf("work", "model", "tag", "commit").map(given::getValue)
            },
            Step("releasePublish", "Publish the models in -Pwork that somebody has let go. Needs GH_TOKEN.", listOf("work"), listOf("models", "freeGib", "handover", "until")) { given ->
                wave("run", "--work", given.getValue("work"), "--publish") + given.queue() + given.models()
            },
            Step("releaseAgain", "Forget -Pstep of -Pmodel in -Pwork and what came after it, so that releaseRun does it again.", listOf("work", "model", "step"), emptyList()) { given ->
                wave("again", "--work") + listOf("work", "model", "step").map(given::getValue)
            },
            Step("releaseStable", "Make a release that is out the stable of its model: -Pmodel, -PimageVersion, a new -Pwork for its files and -Phandover for its signature. Only shows what it would do, unless -Preally=<tag> names the release.",
                listOf("model", "imageVersion", "work", "handover"), listOf("really")) { given ->
                listOf("python3", "-B", "tools/release/stable.py") + listOf("model", "imageVersion", "work", "handover").map(given::getValue) + given.option("--really", "really")
            },
            Step("liveCatalogue", "Make the lists of Lumen OS Live of what is out now, in -Pwork, and ask for their signature in -Phandover. Only with -Preally=true they go up.", listOf("work", "handover"), listOf("really")) { given ->
                listOf("python3", "-B", "tools/release/catalogue.py") + listOf("work", "handover").map(given::getValue) + (if (given["really"] == "true") listOf("--really") else emptyList())
            },
            Step("releaseWithdraw", "Take a bad beta back: -Pmodel, -PimageVersion and -Pbefore=<the live_before of its kit>. Only shows what it would do, unless -Preally=<tag> names the release.",
                listOf("model", "imageVersion", "before"), listOf("first", "really")) { given ->
                listOf("bash", "tools/release/withdraw.sh") + listOf("model", "imageVersion", "before").map(given::getValue) + (if (given["first"] == "true") listOf("--first") else emptyList()) + given.option("--really", "really")
            },
        )
    }
}
