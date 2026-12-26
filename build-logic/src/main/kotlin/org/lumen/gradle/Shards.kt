// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider

/**
 * The part of the modules that one row of check.yml asks: -Pshard=2/3 is the second of three. Every module is in exactly one part, and the parts take about as long as each other, as far as [TESTS] and [MUTANTS]
 * know them. A module that is missing there counts as a short one, so a new module needs no word here. When the rows drift apart, their times are on the page of the run.
 */
internal object Shards {
    /** One task of each module of [root], or none, by the part that -Pshard names. Without it all of them. */
    fun of(root: Project, seconds: Map<String, Int>, task: (Project) -> TaskProvider<out Task>?): Provider<List<TaskProvider<out Task>>> = root.providers.gradleProperty("shard").orElse("1/1").map { word ->
        val (part, parts) = read(word)
        val all = root.subprojects.sortedBy { it.path }.mapNotNull { module -> task(module)?.let { module.path to it } }.toMap()
        split(all.keys, parts, seconds)[part - 1].map(all::getValue)
    }

    fun read(word: String): Pair<Int, Int> {
        val (part, parts) = requireNotNull(Regex("([1-9])/([1-9])").matchEntire(word)) { "-Pshard is <part>/<number of parts>, not $word" }.destructured.let { (a, b) -> a.toInt() to b.toInt() }
        require(part <= parts) { "-Pshard=$word: there are only $parts parts" }
        return part to parts
    }

    /** The longest module first, each one into the part that has the least so far. */
    fun split(modules: Collection<String>, parts: Int, seconds: Map<String, Int>): List<List<String>> {
        val found = List(parts) { mutableListOf<String>() }
        fun time(module: String) = seconds[module] ?: SHORT
        for (module in modules.sortedWith(compareByDescending<String>(::time).thenBy { it })) found.minBy { part -> part.sumOf(::time) }.add(module)
        return found.map { it.sorted() }
    }

    private const val SHORT = 5

    /** What the compilation and the tests of the long modules take in seconds, everything anew. Measured on 26 December 2026 with six workers. */
    val TESTS = mapOf(":mt9681-aidl" to 323, ":live-installer" to 127, ":lumen-menu" to 98, ":release" to 93, ":hidl-gmpf" to 84, ":lumen-report-image" to 74, ":ota-image" to 54, ":aidl-gmpf" to 52, ":updater" to 50,
        ":LumenProjector" to 46, ":image-plan-test" to 240, ":lumen-signal" to 40, ":lumen-remote" to 35, ":eyeguard" to 32, ":play6-hidl" to 31, ":setup" to 30, ":signer" to 30, ":files" to 30, ":lumen-download" to 28, ":lumen-sensors" to 28,
        ":lumen-gmpf" to 27, ":home" to 27, ":gmsprops" to 26, ":kt" to 22, ":lumen-stats" to 17, ":miracast" to 17, ":lumen-ui" to 17, ":shell-testkit" to 17)

    /** The same for their mutants. */
    val MUTANTS = mapOf(":lumen-light-rules" to 91, ":LumenProjector" to 75, ":lumen-core" to 75, ":live-installer" to 68, ":lumen-fwcopy" to 58, ":lumen-updater" to 50, ":lumen-signal" to 46, ":lumen-netapi" to 45,
        ":mt9681-aidl" to 43, ":store" to 25, ":lumen-scopes" to 22, ":eyeguard" to 21, ":lumen-aipq" to 18, ":home" to 18, ":lumen-hdmi" to 14)
}
