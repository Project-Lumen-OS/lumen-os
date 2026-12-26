// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Which modules one row of check.yml asks. */
class ShardsTest {
    private val modules = listOf("a", "b", "c", "d", "long", "longer", "new")
    private val seconds = mapOf("long" to 100, "longer" to 120, "a" to 60, "b" to 50, "c" to 10)

    @Test
    fun everyModuleIsInOnePart() {
        for (parts in 1..9) Shards.split(modules, parts, seconds).let { found ->
            assertEquals(parts, found.size)
            assertEquals(modules.sorted(), found.flatten().sorted())
        }
    }

    @Test
    fun thePartsTakeAboutAsLongAsEachOther() {
        val times = Shards.split(modules, 3, seconds).map { part -> part.sumOf { seconds[it] ?: 5 } }
        assertTrue(times.max() - times.min() <= 20, "$times")
    }

    @Test
    fun aWrongWordIsRefused() {
        assertEquals(2 to 3, Shards.read("2/3"))
        for (word in listOf("3/2", "0/2", "1", "1/", "a/b", "1/10")) assertThrows(IllegalArgumentException::class.java) { Shards.read(word) }
    }
}
