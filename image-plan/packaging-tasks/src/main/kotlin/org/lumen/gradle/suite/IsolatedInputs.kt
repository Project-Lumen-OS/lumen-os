// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.gradle.api.Task
import org.gradle.api.provider.Provider
import org.lumen.gradle.suite.InputShape.COMMIT
import org.lumen.gradle.suite.InputShape.DIRECTORY
import org.lumen.gradle.suite.InputShape.FILE
import org.lumen.gradle.suite.InputShape.RUN
import org.lumen.gradle.suite.InputShape.SMALL_VOLUME
import org.lumen.gradle.suite.InputShape.SOCKET

/** What the value of an isolated input has to look like before anything starts. Whoever reads it still holds what is in it to his pins. */
enum class InputShape(val hint: String? = null) {
    /** The name of an earlier run. */
    RUN,
    COMMIT,
    FILE,

    /** With something in it. */
    DIRECTORY,

    /** A directory with the socket source.sock. */
    SOCKET,

    /**
     * The full-disk group of paxExportTest is skipped without its own small volume, and fills the one it gets. The same terms as
     * SmallVolume in PaxExportChecks.kt, which looks again before its first write.
     */
    SMALL_VOLUME("an empty writable file system of its own, exactly 64 KiB");

    fun accepts(value: String): Boolean = when (this) {
        RUN -> value.matches(Regex("[A-Za-z0-9_-]{1,40}"))
        COMMIT -> value.matches(Regex("[0-9a-f]{40}")) && value.any { it != '0' }
        FILE -> there(value) { Files.isRegularFile(it, NOFOLLOW_LINKS) && Files.size(it) > 0 }
        DIRECTORY -> there(value) { place -> Files.isDirectory(place, NOFOLLOW_LINKS) && Files.list(place).use { it.findAny().isPresent } }
        SOCKET -> there(value) { ((Files.getAttribute(it.resolve("source.sock"), "unix:mode", NOFOLLOW_LINKS) as Int) and 0xf000) == 0xc000 }
        SMALL_VOLUME -> there(value) { place ->
            Files.isDirectory(place, NOFOLLOW_LINKS) &&
                Files.getAttribute(place, "unix:dev", NOFOLLOW_LINKS) != Files.getAttribute(place.parent, "unix:dev", NOFOLLOW_LINKS) &&
                Files.getFileStore(place).run { totalSpace == 65536L && usableSpace == 65536L } &&
                Files.list(place).use { it.findAny().isEmpty } && Files.isWritable(place)
        }
    }

    /** By its full and real name only. */
    private fun there(value: String, holds: (Path) -> Boolean): Boolean =
        runCatching { Path.of(value).let { it.toRealPath().toString() == value && Files.isReadable(it) && holds(it) } }.getOrDefault(false)
}

/**
 * What is given from outside, one property for each. None of it is in the repository, and there is no other list of them.
 * A task gets one from [isolated] and nowhere else, so every part of a complete run can be asked for exactly what its tasks read.
 */
object IsolatedInputs {
    /** A complete run needs all of these. */
    val complete: Map<String, InputShape> = linkedMapOf("androidSdk" to DIRECTORY, "testLibraries" to DIRECTORY, "treeRun" to RUN, "labCommit" to COMMIT, "paxExportSmall" to SMALL_VOLUME)

    operator fun contains(name: String): Boolean = name in complete

    /**
     * What is wrong with who reads what. [asked] are the inputs by the task that asks for them, of all tasks of the build, and [part] are the
     * tasks that a complete run is known to have. With [open] some of its tasks could not be followed for want of an input.
     */
    fun faults(asked: Map<String, Set<String>>, part: Set<String>, open: Boolean): List<String> = complete.keys.mapNotNull { name ->
        val readers = asked.filterValues { name in it }.keys
        when {
            readers.isEmpty() -> "no task asks for $name any more"
            readers.none(part::contains) && !open -> "only ${readers.sorted().joinToString()} asks for $name, and no complete run has that"
            else -> null
        }
    }
}

private const val ASKED = "isolatedInputs"

/**
 * The isolated input [name] for this task, which counts as a reader of it from now on. A task that goes on without it says here what it leaves out then, and "" if nothing is lost: a run without
 * a name gets one.
 */
fun Task.isolated(name: String, without: String? = null): Provider<String> {
    check(name in IsolatedInputs) { "BLOCKED: $path asks for $name, which is not in IsolatedInputs.kt" }
    // Asked for in an action, it would be missing in the list that was made before. There is no graph yet while a task of it is configured.
    val planned = runCatching { project.gradle.taskGraph.hasTask(this) }.getOrDefault(false)
    check(!planned) { "BLOCKED: $path asks for the isolated input $name only while it runs. Take it while the task is configured" }
    val own = extensions.extraProperties
    own[ASKED] = isolatedInputs + (name to if (name in isolatedInputs && isolatedInputs[name] == null) null else without)
    return project.providers.gradleProperty(name)
}

/** The isolated inputs that this task has asked for, each with what is left out without it, or with null if the task cannot do without. */
val Task.isolatedInputs: Map<String, String?>
    @Suppress("UNCHECKED_CAST") get() = extensions.extraProperties.run { if (has(ASKED)) get(ASKED) as Map<String, String?> else emptyMap() }

/** The same for all of [tasks] together: nobody goes on without an input that one of them needs. */
fun isolatedInputs(tasks: Iterable<Task>): Map<String, String?> = tasks.flatMap { it.isolatedInputs.entries }.groupBy({ it.key }) { it.value }
    .mapValues { (_, all) -> if (null in all) null else all.filterNotNull().filter(String::isNotEmpty).distinct().joinToString() }

/**
 * Where a build [scripts], a text by its place, could read one of [inputs] without a word from a task. The script [list] names them as
 * data. A name that somebody puts together from pieces is not seen here.
 */
fun isolatedFaults(scripts: Map<String, String>, inputs: Set<String>, list: String): List<String> = scripts.filterKeys { it != list }.flatMap { (path, text) ->
    /** With a template in it, the text around that has to say something. A name that is all template was written out somewhere else and is found there. */
    fun meant(word: String) = word in inputs || word.split(TEMPLATE).let { parts ->
        parts.size > 1 && parts.any(String::isNotEmpty) && Regex(parts.joinToString(".*") { Regex.escape(it) }).let { shape -> inputs.any(shape::matches) }
    }
    code(text).withIndex().flatMap { (index, line) ->
        val named = NAMED.findAll(line).map { it.groupValues[1] }.filter(::meant)
        val wide = WIDE.findAll(line).map { it.value }
        (named + wide).distinct().map { "$path:${index + 1} reads $it without isolated(...)" }
    }
}

/** The lines of [text], empty where they are a note. Only a note that begins its line is one here, for a text may hold the same signs. */
private fun code(text: String): List<String> {
    var note = false
    return text.lines().map { line ->
        val start = line.trimStart()
        if (!note && start.startsWith("/*")) note = true
        when {
            note && "*/" in line -> line.substringAfter("*/").also { note = false }
            note || start.startsWith("//") -> ""
            else -> line
        }
    }
}

private const val HOLE = "\\$(?:\\{[^}]*}|\\w+)"
private val TEMPLATE = Regex(HOLE)

/** A name as a text of its own. It may go anywhere from there, so only isolated may have it. */
private val NAMED = Regex("(?<!isolated\\()\"((?:[A-Za-z]|$HOLE)+)\"")

/** Ways to a property without its name, or to all of them at once, except for their names alone. */
private val WIDE = Regex("(?:find|has)Property|projectProperties|\\b(?:project|rootProject|settings|gradle)[.]properties\\b|(?<![.\\w])properties(?:\\[|[.](?:values|entries|get|filter|forEach)\\b)" +
    "|\\bby (?:project|rootProject|settings|extra|gradle)\\b|gradleProperty\\(\\s*\"$HOLE\"|gradlePropertiesPrefixedBy\\((?![^)]*\\)[.]get\\(\\)[.]keys)|org[.]gradle[.]project[.]|ORG_GRADLE_PROJECT_")
