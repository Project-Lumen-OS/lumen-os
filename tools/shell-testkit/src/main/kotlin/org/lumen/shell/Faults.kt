// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import java.io.PrintWriter
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.io.path.createParentDirectories
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.system.exitProcess
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
import org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathRoots
import org.junit.platform.engine.support.descriptor.ClassSource
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory

/** One thing that is wrong on purpose: in [file] each first text becomes the second one, and a test must see it. */
class Fault(val file: String, val why: String, val changes: List<Pair<String, String>>) {
    /** The broken text. Each first text stands in it exactly once, or the row is out of date. */
    fun plant(text: String): String = changes.fold(text) { now, (old, new) ->
        val times = now.split(old).size - 1
        require(times == 1) { "stands $times times in $file: $old" }
        now.replace(old, new)
    }
}

/**
 * Whether the tests of the scripts and of the C programs see a fault: `./gradlew plantedFaults`. Each row of faults.txt is planted alone, and the test classes that
 * open its file run until one of them is red. A row that no test sees is an error, and so is one whose text the file does not have any more.
 */
object Faults {
    /** The planted fault is found, so the tests that still run may end. */
    @Volatile internal var seen = false

    /**
     * The table: `== FILE`, below it for each fault a line that says what is wrong, the lines that go with `-` and those that come in their place with `+`. Such a text
     * may begin and end in the middle of a line of the file. Several pairs belong to one fault. `#` begins a comment.
     */
    fun read(lines: List<String>): List<Fault> {
        val all = mutableListOf<Fault>()
        var file = ""
        var why = ""
        val changes = mutableListOf<Pair<MutableList<String>, MutableList<String>>>()
        fun end() {
            if (changes.isNotEmpty()) all += Fault(file, why, changes.map { (old, new) -> old.joinToString("\n") to new.joinToString("\n") })
            changes.clear()
        }
        for (line in lines) when {
            line.startsWith("-") -> { if (changes.isEmpty() || changes.last().second.isNotEmpty()) changes += mutableListOf<String>() to mutableListOf(); changes.last().first += line.drop(1) }
            line.startsWith("+") -> changes.last().second += line.drop(1)
            line.startsWith("== ") -> { end(); file = line.drop(3) }
            line.isNotBlank() && !line.startsWith("#") -> { end(); why = line }
        }
        end()
        return all
    }

    /** Runs the tests of [classes], and with [stopAtRed] no more of them after the first red one. What is red, with its message. */
    private fun run(classes: List<String>, stopAtRed: Boolean): Collection<String> {
        val red = ConcurrentLinkedQueue<String>()
        val listener = object : TestExecutionListener {
            override fun executionFinished(test: TestIdentifier, result: TestExecutionResult) {
                if (result.status != TestExecutionResult.Status.FAILED || seen) return
                red += "${test.displayName}: ${result.throwable.map { it.toString().lineSequence().first() }.orElse("")}"
                if (stopAtRed) seen = true
            }
        }
        seen = false
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request().selectors(classes.map { selectClass(it) })
            .configurationParameters(System.getProperties().stringPropertyNames().filter { it.startsWith("junit.") }.associateWith(System::getProperty)).build(), listener)
        seen = false
        return red
    }

    /** TABLE REPORT CLASSES...: the folders with the classes of the tests. */
    @JvmStatic
    fun main(args: Array<String>) {
        val (table, report) = args.map(Path::of)
        val only = System.getProperty("only").orEmpty()
        val faults = read(table.readLines()).filter { only in "${it.file} ${it.why}" }
        val roots = LauncherFactory.create().discover(LauncherDiscoveryRequestBuilder.request().selectors(selectClasspathRoots(args.drop(2).map(Path::of).toSet())).build())
        val classes = roots.roots.flatMap { roots.getDescendants(it) }.mapNotNull { (it.source.orElse(null) as? ClassSource)?.className }.distinct().sorted()
        val reads = classes.associateWith { name ->
            Tree.opened.clear()
            val red = run(listOf(name), stopAtRed = false)
            check(red.isEmpty()) { "red without any fault: ${red.first()}" }
            Tree.opened.toSet()
        }
        val broken = Files.createTempDirectory("fault.")
        var alive = 0
        PrintWriter(report.createParentDirectories().toFile()).use { out ->
            fun tell(line: String) { println(line); out.println(line) }
            for (fault in faults) {
                val asked = classes.filter { fault.file in reads.getValue(it) }
                val red = runCatching {
                    val file = Tree.file(fault.file)
                    val copy = broken.resolve(file.name).also { it.writeText(fault.plant(file.readText())); it.toFile().setExecutable(Files.isExecutable(file)) }
                    Tree.broken = fault.file to copy
                    run(asked, stopAtRed = true).firstOrNull().also { require(it == null || Native.NO_PROGRAM !in it) { "no test sees it, because the program $it" } }
                }
                Tree.broken = null
                if (red.getOrNull() == null) alive++
                tell(if (red.isFailure) "STALE  ${fault.why}: ${red.exceptionOrNull()?.message}" else if (red.getOrNull() == null) "UNSEEN ${fault.file}: ${fault.why}, asked ${asked.size} classes" else "seen   ${fault.why}  (${red.getOrNull()})")
            }
            tell("${faults.size} faults planted, $alive not seen")
        }
        broken.toFile().deleteRecursively()
        exitProcess(if (alive == 0) 0 else 1)
    }
}
