// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions

// Every case by name, apart from the code that runs it: one that is no longer reached is still declared here.
private val modelCases = listOf("held-model", "unlisted-model", "absent-model", "unknown-stock")
private val targetCases = listOf(
    "native-identity", "foreign-library", "foreign-native", "empty-native", "unknown-native", "foreign-input", "no-digest",
    "missing-app", "repeated-app", "app-order", "no-apps", "other-digest", "short-output", "long-output",
    "occupied-output", "outside-output", "linked-root", "output-behind-link", "directory-mode", "linked-directory",
    "extra-entry", "missing-file", "directory-as-file", "linked-file", "hard-linked-file", "file-mode", "file-time",
    "file-length", "file-digest", "restored",
)

/** What treeTests has to complete, in its order: the models, the bindings of each pair, then the damage for each target. */
internal fun treeCases(planner: Planner): List<String> = modelCases +
    planner.registry.matrix().filterNot { it.boundary == Boundary.HOLD }.map { "bindings/${it.profile.id}-${it.stock}" } +
    Target.entries.flatMap { abi -> targetCases.map { "${abi.system}/$it" } }

/** The cases that this run has completed. No real model is on hold today, so [teaching] has the one that is refused. */
internal fun treeTests(planner: Planner, teaching: Planner, scratch: Path): List<String> {
    val passed = mutableListOf<String>()
    var denied = 0
    fun deny(case: String, reason: String, test: () -> Unit) {
        rejects(reason, test)
        println("TREE REJECT $reason")
        denied++
        passed += case
    }
    fun resolve(model: String, revision: String) = AppLayout.resolve(planner, model, revision)
    val profiles = planner.registry.profiles
    val shared = profiles.getValue("g0153").capabilities.component
    val held = teaching.registry.profiles.getValue("held000")
    deny("held-model", "held profile") { AppLayout.resolve(teaching, held.id, held.versions.single()) }
    deny("unlisted-model", "unknown model") { resolve("g0092", "v1.0.0") }
    deny("absent-model", "unknown model") { resolve("absent", "v1.0.0") }
    deny("unknown-stock", "unknown stock") { resolve("g0082", "v0.0.0") }
    val matrix = planner.registry.matrix().filterNot { it.boundary == Boundary.HOLD }
    val ids = mutableSetOf<String>()
    var combinations = 0
    var affected = 0
    for (d in matrix) {
        val p = d.profile
        val base = resolve(p.id, d.stock)
        val inputs = base.controls()
        val tree = AppTree(base, inputs, CONTROL_TIME)
        check(ids.add(tree.identity) && d == base.declaration)
        check(p.id !in setOf("g0153", "g0171", "kd11cn") || d.boundary == Boundary.LIVE_ONLY)
        check(p.id != "g0058" || p.beta == Beta.OUTSIDE_WAVE)
        val changed = AppLayout.resolve(planner, p.id, d.stock, revisions = mapOf(shared to 2))
        check((changed.identity != base.identity) == (p.capabilities.component == shared))
        if (changed.identity != base.identity) affected++
        check(changed.declaration == base.declaration && changed.entries == base.entries)
        for (format in listOf(null, 1, 2, 3, 4)) for (installed in listOf(null, 1, 2)) for (prior in listOf(false, true)) {
            val state = StoreState(format, installed, if (prior) setOf("existing") else emptySet())
            val same = AppLayout.resolve(planner, p.id, d.stock, state)
            check(same.identity == base.identity && same.entries == base.entries && same.required == base.required)
            check(planner.plan(p.id, d.stock, state).store == state)
            combinations++
        }
        passed += "bindings/${p.id}-${d.stock}"
    }
    check(ids.size == matrix.size && affected in 1 until matrix.size && combinations == 30 * matrix.size)
    println("TREE BINDINGS identities=${ids.size} shared=$affected store=$combinations")

    for (abi in Target.entries) {
        val label = abi.system
        val d = matrix.first { it.profile.capabilities.abi == abi }
        val layout = resolve(d.profile.id, d.stock)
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
        passed += "$label/native-identity"
        deny("$label/foreign-library", "incompatible system library") { abi.requireLibrary(opposite) }
        deny("$label/foreign-native", "incompatible native app") { bound(first.copy(native = setOf(opposite))) }
        deny("$label/empty-native", "incompatible native app") { bound(first.copy(native = emptySet())) }
        deny("$label/unknown-native", "unknown native ABI") { bound(first.copy(native = setOf(abi.primary, "other"))) }
        deny("$label/foreign-input", "foreign app input") { bound(first.copy(layoutId = digest("foreign"))) }
        deny("$label/no-digest", "missing content commitment") { bound(first.copy(sha256 = "")) }
        for ((case, wrong) in listOf("missing-app" to inputs.drop(1), "repeated-app" to inputs + first,
            "app-order" to inputs.reversed(), "no-apps" to emptyList<Content>())) {
            deny("$label/$case", "incomplete or unordered app inputs") { AppTree(layout, wrong, CONTROL_TIME) }
        }
        deny("$label/other-digest", "producer digest mismatch") { bound(first.copy(sha256 = digest("other"))).prepare(scratch.resolve("bad-$label")) }
        deny("$label/short-output", "short producer output") { bound(first.copy(size = first.size + 1)).prepare(scratch.resolve("short-$label")) }
        deny("$label/long-output", "long producer output") { bound(first.copy(size = first.size - 1)).prepare(scratch.resolve("long-$label")) }
        val dir = scratch.resolve(label)
        managed.prepare(dir)
        deny("$label/occupied-output", "unsafe or occupied output") { managed.prepare(dir) }
        deny("$label/outside-output", "unsafe or occupied output") { managed.prepare(dir.resolve("../outside")) }
        val alias = Files.createSymbolicLink(scratch.resolve("alias-$label"), dir.fileName)
        deny("$label/linked-root", "unsafe tree root") { managed.verify(alias) }
        deny("$label/output-behind-link", "unsafe or occupied output") { managed.prepare(alias.resolve("outside")) }
        val dirStamp = Files.getLastModifiedTime(dir)
        val dirMode = Files.getPosixFilePermissions(dir)
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
        deny("$label/directory-mode", "tree metadata mismatch") { managed.verify(dir) }
        Files.setPosixFilePermissions(dir, dirMode)
        val nested = dir.resolve(layout.entries.first().path.substringBefore('/'))
        val original = Files.move(nested, scratch.resolve("moved-$label"))
        Files.createSymbolicLink(nested, original)
        deny("$label/linked-directory", "invalid tree directory") { managed.verify(dir) }
        Files.delete(nested)
        Files.move(original, nested)
        Files.setLastModifiedTime(dir, dirStamp)
        val file = dir.resolve(layout.entries.first().path)
        val bytes = Files.readAllBytes(file)
        val stamp = Files.getLastModifiedTime(file)
        val mode = Files.getPosixFilePermissions(file)
        val parentStamp = Files.getLastModifiedTime(file.parent)
        val extra = Files.createDirectory(file.resolveSibling("extra"))
        deny("$label/extra-entry", "unexpected tree entry") { managed.verify(dir) }
        Files.delete(extra)
        Files.delete(file)
        deny("$label/missing-file", "incomplete tree") { managed.verify(dir) }
        Files.createDirectory(file)
        deny("$label/directory-as-file", "invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        val copy = Files.write(scratch.resolve("sibling-$label"), bytes)
        Files.createSymbolicLink(file, copy)
        deny("$label/linked-file", "invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        Files.createLink(file, copy)
        deny("$label/hard-linked-file", "invalid tree file") { managed.verify(dir) }
        Files.delete(file)
        Files.write(file, bytes)
        Files.setLastModifiedTime(file.parent, parentStamp)
        Files.setLastModifiedTime(file, stamp)
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        deny("$label/file-mode", "tree metadata mismatch") { managed.verify(dir) }
        Files.setPosixFilePermissions(file, mode)
        Files.setLastModifiedTime(file, FileTime.fromMillis(stamp.toMillis() + 2000))
        deny("$label/file-time", "tree metadata mismatch") { managed.verify(dir) }
        Files.write(file, bytes.copyOf(1))
        Files.setLastModifiedTime(file, stamp)
        deny("$label/file-length", "tree length mismatch") { managed.verify(dir) }
        Files.write(file, bytes.reversedArray())
        Files.setLastModifiedTime(file, stamp)
        deny("$label/file-digest", "tree digest mismatch") { managed.verify(dir) }
        Files.write(file, bytes)
        Files.setLastModifiedTime(file, stamp)
        managed.verify(dir)
        passed += "$label/restored"
    }
    check(denied > 0)
    println("TREE TESTS rejected=$denied restored=${Target.entries.size}")
    return passed
}
