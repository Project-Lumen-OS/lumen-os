// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun.cases

import java.nio.file.Path

/** CHECKOUT WORK, the cases to run or all, and the tasks of this build. Each file beside this one has the cases of one subject. */
fun main(args: Array<String>) {
    val ground = Ground(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath(), System.getProperty("java.class.path"), args[3].split(',').toSet())
    val cases = with(ground) { formCases() + planCases() + hostCases() + handoverCases() + approvalCases() + scriptCases() + workflowCases() + graphCases() + releaseCases() }
    val asked = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(asked.isNotEmpty() && cases.keys.containsAll(asked)) { "BLOCKED: unknown case, there are ${cases.keys}" }
    for ((name, case) in cases.filterKeys(asked::contains)) {
        val start = System.nanoTime()
        case()
        println("CASE $name OK ${(System.nanoTime() - start) / 1_000_000} ms")
    }
    println("IMAGERUN PASS cases=${asked.size}/${cases.size}")
}
