// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.scripts

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.Tree
import org.lumen.kt.UsageError

/**
 * kt scripts [--root DIR] check: Lumen OS is built, checked and released by Gradle and Kotlin, and a script is only where nothing else can be (part of ./gradlew guards).
 *
 * 1. No Python, but for the server of the statistics, which is a program of its own.
 * 2. Shell only in the [places] where it is at home.
 * 3. A script that makes a temporary folder looks whether it has got one before it names files in it with a star: `X=$(mktemp -d)` that failed leaves X empty, and all of $X/bin is all of /bin then.
 *    It is asked with `||` in the same line, with `set -e` above it, or with : "${X:?}" in the next line.
 */
object Scripts {
    fun main(args: List<String>, io: Io): Int {
        if (args.lastOrNull() != "check" || args.size != 1 && !(args.size == 3 && args[0] == "--root")) throw UsageError("usage: kt scripts [--root DIR] check", "one command")
        val root = if (args.size == 3) File(args[1]) else Kt.defaultRoot()
        val scripts = Tree.tracked(root).filter { it.endsWith(".py") || it.endsWith(".sh") }.sorted()
        val faults = scripts.mapNotNull(::misplaced) + scripts.filter { it.endsWith(".sh") }.flatMap { unchecked(it, File(root, it).readLines()) }
        faults.forEach(io.out::println)
        io.out.println("scripts: ${scripts.size}, ${if (faults.isEmpty()) "each one where it belongs" else "${faults.size} findings"}")
        return if (faults.isEmpty()) 0 else 1
    }

    /** What is at home there, for a script that nobody can write in Kotlin. */
    private val places = listOf(
        "runs on the projector" to Regex("(platform|vendors|devices|release|apps)/(.*/)?image/[^/]+\\.sh|vendors/.*/assets/.*\\.sh|installer/lib/play6/.*\\.sh"),
        "is started by a user on a computer without any tool" to Regex("installer/lumen-install\\.sh"),
        "runs before Gradle does" to Regex("image-plan/ci/[^/]+\\.sh|tools/container/[^/]+\\.sh"),
        "calls make, clang or the build of Android" to Regex("(platform|vendors/[^/]+|vendors/.*/modules/[^/]+)/kernel/(?!.*test/).*\\.sh|lineage/[^/]+\\.sh|lineage/patches/(?!.*test/).*\\.sh|apps/airplay/jni/[^/]+\\.sh"),
    )
    private val python = Regex("tools/stats/.*\\.py")

    /** Folders with scripts of the time before. Each one goes with its last script, and no new folder comes here. */
    private val left = listOf("lineage/gmsprops/test/", "release/ota/", "tools/devices/", "tools/lumen/", "tools/release/", "tools/sign/", "vendors/xgimi/apps/live-installer/test/", "vendors/xgimi/lines/x50/test/")

    /** Why the script [file] may not be where it is, null if it may. */
    fun misplaced(file: String): String? = when {
        left.any(file::startsWith) -> null
        file.endsWith(".py") -> if (python.matches(file)) null else "$file: Python. Write it in Kotlin, as a task of Gradle or a command of tools/kt (docs/TESTING.md)"
        places.any { (_, place) -> place.matches(file) } -> null
        else -> "$file: a shell script that has no home here. One stays shell only if it ${places.joinToString(", or ") { it.first }}. Write any other in Kotlin, as a task of Gradle or a command of tools/kt (docs/TESTING.md)"
    }

    private val makes = Regex("(\\s*)(?:local\\s+|export\\s+)?([A-Za-z_]\\w*)=\\$\\(mktemp\\b.*")
    private val stops = Regex("set\\s+-\\w*e.*")
    private val star = Regex("\"?\\$\\{?([A-Za-z_]\\w*)\\}?(?:/[^\"\\s*;|&)]*)?\"?/?\"?\\*")

    /** The lines of a script that name files with a star in a temporary folder which may not be there. */
    fun unchecked(file: String, lines: List<String>): List<String> {
        val made = lines.withIndex().mapNotNull { (at, line) -> makes.matchEntire(line)?.destructured?.let { (indent, name) -> Triple(at, indent, name) } }
        val open = made.filter { (at, indent, name) ->
            "||" !in lines[at] && !(indent.isEmpty() && lines.take(at).any(stops::matches)) && !lines.getOrElse(at + 1) { "" }.trim().startsWith(": \"\${$name:?")
        }.associate { (at, _, name) -> name to at + 1 }
        return lines.withIndex().filter { !it.value.trimStart().startsWith("#") }.flatMap { (at, line) ->
            star.findAll(line).map { it.groupValues[1] }.filter { it in open }.map { "$file:${at + 1}: a star behind \$$it, and nobody asks whether the mktemp of line ${open[it]} has made it" }
        }
    }
}
