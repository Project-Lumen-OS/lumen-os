// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.GradleException
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Which leaf of a run is a test, and which is a class that had none. */
class FailLinesTest {
    private class Node(private val id: String, private val cls: String?, private val up: TestDescriptor?) : TestDescriptor {
        override fun getName() = id
        override fun getDisplayName() = id
        override fun getClassName() = cls
        override fun isComposite() = false
        override fun getParent() = up
    }

    private object Passed : TestResult {
        override fun getResultType() = TestResult.ResultType.SUCCESS
        override fun getException(): Throwable? = null
        override fun getExceptions(): List<Throwable> = emptyList()
        override fun getFailures(): List<TestFailure> = emptyList()
        override fun getAssumptionFailure(): TestFailure? = null
        override fun getStartTime() = 0L
        override fun getEndTime() = 0L
        override fun getTestCount() = 1L
        override fun getSuccessfulTestCount() = 1L
        override fun getFailedTestCount() = 0L
        override fun getSkippedTestCount() = 0L
    }

    private val run = Node("run", null, null)
    private val worker = Node("worker", null, run)
    private val menu = Node("MenuTest", "org.lumen.MenuTest", worker)

    private fun ends(vararg leaves: TestDescriptor) {
        val lines = FailLines(":menu:test")
        for (l in leaves) lines.afterTest(l, Passed)
        lines.afterSuite(run, Passed)
    }

    @Test
    fun `a test of a class counts, also with a group of parameters between them`() {
        ends(Node("opens", "org.lumen.MenuTest", menu), Node("opens[g0058]", "org.lumen.MenuTest", Node("[g0058]", null, menu)))
    }

    @Test
    fun `a class without a test is named`() {
        val e = assertThrows(GradleException::class.java) {
            ends(Node("opens", "org.lumen.MenuTest", menu), Node("org.lumen.EmptyTest", "org.lumen.EmptyTest", worker))
        }
        assertTrue(e.message!!.endsWith("no test ran in org.lumen.EmptyTest"), e.message)
    }
}
