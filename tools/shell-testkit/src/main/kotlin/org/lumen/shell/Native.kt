// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest

/** Our C programs on this computer: the parts of a kernel module or a helper, without the hardware. */
object Native {
    internal const val NO_PROGRAM = "does not compile"

    /** Compiles in [place] with these [words], and `-o` [name]. A warning is an error, but not about a planted fault: a test has to see that, and not the compiler. */
    fun compile(place: Path, name: String, vararg words: String): Path {
        Projector.needs("cc")
        val end = run(place, "cc", *words, *(if (Tree.broken == null) arrayOf("-Wall", "-Werror") else arrayOf("-w")), "-o", name)
        check(end.exit == 0) { "$name $NO_PROGRAM: ${end.said}" }
        return place.resolve(name)
    }

    fun run(place: Path, vararg command: String, with: Map<String, String> = emptyMap(), input: String? = null): Ended {
        check(!Faults.seen) { "the fault is found, nothing more to ask" }
        val said = Files.createTempFile(place, "said", "")
        val process = ProcessBuilder(*command).directory(place.toFile()).redirectErrorStream(true).redirectOutput(said.toFile()).apply { environment() += with }.start()
        process.outputStream.use { if (input != null) it.write(input.toByteArray()) }
        val ended = process.waitFor(60, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly().waitFor()
        return Ended(process.exitValue(), said.readText() + if (ended) "" else "it has not ended after a minute")
    }

    /** A test for each thing that [program] asks: it says `ok   WHAT` or `FAIL WHAT` in a line, and ends with 0 if all of them are good. */
    fun checks(place: Path, program: Path): List<DynamicTest> {
        val end = run(place, "$program")
        val asked = end.lines.filter { it.startsWith("ok   ") || it.startsWith("FAIL ") }.map { line -> dynamicTest(line.drop(5)) { check(line.startsWith("ok   ")) { line } } }
        return asked + dynamicTest("$program ends well") { check(end.exit == 0 && asked.isNotEmpty()) { end.said } }
    }
}
