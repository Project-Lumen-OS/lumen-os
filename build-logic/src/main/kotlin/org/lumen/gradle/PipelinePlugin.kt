// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.BasePlugin

/**
 * `lumen.pipeline`: the tasks of the root build. `./gradlew tasks --group lumen` shows the few commands that a developer needs.
 * Beside them there are the tree guards and the host tests. The steps of a release are tasks of the project release.
 */
class PipelinePlugin : Plugin<Project> {
    override fun apply(p: Project) {
        if (p != p.rootProject) throw GradleException("lumen.pipeline belongs to the root project")
        p.pluginManager.apply(BasePlugin::class.java)
        val out = p.outputs()

        // the tree guards: every check that reads the tree, not classes, and runs without private inputs
        val allGuards = p.tasks.register("guards") {
            group = "verification"
            description = "What has to hold for the tree and needs no build: registry, tables and rules of the models, generated files, theme, texts and the names of files, the notes of the next releases, what may be public and its licences, the places of the scripts, which part of the code may know which, " +
                "network addresses, camera and microphone permissions, windows over a video. Part of check."
            dependsOn(
                // no committed file that a program makes of a table is behind its table
                ":generate:guardGenerated",
                // no screen has a colour, a size or a duration of its own
                ":generate:guardTheme",
                // every change for users is told, in both languages
                ":release:guardNotes",
                // nothing goes out that is not ours to show, and every file has its licence
                ":release:guardSource",
                // a projector takes an add-on by these lists alone
                ":release:guardAddOns",
                // every network address of Lumen code a row of the published list docs/privacy/endpoints.tsv (kt
                // net-endpoints check: purpose, payload, switch; Lumen's servers exactly what No contact cuts)
                ":kt:guardNetEndpoints",
                // no Lumen app asks for a camera or a microphone without a reviewed row (kt sensor-perms check, tools/privacy/sensor_permissions.tsv)
                ":kt:guardSensorPermissions",
                // no window of Lumen may pull a video off its own plane (kt video-plane check)
                ":kt:guardVideoPlane",
                // no shared module knows an app or a maker, no adapter another one (kt architecture check, tools/kt/architecture.toml)
                ":kt:guardArchitecture",
                // no Python, and shell only where it is at home (kt scripts check)
                ":kt:guardScripts",
                // every text that people read is there in every language, once, and written like the others, and every file that a document or a program names is there (kt texts check)
                ":kt:guardTexts",
                // what the models say holds together, and the tables about them are those that their files give
                ":image-plan:modelTables",
                // a plan forgets nothing, and a menu shows what the stock of the model has (ModelRules.kt)
                ":image-plan:modelRules")
        }
        AppReports.register(p, out)
        Computer.register(p)
        // `check` of image-plan has the same name, and Gradle runs a name in every project that has it.
        p.tasks.named("check").configure {
            group = GROUP
            description = "The fast checks: the guards of the tree, the JUnit and Robolectric tests of the modules and the checks of image-plan. No input from outside."
            dependsOn(allGuards)
        }
        p.tasks.register("checkAll") {
            group = GROUP
            description = "Everything that this computer can check: check, mutation tests of the modules, and planted faults of the scripts."
            dependsOn("check", "hostTests", ":shell-testkit:plantedFaults")
        }
        p.tasks.register("storeModules", StoreModules::class.java) {
            group = GROUP
            description = "Build and test the modules of Lumen Store (the repository lumen-modules) with this tree, and look up their rows in its menus, if what they go by has changed. " +
                "-PlumenModules=<checkout> takes a checkout of this computer, -PmodulesBranch=<branch>,<branch> the first of these branches that is there. It needs an Android SDK."
            root.set(p.rootDir)
            place.set(File(out, "lumen-modules"))
            answer.set(File(out, "store-modules.txt"))
            checkout.set(p.providers.gradleProperty("lumenModules"))
            branch.set(p.providers.gradleProperty("modulesBranch"))
        }
        val affected = p.tasks.register("affected", AffectedReport::class.java) {
            group = GROUP
            description = "Which modules and packages the change since the commit -Psince can break. Without it all of them."
            page.set(File(out, "affected.md"))
        }
        fun asked(module: Project) = module.path in Affected.of(p).modules
        // every module's check joins it (HostTestPlugin, KotlinPlugin)
        p.tasks.register("moduleTests") {
            group = "verification"
            description = "check of every Gradle module: its JUnit and Robolectric tests. Those of the images are :image-plan-test:check. -Psince=<commit>: of those that the change since then touches. -Pshard=1/3: the first of three parts"
            dependsOn(affected, Shards.of(p, Shards.TESTS) { module -> if (module in Affected.modules(p) && asked(module)) module.tasks.named("check") else null })
        }
        p.tasks.register("packages") {
            group = "verification"
            description = "Every package of every app, for the images and for the Store, or with -Psince=<commit> none of them if the change since then touches no app"
            dependsOn(affected, p.provider { if (Affected.of(p).apps) listOf("fetchInputs", ":image-plan:apps", ":image-plan:storeApps") else emptyList() })
        }
        p.tasks.register("mutants") {
            group = "verification"
            description = "PIT and its survivor check of every module that has them. -Pshard=1/3: the first of three parts"
            dependsOn(Shards.of(p, Shards.MUTANTS) { module -> if ("pitCheck" in module.tasks.names) module.tasks.named("pitCheck") else null })
        }
        p.tasks.register("hostTests") {
            group = "verification"
            description = "moduleTests and mutants"
            dependsOn("moduleTests", "mutants")
        }
    }

    companion object {
        const val GROUP = "lumen"
    }
}
