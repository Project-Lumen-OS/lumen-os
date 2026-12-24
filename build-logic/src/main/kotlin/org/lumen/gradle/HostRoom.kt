// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.lang.management.ManagementFactory
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

/**
 * How many tasks may start programs of their own at a time. Gradle counts such a task as one worker, whatever it starts:
 * a script that runs javac, d8 or another Gradle, or a mutation test with its own test processes. Without a limit
 * they take several times the computer.
 */
abstract class HostRoom : BuildService<BuildServiceParameters.None> {
    companion object {
        private const val SUITE_BYTES = 2L shl 30

        /** A place takes two workers and 2 GiB of memory. */
        fun places(workers: Int, memory: Long): Int = minOf(workers / 2, (memory / SUITE_BYTES).toInt()).coerceAtLeast(1)

        /** For the suites of tools/suites.tsv. */
        fun of(p: Project): Provider<HostRoom> = p.gradle.sharedServices.registerIfAbsent("lumenHostRoom", HostRoom::class.java) {
            val memory = (ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).totalMemorySize
            maxParallelUsages.set(places(p.gradle.startParameter.maxWorkerCount, memory))
        }

        /** For the mutation tests: one module at a time, each with several test processes. */
        fun forMutants(p: Project): Provider<HostRoom> = p.gradle.sharedServices.registerIfAbsent("lumenMutantRoom", HostRoom::class.java) { maxParallelUsages.set(1) }
    }
}
