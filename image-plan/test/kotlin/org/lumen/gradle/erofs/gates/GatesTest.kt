// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.gates

import org.lumen.imageplan.packchain.PackChainTables
import java.nio.file.Path

// The gates between an audited tree and its packaging: the plan of the model, the record of PackWire, the archive with its receipt and
// the hand-over to a packer. The faults are in one plan or model, in one link and in one capability.
private val cases = linkGates + capabilityGates + pairGates

/** Arguments: registry.toml, an empty scratch directory, all or a list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "registry, scratch directory and selection required" }
    check(cases.size == linkGates.size + capabilityGates.size + pairGates.size) { "two cases have one name" }
    val names = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(names.isNotEmpty() && names.all(cases::containsKey)) { "unknown selection" }
    val lab = GatesLab(PackChainTables(Path.of(args[0])), Path.of(args[1]).toRealPath())
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)(lab)
    }
    println("GATES ${names.size}/${cases.size} refusals=${lab.refusals} neutral trees, no image")
}
