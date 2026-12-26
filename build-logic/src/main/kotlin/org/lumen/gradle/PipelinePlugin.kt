// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.BasePlugin
import org.gradle.api.tasks.TaskProvider

/**
 * `lumen.pipeline`: the tasks of the root build. `./gradlew tasks --group lumen` shows the few commands that a developer needs.
 * Beside them there are the tree guards and the host tests. The steps of a release are the tasks of [ReleasePlugin].
 */
class PipelinePlugin : Plugin<Project> {
    override fun apply(p: Project) {
        if (p != p.rootProject) throw GradleException("lumen.pipeline belongs to the root project")
        p.pluginManager.apply(BasePlugin::class.java)
        val gsi = p.rootDir
        val pr = p.providers
        val out = pr.gradleProperty("lumen.out").getOrElse(File(gsi, "build/gradle").path)

        task(p, "models", "the model codes and the names users see (tools/devices/devices.py names)",
            listOf("python3", "-B", "tools/devices/devices.py", "names")).configure { group = "help" }

        // the tree guards: every check that reads the tree, not classes, and runs without private inputs
        val guards = mutableListOf<TaskProvider<LumenTask>>()
        guard(p, guards, "guardTheme", "tools/theme/check_theme.py")
        guard(p, guards, "guardRegistry", "tools/devices/devices.py", "validate")
        // no script deletes below a temporary folder that it never checked
        guard(p, guards, "guardTmpGlobs", "tools/gradle/tmp_glob_check.py")
        // no committed file that a program makes of a table is behind its table
        val files = generated.map { (name, command) -> task(p, "guardGenerated$name", "compare: ${command.joinToString(" ")}", listOf("python3", "-B") + command) }
        // some of them ask for the recipes and the menus of the apps
        for (one in files) one.configure {
            environment.put(AppsProgram.VARIABLE, AppsProgram.classPath(p))
            dependsOn(AppsProgram.tasks(p))
        }
        p.tasks.register("guardGenerated") {
            group = "verification"
            description = "Every committed file that a program makes is what the program makes now: the theme, the icons, the remotes, the codes of the vendor HALs, the keyboard layouts and the HDMI-CEC settings."
            dependsOn(files)
        }
        val allGuards = p.tasks.register("guards") {
            group = "verification"
            description = "What has to hold for the tree and needs no build: registry, tables and rules of the models, generated files, theme, texts and the names of files, the table of the suites, " +
                "network addresses, camera and microphone permissions, windows over a video. Part of check."
            guards.forEach { dependsOn(it) }
            dependsOn("guardGenerated")
            // every network address of Lumen code a row of the published list docs/privacy/endpoints.tsv (kt
            // net-endpoints check: purpose, payload, switch; Lumen's servers exactly what No contact cuts)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardNetEndpoints")
            // no Lumen app asks for a camera or a microphone without a reviewed row (kt sensor-perms check,
            // tools/privacy/sensor_permissions.tsv)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardSensorPermissions")
            // no window of Lumen may pull a video off its own plane (kt video-plane check)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardVideoPlane")
            // every text that people read is there in every language, once, and written like the others, and every file that a document or a program names is there (kt texts check)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardTexts")
            // the tables about every model are those that the files model.toml give
            if (p.findProject(":image-plan") != null) dependsOn(":image-plan:modelTables")
            // a plan forgets nothing, and a menu shows what the stock of the model has (ModelRules.kt)
            if (p.findProject(":image-plan") != null) dependsOn(":image-plan:modelRules")
        }
        AppReports.register(p, File(out))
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
        // every module's check joins it (HostTestPlugin, KotlinCliPlugin)
        p.tasks.register("moduleTests") {
            group = "verification"
            description = "check of every Gradle module: its JUnit and Robolectric tests"
        }
        p.tasks.register("mutants") {
            group = "verification"
            description = "PIT and its survivor check of every module that has them. -Pshard=1/2: the first of two halves"
            dependsOn(p.providers.gradleProperty("shard").orElse("1/1").map { shard ->
                val (part, of) = requireNotNull(Regex("([1-9])/([1-9])").matchEntire(shard)) { "-Pshard is <part>/<number of parts>, not $shard" }.destructured.let { (a, b) -> a.toInt() to b.toInt() }
                require(part <= of) { "-Pshard=$shard: there are only $of parts" }
                p.subprojects.filter { "pitCheck" in it.tasks.names }.sortedBy { it.path }.filterIndexed { place, _ -> place % of == part - 1 }.map { it.tasks.named("pitCheck") }
            })
        }
        p.tasks.register("hostTests") {
            group = "verification"
            description = "moduleTests and mutants"
            dependsOn("moduleTests", "mutants")
        }
    }

    companion object {
        const val GROUP = "lumen"

        /** The commands of the build in image-plan, so that nobody has to know where they are. */
        private val ofImages = linkedMapOf(
            "apps" to "Build all apps that go into the images. They are not signed.",
            "app" to "Build one app: -Papp=<its name>.",
            "storeApps" to "Build the apps of the Store that no image has: LumenAirPlay, which needs the NDK and the submodules.",
            "image" to "Build the image of one model: -Pmodel=<code>. A model has one image for all of its stock versions. It is not signed.",
            "images" to "Build the images of several models: -Pmodels=<code>,<code>, -Pfamily=, -Pbrand= or -Pall.",
        )

        /** The programs that make files which are committed, with the word that only compares. Each one says how it writes them. The tables about the models are a task of image-plan. */
        private val generated = linkedMapOf(
            "Theme" to listOf("tools/theme/gen_theme.py", "--check"),
            "Icons" to listOf("tools/icons/gen_icons.py", "check", "--offline"),
            "ReportIcons" to listOf("apps/core/lumen-report/tools/report_icons.py", "check"),
            "MenuIcons" to listOf("apps/core/lumen-menu/tools/qpd_icons.py", "--check"),
            "GameIcons" to listOf("apps/core/lumen-gamemenu/tools/gm_icons.py", "--check"),
            "HomeIcons" to listOf("apps/home/tools/gen_icons.py", "--check"),
            "Brand" to listOf("tools/brand/gen_drawables.py", "--check"),
            "Remotes" to listOf("tools/remotes/gen_catalog.py", "--check"),
            "HalCodes" to listOf("vendors/xgimi/tools/hal/gen_codes.py", "--check"),
            "Keyboard" to listOf("apps/keyboard/tools/gen_layouts.py", "check"),
            "Cec" to listOf("tools/devices/cec_defaults.py", "check"),
        )

        fun task(p: Project, name: String, what: String, cmd: List<String>): TaskProvider<LumenTask> =
            p.tasks.register(name, LumenTask::class.java) {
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
    }
}
