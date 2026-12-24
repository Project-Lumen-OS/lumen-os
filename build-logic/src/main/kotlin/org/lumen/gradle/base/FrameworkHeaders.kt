// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.lumen.gradle.inputs.InputLock
import org.lumen.gradle.inputs.InputStore

/**
 * `frameworkHeaders`: the class files without code that the packages are compiled against, out of a finished Android build of
 * the arm64 base. They hold the parts of the system that the public Android SDK does not show. The Android build makes this
 * file on its way, so the task only finds and copies it.
 */
@UntrackedTask(because = "the Android build lies outside of the repository")
abstract class FrameworkHeadersTask : DefaultTask() {
    @get:Internal
    abstract val root: Property<File>

    /** -PbaseOut, OUT_DIR of the finished build. */
    @get:Internal
    abstract val build: Property<File>

    @get:Internal
    abstract val out: Property<File>

    @TaskAction
    fun copy() {
        val tree = build.orNull ?: throw GradleException("give -PbaseOut=<directory of the finished Android build>")
        val known = InputLock.read(File(root.get(), InputLock.FILE)).select(listOf(NAME)).single()
        val jar = find(tree)
        val target = File(out.get(), known.file)
        target.parentFile.mkdirs()
        jar.copyTo(target, overwrite = true)
        val same = InputStore.sha256(target) == known.used.sha256
        logger.lifecycle("$target\n  " + if (same) "the same file as in inputs.lock" else "another file than in inputs.lock, as it is from other sources")
    }

    companion object {
        const val NAME = "framework-headers"
        private const val MODULE = "soong/.intermediates/frameworks/base/framework/android_common"
        private const val JAR = "turbine-combined/framework.jar"

        /** Below [MODULE] stands one directory for each variant of the build, named by a digest of its settings. */
        fun find(tree: File): File {
            val found = File(tree, MODULE).listFiles().orEmpty().map { File(it, JAR) }.filter { it.isFile }
            return found.distinctBy { InputStore.sha256(it) }.singleOrNull()
                ?: throw GradleException("${found.size} files $MODULE/*/$JAR below $tree, one is wanted. Is this OUT_DIR of a finished Android build?")
        }
    }
}
