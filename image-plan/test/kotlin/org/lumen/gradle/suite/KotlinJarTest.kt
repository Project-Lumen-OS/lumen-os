// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

// When a JAR of the type KotlinJar is taken again and when it has to be compiled anew, in small projects of their own. Every question is a Gradle process.
private const val EXECUTED = ""
private const val KEPT = "UP-TO-DATE"
private const val CACHED = "FROM-CACHE"
private const val FAILED = "FAILED"
/** Failed before the compiler was started. */
private const val REFUSED = "REFUSED"

private class JarLab(val scratch: Path) {
    private val distribution = Path.of(System.getProperty("lumen.gradle"))
    private val types = Path.of(System.getProperty("lumen.packaging.tasks"))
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
            Files.writeString(root.resolve("build.gradle.kts"), "import org.lumen.gradle.suite.*\n\nbuildscript { dependencies { classpath(files(\"$types\")) } }\n$script")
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

/** Gradle sees no change of size or time. */
private fun editUnseen(file: Path, bytes: ByteArray) {
    val time = Files.getLastModifiedTime(file)
    check(Files.size(file) == bytes.size.toLong())
    Files.write(file, bytes)
    Files.setLastModifiedTime(file, time)
}

/** Two JARs, the second one with the internal types of the first, and one for each refusal. */
private const val JARS = """
fun jar(name: String, from: String = "second", more: KotlinJar.() -> Unit = {}) = tasks.register<KotlinJar>(name) {
    sources.from(fileTree(from) { include("**/*.kt") })
    libraries.from(requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))
    jar.set(layout.buildDirectory.file(name + ".jar"))
    more()
}
val first = jar("first", "first")
val made = files(first.flatMap { it.jar })
jar("second") {
    libraries.from(made)
    if (!providers.gradleProperty("stranger").isPresent) friends.from(made)
    producers.set(listOf("first"))
}
jar("pinned", "first") { pins.put("kotlin-stdlib-2.4.10.jar", "0".repeat(64)) }
jar("worded", "first") { args("-version") }
jar("foreign") { friends.from(made) }
jar("below", "linked")
jar("output", "first")
jar("lacking", "first") { required.set(listOf("Third")) }
"""

class KotlinJarTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { JarLab(scratch.toRealPath()) }

    // The JAR of a KotlinJar is kept for the same bytes, the same friends and a build that has asked its producers, and only as it was made.
    @Test fun jar(): Unit = lab.run {
        val here = Project("jar", JARS)
        here.write("first/First.kt", "internal fun first() = 1\n")
        here.write("second/Second.kt", "class Second { val one = first() }\n")
        val made = here.root.resolve("build/second.jar")
        val both = mapOf("first" to KEPT, "second" to KEPT)
        here.wants("second", outcomes = both.mapValues { EXECUTED })
        here.wants("second", outcomes = both)
        val whole = Files.readAllBytes(made)
        editUnseen(made, whole.copyOf().also { it[whole.size / 2] = (it[whole.size / 2] + 1).toByte() })
        here.wants("second", outcomes = both + ("second" to EXECUTED))
        check(Files.readAllBytes(made).contentEquals(whole)) { "another JAR from the same sources" }
        // Neither this build nor the next one takes what was made without its producer.
        here.wants("second", "-x", "first", outcomes = mapOf("second" to EXECUTED))
        here.wants("second", outcomes = both + ("second" to EXECUTED))
        here.wants("second", outcomes = both)
        // Nor what was made with options that no key knows.
        here.wants("second", outcomes = both.mapValues { EXECUTED }, variables = mapOf("JDK_JAVA_OPTIONS" to "-Dneutral=1"))
        here.wants("second", outcomes = both.mapValues { EXECUTED })
        here.wants("second", "-Pstranger", outcomes = both + ("second" to FAILED))
    }

    // Tasks out of the configuration cache decide in the same way: a change is seen, and a producer that is left out is too.
    @Test fun configuration(): Unit = lab.run {
        val cached = "--configuration-cache"
        val here = Project("configuration-jar", JARS)
        here.write("first/First.kt", "internal fun first() = 1\n")
        here.write("second/Second.kt", "class Second { val one = first() }\n")
        here.wants("second", cached, outcomes = mapOf("first" to EXECUTED, "second" to EXECUTED))
        check("Reusing configuration cache" in here.wants("second", cached, outcomes = mapOf("first" to KEPT, "second" to KEPT)).text)
        here.wants("second", "-x", "first", cached, outcomes = mapOf("second" to EXECUTED))
        check("Reusing configuration cache" in here.wants("second", "-x", "first", cached, outcomes = mapOf("second" to EXECUTED)).text)
    }

    // Neither the compiler nor an earlier JAR is asked.
    @Test fun compiler(): Unit = lab.run {
        val here = Project("compiler", JARS)
        here.write("first/First.kt", "internal fun first() = 1\n")
        here.write("second/Second.kt", "class Second { val one = first() }\n")
        here.write("../elsewhere/Foreign.kt", "class Foreign\n")
        val faults = mapOf("pinned" to "library digest of kotlin-stdlib-2.4.10.jar", "worded" to "has no other arguments than its properties", "foreign" to "a friend that is no library",
            "below" to "missing or linked compiler input", "output" to "linked compiler output")
        here.write("build/other.jar", "x")
        Files.createSymbolicLink(here.root.resolve("build/output.jar"), Path.of("other.jar"))
        Files.createDirectories(here.root.resolve("linked"))
        here.write("linked/Own.kt", "class Own\n")
        Files.createSymbolicLink(here.root.resolve("linked/away"), scratch.resolve("elsewhere"))
        here.wants("--continue", "lacking", *faults.keys.toTypedArray(), outcomes = faults.mapValues { REFUSED } + ("lacking" to FAILED), reasons = faults + ("lacking" to "BLOCKED: Third absent"))
        check(faults.keys.all { Files.notExists(here.root.resolve("build/$it.jar")) || it == "output" }) { "a refused JAR was made" }
        check(Files.readString(here.root.resolve("build/other.jar")) == "x") { "the compiler wrote through a link" }
    }
}
