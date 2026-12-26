// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Which survivors of a mutation run stop the build. */
class MutantReportTest {
    @TempDir lateinit var dir: Path

    private fun mutant(line: Int, status: String) = "<mutation status='$status'><mutatedClass>org.a.Clock</mutatedClass><mutatedMethod>tick</mutatedMethod><lineNumber>$line</lineNumber>" +
        "<indexes><index>7</index></indexes><description>changed conditional boundary</description></mutation>"

    private fun run(vararg mutants: String, rows: List<String>? = null): MutantReport {
        val xml = dir.resolve("mutations.xml").toFile().apply { writeText(mutants.joinToString("", "<?xml version=\"1.0\"?><mutations>", "</mutations>")) }
        val table = rows?.let { dir.resolve("pit-equivalents.tsv").toFile().apply { writeText((listOf("# why", "class\tmethod\tline\tindex\tdescription\treason") + it).joinToString("\n")) } }
        return MutantReport(MutantReport.read(xml), table?.let(MutantReport::proofs).orEmpty())
    }

    private fun row(line: Int, reason: String = "both give 0") = "Clock\ttick\t$line\t7\tchanged conditional boundary\t$reason"

    @Test
    fun aSurvivorIsKilledOrProven() {
        assertEquals(emptyList<String>(), run(mutant(3, "KILLED"), mutant(5, "SURVIVED"), rows = listOf(row(5))).faults)
        assertEquals(listOf("OPEN  Clock:5 tick #7 changed conditional boundary"), run(mutant(5, "SURVIVED"), rows = emptyList()).faults)
        assertEquals(listOf("OPEN  Clock:6 tick #7 changed conditional boundary"), run(mutant(6, "NO_COVERAGE"), rows = emptyList()).faults)
    }

    @Test
    fun aRowWithoutItsMutantGoes() {
        assertTrue(run(mutant(5, "KILLED"), rows = listOf(row(5))).faults.single().startsWith("STALE Clock:5"))
        assertEquals(emptyList<String>(), run(mutant(5, "TIMED_OUT"), rows = listOf(row(5))).faults)
    }

    @Test
    fun aModuleWithoutProofsLeavesNone() {
        assertEquals(listOf("OPEN  Clock:5 tick #7 changed conditional boundary"), run(mutant(5, "SURVIVED"), mutant(7, "KILLED")).faults)
        assertEquals(emptyList<String>(), run(mutant(7, "KILLED")).faults)
    }

    @Test
    fun aRowHasItsReasonAndStandsOnce() {
        assertThrows(IllegalArgumentException::class.java) { run(mutant(5, "SURVIVED"), rows = listOf(row(5, " "))) }
        assertThrows(IllegalArgumentException::class.java) { run(mutant(5, "SURVIVED"), rows = listOf(row(5), row(5, "again"))) }
    }
}
