// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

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
        val out = p.outputs()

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
            if (p.findProject(":generate") != null) dependsOn(":generate:guardGenerated")
        }
        val allGuards = p.tasks.register("guards") {
            group = "verification"
            description = "What has to hold for the tree and needs no build: registry, tables and rules of the models, generated files, theme, texts and the names of files, the table of the suites, " +
                "network addresses, camera and microphone permissions, windows over a video. Part of check."
            guards.forEach { dependsOn(it) }
            dependsOn("guardGenerated")
            // A copy of a part of the tree for the test of one module has neither of the two projects.
            if (p.findProject(":kt") != null) dependsOn(
                // every network address of Lumen code a row of the published list docs/privacy/endpoints.tsv (kt
                // net-endpoints check: purpose, payload, switch; Lumen's servers exactly what No contact cuts)
                ":kt:guardNetEndpoints",
                // no Lumen app asks for a camera or a microphone without a reviewed row (kt sensor-perms check, tools/privacy/sensor_permissions.tsv)
                ":kt:guardSensorPermissions",
                // no window of Lumen may pull a video off its own plane (kt video-plane check)
                ":kt:guardVideoPlane",
                // every text that people read is there in every language, once, and written like the others, and every file that a document or a program names is there (kt texts check)
                ":kt:guardTexts")
            if (p.findProject(":image-plan") != null) dependsOn(
                // the tables about every model are those that the files model.toml give
                ":image-plan:modelTables",
                // a plan forgets nothing, and a menu shows what the stock of the model has (ModelRules.kt)
                ":image-plan:modelRules")
        }
        AppReports.register(p, out)
        HostSuites.register(p, out)
        allGuards.configure { if (p.tasks.findByName("guardSuites") != null) dependsOn("guardSuites") }
        // `check` and `checkAll` of image-plan have the same names, and Gradle runs a name in every project that has it.
        p.tasks.named("check").configure {
            group = GROUP
            description = "The fast checks: the guards of the tree, the JUnit and Robolectric tests of the modules and the checks of image-plan. No input from outside."
            dependsOn(allGuards)
        }
        p.tasks.register("checkAll") {
            group = GROUP
            description = "Everything that this computer can check: check, mutation tests of the modules, and every script suite. What it lacks is named."
            dependsOn("check", "hostTests")
            if (p.tasks.findByName("hostSuites") != null) dependsOn("hostSuites", "mutantSuites", "simulations")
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

        /** The programs that make files which are committed, with the word that only compares. Each one says how it writes them. The tables about the models are a task of image-plan. */
        private val generated = linkedMapOf(
            "Theme" to listOf("tools/theme/gen_theme.py", "--check"),
            "Icons" to listOf("tools/icons/gen_icons.py", "check", "--offline"),
            "ReportIcons" to listOf("apps/core/lumen-report/tools/report_icons.py", "check"),
            "MenuIcons" to listOf("apps/core/lumen-menu/tools/qpd_icons.py", "--check"),
            "GameIcons" to listOf("apps/core/lumen-gamemenu/tools/gm_icons.py", "--check"),
            "HomeIcons" to listOf("apps/home/tools/gen_icons.py", "--check"),
            "Brand" to listOf("tools/brand/gen_drawables.py", "--check"),
            "HalCodes" to listOf("vendors/xgimi/tools/hal/gen_codes.py", "--check"),
            "Keyboard" to listOf("apps/keyboard/tools/gen_layouts.py", "check"),
            "Cec" to listOf("tools/devices/cec_defaults.py", "check"),
        )

        fun task(p: Project, name: String, what: String, cmd: List<String>): TaskProvider<LumenTask> =
            p.tasks.register(name, LumenTask::class.java) {
                description = what
                root.set(p.rootDir)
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
