// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class KernelCompareTest {
    @Test fun kernelRequirementsAreDistinctAndExcludePeerExports() {
        val kernel = mapOf("ok" to Accept.Symbol(1, false), "changed" to Accept.Symbol(2, false))
        val needs = listOf(mapOf("ok" to 1L, "peer" to 4L), mapOf("ok" to 1L, "changed" to 3L, "absent" to 0L))
        val result = KernelCompare.mismatches(kernel, needs, setOf("peer"))
        assertThat(result.keys).containsExactly("absent", "changed", "ok")
        assertThat(result["ok"]).isNull()
        assertThat(result["absent"]).isEqualTo("missing")
        assertThat(result["changed"]).isEqualTo("want 00000003 got 00000002")
    }

    @Test fun conflictingDriverVersionsAreNotOverwritten() {
        val drivers = listOf(mapOf("sym" to 9L), mapOf("sym" to 3L))
        val result = KernelCompare.mismatches(mapOf("sym" to Accept.Symbol(9, false)), drivers, emptySet())
        assertThat(result["sym"]).isEqualTo("conflict 00000003/00000009")
    }

    @Test fun providersPrecedeTheirConsumers() {
        val deps = mapOf("a" to setOf("b"), "b" to setOf("c"), "c" to emptySet())
        assertThat(KernelCompare.order(deps)).containsExactly("c", "b", "a").inOrder()
        assertThrows(IllegalArgumentException::class.java) { KernelCompare.order(deps + ("c" to setOf("a"))) }
    }

    @Test fun alternateRadiosStaySeparateAndAbsentProvidersAreReported() {
        val deps = mapOf("wifi" to setOf("radioA"), "radioA" to setOf("bus"), "radioB" to setOf("bus"))
        assertThat(KernelCompare.closure("wifi", deps)).containsExactly("wifi", "radioA", "bus")
    }

    @Test fun missingMetadataCanOnlySelectAnUnambiguousProvider() {
        val exports = mapOf("irq" to listOf("bus"), "reset" to listOf("radioA", "radioB"))
        val deps = KernelCompare.dependencies(setOf("radioB"), listOf("irq", "reset", "unknown"), exports)
        assertThat(deps).containsExactly("bus", "radioB")
    }
}
