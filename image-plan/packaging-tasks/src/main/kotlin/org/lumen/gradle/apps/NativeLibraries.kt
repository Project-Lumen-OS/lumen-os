// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

/**
 * The code of an app for the processors of the projectors, by its own program `build_native.sh`, which is a part of its source: whoever has the sources of others and the
 * NDK can start it without this build. The sources come out of `inputs.lock`, and where the NDK of `android-sdk.lock` is missing, this task brings it, but only if
 * it has something to compile. Leaves `<abi>/<name>.so`.
 */
@CacheableTask
abstract class NativeLibraries : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations
    @get:Input abstract val app: Property<String>

    /** The directory with build_native.sh, its patches and our own sources. */
    @get:Internal abstract val jni: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    val sources: Provider<FileTree> get() = jni.map { it.asFileTree }

    /** The directories with the sources of others. They lie beside each other, under the names that build_native.sh knows. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val others: ConfigurableFileCollection

    /** The version of android-sdk.lock. The archive of the NDK is checked when it is unpacked, so its version stands for all of it here. */
    @get:Input abstract val revision: Property<String>

    /** The checkout, the SDK of this computer, what the build keeps between its runs, -PandroidNdk, -PlumenInputs, --offline and -PacceptAndroidSdkLicence. */
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val sdk: Property<File>
    @get:Internal abstract val cache: Property<File>
    @get:Internal abstract val ndk: Property<File>
    @get:Internal abstract val offer: Property<File>
    @get:Internal abstract val offline: Property<Boolean>
    @get:Internal abstract val licence: Property<String>
    @get:Internal abstract val jobs: Property<Int>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun build() {
        val out = destination.get().asFile.fresh()
        val compiler = compiler()
        val work = temporaryDir.fresh()
        try {
            processes.exec {
                it.commandLine("sh", jni.get().file("build_native.sh").asFile)
                it.environment("ANDROID_NDK", compiler)
                it.environment("THIRD_PARTY", others.files.map { directory -> directory.parentFile }.distinct().single())
                it.environment("OUT", out)
                it.environment("WORK", work)
                it.environment("JOBS", jobs.get())
            }
            val made = out.sorted()
            val faults = made.mapNotNull { (name, file) -> NativeLibrary.fault(name, file.readBytes())?.let { why -> "$name: $why" } } + NativeLibrary.incomplete(made.map { it.first })
            if (faults.isNotEmpty()) throw GradleException("${app.get()}: ${faults.joinToString("; ")}")
            for ((name, file) in made) logger.lifecycle("NATIVE ${InputStore.sha256(file)} $name")
        } catch (failure: Exception) {
            out.erase()
            throw failure
        } finally {
            work.erase()
        }
    }

    /** The NDK of android-sdk.lock on this computer. */
    private fun compiler(): File {
        val (parts, own) = AndroidSdk(root.get()) to AndroidSdk.own(cache.get())
        val place = AndroidSdk.ndkPlace(parts.ndk.version, ndk.orNull, sdk.get(), cache.get(), System::getenv)
        val found = AndroidSdk.ndkVersion(place)
        if (found == parts.ndk.version) return place.also { parts.ndkLacks(it).let { lacks -> if (lacks.isNotEmpty()) throw GradleException("the NDK in $place is not the one of android-tools.lock: ${lacks.joinToString(", ")}") } }
        if (ndk.isPresent || found != null) throw GradleException("${app.get()} takes the NDK ${parts.ndk.version} of android-sdk.lock, and ${if (found == null) "there is none in $place" else "the one in $place is $found"}")
        val store = InputStore(File(cache.get(), "inputs"), offer.orNull, offline.get()) { logger.lifecycle(it) }
        parts.bring(listOf(parts.ndk), own, licence.orNull, store, "sdk -PwithNdk=true", listOf(sdk.get(), own)) { logger.lifecycle(it) }
        return place
    }
}

/** The questions to a library before Android has to load it. Nothing of it is run. */
internal object NativeLibrary {
    /** Pages of 16 KB. Android loads a library straight out of the package, and on such a processor only from an address like this. */
    const val PAGE = 16384
    private val processors = mapOf("arm64-v8a" to (2 to 183), "armeabi-v7a" to (1 to 40))

    /** A projector with a system of 32 bit takes one library, one with 64 bit the other. So an app has each of its libraries for both. */
    fun incomplete(names: List<String>): List<String> {
        val files = names.map { it.substringAfter('/') }.distinct()
        if (files.isEmpty()) return listOf("there is no library")
        return processors.keys.flatMap { abi -> files.map { "$abi/$it" } }.filter { it !in names }.map { "$it is missing" }
    }

    /** What is wrong with the library [name], `arm64-v8a/libx.so`, by its headers: another processor than its directory says, not to be loaded, or pages that do not fit. */
    fun fault(name: String, bytes: ByteArray): String? {
        val (kind, machine) = processors[name.substringBefore('/')] ?: return "no projector has this processor"
        if (!Regex("[^/]+/lib[A-Za-z0-9_]+[.]so").matches(name)) return "it is no library"
        val data = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        fun half(at: Int) = data.getShort(at).toInt() and 0xffff
        fun word(at: Int) = data.getInt(at).toLong() and 0xffffffffL
        if (bytes.size < 64 || data.getInt(0) != MAGIC || bytes[5].toInt() != 1 || half(16) != SHARED) return "it is no shared library"
        if (bytes[4].toInt() != kind || half(18) != machine) return "it is for another processor"
        val wide = kind == 2
        fun size(at: Int) = if (wide) data.getLong(at) else word(at)
        val start = size(if (wide) 32 else 28)
        val (step, count) = half(if (wide) 54 else 42) to half(if (wide) 56 else 44)
        if (step != (if (wide) 56 else 32) || count == 0 || start !in 0..bytes.size.toLong() - step.toLong() * count) return "its table of segments is broken"
        var code = false
        var dynamic = false
        for (index in 0 until count) {
            val at = start.toInt() + index * step
            val (offset, address, length, align) = (if (wide) listOf(8, 16, 32, 48) else listOf(4, 8, 16, 28)).map { size(at + it) }
            if (offset < 0 || length < 0 || offset > bytes.size - length) return "a segment ends behind the file"
            when (word(at)) {
                INTERPRETER -> return "it is a program"
                DYNAMIC -> dynamic = true
                LOAD -> {
                    if (align < PAGE || align % PAGE != 0L || (address - offset) % PAGE != 0L) return "a segment is not aligned to 16 KB"
                    if (word(at + if (wide) 4 else 24) and 1L == 1L) code = true
                }
            }
        }
        return if (code && dynamic) null else "it has no code or no dynamic table"
    }

    private const val MAGIC = 0x464c457f
    private const val SHARED = 3
    private const val LOAD = 1L
    private const val DYNAMIC = 2L
    private const val INTERPRETER = 3L
}
