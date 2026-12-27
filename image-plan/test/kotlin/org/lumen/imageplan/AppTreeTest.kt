// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

internal const val CONTROL_TIME = 946684800L

// Deliberately non-installable, fully specified test data. Not built packages.
internal fun AppLayout.controls() = required.map { name ->
    val bytes = "CONTROL-ONLY\t${profile.id}\t${target.system}\t$name\n".encodeToByteArray()
    Content(name, identity, bytes.size.toLong(), digest(bytes), null) { bytes.inputStream() }
}

/** The apps of a model lie in its tree as its layout has them, and a tree that is damaged is refused. The files are controls and no packages. */
class AppTreeTest {
    @TempDir lateinit var place: Path
    private val scratch by lazy { place.toRealPath() }
    private val planner = Here.planner

    @Test fun theTreesOfAllModels() {
        val trees = planner.registry.planned().map { model -> AppLayout.resolve(planner, model.id).let { model.id to AppTree(it, it.controls(), CONTROL_TIME) } }
        check(trees.distinctBy { (_, tree) -> tree.identity }.size == trees.size)
        for ((id, tree) in trees) scratch.resolve(id).let { tree.prepare(it); tree.verify(it) }
        // Two models can have the same apps at the same places, and the files of one are still none of the other.
        val (first, second) = listOf("g0169", "g0171").map { AppLayout.resolve(planner, it) }
        check(first.entries == second.entries)
        rejects("foreign app input") { AppTree(second, first.controls(), CONTROL_TIME) }
    }

    @Test fun whatIsRefused() {
        for (abi in Target.entries) {
            val label = abi.system
            val layout = AppLayout.resolve(planner, planner.registry.planned().first { it.capabilities.abi == abi }.id)
            val opposite = Target.entries.single { it != abi }.primary
            val inputs = layout.controls()
            val first = inputs.first()
            fun bound(input: Content) = AppTree(layout, listOf(input) + inputs.drop(1), CONTROL_TIME)
            val managed = bound(first)
            val mixed = bound(first.copy(native = setOf(opposite, abi.primary)))
            check(mixed.identity != managed.identity && mixed.identity == bound(first.copy(native = setOf(abi.primary, opposite))).identity)
            check(mixed.identity != bound(first.copy(native = setOf(abi.primary))).identity)
            check(managed.identity != bound(first.copy(sha256 = digest("changed"))).identity)
            rejects("incompatible native app") { bound(first.copy(native = setOf(opposite))) }
            rejects("incompatible native app") { bound(first.copy(native = emptySet())) }
            rejects("unknown native ABI") { bound(first.copy(native = setOf(abi.primary, "other"))) }
            rejects("foreign app input") { bound(first.copy(layoutId = digest("foreign"))) }
            rejects("missing content commitment") { bound(first.copy(sha256 = "")) }
            for (wrong in listOf(inputs.drop(1), inputs + first, inputs.reversed(), emptyList())) {
                rejects("incomplete or unordered app inputs") { AppTree(layout, wrong, CONTROL_TIME) }
            }
            rejects("producer digest mismatch") { bound(first.copy(sha256 = digest("other"))).prepare(scratch.resolve("bad-$label")) }
            rejects("short producer output") { bound(first.copy(size = first.size + 1)).prepare(scratch.resolve("short-$label")) }
            rejects("long producer output") { bound(first.copy(size = first.size - 1)).prepare(scratch.resolve("long-$label")) }
            val dir = scratch.resolve(label)
            managed.prepare(dir)
            rejects("unsafe or occupied output") { managed.prepare(dir) }
            rejects("unsafe or occupied output") { managed.prepare(dir.resolve("../outside")) }
            val alias = Files.createSymbolicLink(scratch.resolve("alias-$label"), dir.fileName)
            rejects("unsafe tree root") { managed.verify(alias) }
            rejects("unsafe or occupied output") { managed.prepare(alias.resolve("outside")) }
            val dirStamp = Files.getLastModifiedTime(dir)
            val dirMode = Files.getPosixFilePermissions(dir)
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
            rejects("tree metadata mismatch") { managed.verify(dir) }
            Files.setPosixFilePermissions(dir, dirMode)
            val nested = dir.resolve(layout.entries.first().path.substringBefore('/'))
            val original = Files.move(nested, scratch.resolve("moved-$label"))
            Files.createSymbolicLink(nested, original)
            rejects("invalid tree directory") { managed.verify(dir) }
            Files.delete(nested)
            Files.move(original, nested)
            Files.setLastModifiedTime(dir, dirStamp)
            val file = dir.resolve(layout.entries.first().path)
            val bytes = Files.readAllBytes(file)
            val stamp = Files.getLastModifiedTime(file)
            val mode = Files.getPosixFilePermissions(file)
            val parentStamp = Files.getLastModifiedTime(file.parent)
            val extra = Files.createDirectory(file.resolveSibling("extra"))
            rejects("unexpected tree entry") { managed.verify(dir) }
            Files.delete(extra)
            Files.delete(file)
            rejects("incomplete tree") { managed.verify(dir) }
            Files.createDirectory(file)
            rejects("invalid tree file") { managed.verify(dir) }
            Files.delete(file)
            val copy = Files.write(scratch.resolve("sibling-$label"), bytes)
            Files.createSymbolicLink(file, copy)
            rejects("invalid tree file") { managed.verify(dir) }
            Files.delete(file)
            Files.createLink(file, copy)
            rejects("invalid tree file") { managed.verify(dir) }
            Files.delete(file)
            Files.write(file, bytes)
            Files.setLastModifiedTime(file.parent, parentStamp)
            Files.setLastModifiedTime(file, stamp)
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
            rejects("tree metadata mismatch") { managed.verify(dir) }
            Files.setPosixFilePermissions(file, mode)
            Files.setLastModifiedTime(file, FileTime.fromMillis(stamp.toMillis() + 2000))
            rejects("tree metadata mismatch") { managed.verify(dir) }
            Files.write(file, bytes.copyOf(1))
            Files.setLastModifiedTime(file, stamp)
            rejects("tree length mismatch") { managed.verify(dir) }
            Files.write(file, bytes.reversedArray())
            Files.setLastModifiedTime(file, stamp)
            rejects("tree digest mismatch") { managed.verify(dir) }
            Files.write(file, bytes)
            Files.setLastModifiedTime(file, stamp)
            managed.verify(dir)
        }
    }
}
