// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.suiterun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.measureTimeMillis
import org.lumen.tracks.gateproof.GateReceipt

// When the type SuiteRun of the packaging tasks may keep the answer of a suite and when it has to run it again. The suite here is
// NeutralSuite below, in small projects of their own. The same for the JAR of a KotlinJar. Every question is a Gradle process.
private const val EXECUTED = ""
private const val KEPT = "UP-TO-DATE"
private const val CACHED = "FROM-CACHE"
private const val FAILED = "FAILED"
/** Failed before the suite or the compiler was started. */
private const val REFUSED = "REFUSED"

private class SuiteLab(private val distribution: Path, private val types: Path, val scratch: Path) {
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
                "--max-workers=2", "--console=plain", "-PneutralClasses=${System.getProperty("java.class.path")}") + words)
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

    inner class Place(name: String) {
        private val project = Project(name, """
            val demandedGates = mutableSetOf<String>()
            tasks.configureEach { extensions.extraProperties["demandedGates"] = demandedGates }
            for (name in listOf("neutral", "other")) tasks.register<SuiteRun>(name) {
                inputs.file("data/one").withPathSensitivity(PathSensitivity.RELATIVE)
                classpath = files(providers.gradleProperty("neutralClasses").get().split(File.pathSeparator))
                mainClass.set("org.lumen.tracks.suiterun.NeutralSuiteKt")
                asksHost.set(providers.gradleProperty("asksHost").isPresent)
                takes(listOf(name, file("data/one"), scratch.get().asFile, providers.gradleProperty("word").getOrElse("read")))
            }
            tasks.register("gate") {
                dependsOn("neutral")
                demandedGates += "neutral"
            }
        """.trimIndent() + "\n")
        val data: Path = project.write("data/one", "good one").parent
        val answer: Path = project.root.resolve("build/suites/neutral/answer.txt")

        init {
            project.write("data/two", "good two")
        }

        /** One process. Returns what it said. [outcome] is what Gradle says about the suite, and it has to agree with what the suite did. */
        fun ask(outcome: String, vararg words: String, tasks: List<String> = listOf("neutral"), umask: String = "077", variables: Map<String, String> = emptyMap()): String {
            val answered = project.build(*words, *tasks.toTypedArray(), umask = umask, variables = variables)
            val said = answered.text
            check(answered.outcomes["neutral"] == outcome) { "wanted '$outcome', found ${answered.outcomes}\n$said" }
            check((answered.exit == 0) == (outcome != FAILED)) { "exit ${answered.exit}\n$said" }
            check(("NEUTRAL SAW" in said) == (outcome in listOf(EXECUTED, FAILED))) { said }
            check(Files.isRegularFile(answer, NOFOLLOW_LINKS) == (outcome != FAILED)) { "the answer after '$outcome'\n$said" }
            println("  ${outcome.ifEmpty { "EXECUTED" }} ${(words.toList() + tasks).joinToString(" ")}")
            return said
        }

        fun edit(text: String) = editUnseen(data.resolve("one"), text.toByteArray())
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

private val cases: Map<String, SuiteLab.() -> Unit> = linkedMapOf(
    // The same question again, then one byte, one variable, one mask and one argument.
    "kept" to {
        val here = Place("kept")
        here.ask(EXECUTED)
        here.ask(KEPT)
        here.edit("good 0ne")
        check("NEUTRAL SAW good 0ne" in here.ask(EXECUTED))
        here.ask(EXECUTED, variables = mapOf("NEUTRAL" to "1"))
        here.ask(KEPT, variables = mapOf("NEUTRAL" to "1"))
        here.ask(EXECUTED, umask = "027")
        here.ask(EXECUTED, "-Pword=print", umask = "027")
    },
    // Neither the answer before a failure nor the failure itself is kept.
    "failed" to {
        val here = Place("failed")
        here.ask(EXECUTED)
        here.edit("bad  one")
        here.ask(FAILED)
        here.ask(FAILED)
        here.edit("good one")
        here.ask(EXECUTED)
    },
    // The neighbour lies in the project, but no one has declared it.
    "undeclared" to {
        val here = Place("undeclared")
        here.ask(EXECUTED)
        check("NoSuchFileException" in here.ask(FAILED, "-Pword=neighbour"))
        here.edit("good 0ne")
        val said = here.ask(FAILED, "-Pword=write")
        check("was changed while it ran" in said) { said }
    },
    // A gate does not take what is kept.
    "demanded" to {
        val here = Place("demanded")
        here.ask(EXECUTED)
        here.ask(EXECUTED, tasks = listOf("gate"))
        here.ask(KEPT)
    },
    // The build cache of another checkout has an answer for the same bytes only, and it is the same as a fresh one.
    "elsewhere" to {
        val (one, two, three) = listOf("first", "second", "third").map { Place(it) }
        one.ask(EXECUTED, "--build-cache")
        two.ask(CACHED, "--build-cache")
        check(Files.mismatch(one.answer, two.answer) == -1L)
        three.edit("good 0ne")
        three.ask(EXECUTED, "--build-cache")
        check(Files.mismatch(one.answer, three.answer) != -1L)
        three.edit("bad  one")
        three.ask(FAILED, "--build-cache")
        three.ask(FAILED, "--build-cache")
        two.ask(EXECUTED, "--build-cache", tasks = listOf("gate"))
        two.ask(EXECUTED, "--no-build-cache", "--rerun-tasks")
        check(Files.mismatch(one.answer, two.answer) == -1L)
    },
    // Each of the two suites waits for the other one.
    "together" to {
        val here = Place("together")
        val meeting = Files.createDirectory(scratch.resolve("meeting")) // the place of the module is refused in a text
        here.ask(EXECUTED, "-PasksHost", "-Pword=meet:$meeting", tasks = listOf("neutral", "other"))
    },
    // Whatever kind of file the registration gives, the suite gets the copy, where a file that nobody has declared is missing. A place
    // that the key would not know is refused before the suite, and not even the answer of an earlier build stays.
    "places" to {
        val here = Project("places", """
            val two = layout.projectDirectory.file("data/two")
            fun suite(name: String, also: Any, more: SuiteRun.() -> Unit = {}) = tasks.register<SuiteRun>(name) {
                inputs.file("data/one").withPathSensitivity(PathSensitivity.RELATIVE)
                classpath = files(providers.gradleProperty("neutralClasses").get().split(File.pathSeparator))
                mainClass.set("org.lumen.tracks.suiterun.NeutralSuiteKt")
                takes(listOf(name, file("data/one"), scratch.get().asFile, "also", also))
                if (providers.gradleProperty("harmless").isPresent) takes(listOf(name, file("data/one"), scratch.get().asFile, "read")) else more()
            }
            suite("file", two.asFile)
            suite("regular", two)
            suite("path", two.asFile.toPath())
            suite("provider", provider { two })
            suite("text", "${'$'}two")
            suite("inText", "a=1,b=${'$'}two")
            suite("option", "x") { jvmArgs("-Dneutral=${'$'}two") }
            suite("variable", "x") { environment("NEUTRAL", two) }
            suite("parent", file("data").resolve("../../beside"))
            suite("outside", File("${scratch.resolve("beside")}"))
            suite("outsideText", "b=${scratch.resolve("beside")}")
            suite("empty", File("${scratch.resolve("empty")}")) { host.from(fileTree("${scratch.resolve("empty")}")) }
            suite("partly", File("${scratch.resolve("partly")}")) { host.from("${scratch.resolve("partly/one")}") }
        """.trimIndent() + "\n")
        here.write("data/one", "good one")
        here.write("data/two", "good two")
        here.write("../beside", "good beside")
        here.write("../partly/one", "good one")
        here.write("../partly/two", "good two")
        Files.createDirectory(scratch.resolve("empty"))
        val copied = listOf("file", "regular", "path", "provider")
        val inModule = listOf("text", "inText", "option", "variable")
        val outside = listOf("outside", "outsideText", "empty", "partly")
        val all = (copied + inModule + "parent" + outside).toTypedArray()
        here.wants("-Pharmless", *all, outcomes = all.associateWith { EXECUTED })
        val said = here.wants("--continue", *all, outcomes = copied.associateWith { FAILED } + (inModule + "parent" + outside).associateWith { REFUSED },
            reasons = copied.associateWith { "finished with non-zero exit value" } + inModule.associateWith { "a text with the place of the module" } +
                mapOf("parent" to "by way of a parent directory") + outside.associateWith { "a place that is not in host" })
        check("NEUTRAL SAW good two" !in said.text && copied.all { "NoSuchFileException: ${here.root}/build/suites/$it/module/data/two" in said.text }) { said.text }
        for (name in all) check(Files.notExists(here.root.resolve("build/suites/$name/answer.txt"))) { "$name kept its answer" }
    },
    // A file of the host is a part of the key. A suite that asks the host itself is never answered by an earlier build.
    "host" to {
        val here = Project("host", """
            for ((name, place) in listOf("known" to "beside-host", "asked" to "volume")) tasks.register<SuiteRun>(name) {
                inputs.file("data/one").withPathSensitivity(PathSensitivity.RELATIVE)
                classpath = files(providers.gradleProperty("neutralClasses").get().split(File.pathSeparator))
                mainClass.set("org.lumen.tracks.suiterun.NeutralSuiteKt")
                val outside = File("$scratch", place)
                if (name == "known") host.from(outside) else asksHost.set(true)
                takes(listOf(name, file("data/one"), scratch.get().asFile, if (name == "known") "also" else "volume", outside))
            }
        """.trimIndent() + "\n")
        here.write("data/one", "good one")
        val beside = here.write("../beside-host", "good two")
        val volume = Files.createDirectory(scratch.resolve("volume"))
        here.wants("known", "asked", outcomes = mapOf("known" to EXECUTED, "asked" to EXECUTED))
        here.wants("known", "asked", outcomes = mapOf("known" to KEPT, "asked" to EXECUTED))
        editUnseen(beside, "good 2wo".toByteArray())
        Files.delete(volume)
        here.wants("--continue", "known", "asked", outcomes = mapOf("known" to EXECUTED, "asked" to FAILED))
    },
    // The JAR of a KotlinJar is kept for the same bytes, the same friends and a build that has asked its producers, and only as it was made.
    "jar" to {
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
    },
    // Tasks out of the configuration cache decide in the same way: a change is seen, and a producer that is left out is too.
    "configuration" to {
        val cached = "--configuration-cache"
        val suite = Place("configuration")
        suite.ask(EXECUTED, cached)
        suite.edit("good 0ne")
        check("Reusing configuration cache" in suite.ask(EXECUTED, cached) && "Reusing configuration cache" in suite.ask(KEPT, cached))
        // The variables of this process, not those of the one that stored it. A place in an inherited one is no place that the registration has given.
        check("Reusing configuration cache" in suite.ask(EXECUTED, cached, variables = mapOf("NEUTRAL" to "/usr")))
        val here = Project("configuration-jar", JARS)
        here.write("first/First.kt", "internal fun first() = 1\n")
        here.write("second/Second.kt", "class Second { val one = first() }\n")
        here.wants("second", cached, outcomes = mapOf("first" to EXECUTED, "second" to EXECUTED))
        check("Reusing configuration cache" in here.wants("second", cached, outcomes = mapOf("first" to KEPT, "second" to KEPT)).text)
        here.wants("second", "-x", "first", cached, outcomes = mapOf("second" to EXECUTED))
        check("Reusing configuration cache" in here.wants("second", "-x", "first", cached, outcomes = mapOf("second" to EXECUTED)).text)
    },
    // Neither the compiler nor an earlier JAR is asked.
    "compiler" to {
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
    },
)

/** Arguments: Gradle distribution, packaging-tasks.jar, scratch directory, then all or case names separated by commas. */
fun main(args: Array<String>) {
    val names = if (args[3] == "all") cases.keys else args[3].split(',').toSet()
    require(names.isNotEmpty() && names.all { it in cases }) { "unknown selection" }
    val lab = SuiteLab(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]).toRealPath())
    val passed = mutableListOf<String>()
    for (name in names) {
        println("RUN $name")
        println("  ${measureTimeMillis { cases.getValue(name)(lab) }} ms")
        passed += name
    }
    println("SUITERUN ${names.size}/${cases.size}")
    GateReceipt.asked()?.write(cases.keys, passed)
}
