// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

/** One change that PIT made. The first five say which one it is, in this order in a pit-equivalents.tsv too. */
internal data class Mutant(val cls: String, val method: String, val line: Int, val index: String, val what: String)

/**
 * What a mutation run has left. Every survivor is killed or has its row in [proofs], the module's test/pit-equivalents.tsv, where each row is a mutant that no test can kill, with the
 * reason. A row without such a survivor is a fault too: a change of the code moved it, or a new test kills it. A module without that file may leave none.
 */
internal class MutantReport(private val ended: List<Pair<Mutant, String>>, private val proofs: Set<Mutant>) {
    private val left = ended.filter { it.second in LEFT }.map { it.first }.sortedWith(compareBy({ it.cls }, { it.line }, { it.index.toIntOrNull() ?: 0 }))
    private val open = left.filter { it !in proofs }
    /** A run that took too long is no test that kills the mutant, so its row stays: on a busy computer the run of an equivalent one can pass the limit of PIT. */
    private val timed = ended.filter { it.second == "TIMED_OUT" }.map { it.first }.toSet()

    val faults: List<String> = open.map { "OPEN  ${name(it)}" } + (proofs - left.toSet() - timed).map { "STALE ${name(it)} (no such mutant left: drop or move the row)" }.sorted()

    fun lines(): List<String> {
        val classes = ended.groupBy({ it.first.cls }, { it.second }).toSortedMap().map { (cls, how) -> "%-32s killed %5d, survived %4d, without a test %4d".format(cls, how.count { it !in LEFT }, how.count { it == LEFT[0] }, how.count { it == LEFT[1] }) }
        val killed = ended.size - left.size
        val proven = left.size - open.size
        val total = "${ended.size} mutants, $killed killed (${100 * killed / maxOf(1, ended.size)}%), ${left.size} left, $proven of them proven equivalent: ${100 * killed / maxOf(1, ended.size - proven)}% of those that a test can kill"
        return classes + left.map { "left  ${name(it)}${if (it in open) "" else "  (equivalent)"}" } + timed.filter { it in proofs }.map { "timed ${name(it)} (its row is kept)" } + total + faults
    }

    private fun name(mutant: Mutant) = mutant.run { "$cls:$line $method #$index $what" }

    companion object {
        private val LEFT = listOf("SURVIVED", "NO_COVERAGE")

        /** The mutants of a mutations.xml, each with how it ended. */
        fun read(xml: File): List<Pair<Mutant, String>> {
            val all = DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }.newDocumentBuilder().parse(xml).getElementsByTagName("mutation")
            return List(all.length) { all.item(it) as Element }.map { one ->
                fun text(tag: String) = one.getElementsByTagName(tag).item(0)?.textContent.orEmpty()
                Mutant(text("mutatedClass").substringAfterLast('.'), text("mutatedMethod"), text("lineNumber").toInt(), text("index"), text("description")) to one.getAttribute("status")
            }
        }

        /** The rows of a pit-equivalents.tsv. */
        fun proofs(table: File): Set<Mutant> {
            val rows = table.readLines().withIndex().filter { (_, line) -> line.isNotBlank() && line[0] != '#' && !line.startsWith("class\t") }.map { (at, line) ->
                val cells = line.split('\t')
                require(cells.size == 6 && cells[5].isNotBlank()) { "${table.path}:${at + 1}: a row has class, method, line, index, description and the reason" }
                Mutant(cells[0], cells[1], cells[2].toInt(), cells[3], cells[4])
            }
            rows.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { throw IllegalArgumentException("${table.path}: the same mutant twice: ${it[0]}") }
            return rows.toSet()
        }
    }
}

/** `pitCheck`: [MutantReport] of one module. */
@CacheableTask
abstract class MutantCheck : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mutations: RegularFileProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val equivalents: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val said = MutantReport(MutantReport.read(mutations.get().asFile), equivalents.orNull?.let { MutantReport.proofs(it.asFile) }.orEmpty())
        val text = said.lines().joinToString("\n", postfix = "\n")
        report.get().asFile.writeText(text)
        logger.lifecycle(text)
        if (said.faults.isNotEmpty()) throw GradleException("$name: " + said.faults.joinToString("\n  ", "\n  "))
    }
}
