// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.lumen.gradle.base.BasePatchesTask
import org.lumen.gradle.base.BasePlanTask
import org.lumen.gradle.base.BaseSourcesTask
import org.lumen.gradle.base.BaseTask
import org.lumen.gradle.base.BuildBaseTask
import org.lumen.gradle.base.FrameworkHeadersTask
import org.lumen.gradle.base.OtaToolsTask
import org.lumen.gradle.inputs.AirPlaySource
import org.lumen.gradle.inputs.SpeechLibrary
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.DoctorTask
import org.lumen.gradle.inputs.FetchInputsTask
import org.lumen.gradle.inputs.InputLock
import org.lumen.gradle.inputs.InputStore
import org.lumen.gradle.inputs.InputsTask
import org.lumen.gradle.inputs.OthersSources
import org.lumen.gradle.inputs.SdkTask
import org.lumen.gradle.inputs.StoreTask

/**
 * `lumen.inputs` (the root build): everything that the build needs from outside of the repository, and a look at the
 * computer (docs/ENVIRONMENT.md, docs/BASE.md).
 *
 *   ./gradlew doctor                                 what this computer lacks and how to get it
 *   ./gradlew inputs                                 the files of inputs.lock: there, missing or wrong
 *   ./gradlew fetchInputs [-PlumenInputs=DIR] [-Pinputs=NAME,NAME]   brings them into the store
 *   ./gradlew sdk -PacceptAndroidSdkLicence=... [-PwithNdk=true]   the parts of the Android SDK, from Google
 *   ./gradlew modelFiles                             what an image takes of its model.toml: its capabilities and otacerts.zip
 *   ./gradlew basePlan | baseSources | buildBase -Pbase=arm64   a base of your own from the Android sources
 *   ./gradlew otaTools -PbaseOut=DIR                 the programs for update packages out of such a build, and their row in inputs.lock
 */
class InputsPlugin : Plugin<Project> {
    override fun apply(p: Project) {
        if (p != p.rootProject) throw GradleException("lumen.inputs belongs to the root project")
        val root = p.rootDir
        val given = p.providers
        fun directory(name: String) = given.gradleProperty(name).filter { it.isNotBlank() }.map { root.resolve(it) }
        val kept = InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home"))
        val out = p.outputs()
        val sdkPlace = AndroidSdk.place(given.gradleProperty("androidSdk").orNull, System::getenv, kept)

        p.tasks.withType(StoreTask::class.java).configureEach {
            group = PipelinePlugin.GROUP
            this.root.set(root)
            cache.set(kept)
            offer.set(directory("lumenInputs"))
            offline.set(p.gradle.startParameter.isOffline)
        }
        p.tasks.withType(FetchInputsTask::class.java).configureEach { ready.set(File(out, "inputs/$name.tsv")) }
        p.tasks.register("fetchInputs", FetchInputsTask::class.java) {
            description = "bring the files of inputs.lock into the store, all or -Pinputs=<name>,<name>: from the network, or from -PlumenInputs=<directory>"
            names.set(given.gradleProperty("inputs").map { text -> text.split(',').filter { it.isNotBlank() } }.orElse(emptyList()))
        }
        p.tasks.register("inputs", InputsTask::class.java) { description = "the files of inputs.lock on this computer: there, missing or wrong" }
        p.tasks.register("sdk", SdkTask::class.java) {
            description = "the parts of the Android SDK in android-sdk.lock, from Google, after you have accepted its licence with -P${AndroidSdk.PROPERTY}"
            sdk.set(sdkPlace)
            accepted.set(given.gradleProperty(AndroidSdk.PROPERTY))
            withNdk.set(given.gradleProperty("withNdk").map { it == "true" }.orElse(false))
        }
        val lock = given.fileContents(p.layout.projectDirectory.file(InputLock.FILE)).asText.map { InputLock.parse(it) }
        fun others(task: String, folder: String, name: String, wanted: List<String>, what: String) = p.tasks.register(task, OthersSources::class.java) {
            description = "unpack what $what: $folder, the input $name of inputs.lock"
            input.set(name)
            sha256.set(lock.map { it.select(listOf(name)).single().used.sha256 })
            parts.set(wanted)
            this.root.set(root)
            cache.set(kept)
            offer.set(directory("lumenInputs"))
            offline.set(p.gradle.startParameter.isOffline)
            destination.set(File(out, "others/$folder"))
        }
        for (source in AirPlaySource.entries) others(source.task, source.folder, source.input, source.parts.toList(), "LumenAirPlay is compiled of")
        others(SpeechLibrary.TASK, SpeechLibrary.FOLDER, SpeechLibrary.INPUT, SpeechLibrary.PARTS, "LumenSpeech takes as it is")
        p.tasks.register("doctor", DoctorTask::class.java) {
            description = "what this computer lacks for the build, and how to get it. With -Prelease=true also what only a release refuses"
            sdk.set(sdkPlace)
            imageNdk.set(directory("imageNdk"))
            ndk.set(directory("androidNdk"))
            release.set(given.gradleProperty("release").map { it == "true" }.orElse(false))
        }

        p.tasks.withType(BaseTask::class.java).configureEach {
            group = BASE_GROUP
            this.root.set(root)
            cache.set(kept)
            base.set(given.gradleProperty("base"))
            targets.set(given.gradleProperty("baseTargets"))
            sources.set(directory("baseSources").orElse(File(kept, "base/sources")))
            this.out.set(directory("baseOut"))
            jobs.set(given.gradleProperty("baseJobs"))
            memory.set(given.gradleProperty("baseMemory"))
            nice.set(given.gradleProperty("baseNice"))
            ccache.set(given.gradleProperty("baseCcache"))
            ccacheProgram.set(given.gradleProperty("baseCcacheProgram"))
            floorMb.set(given.gradleProperty("baseFloorMb").map { it.toLong() }.orElse(6144L))
        }
        p.tasks.register("basePlan", BasePlanTask::class.java) { description = "what buildBase would do for -Pbase=<name>: product, variables, targets, patches, container" }
        p.tasks.register("baseSources", BaseSourcesTask::class.java) { description = "get the pinned Android sources into -PbaseSources=<directory>, about 200 GB" }
        p.tasks.register("basePatches", BasePatchesTask::class.java) { description = "lay the patches of -Pbase=<name> over the sources in -PbaseSources, without a build" }
        p.tasks.register("buildBase", BuildBaseTask::class.java) { description = "build -Pbase=<name> from the sources in -PbaseSources in a container, hours. The result is in -PbaseOut" }
        p.tasks.register("frameworkHeaders", FrameworkHeadersTask::class.java) {
            group = BASE_GROUP
            description = "copy the API of the system for the compiler out of the finished Android build in -PbaseOut"
            this.root.set(root)
            build.set(directory("baseOut"))
            this.out.set(File(out, "framework-headers"))
        }
        p.tasks.register("otaTools", OtaToolsTask::class.java) {
            group = BASE_GROUP
            description = "pack the programs that make and read an update package out of the finished Android build in -PbaseOut, and print their row for inputs.lock"
            build.set(directory("baseOut"))
            this.out.set(File(out, "ota-tools"))
        }
    }

    private companion object {
        const val BASE_GROUP = "lumen base"
    }
}
