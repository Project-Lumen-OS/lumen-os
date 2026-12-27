// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

/** A task that compiles for the processors of the projectors, with one of the two NDKs of `android-sdk.lock`. Where that is missing the task brings it, but only if it has something to compile. */
@DisableCachingByDefault(because = "Each type says for itself what may be reused")
abstract class NdkTask : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations

    /** The name of the NDK, `r29`. The archive in the lock is checked when it is unpacked, so the name stands for all of it here. */
    @get:Input abstract val release: Property<String>

    /** The checkout, the SDK of this computer, what the build keeps between its runs, the NDK that somebody names for this task, -PlumenInputs, --offline and -PacceptAndroidSdkLicence. */
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val sdk: Property<File>
    @get:Internal abstract val cache: Property<File>
    @get:Internal abstract val ndk: Property<File>
    @get:Internal abstract val offer: Property<File>
    @get:Internal abstract val offline: Property<Boolean>
    @get:Internal abstract val licence: Property<String>

    /** The NDK on this computer: the one of the lock and no other. */
    protected fun compiler(): File {
        val (parts, own) = AndroidSdk(root.get()) to AndroidSdk.own(cache.get())
        val wanted = parts.ndk(release.get())
        val place = AndroidSdk.ndkPlace(wanted.version, ndk.orNull, sdk.get(), cache.get(), System::getenv)
        val found = AndroidSdk.ndkVersion(place)
        if (found == wanted.version) {
            val lacks = parts.ndkLacks(wanted, place)
            if (lacks.isNotEmpty()) throw GradleException("BLOCKED: the NDK in $place is not the one of android-tools.lock: ${lacks.joinToString(", ")}")
            return place
        }
        if (ndk.isPresent || found != null) throw GradleException("BLOCKED: $name takes the NDK ${wanted.version} of android-sdk.lock, and ${if (found == null) "there is none in $place" else "the one in $place is $found"}")
        val store = InputStore(File(cache.get(), "inputs"), offer.orNull, offline.get()) { logger.lifecycle(it) }
        parts.bring(listOf(wanted), own, licence.orNull, store, "sdk -PwithNdk=true", listOf(sdk.get(), own)) { logger.lifecycle(it) }
        return place
    }
}
