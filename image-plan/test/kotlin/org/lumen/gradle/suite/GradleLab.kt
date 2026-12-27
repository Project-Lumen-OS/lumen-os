// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.nio.file.Files
import java.nio.file.Path

// How Gradle calls the end of a task in its plain output.
internal const val EXECUTED = ""
internal const val KEPT = "UP-TO-DATE"
internal const val CACHED = "FROM-CACHE"
internal const val FAILED = "FAILED"
/** Failed before the compiler was started. */
internal const val REFUSED = "REFUSED"

/** Small projects with the task types of this build. Every question to one is a Gradle process. */
internal class GradleLab(val scratch: Path) {
    private val distribution = Path.of(System.getProperty("lumen.gradle"))
    private val types = System.getProperty("lumen.packaging.tasks").split(File.pathSeparator).joinToString { "\"$it\"" }
    private var serial = 0

    /** What a Gradle process said, and what became of each of its tasks. */
    inner class Said(val exit: Int, val text: String) {
        val outcomes = Regex("^> Task :([A-Za-z]+)(?: ([A-Z-]+))?$", RegexOption.MULTILINE).findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

        /** The reason that Gradle gives for a task. */
        fun reason(task: String) = text.substringAfter("task ':$task'", "").substringBefore("* Try:")
    }

    /** A small project with this build script. */
    inner class Project(name: String, script: String) {
        val root: Path = Files.createDirectory(scratch.resolve(name))

        init {
            Files.writeString(root.resolve("settings.gradle.kts"), "rootProject.name = \"neutral\"\n")
            Files.writeString(root.resolve("build.gradle.kts"), "import org.lumen.gradle.suite.*\n\nbuildscript { dependencies { classpath(files($types)) } }\n$script")
        }

        fun write(place: String, text: String): Path = root.resolve(place).also { Files.createDirectories(it.parent); Files.writeString(it, text) }

        fun build(vararg words: String, umask: String = "077", variables: Map<String, String> = emptyMap()): Said {
            val log = scratch.resolve("${serial++}.log")
            val process = ProcessBuilder(listOf("/bin/sh", "-c", "umask $umask && exec \"$@\"", "sh", "$distribution/bin/gradle", "--offline", "--no-daemon",
                "--max-workers=2", "--console=plain") + words)
                .directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile())
            process.environment().putAll(variables + ("GRADLE_USER_HOME" to "${scratch.resolve("gradle-home")}"))
            return Said(process.start().waitFor(), Files.readString(log))
        }

        /** The same with an outcome for each task, and with the reasons of those that did not end well. */
        fun wants(vararg words: String, outcomes: Map<String, String>, reasons: Map<String, String> = emptyMap(), variables: Map<String, String> = emptyMap()): Said {
            val said = build(*words, variables = variables)
            check(outcomes.all { (task, outcome) -> said.outcomes[task] == (if (outcome == REFUSED) FAILED else outcome) }) { "wanted $outcomes, found ${said.outcomes}\n${said.text}" }
            check((said.exit == 0) == outcomes.values.none { it == FAILED || it == REFUSED }) { "exit ${said.exit}\n${said.text}" }
            for ((task, reason) in reasons) check(reason in said.reason(task)) { "wanted '$reason' for $task\n${said.text}" }
            println("  ${outcomes.map { (task, outcome) -> "$task ${outcome.ifEmpty { "EXECUTED" }}" }.joinToString()} ${words.joinToString(" ")}")
            return said
        }
    }
}
