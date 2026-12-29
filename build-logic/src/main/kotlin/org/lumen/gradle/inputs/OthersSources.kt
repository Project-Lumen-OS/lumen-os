// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RelativePath
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/**
 * One project of others that LumenAirPlay is compiled of: [folder] is its place below THIRD_PARTY of `apps/airplay/jni/build_native.sh`, [input] its archive in
 * `inputs.lock`, and [parts] what is taken out of it.
 */
enum class AirPlaySource(val folder: String, val input: String, vararg val parts: String) {
    UX_PLAY("UxPlay", "airplay-uxplay", "lib"),
    LIBPLIST("libplist", "airplay-libplist", "include", "libcnary", "src"),
    BORINGSSL("boringssl", "airplay-boringssl", "crypto", "gen", "include", "third_party/fiat"),
    ALAC("alac", "airplay-alac", "codec");

    /** The task that unpacks it. */
    val task: String get() = "airPlaySource-$folder"
}

/**
 * What the makers of sherpa-onnx have compiled for LumenSpeech: a library for each processor of our projectors, out of the archive of their release. The archive has others too.
 */
object SpeechLibrary {
    const val INPUT = "speech-sherpa-onnx"
    const val FOLDER = "sherpa-onnx"
    const val TASK = "speechLibrary"
    val PARTS = listOf("arm64-v8a", "armeabi-v7a")
}

/**
 * The files of another project out of its archive in `inputs.lock`. Its SHA-256 and the names of the [parts] decide the result, so a build that finds them in the
 * build cache downloads nothing.
 */
@CacheableTask
abstract class OthersSources : DefaultTask() {
    @get:Inject protected abstract val archives: ArchiveOperations
    @get:Inject protected abstract val files: FileSystemOperations

    /** The name in `inputs.lock`, and the SHA-256 that stands there. */
    @get:Internal abstract val input: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val parts: ListProperty<String>

    /** Where the store of the build is, and how it may be filled, as for [StoreTask]. */
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val cache: Property<File>
    @get:Internal abstract val offer: Property<File>
    @get:Internal abstract val offline: Property<Boolean>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun unpack() {
        val file = InputLock.read(File(root.get(), InputLock.FILE)).select(listOf(input.get())).single()
        val store = InputStore(File(cache.get(), "inputs"), offer.orNull, offline.get()) { logger.lifecycle(it) }
        store.fetch(listOf(file))
        files.sync {
            // The one directory at the top has the name of the version.
            val packed = store.place(file)
            from(archives.tarTree(if (file.file.endsWith(".bz2")) archives.bzip2(packed) else archives.gzip(packed))) {
                include(parts.get().map { "*/$it/**" })
                exclude("**/test/**", "**/*.txt") // what the projects are tested with is more than all their sources, and nothing here compiles it
                eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
                includeEmptyDirs = false
            }
            into(destination)
        }
        val lacks = parts.get().filter { !destination.get().dir(it).asFile.isDirectory }
        if (lacks.isNotEmpty()) throw GradleException("${file.file} has no ${lacks.joinToString(", ")}")
    }
}
