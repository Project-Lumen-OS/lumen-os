// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

/** One unsigned package out of its sources, with the classes of [code] if the app has any and with [resources]. It is checked here, so none that is wrong lies in the output. */
@CacheableTask
abstract class AppPackage : DefaultTask() {
    @get:Inject protected abstract val workers: WorkerExecutor
    @get:Input abstract val key: Property<String>
    @get:Input abstract val app: Property<String>
    @get:Internal abstract val tree: DirectoryProperty

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    val sources: Provider<FileTree> get() = tree.map { it.asFileTree.matching { files -> files.include(AppTree.resourceFiles + AppTree.codeFiles + AppTree.packageFiles) } }

    /** The output of AppCode. Every app has one, and for an app without Java sources there are no classes in it. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val code: DirectoryProperty

    /** [AppResources.compiled] */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val resources: DirectoryProperty

    /** The output of NativeLibraries or GivenLibrary for an app that has code for the processor. */
    @get:InputDirectory @get:Optional @get:PathSensitive(PathSensitivity.RELATIVE) abstract val libraries: DirectoryProperty
    @get:Internal abstract val sdk: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) val sdkFiles get() = sdk.map { SdkFiles(it.asFile).all.values }

    /** Only for LumenHome: the key of the film database. It is no input, so it is in no key and no record of Gradle, and a package with it is never kept for another build. */
    @get:Internal abstract val tmdbKey: RegularFileProperty
    @get:Input val withTmdbKey: Provider<Boolean> get() = tmdbKey.map { true }.orElse(false)

    @get:OutputFile abstract val apk: RegularFileProperty

    /** One line for apps.tsv, see [AppIndex]. */
    @get:OutputFile abstract val facts: RegularFileProperty

    init {
        outputs.upToDateWhen { task -> !(task as AppPackage).withTmdbKey.get() }
        outputs.doNotCacheIf("it has the key of the film database in it") { task -> (task as AppPackage).withTmdbKey.get() }
    }

    @TaskAction
    fun make() = workers.noIsolation().submit(AppPackageWork::class.java) {
        it.key.set(key)
        it.app.set(app)
        it.tree.set(tree)
        it.code.set(code)
        it.resources.set(resources)
        it.libraries.set(libraries)
        it.sdk.set(sdk)
        it.tmdbKey.set(tmdbKey)
        it.scratch.set(temporaryDir)
        it.apk.set(apk)
        it.facts.set(facts)
    }
}

internal interface AppPackageParameters : WorkParameters {
    val key: Property<String>
    val app: Property<String>
    val tree: DirectoryProperty
    val code: DirectoryProperty
    val resources: DirectoryProperty
    @get:Optional val libraries: DirectoryProperty
    val sdk: DirectoryProperty
    @get:Optional val tmdbKey: RegularFileProperty
    val scratch: DirectoryProperty
    val apk: RegularFileProperty
    val facts: RegularFileProperty
}

internal abstract class AppPackageWork : WorkAction<AppPackageParameters> {
    override fun execute() = parameters.run {
        val name = key.get()
        val sources = AppTree(name, tree.get().asFile)
        val android = SdkFiles(sdk.get().asFile)
        val work = scratch.get().asFile.fresh()
        val programs = Programs(work)
        val out = apk.get().asFile
        Files.deleteIfExists(out.toPath())
        fun demand(faults: List<String>) { if (faults.isNotEmpty()) throw GradleException("$name: ${faults.joinToString("; ")}") }
        try {
            val (classes, compiled) = code.get().asFile to resources.get().asFile
            val shared = compiled.resolve(AppResourcesWork.LIST).listedFiles() + classes.resolve(AppCodeWork.LIST).listedFiles()
            demand(PackageCheck.shared(sources.resources() + sources.code(), shared).map { "$it is not the one of the package whose classes it takes, and `projector` of their models says that they are the same" })
            val dex = classes.resolve("classes.dex").takeIf { it.isFile }
            val own: File? = if (tmdbKey.isPresent) secret(tmdbKey.get().asFile, work) else null
            val linked = work.resolve("linked.apk")
            Resources(android, programs, sources).run {
                link(compiled.resolve(AppResourcesWork.ZIP), linked, assets = listOfNotNull(sources.root.resolve(AppTree.ASSETS).takeIf { sources.assets.isNotEmpty() }, own), library = sources.stub?.let { library(it, work) })
            }
            val native = if (libraries.isPresent) libraries.get().asFile.sorted().associate { (path, file) -> "lib/$path" to file } else emptyMap()
            val packed = work.resolve("packed.apk").apply { writeBytes(ApkArchive(linked.readBytes()).with(native.map { it.key to it.value.readBytes() } + listOfNotNull(dex?.let { "classes.dex" to it.readBytes() }))) }
            val aligned = work.resolve("aligned.apk")
            if (native.isEmpty()) programs.run(android.zipalign, "4", packed, aligned) else programs.run(android.zipalign, "-P", "${NativeLibrary.PAGE / 1024}", "4", packed, aligned)
            demand(PackageCheck.entries(aligned, sources.assets, if (own == null) emptySet() else setOf(PackageCheck.TMDB), dex != null, native))
            val declared = programs.run(android.aapt2, "dump", "xmltree", "--file", AppTree.MANIFEST, aligned)
            val (made, faults) = PackageCheck.manifest(programs.run(android.aapt2, "dump", "badging", aligned), declared, dex != null, native.isNotEmpty())
            demand(faults + made?.let { PackageCheck.version(it, sources.stated) }.orEmpty())
            if (app.get() in Overlays.asked) demand(Overlays.faults(app.get(), programs.run(android.aapt2, "dump", "resources", aligned), declared))
            out.parentFile.mkdirs()
            aligned.copyTo(out)
            checkNotNull(made).let { facts.get().asFile.writeText(listOf(name, app.get(), it.owner, it.code, it.version, out.length(), sha256(out), if (own == null) "-" else PackageCheck.TMDB).joinToString("\t", postfix = "\n")) }
        } catch (failure: IllegalArgumentException) {
            throw GradleException("$name: ${failure.message}", failure)
        } finally {
            // Nothing of the key stays, whatever has happened.
            work.erase()
        }
        Unit
    }

    /** The first word of [file] as an asset of its own. It is never written or said anywhere else. */
    private fun secret(file: File, work: File): File {
        val word = file.takeIf { it.isFile }?.useLines { it.firstOrNull() }?.trim()?.split(' ', '\t')?.first()
        if (word.isNullOrEmpty()) throw GradleException("tmdbKeyFile is no file with a key in its first line")
        val directory = Files.createDirectory(work.toPath().resolve("key"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))).toFile()
        return directory.apply { resolve(PackageCheck.TMDB).writeText(word) }
    }
}
