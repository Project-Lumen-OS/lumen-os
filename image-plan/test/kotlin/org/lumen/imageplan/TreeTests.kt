// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import org.lumen.models.Beta
import org.lumen.models.Boundary

/** No real model is on hold today, so [teaching] has the one that is refused. */
internal fun treeTests(planner: Planner, teaching: Planner, scratch: Path) {
    fun deny(reason: String, test: () -> Unit) = rejects(reason, test)
    fun resolve(model: String) = AppLayout.resolve(planner, model)
    val profiles = planner.registry.profiles
    val shared = profiles.getValue("g0153").capabilities.component
    val held = teaching.registry.model("held000")
    deny("held profile") { AppLayout.resolve(teaching, held.id) }
    deny("unknown model") { resolve("g0092") }
    deny("unknown model") { resolve("absent") }
    val models = planner.registry.planned()
    val ids = mutableSetOf<String>()
    var combinations = 0
    var affected = 0
    for (p in models) {
        val base = resolve(p.id)
        val inputs = base.controls()
        val tree = AppTree(base, inputs, CONTROL_TIME)
        check(ids.add(tree.identity) && p == base.profile)
        check(p.id !in setOf("g0153", "kd11cn") || p.boundary == Boundary.LIVE_ONLY)
        check(p.id != "g0058" || p.beta == Beta.OUTSIDE_WAVE)
        val changed = AppLayout.resolve(planner, p.id, revisions = mapOf(shared to 2))
        check((changed.identity != base.identity) == (p.capabilities.component == shared))
        if (changed.identity != base.identity) affected++
        check(changed.profile == base.profile && changed.entries == base.entries)
        for (format in listOf(null, 1, 2, 3, 4)) for (installed in listOf(null, 1, 2)) for (prior in listOf(false, true)) {
            val state = StoreState(format, installed, if (prior) setOf("existing") else emptySet())
            val same = AppLayout.resolve(planner, p.id, state)
            check(same.identity == base.identity && same.entries == base.entries && same.required == base.required)
            check(planner.plan(p.id, state).store == state)
            combinations++
        }
    }
    check(ids.size == models.size && affected in 1 until models.size && combinations == 30 * models.size)

    for (abi in Target.entries) {
        val label = abi.system
        val layout = resolve(models.first { it.capabilities.abi == abi }.id)
        val opposite = Target.entries.single { it != abi }.primary
        val inputs = layout.controls()
        val first = inputs.first()
        fun bound(input: Content) = AppTree(layout, listOf(input) + inputs.drop(1), CONTROL_TIME)
        val managed = bound(first)
        val mixed = bound(first.copy(native = setOf(opposite, abi.primary)))
        check(mixed.identity != managed.identity && mixed.identity == bound(first.copy(native = setOf(abi.primary, opposite))).identity)
        check(mixed.identity != bound(first.copy(native = setOf(abi.primary))).identity)
        check(managed.identity != bound(first.copy(sha256 = digest("changed"))).identity)
        abi.requireLibrary(abi.primary)
        deny("incompatible system library") { abi.requireLibrary(opposite) }
        deny("incompatible native app") { bound(first.copy(native = setOf(opposite))) }
        deny("incompatible native app") { bound(first.copy(native = emptySet())) }
        deny("unknown native ABI") { bound(first.copy(native = setOf(abi.primary, "other"))) }
        deny("foreign app input") { bound(first.copy(layoutId = digest("foreign"))) }
        deny("missing content commitment") { bound(first.copy(sha256 = "")) }
        for (wrong in listOf(inputs.drop(1), inputs + first, inputs.reversed(), emptyList())) {
            deny("incomplete or unordered app inputs") { AppTree(layout, wrong, CONTROL_TIME) }
        }
        deny("producer digest mismatch") { bound(first.copy(sha256 = digest("other"))).prepare(scratch.resolve("bad-$label")) }
        deny("short producer output") { bound(first.copy(size = first.size + 1)).prepare(scratch.resolve("short-$label")) }
        deny("long producer output") { bound(first.copy(size = first.size - 1)).prepare(scratch.resolve("long-$label")) }
        val dir = scratch.resolve(label)
        managed.prepare(dir)
        deny("unsafe or occupied output") { managed.prepare(dir) }
        deny("unsafe or occupied output") { managed.prepare(dir.resolve("../outside")) }
        val alias = Files.createSymbolicLink(scratch.resolve("alias-$label"), dir.fileName)
        deny("unsafe tree root") { managed.verify(alias) }
        deny("unsafe or occupied output") { managed.prepare(alias.resolve("outside")) }
        val dirStamp = Files.getLastModifiedTime(dir)
        val dirMode = Files.getPosixFilePermissions(dir)
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
        deny("tree metadata mismatch") { managed.verify(dir) }
        Files.setPosixFilePermissions(dir, dirMode)
        val nested = dir.resolve(layout.entries.first().path.substringBefore('/'))
        val original = Files.move(nested, scratch.resolve("moved-$label"))
        Files.createSymbolicLink(nested, original)
        deny("invalid tree directory") { managed.verify(dir) }
        Files.delete(nested)
        Files.move(original, nested)
        Files.setLastModifiedTime(dir, dirStamp)
        val file = dir.resolve(layout.entries.first().path)
        val bytes = Files.readAllBytes(file)
        val stamp = Files.getLastModifiedTime(file)
        val mode = Files.getPosixFilePermissions(file)
        val parentStamp = Files.getLastModifiedTime(file.parent)
        val extra = Files.createDirectory(file.resolveSibling("extra"))
        deny("unexpected tree entry") { managed.verify(dir) }
        Files.delete(extra)
        Files.delete(file)
        deny("incomplete tree") { managed.verify(dir) }
        Files.createDirectory(file)
        deny("invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        val copy = Files.write(scratch.resolve("sibling-$label"), bytes)
        Files.createSymbolicLink(file, copy)
        deny("invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        Files.createLink(file, copy)
        deny("invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        Files.write(file, bytes)
        Files.setLastModifiedTime(file.parent, parentStamp)
        Files.setLastModifiedTime(file, stamp)
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        deny("tree metadata mismatch") { managed.verify(dir) }
        Files.setPosixFilePermissions(file, mode)
        Files.setLastModifiedTime(file, FileTime.fromMillis(stamp.toMillis() + 2000))
        deny("tree metadata mismatch") { managed.verify(dir) }
        Files.write(file, bytes.copyOf(1))
        Files.setLastModifiedTime(file, stamp)
        deny("tree length mismatch") { managed.verify(dir) }
        Files.write(file, bytes.reversedArray())
        Files.setLastModifiedTime(file, stamp)
        deny("tree digest mismatch") { managed.verify(dir) }
        Files.write(file, bytes)
        Files.setLastModifiedTime(file, stamp)
        managed.verify(dir)
    }
}
