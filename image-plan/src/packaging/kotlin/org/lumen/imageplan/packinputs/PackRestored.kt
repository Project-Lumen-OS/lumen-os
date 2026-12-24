// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.RestoredBase
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.treebind.TreeBindRoot

/**
 * What stands behind one node of a restored stage. [word] is written in grounds.tsv, and [kinds] are the types of nodes that can have
 * it, as in inventory.tsv. There is no word for a node whose ground nobody knows.
 */
internal enum class RestoredGround(val word: String, private val kinds: String) {
    /** A directory of the staged tree that is still there. */
    DIRECTORY("directory", "d"),
    /** Written by the run itself and by nothing after it. */
    RUN("run", "fl"),
    /** The same, but only root can read it. The list of a later run says its digest. */
    RUN_UNREAD("run-unread", "f"),
    /** A later run wrote it again with the same bytes or the same target. */
    REWRITTEN("rewritten", "fl"),
    /** A later run wrote something else. It was made again from the commands and inputs of the run. */
    MADE_AGAIN("made-again", "f"),
    /** The program that packs adds this directory to every file system. */
    PACKER("packer", "d");

    fun fits(path: String, payload: Payload) = when (payload) {
        Payload.Directory -> 'd' in kinds && (this == PACKER) == (path == "lost+found")
        is Payload.Regular -> 'f' in kinds
        is Payload.Symlink -> 'l' in kinds
    }
}

/**
 * What the records of a RESTORED_STAGE have beside those of a build stage. The origin is accepted by a [decision] and not by a
 * document of the build: the list that the run wrote before it packed is lost, and [missing] says so. In its place are
 *
 *     grounds.tsv      path ground     one row for every node of inventory.tsv, with a word of [RestoredGround]
 *     run-names.txt    the names of all files and links below the system directory, one in a line, as the run itself wrote them
 *
 * and in origin.tsv, with its SHA-256, a row for each of [required] and a row "again/<name>" for everything that was made again. Every
 * document of the run that is lost has a row "missing/<name>" without a SHA-256, and "again/<name>" is what stands in its place, for the
 * build list "restored-list".
 *
 * [proofs] is the SHA-256 of origin.tsv without its row "inventory", which is compared with the file itself. The digests
 * in it are the only trace of documents that are not here, so restored-bases.tsv has to name the same text.
 */
internal class PackRestored private constructor(val decision: String, val proofs: String, val grounds: Map<String, RestoredGround>, val names: Set<String>, val missing: Map<String, String>) {
    val counts = RestoredGround.entries.associateWith { ground -> grounds.values.count { it == ground } }

    companion object {
        const val LIST = "restored-list"
        const val NAMES = "run-names.txt"
        private const val PACKING = "second-packing"
        private const val AGAIN = "again/"
        const val MISSING_ROW = "missing/"
        private const val BUILD_LIST_FILE = "installed-files.json"
        private val groundsTable = PackTable("grounds.tsv", 2..PackBase.MAX_NODES, "path", "ground")
        /** Files of the records that no other origin has. */
        val documents = setOf(groundsTable.name, NAMES)
        private val required = listOf(groundsTable.name, NAMES, LIST, PACKING, "$PACKING-compared")
        val decision = Regex("[A-Z0-9]+(-[A-Z0-9]+)+")

        /** [sums] gets the digests of both files. Every refusal here is about the records alone, no list, tree or image is read. */
        fun read(directory: Path, decision: String, proofs: String, image: String, root: TreeBindRoot, nodes: List<PackNode>, evidence: List<PackEvidence>, missing: Map<String, String>, sums: MutableMap<String, String>): PackRestored {
            val named = evidence.associate { it.name to it.sha256 }
            for (name in required) demand(name in named, ROWS, "origin.tsv needs the row $name of a restored stage")
            demand(PackBase.BUILD_LIST !in named, RESTORED_LIST, "origin.tsv calls a list ${PackBase.BUILD_LIST}, and the stage is a restored one")
            demand(BUILD_LIST_FILE in missing, ROWS, "origin.tsv needs the row $MISSING_ROW$BUILD_LIST_FILE of a restored stage")
            for (name in missing.keys - BUILD_LIST_FILE) demand("$AGAIN$name" in named, ROWS, "origin.tsv needs the row $AGAIN$name in the place of a lost document")
            demand(named[PACKING] != image, RESTORED_PACKING, "the second packing is the image itself")

            val (rows, sum) = groundsTable.read(directory)
            val (lines, namesSum) = names(directory)
            for ((name, found) in listOf(groundsTable.name to sum, NAMES to namesSum)) {
                sums[name] = found
                demand(named[name] == found, EVIDENCE_DOCUMENT, "origin.tsv is about another $name")
            }
            val grounds = rows.map { row ->
                val path = row.text("path", PackBase.path)
                (if (path == ".") "" else path) to (RestoredGround.entries.singleOrNull { it.word == row.text("ground", word) } ?: row.refuse(VALUE, "ground"))
            }
            groundsTable.sorted(grounds.map { it.first })
            val byPath = grounds.toMap()
            for ((index, entry) in nodes.withIndex()) {
                val ground = byPath[entry.path] ?: throw PackInputsRefused(GROUND_MISSING, "inventory.tsv line ${index + 2} is a node without a ground", entry.path)
                demand(ground.fits(entry.path, entry.node.payload), GROUND_KIND, "inventory.tsv line ${index + 2} cannot have the ground ${ground.word}", entry.path)
            }
            (byPath.keys - nodes.map { it.path }.toSet()).firstOrNull()?.let { throw PackInputsRefused(GROUND_EXTRA, "grounds.tsv has a node that inventory.tsv does not name", it) }
            demand(byPath.values.none { it == RestoredGround.MADE_AGAIN } || named.keys.any { it.startsWith(AGAIN) && it != AGAIN && it.removePrefix(AGAIN) !in missing }, ROWS, "origin.tsv needs a row $AGAIN for the files that were made again")

            // The names are the one thing about all files and links that the run itself left in writing.
            val below = if (root.prefix.isEmpty()) "" else root.prefix + "/"
            val placed = nodes.filter { it.node.payload != Payload.Directory && it.path.startsWith(below) }.map { it.path.removePrefix(below) }.toSet()
            (placed - lines).firstOrNull()?.let { throw PackInputsRefused(RUN_NAME, "$NAMES lacks a file or link of inventory.tsv", below + it) }
            (lines - placed).firstOrNull()?.let { throw PackInputsRefused(RUN_NAME, "$NAMES has a name that is no file or link of inventory.tsv", below + it) }
            return PackRestored(decision, proofs, byPath, lines, missing)
        }

        private val word = Regex("[a-z-]+")

        private fun names(directory: Path): Pair<Set<String>, String> {
            val (lines, sum) = PackTable.lines(directory, NAMES, PackBase.MAX_NODES)
            val names = mutableSetOf<String>()
            for ((index, name) in lines.withIndex()) {
                demand(name.length <= PackBase.MAX_PATH && PackBase.path.matches(name) && PackBase.direct(name), VALUE, "$NAMES line ${index + 1}")
                demand(names.add(name), DUPLICATE, "$NAMES line ${index + 1}", name)
            }
            return names to sum
        }
    }
}

/**
 * One row of restored-bases.tsv: what a decision, made elsewhere, accepts for exactly one image. [list] is the restored list, [lost] are
 * all documents of the run that are missing, [counts] the nodes of each ground, and [proofs] the digest of everything that origin.tsv names.
 */
internal class RestoredRow(val base: String, val accepted: RestoredBase, val list: String, val lost: Set<String>, val counts: Map<RestoredGround, Int>, val proofs: String)

/**
 * restored-bases.tsv of the module. The list of the build is lost for each image in it. So such an image can have a restored stage, with
 * the decision, the list, the lost documents, the counts and the proofs of its row, and never a build stage. Every other image can never have a restored one.
 */
internal class RestoredBases private constructor(private val rows: List<RestoredRow>) {
    val accepted = rows.map { it.accepted }
    val names = rows.associate { it.base to it.accepted }

    /** An inventory that was only read from its image is refused by InputReceipt, with or without a row here. */
    fun require(base: PackBase) {
        val row = rows.singleOrNull { it.accepted.imageSha256 == base.ground.image }
        val restored = base.restored
        if (base.origin == InventoryOrigin.BUILD_STAGE) {
            demand(row == null, RESTORED_BASE, "the list of the build of this image is lost, so the image has no build stage")
            demand(base.evidence.none { own -> own.name == PackBase.BUILD_LIST && rows.any { it.list == own.sha256 } }, RESTORED_LIST, "origin.tsv calls a restored list ${PackBase.BUILD_LIST}")
        }
        if (restored == null) return
        demand(row != null, RESTORED_BASE, "no decision accepts a restored stage of this image")
        demand(row!!.accepted.sourceId == base.ground.source, RESTORED_BASE, "the decision ${row.accepted.decision} is about other sources")
        demand(row.accepted.decision == restored.decision, RESTORED_BASE, "origin.tsv names another decision than the one about this image")
        demand(base.evidence.single { it.name == PackRestored.LIST }.sha256 == row.list, RESTORED_LIST, "origin.tsv names another restored list than the accepted one")
        demand(restored.missing.keys == row.lost, RESTORED_LOST, "origin.tsv names other documents as missing than the decision does")
        for ((ground, count) in restored.counts) demand(count == row.counts[ground], GROUND_COUNT, "grounds.tsv has $count nodes with the ground ${ground.word}, and ${row.counts[ground]} are accepted")
        // The last one, because it only says that something differs: a swapped ground, another second packing or another sentence.
        demand(restored.proofs == row.proofs, RESTORED_PROOFS, "origin.tsv names other proofs than the ones that the decision is about")
    }

    companion object {
        private val table = PackTable("restored-bases.tsv", 0..100, "base", "image", "source", "decision", PackRestored.LIST, "missing", *RestoredGround.entries.map { it.word }.toTypedArray(), "proofs")
        private val name = Regex("[a-z][a-z0-9_]*")
        private val sha256 = Regex("[0-9a-f]{64}")
        private val source = Regex("[A-Za-z0-9][A-Za-z0-9.-]*")
        private val documents = Regex("[A-Za-z0-9][A-Za-z0-9_.-]*(,[A-Za-z0-9][A-Za-z0-9_.-]*)*")

        fun load(module: Path): RestoredBases {
            val rows = table.read(module).first.map { row ->
                RestoredRow(row.text("base", name), RestoredBase(row.text("image", sha256), row.text("source", source), row.text("decision", PackRestored.decision)),
                    row.text(PackRestored.LIST, sha256), row.text("missing", documents).split(',').toSet(), RestoredGround.entries.associateWith { row.id(it.word) }, row.text("proofs", sha256))
            }
            table.sorted(rows.map { it.base })
            for (key in listOf<(RestoredRow) -> String>({ it.accepted.imageSha256 }, { it.list })) demand(rows.distinctBy(key).size == rows.size, DUPLICATE, "${table.name} has an image or a list twice")
            return RestoredBases(rows)
        }
    }
}
