// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.ext4reader.Ext4Census
import org.lumen.imageplan.ext4reader.Ext4Refusal
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/**
 * The census is what the finished image of the base says about itself. It is no record and proves nothing about a build, but records
 * that describe another image, or this one wrongly, differ from it in a path, a content, an owner, a label or a capability.
 */
internal fun PackBase.requireCensus(document: Path) {
    demand(Files.isRegularFile(document, NOFOLLOW_LINKS) && Files.size(document) <= PackTable.MAX_BYTES, CENSUS, "of the base tree is missing or too long")
    val census = try { Ext4Census.decode(Files.readAllBytes(document)) } catch (e: Ext4Refusal) { throw PackInputsRefused(CENSUS, "of the base tree: ${e.message}") }
    demand(census.imageSha256 == ground.file, CENSUS_IMAGE, "of the base tree is about another image than the records")
    val seen = census.nodes.associateBy { it.path }
    for ((index, entry) in nodes.withIndex()) {
        val found = seen[entry.path]
        demand(found != null && found.node == entry.node && FileCapability.mask(found.capability) == entry.capability, CENSUS_NODE, "inventory.tsv line ${index + 2} differs from the image", entry.path)
    }
    demand(seen.size == nodes.size, CENSUS_NODE, "the image has a node that inventory.tsv does not name", (seen.keys - nodes.map { it.path }.toSet()).firstOrNull())
}
