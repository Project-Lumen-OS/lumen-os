// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.plugins.BasePlugin
import org.gradle.api.tasks.TaskProvider

/**
 * `lumen.pipeline`: the tasks of the root build. `./gradlew tasks --group lumen` shows the few commands that a developer needs.
 * Beside them there are the tree guards, the host tests and the steps of a release (group `release`, tools/release/README.md).
 */
class PipelinePlugin : Plugin<Project> {
    override fun apply(p: Project) {
        if (p != p.rootProject) throw GradleException("lumen.pipeline belongs to the root project")
        p.pluginManager.apply(BasePlugin::class.java)
        val gsi = p.rootDir
        val pr = p.providers
        fun prop(key: String): String = pr.gradleProperty(key).getOrElse("")
        val model = pr.gradleProperty("model")
        val out = pr.gradleProperty("lumen.out").getOrElse(File(gsi, "build/gradle").path)

        task(p, "models", "the model codes and the names users see (tools/devices/devices.py names)",
            listOf("python3", "-B", "tools/devices/devices.py", "names")).configure { group = "help" }

        // the tree guards: every check that reads the tree, not classes, and runs without private inputs
        val guards = mutableListOf<TaskProvider<LumenTask>>()
        guard(p, guards, "guardOneProjector", "tools/arch/one_projector.py", "check")
        guard(p, guards, "guardTheme", "tools/theme/check_theme.py")
        guard(p, guards, "guardRegistry", "tools/devices/devices.py", "validate")
        // no tracked script calls a file of the repository that was moved or deleted
        guard(p, guards, "guardDeadPaths", "tools/arch/dead_paths.sh")
        // vendor names, model names, data-only devices/, one copy of a file: tools/arch/KNOWN_LAYERS.tsv only shrinks
        guard(p, guards, "guardLayers", "tools/arch/layers.py", "check")
        // no window of Lumen may pull a video off its own plane
        guard(p, guards, "guardVideoPlane", "tools/arch/video_plane.py", "check")
        // no script deletes below a temporary folder that it never checked
        guard(p, guards, "guardTmpGlobs", "tools/arch/tmp_glob_check.py")
        val allGuards = p.tasks.register("guards") {
            group = "verification"
            description = "What has to hold for the tree and needs no build: registry, layers, dead paths, theme, the table of the suites, " +
                "network addresses, camera and microphone permissions. Part of check."
            guards.forEach { dependsOn(it) }
            // every network address of Lumen code a row of the published list docs/privacy/endpoints.tsv (kt
            // net-endpoints check: purpose, payload, switch; Lumen's servers exactly what No contact cuts)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardNetEndpoints")
            // no Lumen app asks for a camera or a microphone without a reviewed row (kt sensor-perms check,
            // tools/privacy/sensor_permissions.tsv)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardSensorPermissions")
        }
        HostSuites.register(p, File(out))
        allGuards.configure { if (p.tasks.findByName("guardSuites") != null) dependsOn("guardSuites") }
        val images = p.gradle.includedBuilds.firstOrNull { it.name == "image-plan" }
        images?.let { build ->
            for ((name, what) in ofImages) p.tasks.register(name) {
                group = GROUP
                description = what
                dependsOn(build.task(":$name"))
            }
        }
        p.tasks.named("check").configure {
            group = GROUP
            description = "The fast checks: the guards of the tree, the JUnit and Robolectric tests of the modules and the checks of image-plan. No input from outside."
            dependsOn(allGuards)
            images?.let { dependsOn(it.task(":check")) }
        }
        p.tasks.register("checkAll") {
            group = GROUP
            description = "Everything that this computer can check: check, mutation tests of the modules, and every script suite. What it lacks is named."
            dependsOn("check", "hostTests")
            if (p.tasks.findByName("hostSuites") != null) dependsOn("hostSuites", "mutantSuites", "simulations")
            images?.let { dependsOn(it.task(":checkAll")) }
        }
        // the host-test lane: every module's check, pitest and pitCheck join it (HostTestPlugin, PitestPlugin)
        p.tasks.register("hostTests") {
            group = "verification"
            description = "check, PIT and the PIT survivor check of every Gradle module"
        }

        val version = prop("version")
        // release: sign, verify, stage a draft; publishing stays behind approval (tools/release/README.md)
        val kit = prop("kit")
        val stage = listOf("python3", "-B", "tools/gradle/stage_release.py", "--model", "{model}", "--version", version, "--kit", kit)
        task(p, "stageRelease", "verify one model's release kit and stage it: -Pmodel= -Pversion= -Pkit=DIR " +
            "[-Plumen.draft=true: a GitHub draft release]; never publishes",
            stage + if (prop("lumen.draft") == "true") listOf("--draft") else emptyList())
            .configure { this.model.set(model); needs(this, "version", version); needs(this, "kit", kit) }
        val sign = task(p, "signRelease", "sign a release kit with the model's keys (tools/release/sign.sh; only on the signing computer, " +
            "the keys never leave it): -Pmodel= -Pversion= -Pkit=DIR",
            listOf("bash", "tools/release/sign.sh", "{model}", version, kit))
        sign.configure {
            this.model.set(model); needs(this, "version", version); needs(this, "kit", kit)
            doFirst { if (!Host.isMac) throw GradleException("signRelease runs only where the keys are (the release keys never leave it)") }
        }
        task(p, "release", "sign the kit (signing computer), verify it and stage it as a GitHub DRAFT release: -Pmodel= -Pversion= " +
            "-Pkit=DIR; publishing needs approval of the public repository's release environment",
            stage + "--draft").configure {
            this.model.set(model); needs(this, "version", version); needs(this, "kit", kit)
            dependsOn(sign)
        }
    }

    companion object {
        const val GROUP = "lumen"
        const val RELEASE = "release"

        /** The commands of the build in image-plan, so that nobody has to know where they are. */
        private val ofImages = linkedMapOf(
            "apps" to "Build all apps that go into the images. They are not signed.",
            "app" to "Build one app: -Papp=<its name>.",
            "storeApps" to "Build the apps of the Store that no image has. LumenAirPlay among them needs the NDK and the submodules.",
            "image" to "Build the image of one model: -Pmodel=<code> [-Pstock=v1.3.38, without it the newest one]. It is not signed.",
            "images" to "Build the images of several models: -Pmodels=<code>,<code>, -Pfamily=, -Pbrand= or -Pall.",
        )

        private val releaseTasks = setOf("stageRelease", "signRelease", "release")

        fun task(p: Project, name: String, what: String, cmd: List<String>): TaskProvider<LumenTask> =
            p.tasks.register(name, LumenTask::class.java) {
                if (name in releaseTasks) group = RELEASE
                description = what
                gsi.set(p.rootDir)
                command.set(cmd)
            }

        private fun guard(p: Project, guards: MutableList<TaskProvider<LumenTask>>, name: String, script: String, vararg args: String) {
            val cmd = (if (script.endsWith(".sh")) listOf("bash", script) else listOf("python3", "-B", script)) + args
            val t = task(p, name, "guard: " + (listOf(script) + args).joinToString(" "), cmd)
            t.configure { group = "verification" }
            guards += t
        }

        private fun needs(t: Task, key: String, value: String) {
            t.doFirst { if (value.isBlank()) throw GradleException("$name needs -P$key=") }
        }

    }
}
