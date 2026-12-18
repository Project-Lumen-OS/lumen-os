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
 * `lumen.pipeline` (the root build.gradle.kts): Gradle is the one entry point of the pipeline (docs/repo/PIPELINE.md).
 * Every task of group `lumen` is the way people and CI start a step; behind it today's engine runs unchanged (LumenTask)
 * or its Kotlin port (ApkSetTask, DoctorTask, SdkTask, PublishTask). `./gradlew tasks --group lumen` is the help page.
 *
 *   ./gradlew doctor                                 what this host has and lacks for the build
 *   ./gradlew sdk                                    the Android SDK parts and the framework header jar
 *   ./gradlew models                                 model codes and names (the registry)
 *   ./gradlew updaterTargets                         the updater's Target.java of every target spec (apps/updater)
 *   ./gradlew check                                  host tests of every Gradle module + the tree guards
 *   ./gradlew hostTests                              check, PIT and the PIT survivor check of every module (CI lane)
 *   ./gradlew pitest                                 PIT of every Gradle module
 *   ./gradlew legacySuites [-Psuites="a b"]          tools/arch/suites.sh (the run.sh suites not on Gradle yet)
 *   ./gradlew :apps:LumenHome:assemble [-Pmodel=g0111]   one app folder, test key (with a model: its build of it)
 *   ./gradlew apk -Pmodel=g0111 -Papp=LumenProjector   one app of a model, test key
 *   ./gradlew apks -Pmodel=g0111 [-Plumen.keys=release]  every app of the model (release keys: Mac only)
 *   ./gradlew compileAllRecipes                      every app recipe of every model, throwaway key
 *   ./gradlew imageCheck [-Pmodel=]                  every build descriptor resolves (nothing built)
 *   ./gradlew imagePlan -Pmodel= -Pversion= [-Pvariant=]  the resolved image variant
 *   ./gradlew image -Pmodel= -Pversion= [-Pvariant=] stage and compose on the build host (tools/build/build.py run)
 *   ./gradlew gate [-Pmodel=] / gateRecord           the one release gate (tools/release/gate.py)
 *   ./gradlew gatePins [-Pmodel=] [-Pfull]           its pin half: every pinned APK rebuilds (gate.py pins; Mac)
 *   ./gradlew stageRelease -Pmodel= -Pversion= -Pkit= [-Plumen.draft=true]  verify a release kit, stage it (draft)
 *   ./gradlew release -Pmodel= -Pversion= -Pkit=     sign the kit (Mac), verify it, stage a GitHub DRAFT; never publishes
 *   ./gradlew publishCheck / export                  the public export: checked in a scratch folder / written (Mac)
 *   ./gradlew ciLane -Plane=fast|full -Plumen.ciOut=DIR   one lane of the build host (tools/ci/lane.sh)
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

        p.tasks.register("doctor", DoctorTask::class.java) {
            group = GROUP
            description = "what this host has for the build and what is missing (JDK, Android SDK, header jar, keys)"
            this.gsi.set(gsi)
        }
        p.tasks.register("sdk", SdkTask::class.java) {
            group = GROUP
            description = "the Android SDK parts of the APK step (android-34, build-tools 36.0.0) and the header jar"
            this.gsi.set(gsi)
        }
        task(p, "models", "the model codes and the names users see (tools/devices/devices.py names)",
            listOf("python3", "-B", "tools/devices/devices.py", "names"))

        // the tree guards: every check that reads the tree, not classes, and runs without private inputs
        val guards = mutableListOf<TaskProvider<LumenTask>>()
        guard(p, guards, "guardOneProjector", "tools/arch/one_projector.py", "check")
        guard(p, guards, "guardTheme", "tools/theme/check_theme.py")
        guard(p, guards, "guardRegistry", "tools/devices/devices.py", "validate")
        // no tracked script calls a repository file that a refactor moved or deleted (tools/arch/dead_paths.sh)
        guard(p, guards, "guardDeadPaths", "tools/arch/dead_paths.sh")
        // the Target.java of every updater target spec, by the program the recipes run (apps/updater/README.md)
        val targets = p.tasks.register("updaterTargets", UpdaterTargets::class.java) {
            group = GROUP
            description = "the updater's Target.java of every target spec (apps/updater/README.md), to " +
                "$out/updater-targets; part of guards"
            this.gsi.set(gsi)
            program.set(File(gsi, "apps/updater/tools/UpdaterTarget.java"))
            data.from(p.fileTree(gsi) {
                include("apps/updater/target.spec", "devices/*/apps/updater/target.spec", "devices/*/model.toml")
            })
            outputDir.set(File(out, "updater-targets"))
            onlyIf("the tree has the updater (an export without it skips)") {
                File(gsi, "apps/updater/tools/UpdaterTarget.java").isFile
            }
        }
        val allGuards = p.tasks.register("guards") {
            group = GROUP
            description = "the tree guards (one projector, theme, registry, the CI's suite picking, dead paths, updater " +
                "targets, model names, network addresses, camera and microphone permissions); " +
                "part of check"
            guards.forEach { dependsOn(it) }
            dependsOn(targets)
            // the CI's suite picking against suites.sh and the tree: kt pick-suites --check (tools/kt/build.gradle.kts)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardCiSelf")
            // every model's base a build of this tree (kt base-origin check, docs/architecture/BASE_FROM_SOURCE.md)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardBaseOrigin")
            // no model name in a name of a shared thing, the rest only in the shrink-only ledger (kt rename guard,
            // tools/rename/README.md "The guard")
            if (p.findProject(":kt") != null) dependsOn(":kt:guardModelNames")
            // every network address of Lumen code a row of the published list docs/privacy/endpoints.tsv (kt
            // net-endpoints check: purpose, payload, switch; Lumen's servers exactly what No contact cuts)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardNetEndpoints")
            // no Lumen app asks for a camera or a microphone without a reviewed row (kt sensor-perms check,
            // tools/privacy/sensor_permissions.tsv)
            if (p.findProject(":kt") != null) dependsOn(":kt:guardSensorPermissions")
        }
        p.tasks.named("check").configure { dependsOn(allGuards) }
        // the host-test lane: every module's check, pitest and pitCheck join it (HostTestPlugin, PitestPlugin)
        p.tasks.register("hostTests") {
            group = GROUP
            description = "check, PIT and the PIT survivor check of every Gradle module (the host-test lane of CI)"
        }

        val suites = task(p, "legacySuites",
            "tools/arch/suites.sh: the run.sh suites (-Psuites=\"a b\" for some, -Plumen.out for the logs)",
            listOf("bash", "tools/arch/suites.sh", "$out/suites"))
        suites.configure {
            if (prop("suites").isNotEmpty()) environment.put("SUITES_ONLY", prop("suites"))
            if (prop("mutShards").isNotEmpty()) environment.put("MUT_SHARDS", prop("mutShards"))
        }
        task(p, "compileAllRecipes", "every app recipe of every model built with a throwaway key (build host)",
            listOf("bash", "tools/devices/compile_recipes.sh", gsi.path, "$out/recipes"))

        // APKs: the test key by default; a model's own keys only with -Plumen.keys=release, read on the Mac
        val release = prop("lumen.keys") == "release"
        val apksOut = prop("lumen.apksOut")
        p.tasks.register("apk", ApkSetTask::class.java) {
            group = GROUP
            description = "one app of a model: -Pmodel=<code> -Papp=<APK name> [-Plumen.keys=release]"
            apkSet(p, this)
            apps.set(PipelinePlugin.words(prop("app")))
            val k = "{code}" + if (release) "-release" else ""
            this.out.set(apksOut.ifEmpty { "$out/apk/$k" })
            report.set("$out/reports/apk/$k")
            doFirst { if (apps.get().isEmpty()) throw GradleException("apk needs -Papp=<APK name>") }
        }
        p.tasks.register("apks", ApkSetTask::class.java) {
            group = GROUP
            description = "every app of a model: test key (the image's apps), or -Plumen.keys=release (the apps the " +
                "model signs with its platform key, Mac only); -Plumen.apksOut=DIR, -Plumen.jobs=N"
            apkSet(p, this)
            all.set(true)
            val k = "{code}" + if (release) "-release" else ""
            this.out.set(apksOut.ifEmpty { "$out/apks/$k" })
            report.set("$out/reports/apks/$k")
        }

        // images: the one image engine (tools/build), unchanged
        val version = prop("version")
        val variant = words(prop("variant"))
        task(p, "imageCheck", "every build descriptor and variant plan resolves, nothing built (build.py check)",
            if (model.isPresent) listOf("python3", "-B", "tools/build/build.py", "check", "{model}")
            else listOf("python3", "-B", "tools/build/build.py", "check")).configure { this.model.set(model) }
        task(p, "imagePlan", "the resolved image variant: -Pmodel= -Pversion= [-Pvariant=\"--opt ...\"] (build.py plan)",
            listOf("python3", "-B", "tools/build/build.py", "plan", "{model}", version) + variant)
            .configure { this.model.set(model); needs(this, "version", version) }
        task(p, "imageFiles", "every input the model's image stages (build.py files)",
            listOf("python3", "-B", "tools/build/build.py", "files", "{model}")).configure { this.model.set(model) }
        task(p, "image", "stage the inputs on the model's build host and compose each variant there: -Pmodel= -Pversion= " +
            "[-Pvariant=NAME] (build.py run; the signed inputs come from the Mac)",
            listOf("python3", "-B", "tools/build/build.py", "run", "{model}", version) + variant)
            .configure { this.model.set(model); needs(this, "version", version) }

        // the one release gate
        val gm = if (model.isPresent) listOf("--model", "{model}") else emptyList()
        task(p, "gate", "the release gate of every model, or of -Pmodel= (tools/release/gate.py check)",
            listOf("python3", "-B", "tools/release/gate.py", "check") + gm).configure { this.model.set(model) }
        task(p, "gateRecord", "record the gate (tools/release/gate.py record): only in a merge round",
            listOf("python3", "-B", "tools/release/gate.py", "record") + gm).configure { this.model.set(model) }
        // the pin half of the one gate: every model with prebuilt APKs (devices/_baseline/gate/pins.tsv) rebuilds each
        // pin byte for byte from its commit (gate.py pins: the pin folder, record and input spec of pins.tsv)
        val full = p.providers.gradleProperty("full").map { it != "false" }.getOrElse(false)
        task(p, "gatePins", "rebuild every pinned APK of each model with pins, or of -Pmodel= [-Pfull]: only the pins " +
            "whose inputs changed, every pin with -Pfull (tools/release/gate.py pins; Mac)",
            listOf("python3", "-B", "tools/release/gate.py", "pins") + gm + (if (full) listOf("--full") else emptyList()))
            .configure { this.model.set(model) }

        // release: sign on the Mac, verify, stage a draft; publishing stays behind approval (PIPELINE.md)
        val kit = prop("kit")
        val stage = listOf("python3", "-B", "tools/gradle/stage_release.py", "--model", "{model}", "--version", version, "--kit", kit)
        task(p, "stageRelease", "verify one model's release kit and stage it: -Pmodel= -Pversion= -Pkit=DIR " +
            "[-Plumen.draft=true: a GitHub draft release]; never publishes",
            stage + if (prop("lumen.draft") == "true") listOf("--draft") else emptyList())
            .configure { this.model.set(model); needs(this, "version", version); needs(this, "kit", kit) }
        val sign = task(p, "signRelease", "sign a release kit with the model's keys (tools/release/sign.sh; Mac only, " +
            "the keys never leave it): -Pmodel= -Pversion= -Pkit=DIR",
            listOf("bash", "tools/release/sign.sh", "{model}", version, kit))
        sign.configure {
            this.model.set(model); needs(this, "version", version); needs(this, "kit", kit)
            doFirst { if (!Host.isMac) throw GradleException("signRelease runs on the Mac only (the release keys never leave it)") }
        }
        task(p, "release", "sign the kit (Mac), verify it and stage it as a GitHub DRAFT release: -Pmodel= -Pversion= " +
            "-Pkit=DIR; publishing needs approval of the public repository's release environment",
            stage + "--draft").configure {
            this.model.set(model); needs(this, "version", version); needs(this, "kit", kit)
            dependsOn(sign)
        }

        // the public export
        p.tasks.register("publishCheck", PublishTask::class.java) {
            group = GROUP
            description = "the public export of HEAD in a scratch folder, checked by release/ota/check_publish.py"
            this.gsi.set(gsi)
        }
        p.tasks.register("export", PublishTask::class.java) {
            group = GROUP
            description = "write the public export into the public working copy (-Pexport.dir, default ~/lumen-os) " +
                "and check it; Mac only, committing and pushing stay with the owner"
            this.gsi.set(gsi)
            target.set(prop("export.dir").ifEmpty { "~/lumen-os" })
        }

        // CI: one lane of the build host (the self-hosted runners; docs/repo/CI.md)
        val lane = prop("lane")
        task(p, "ciLane", "one CI lane on the build host: -Plane=fast|full -Plumen.ciOut=DIR (tools/ci/lane.sh)",
            listOf("bash", "tools/ci/lane.sh", lane, prop("lumen.ciOut"))).configure {
            needs(this, "lane", lane); needs(this, "lumen.ciOut", prop("lumen.ciOut"))
        }

        // the app projects (:apps:<Folder>, the developer apps :support:<Folder> and the Store modules :modules:<id>,
        // settings.gradle.kts) get lumen.app
        p.subprojects {
            if (path.startsWith(":apps:") || path.startsWith(":support:") || path.startsWith(":modules:")) {
                pluginManager.apply(AppPlugin::class.java)
            }
        }
    }

    companion object {
        const val GROUP = "lumen"

        fun task(p: Project, name: String, what: String, cmd: List<String>): TaskProvider<LumenTask> =
            p.tasks.register(name, LumenTask::class.java) {
                group = GROUP
                description = what
                gsi.set(p.rootDir)
                command.set(cmd)
            }

        /** The settings every APK task shares: the tree, -Pmodel, the keys, missing inputs, parallel jobs. */
        fun apkSet(p: Project, t: ApkSetTask) {
            val pr = p.providers
            t.gsi.set(p.rootDir)
            t.model.set(pr.gradleProperty("model"))
            t.keys.set(pr.gradleProperty("lumen.keys").orElse("test"))
            t.keysDir.set(pr.gradleProperty("lumen.keysDir"))
            t.skipMissingInputs.set(pr.gradleProperty("lumen.skipMissingInputs").map { it == "true" }.orElse(false))
            t.jobs.set(pr.gradleProperty("lumen.jobs").map { it.toInt() }.orElse(1))
            t.tmdbKeyFile.set(pr.gradleProperty("lumen.tmdbKeyFile"))
            t.noTmdbKey.set(pr.gradleProperty("lumen.noTmdbKey").map { it == "true" }.orElse(false))
        }

        private fun guard(p: Project, guards: MutableList<TaskProvider<LumenTask>>, name: String, script: String, vararg args: String) {
            if (!File(p.rootDir, script).isFile) return   // a tree without it (an export) skips the guard
            val cmd = (if (script.endsWith(".sh")) listOf("bash", script) else listOf("python3", "-B", script)) + args
            val t = task(p, name, "guard: " + (listOf(script) + args).joinToString(" "), cmd)
            t.configure { group = "verification" }
            guards += t
        }

        private fun needs(t: Task, key: String, value: String) {
            t.doFirst { if (value.isBlank()) throw GradleException("$name needs -P$key=") }
        }

        fun words(s: String): List<String> = if (s.isBlank()) emptyList() else s.trim().split(Regex("\\s+"))
    }
}

/**
 * `lumen.app`: one project per app folder, `:apps:<Folder>` = apps/<Folder> and the developer apps `:support:<Folder>` =
 * support/apps/<Folder> (settings.gradle.kts). `assemble` (task
 * buildApk, ApkSetTask) builds it with the public test key: without `-Pmodel` the folder's own manifest, with one every
 * app of that model whose source is this folder (its recipe applied, as the image builds it). A folder that builds only
 * through a model's recipe (LumenProjector) needs -Pmodel; a folder with a stand-alone app.layers is
 * assembled from it (the apps/core modules it names). `-Plumen.skipMissingInputs=true`: an app whose untracked input
 * this host lacks is listed SKIP. Outputs: build/gradle/apps/<Folder>[/<code>]/<APK>.apk.
 */
class AppPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        p.pluginManager.apply(BasePlugin::class.java)
        val gsi = p.rootDir
        // the folder relative to the source tree (apps/home, support/apps/LumenInfo); the task takes an app of apps/ by its
        // name below apps/, a developer app by its whole path
        val rel = gsi.toPath().relativize(p.projectDir.toPath()).toString().replace(File.separatorChar, '/')
        val folder = rel.replaceFirst(Regex("^apps/"), "")
        val out = p.providers.gradleProperty("lumen.out").getOrElse(File(gsi, "build/gradle").path)
        p.layout.buildDirectory.set(File(out, "apps-gradle/$folder"))
        val model = p.providers.gradleProperty("model")
        val own = File(p.projectDir, "AndroidManifest.xml").isFile
        val apk = p.tasks.register("buildApk", ApkSetTask::class.java) {
            group = "build"
            description = if (own) "$rel with the test key (-Pmodel=<code>: that model's build of it)"
            else "the build of $rel of -Pmodel=<code> (its recipe), test key"
            PipelinePlugin.apkSet(p, this)
            keys.set("test")   // a folder's build is the compile check: never a model's release key
            this.folder.set(folder)
            this.out.set(if (model.isPresent) "$out/apps/$folder/{code}" else "$out/apps/$folder")
            report.set(if (model.isPresent) "$out/reports/apps/$folder/{code}" else "$out/reports/apps/$folder")
            // a folder without its own manifest has nothing to build without a model's recipe
            val runs = own || model.isPresent
            onlyIf("$rel builds only through a model's recipe: give -Pmodel=<code>") { runs }
        }
        p.tasks.named("assemble").configure { dependsOn(apk) }
    }
}
