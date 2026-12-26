// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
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

/** The models whose trees on disk were checked, once the inventory of all of them agrees with the reference. */
private fun verify(trees: Path, layouts: Map<String, AppLayout>, report: Path): List<String> {
    require(Files.isDirectory(trees, NOFOLLOW_LINKS) && trees.toRealPath() == trees) { "invalid control directory" }
    Files.list(trees).use { paths ->
        require(paths.map { it.fileName.toString() }.toList().toSet() == layouts.keys) { "wrong control set" }
    }
    val verified = mutableListOf<String>()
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
        verified += id
    }
    // Independent controlled matrix, including order, comparisons and target metadata.
    val table = lines.joinToString("\n", postfix = "\n")
    require(digest(table) == Reviewed.digests.getValue("tree-controls")) {
        "controlled inventory differs from reference, now ${digest(table)}"
    }
    Files.writeString(report, table, CREATE_NEW)
    println("TREE VERIFIED models=${layouts.size} files=${lines.size - 1} non-apk NOT_GRANTED")
    return verified
}

/**
 * The last act of an action that checks. A case left out, repeated or out of order is an error of the check.
 */
private fun confirm(action: String, declared: Collection<String>, passed: List<String>) {
    check(passed == declared.toList()) {
        "BLOCKED: tree $action completed ${passed.size} of ${declared.size} cases, left out ${declared - passed.toSet()}"
    }
}

fun main(args: Array<String>) {
    require(args.size == 3 && args[1].matches(Regex("[A-Za-z0-9_-]{1,48}"))) { "invalid control run" }
    val module = Path.of(args[0])
    val planner = Planner.load(module.resolve("registry.toml"))
    val build = module.resolve("build")
    require(build.toRealPath() == build && Files.isDirectory(build, NOFOLLOW_LINKS)) { "linked build path" }
    val run = build.resolve("controls-${args[1]}")
    if (Files.notExists(run, NOFOLLOW_LINKS)) Files.createDirectory(run)
    require(Files.isDirectory(run, NOFOLLOW_LINKS) && run.toRealPath() == run) { "invalid control run directory" }
    val trees = run.resolve("trees")
    when (args[2]) {
        "prepare" -> {
            val layouts = layouts(planner)
            if (Files.notExists(trees, NOFOLLOW_LINKS)) Files.createDirectory(trees)
            require(Files.isDirectory(trees, NOFOLLOW_LINKS) && Files.list(trees).use { it.findAny().isEmpty }) {
                "occupied control directory"
            }
            for ((id, layout) in layouts) AppTree(layout, layout.controls(), CONTROL_TIME).prepare(trees.resolve(id))
            println("TREE PREPARED models=${layouts.size} non-apk")
        }
        "verify" -> {
            val layouts = layouts(planner)
            confirm("verify", layouts.keys, verify(trees, layouts, run.resolve("inventory.tsv")))
        }
        "reject" -> confirm("reject", treeCases(planner), treeTests(planner, Planner.unreviewed(teachingTables(module.resolve("registry.toml"))), Files.createDirectory(run.resolve("negative"))))
        else -> error("unknown control action")
    }
}
