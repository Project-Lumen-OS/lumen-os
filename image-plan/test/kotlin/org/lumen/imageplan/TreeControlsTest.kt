// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.models.Boundary

internal const val CONTROL_TIME = 946684800L

// Deliberately non-installable, fully specified test data. Not built packages.
internal fun AppLayout.controls() = required.map { name ->
    val bytes = "CONTROL-ONLY\t${profile.id}\t${target.system}\t$name\n".encodeToByteArray()
    Content(name, identity, bytes.size.toLong(), digest(bytes), null) { bytes.inputStream() }
}

private fun layouts(planner: Planner): Map<String, AppLayout> {
    val result = linkedMapOf<String, AppLayout>()
    for ((id, profile) in planner.registry.profiles) {
        if (profile.boundary == Boundary.HOLD) rejects("held profile") { AppLayout.resolve(planner, id) }
        else result[id] = AppLayout.resolve(planner, id).also { check(it.profile == profile) }
    }
    check(result.size == planner.registry.planned().size)
    return result
}

/** The trees on disk are those of the layouts, and the inventory of all of them agrees with the reference. */
private fun verify(trees: Path, layouts: Map<String, AppLayout>) {
    require(Files.isDirectory(trees, NOFOLLOW_LINKS) && trees.toRealPath() == trees) { "invalid control directory" }
    Files.list(trees).use { paths ->
        require(paths.map { it.fileName.toString() }.toList().toSet() == layouts.keys) { "wrong control set" }
    }
    val lines = mutableListOf("model abi fs origin app path mode uid gid label bytes sha256 same boundary authorization".replace(' ', '\t'))
    for ((id, layout) in layouts) {
        val dir = trees.resolve(id)
        AppTree(layout, layout.controls(), CONTROL_TIME).verify(dir)
        val model = layout.profile
        for (entry in layout.entries) {
            val file = dir.resolve(entry.path)
            val attr = entry.attributes
            lines += listOf(model.id, layout.target.system, model.capabilities.fs,
                entry.origin, entry.app, entry.path, attr.mode, attr.uid ?: "-", attr.gid ?: "-", attr.label ?: "-",
                Files.size(file), digest(Files.readAllBytes(file)), entry.comparisons, model.boundary, "NOT_GRANTED")
                .joinToString("\t")
        }
    }
    // Independent controlled matrix, including order, comparisons and target metadata.
    val table = lines.joinToString("\n", postfix = "\n")
    require(digest(table) == Reviewed.digests.getValue("tree-controls")) {
        "controlled inventory differs from reference, now ${digest(table)}"
    }
}

/** The apps of a model lie in its tree as the plan has them, and a tree that is damaged is refused. The files are controls and no packages. */
class TreeControlsTest {
    @TempDir lateinit var scratch: Path

    @Test fun theTreesOfAllModels() {
        val layouts = layouts(Here.planner)
        val trees = Files.createDirectory(scratch.toRealPath().resolve("trees"))
        for ((id, layout) in layouts) AppTree(layout, layout.controls(), CONTROL_TIME).prepare(trees.resolve(id))
        verify(trees, layouts)
    }

    @Test fun whatIsRefused() = treeTests(Here.planner, Here.teaching, scratch.toRealPath())
}
