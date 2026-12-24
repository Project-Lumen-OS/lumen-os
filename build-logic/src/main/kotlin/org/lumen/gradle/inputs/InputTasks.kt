// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.lumen.gradle.erase

/** What every task here knows: the repository, the store and where the person has put files for it. */
@UntrackedTask(because = "it is about files outside of the repository, which are read again each time")
abstract class StoreTask : DefaultTask() {
    @get:Internal
    abstract val root: Property<File>

    /** The directory for everything that is kept between builds, [InputStore.cache]. */
    @get:Internal
    abstract val cache: Property<File>

    /** -PlumenInputs. */
    @get:Internal
    abstract val offer: Property<File>

    @get:Internal
    abstract val offline: Property<Boolean>

    protected fun lock() = InputLock.read(File(root.get(), InputLock.FILE))
    protected fun store() = InputStore(File(cache.get(), "inputs"), offer.orNull, offline.get()) { logger.lifecycle(it) }
}

/** `fetchInputs`. A task that needs only some of the files registers another one of this type with their [names]. */
abstract class FetchInputsTask : StoreTask() {
    @get:Input
    abstract val names: ListProperty<String>

    /** A table of the names and the complete paths in the store, for the tasks and scripts that read the files. */
    @get:Internal
    abstract val ready: Property<File>

    @TaskAction
    fun fetch() {
        val store = store()
        // Somebody who names nothing gets everything that is given out. What a task or a person names has to come.
        val (files, own) = lock().select(names.get()).partition { names.get().isNotEmpty() || store.reachable(it) }
        ready.get().delete() // whatever comes now, the answer of an earlier build does not outlive it
        store.fetch(files)
        ready.get().apply { parentFile.mkdirs() }.writeText("name\tpath\n" + files.joinToString("") { "${it.name}\t${store.place(it)}\n" })
        logger.lifecycle("Complete in ${store.dir}: ${files.joinToString(", ") { it.name }}. The paths are in ${ready.get()}")
        if (own.isNotEmpty()) logger.lifecycle("Not here, and the project does not give them out: ${own.joinToString(", ") { it.name }}.\nThe packages need none of them. For an image ${InputStore.OWN.substringBefore(". ")}.")
    }
}

/** `inputs`. */
abstract class InputsTask : StoreTask() {
    @TaskAction
    fun show() {
        val (files, store) = lock().files to store()
        val rows = files.map { listOf(store.state(it).name.lowercase(), it.name, if (it.address == null) "not given out" else InputStore.mib(it.packed.size), it.licence, it.purpose) }
        val table = listOf(listOf("state", "name", "download", "licence", "what for")) + rows
        val widths = List(4) { column -> table.maxOf { it[column].length } }
        logger.quiet(table.joinToString("\n") { row -> row.mapIndexed { i, cell -> if (i < 4) cell.padEnd(widths[i]) else cell }.joinToString("  ") })
        logger.quiet("\nIn ${store.dir}. ./gradlew fetchInputs [-Pinputs=<name>,<name>] brings what is missing or wrong.")
    }
}

/** `sdk`. */
abstract class SdkTask : StoreTask() {
    @get:Internal
    abstract val sdk: Property<File>

    /** -PacceptAndroidSdkLicence, the name of the licence that the person has read and accepted. */
    @get:Input
    @get:Optional
    abstract val accepted: Property<String>

    /** -PwithNdk=true. */
    @get:Input
    abstract val withNdk: Property<Boolean>

    @TaskAction
    fun install() {
        val (parts, dir) = AndroidSdk(root.get(), withNdk.get()) to sdk.get()
        if (parts.lacks(dir).isEmpty()) return logger.lifecycle("The Android SDK in $dir has everything.")
        val missing = parts.archives.filter { !File(dir, it.home).exists() }
        val licences = missing.map { it.licence }.distinct()
        if (missing.isNotEmpty() && licences != listOf(accepted.orNull)) {
            throw GradleException("Google gives out the Android SDK only to somebody who has accepted its licence. Read\n  ${AndroidSdk.LICENCE_PAGE}\n" +
                "and if you accept it, start again with\n  ./gradlew sdk ${if (withNdk.get()) "-PwithNdk=true " else ""}-P${AndroidSdk.PROPERTY}=${licences.joinToString(",")}\n" +
                "That downloads ${missing.joinToString(", ") { it.file }} from Google, ${InputStore.mib(missing.sumOf { it.fingerprint.size })}, and unpacks them in $dir.")
        }
        val store = store()
        for (archive in missing) {
            val file = InputFile(archive.file, archive.file, archive.fingerprint, null, archive.licence, archive.address, "Android SDK ${archive.version}")
            store.fetch(listOf(file))
            parts.install(archive, store.place(file), dir)
            store.place(file).delete() // unpacked, and nothing else reads it
            logger.lifecycle("installed   ${File(dir, archive.home)}")
        }
        val lacks = parts.lacks(dir)
        if (lacks.isNotEmpty()) {
            throw GradleException("The Android SDK in $dir has other files than the ones in android-tools.lock: ${lacks.joinToString(", ")}. " +
                "Take these parts away and start again, or name another place with -PandroidSdk=<directory>.")
        }
    }
}

/** `doctor`. */
abstract class DoctorTask : StoreTask() {
    @get:Internal
    abstract val sdk: Property<File>

    /** -PandroidNdk. */
    @get:Internal
    abstract val ndk: Property<File>

    /** -Prelease=true: what a release refuses is missing and no warning. */
    @get:Input
    abstract val release: Property<Boolean>

    @TaskAction
    fun look() {
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File)
        val programs = HostProgram.read(File(root.get(), HostProgram.FILE))
        fun ask(which: (Set<String>) -> Boolean) = programs.filter { which(it.use) }.map { Doctor.program(it, path, ::installed) }
        val parts = AndroidSdk(root.get())
        val memory = (ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).totalMemorySize
        val findings = listOf(Doctor.system(System.getProperty("os.name"), System.getProperty("os.arch")),
            Doctor.jdk(Runtime.version(), File(System.getProperty("java.home"))), Doctor.memory(memory),
            Doctor.disk("an image", root.get(), Doctor.IMAGE_GIB)) +
            ask { (it - APART).isNotEmpty() } + Doctor.sdk(parts, sdk.get()) + Doctor.inputs(lock(), store())
        logger.quiet(findings.joinToString("\n"))
        logger.quiet("\nOnly for LumenAirPlay of the Store, ./gradlew app -Papp=LumenAirPlay (docs/BUILD.md):")
        logger.quiet((Doctor.airPlay(parts, AndroidSdk.ndkPlace(ndk.orNull, System::getenv, File(sdk.get(), parts.ndk.home)), root.get()) + ask { AIRPLAY in it }).joinToString("\n"))
        logger.quiet("\nOnly for the tests that are scripts, ./gradlew hostSuites (docs/TESTING.md):")
        logger.quiet(ask { TESTS in it }.joinToString("\n"))
        logger.quiet("\nOnly for a base of your own from the Android sources (docs/BASE.md):")
        logger.quiet((ask { BASE in it } + Doctor.disk("the Android sources and their build", cache.get(), Doctor.BASE_GIB)).joinToString("\n"))
        val lacks = findings.count { it.health == Health.MISS || release.get() && it.health == Health.WARN }
        if (lacks > 0) throw GradleException("${if (lacks == 1) "One thing is" else "$lacks things are"} missing${if (release.get()) " for a release" else ""}, see above. ./gradlew check needs only the JDK, git and python3.")
        val base = lock().files.all { it.address != null || store().state(it, quick = true) == InputState.THERE }
        logger.quiet(if (base) "\nEverything is there for the packages and the images." else "\nEverything is there for the packages. An image needs a base of your own.")
    }

    /** The version of an Ubuntu package, null on a system without dpkg. */
    private fun installed(name: String): String? = try {
        val process = ProcessBuilder("dpkg-query", "-W", "-f", "\${Version}", name).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = process.inputStream.bufferedReader().readText()
        text.takeIf { process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0 && it.isNotBlank() }
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val BASE = "base"
        const val TESTS = "tests"
        const val AIRPLAY = "airplay"

        /** What the packages and the images do without. */
        val APART = setOf(BASE, TESTS, AIRPLAY)
    }
}

/** `otaCerts`: [out] gets `devices/<model>/image/otacerts.zip`, the place that the tables of the images name. */
abstract class OtaCertsTask : DefaultTask() {
    @get:Internal
    abstract val root: Property<File>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val out: DirectoryProperty

    @TaskAction
    fun write() {
        val target = out.get().asFile
        target.erase()
        for ((model, certificates) in OtaCerts.models(root.get())) {
            File(target, "devices/$model/image/otacerts.zip").apply { parentFile.mkdirs() }.writeBytes(OtaCerts.zip(certificates))
        }
    }
}
