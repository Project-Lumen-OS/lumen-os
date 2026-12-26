// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.suiterun

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/** The suite of SuiteRunTest. Arguments: its name, its one declared file, its scratch directory and what it does. */
fun main(args: Array<String>) {
    val (name, file, scratch) = args
    val text = Files.readString(Path.of(file))
    println("NEUTRAL SAW $text")
    check(Files.list(Path.of(scratch)).use { it.findAny().isEmpty } && System.getProperty("java.io.tmpdir") == scratch) { "no scratch directory of its own" }
    val word = args[3]
    when (word.substringBefore(':')) {
        "also" -> println("NEUTRAL SAW ${Files.readString(Path.of(args[4]))}")
        "volume" -> check(Files.isDirectory(Path.of(args[4]))) { "no volume" }
        "neighbour" -> Files.readString(Path.of(file).resolveSibling("two"))
        // The place of the project is known only to this check. A real suite has no way to it.
        "write" -> Path.of(scratch).resolve("../../../data/one").let { Files.writeString(it, Files.readString(it).reversed()) }
        "meet" -> {
            val place = Path.of(word.substringAfter(':'))
            Files.writeString(place.resolve("$name.here"), "")
            val end = System.nanoTime() + 60_000_000_000
            while (listOf("neutral", "other").any { Files.notExists(place.resolve("$it.here")) }) {
                check(System.nanoTime() < end) { "$name was alone" }
                Thread.sleep(20)
            }
        }
    }
    if (text.startsWith("bad")) exitProcess(3)
}
