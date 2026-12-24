// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.lumen.imageplan.ProjectionMetadataAudit.Issue
import org.lumen.imageplan.ProjectionMetadataAudit.Staging
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions.fromString

/** Perturb only temporary copies; never edit a published tree or its index. */
internal object ProjectionMetadataAuditTest {
    fun exercise(published: Path, scratch: Path, pin: String, staging: Staging, exact: ProjectionMetadataAudit.Result, layouts: List<AppLayout>) {
        check(exact.inventorySha256 == pin && exact.inventoryRows == layouts.sumOf { it.entries.size } && exact.pairs == layouts.size)
        check(exact.files > 0 && exact.directories >= exact.pairs)
        check(listOf(exact.uidDeclarations, exact.gidDeclarations, exact.labelDeclarations).all { count -> count == layouts.sumOf { layout -> layout.entries.count { it.attributes.label != null } } })
        check(exact.imageInodes == ProjectionMetadataAudit.ImageInodes.NOT_TESTED)
        println("exact rows=${exact.inventoryRows} pairs=${exact.pairs} files=${exact.files} dirs=${exact.directories} declarations=${exact.uidDeclarations}/${exact.gidDeclarations}/${exact.labelDeclarations} image=${exact.imageInodes}")

        val rejected = linkedSetOf<String>()
        fun reject(name: String, want: Issue, f: () -> Unit) {
            val err = runCatching(f).exceptionOrNull()
            check(err is ProjectionMetadataAudit.Mismatch && err.issue == want) { "$name expected $want got ${err?.javaClass?.simpleName}:$err" }
            check(rejected.add(name))
            println("reject $name $want")
        }
        fun dir(path: Path): Path = Files.createDirectory(path, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(fromString("rwx------")))
        fun envelope(name: String): Path {
            val root = dir(scratch.resolve(name))
            dir(root.resolve("trees"))
            Files.copy(published.resolve("inventory.tsv"), root.resolve("inventory.tsv"))
            Files.setPosixFilePermissions(root.resolve("inventory.tsv"), fromString("rw-------"))
            return root
        }
        fun verify(p: Path) = ProjectionMetadataAudit.verify(p, pin, staging)
        val extra = envelope("extra")
        dir(extra.resolve("extra"))
        reject("extra-envelope-child", Issue.ENVELOPE) { verify(extra) }
        val missing = envelope("missing")
        Files.delete(missing.resolve("inventory.tsv"))
        reject("missing-index", Issue.ENVELOPE) { verify(missing) }
        val symlink = envelope("index-symlink")
        val target = scratch.resolve("identical-index.tsv")
        Files.move(symlink.resolve("inventory.tsv"), target)
        Files.createSymbolicLink(symlink.resolve("inventory.tsv"), target)
        reject("index-symlink-same-bytes", Issue.KIND) { verify(symlink) }
        val hardlink = envelope("index-hardlink")
        Files.createLink(scratch.resolve("index-alias.tsv"), hardlink.resolve("inventory.tsv"))
        reject("index-hardlink-same-bytes", Issue.LINK_COUNT) { verify(hardlink) }
        val linkedTrees = envelope("collection-symlink")
        val saved = dir(scratch.resolve("empty-target"))
        Files.delete(linkedTrees.resolve("trees"))
        Files.createSymbolicLink(linkedTrees.resolve("trees"), saved)
        reject("collection-symlink", Issue.KIND) { verify(linkedTrees) }
        val badMode = envelope("index-mode")
        Files.setPosixFilePermissions(badMode.resolve("inventory.tsv"), fromString("rw-r--r--"))
        reject("index-mode", Issue.MODE) { verify(badMode) }
        val rootMode = envelope("root-mode")
        Files.setPosixFilePermissions(rootMode, fromString("rwxr-x---"))
        reject("root-mode", Issue.MODE) { verify(rootMode) }
        val collectionMode = envelope("collection-mode")
        Files.setAttribute(collectionMode.resolve("trees"), "unix:mode", 0x3c0)
        reject("collection-special-bit", Issue.MODE) { verify(collectionMode) }
        for ((column, name) in listOf(8 to "uid", 9 to "gid", 10 to "selinux")) {
            val edited = envelope("index-$name")
            val index = edited.resolve("inventory.tsv")
            val text = Files.readString(index)
            val lines = text.dropLast(1).split('\n').toMutableList()
            val i = lines.indexOfFirst { it.split('\t')[column] != "-" }
            val row = lines[i].split('\t').toMutableList()
            row[column] = "-"
            lines[i] = row.joinToString("\t")
            Files.writeString(index, lines.joinToString("\n", postfix = "\n"))
            reject("declaration-$name", Issue.INVENTORY) { verify(edited) }
        }
        reject("unexpected-host-uid", Issue.OWNER) {
            ProjectionMetadataAudit.verify(published, pin, staging.copy(uid = staging.uid xor 1))
        }
        reject("unexpected-host-gid", Issue.OWNER) {
            ProjectionMetadataAudit.verify(published, pin, staging.copy(gid = staging.gid xor 1))
        }
        val noPairs = envelope("empty-collection")
        reject("missing-pairs", Issue.TREE_SET) { verify(noPairs) }
        val extraPair = envelope("extra-pair")
        dir(extraPair.resolve("trees/extra-pair"))
        reject("unexpected-pair", Issue.TREE_SET) { verify(extraPair) }
        val firstPair = Files.newBufferedReader(published.resolve("inventory.tsv")).use {
            val row = it.readLine().split('\t')
            "${row[0]}-${row[1]}"
        }
        val epoch = java.nio.file.attribute.FileTime.from(java.time.Instant.ofEpochSecond(946684800))
        fun pairFixture(name: String): Pair<Path, Path> {
            val root = envelope(name)
            val pair = dir(root.resolve("trees").resolve(firstPair))
            Files.setPosixFilePermissions(pair, fromString("rwxr-xr-x"))
            Files.setLastModifiedTime(pair, epoch)
            return root to pair
        }
        val (mtRoot, mtPair) = pairFixture("pair-mtime")
        Files.setLastModifiedTime(mtPair, java.nio.file.attribute.FileTime.fromMillis(epoch.toMillis() + 1))
        reject("pair-mtime", Issue.MTIME) { verify(mtRoot) }
        val (modeRoot, modePair) = pairFixture("pair-mode")
        Files.setAttribute(modePair, "unix:mode", 0x3ed)
        reject("pair-special-bit", Issue.MODE) { verify(modeRoot) }
        val (linkRoot, linkPair) = pairFixture("pair-link")
        Files.delete(linkPair)
        Files.createSymbolicLink(linkPair, saved)
        reject("pair-symlink", Issue.KIND) { verify(linkRoot) }
        val (subRoot, subPair) = pairFixture("extra-inside-pair")
        dir(subPair.resolve("audit-extra"))
        Files.setLastModifiedTime(subPair, epoch)
        reject("extra-inside-pair", Issue.TREE_SET) { verify(subRoot) }
        check(rejected.size == 19)
        println("PROJECTION METADATA rejected=${rejected.size} declarations=${exact.uidDeclarations}/${exact.gidDeclarations}/${exact.labelDeclarations}")
    }
}
