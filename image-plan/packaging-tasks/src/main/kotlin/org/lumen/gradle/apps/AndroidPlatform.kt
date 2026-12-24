// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * What the apps are compiled against, once for all of them: `system`, the java.base of Android as a system image for javac, and `hidden-api.jar`, the
 * classes of [hiddenApi] with the members that android.jar does not show. Everything else comes from android.jar. Whoever took all classes from the header
 * jar would get other code: javac then sees methods of the views that the SDK hides, and adds bridges for them to every app.
 */
@CacheableTask
abstract class AndroidPlatform : DefaultTask() {
    @get:Internal abstract val sdk: DirectoryProperty

    /** The tools are looked at here for all tasks that use them. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    val sdkFiles get() = sdk.map { SdkFiles(it.asFile).all.values }

    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val lock: RegularFileProperty

    /** All classes of the framework without their code, out of the Android build of the base. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val headers: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val hiddenApi: RegularFileProperty
    @get:Input val javaVersion = Runtime.version().toString()
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun make() {
        val files = SdkFiles(sdk.get().asFile).apply { require(lock.get().asFile) }
        val out = destination.get().asFile.fresh()
        val names = hiddenApi.get().asFile.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
        val jar = headers.singleFile
        if (!jar.isFile) throw GradleException("$jar is missing, the hidden classes of the framework for the compiler. ./gradlew fetchInputs -Pinputs=framework-headers brings it, see docs/ENVIRONMENT.md")
        cut(jar, names, out.resolve("hidden-api.jar"))
        system(files.core, temporaryDir.fresh(), out.resolve("system"))
    }

    private fun cut(from: File, names: List<String>, to: File) = ZipFile(from).use { jar ->
        val missing = names.filter { jar.getEntry("$it.class") == null }
        if (missing.isNotEmpty()) throw GradleException("$from has no ${missing.joinToString(", ")}, and apps/hidden-api.txt asks for it")
        writeZip(to, names.sorted().map { name -> "$name.class" to jar.getInputStream(jar.getEntry("$name.class")).use { it.readAllBytes() } })
    }

    /** javac takes the classes of the language from a system image. With the one of its own JDK an app could call what Android does not have. */
    private fun system(core: File, scratch: File, to: File) {
        val programs = Programs(scratch)
        val classes = scratch.resolve("classes")
        val packages = sortedSetOf<String>()
        ZipFile(core).use { jar ->
            for (entry in jar.entries()) if (entry.name.endsWith(".class") && '/' in entry.name) {
                packages += entry.name.substringBeforeLast('/').replace('/', '.')
                classes.resolve(entry.name).let { file ->
                    file.parentFile.mkdirs()
                    jar.getInputStream(entry).use { input -> file.outputStream().use(input::transferTo) }
                }
            }
        }
        val info = scratch.resolve("module-info.java").apply { writeText(packages.joinToString("", "module java.base {\n", "}\n") { "exports $it;\n" }) }
        val modules = scratch.resolve("modules").apply { mkdir() }
        val image = scratch.resolve("system")
        programs.java("javac", "--system=none", "--patch-module=java.base=$core", "-proc:none", "-d", classes, info)
        programs.java("jmod", "create", "--module-version", "21", "--target-platform", "LINUX-OTHER", "--class-path", classes, modules.resolve("java.base.jmod"))
        programs.java("jlink", "--module-path", modules, "--add-modules", "java.base", "--output", image, "--disable-plugin", "system-modules")
        for (name in listOf("lib/modules", "release")) image.resolve(name).copyTo(to.resolve(name))
        File(System.getProperty("java.home"), "lib/jrt-fs.jar").copyTo(to.resolve("lib/jrt-fs.jar"))
        scratch.erase()
    }
}
