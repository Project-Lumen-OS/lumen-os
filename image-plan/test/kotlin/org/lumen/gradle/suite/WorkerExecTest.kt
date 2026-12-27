// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * A program that reads something that Gradle was not told of, as the list of the packages that the Play 6 has compiled code for: its answer of the last build would be about other packages. The second task is an ordinary one,
 * whose answer Gradle may keep.
 */
private const val PROGRAMS = """
for ((name, kept) in listOf("asked" to false, "told" to true)) tasks.register<WorkerExec>(name) {
    val answer = layout.buildDirectory.file("${'$'}name.txt").get().asFile
    outputs.file(answer)
    if (!kept) doNotTrackState("it reads what nobody has declared")
    classpath = files("classes")
    mainClass.set("Copy")
    args(file("secret.txt"), answer)
}
"""

class WorkerExecTest {
    @TempDir lateinit var scratch: Path

    @Test fun aProgramWhoseStateIsNotTrackedRunsEveryTime(): Unit = GradleLab(scratch.toRealPath()).run {
        val here = Project("programs", PROGRAMS)
        val source = here.write("Copy.java", "public class Copy { public static void main(String[] a) throws Exception { java.nio.file.Files.copy(java.nio.file.Path.of(a[0]), java.nio.file.Path.of(a[1]), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } }")
        val compiler = checkNotNull(javax.tools.ToolProvider.getSystemJavaCompiler()) { "a JDK is needed" }
        check(compiler.run(null, null, null, "-d", "${Files.createDirectories(here.root.resolve("classes"))}", "$source") == 0)
        Files.createDirectories(here.root.resolve("build"))
        for ((text, told) in listOf("one" to EXECUTED, "two" to KEPT, "three" to KEPT)) {
            here.write("secret.txt", text)
            here.wants("--configuration-cache", "asked", "told", outcomes = mapOf("asked" to EXECUTED, "told" to told))
            check(Files.readString(here.root.resolve("build/asked.txt")) == text) { "the answer of an earlier build" }
        }
    }
}
