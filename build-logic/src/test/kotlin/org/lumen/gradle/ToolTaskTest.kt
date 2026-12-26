// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.util.function.BiFunction
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome.SUCCESS
import org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Writes down that it was started. */
class CountedStep : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> { File(root, words.single()).appendText("x"); return emptyList() }
}

class ToolTaskTest {
    @TempDir
    lateinit var dir: File

    /** A release goes on where it was when the same words are said again, and a guard has to see what has changed since. */
    @Test
    fun `a step always runs, but for one that says for which files it was green`() {
        val classes = listOf(CountedStep::class.java, Unit::class.java).joinToString { "'${File(it.protectionDomain.codeSource.location.toURI())}'" }
        dir.put("settings.gradle", "")
        dir.put("asked.txt", "one")
        dir.put("build.gradle", """
            plugins { id 'lumen.host-test' apply false }
            tasks.withType(org.lumen.gradle.ToolTask).configureEach { root = projectDir; program.from($classes); step = 'org.lumen.gradle.CountedStep'; words = [name] }
            tasks.register('always', org.lumen.gradle.ToolTask)
            tasks.register('once', org.lumen.gradle.ToolTask) { reads.from('asked.txt'); passed = file('once.passed') }
        """.trimIndent())
        fun start() = GradleRunner.create().withProjectDir(dir).withPluginClasspath().withArguments("always", "once", "--configuration-cache").build().let { said -> listOf("always", "once").map { said.task(":$it")!!.outcome } }
        assertEquals(listOf(SUCCESS, SUCCESS), start())
        assertEquals(listOf(SUCCESS, UP_TO_DATE), start())
        dir.put("asked.txt", "two")
        assertEquals(listOf(SUCCESS, SUCCESS), start())
        assertEquals(listOf("xxx", "xx"), listOf("always", "once").map { File(dir, it).readText() })
    }
}
