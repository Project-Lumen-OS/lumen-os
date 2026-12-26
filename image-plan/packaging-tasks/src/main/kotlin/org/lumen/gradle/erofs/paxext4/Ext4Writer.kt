// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.time.Duration
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.ToolRun
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.launch
import org.lumen.gradle.erofs.paxpack.PaxErofsBounds
import org.lumen.gradle.erofs.regular

/** One image that every check accepted, still in the stage. */
internal class Ext4Written(val image: Path, val sha256: String, val nodes: Int, val files: Int, val capabilities: Int, val freeBlocks: Long, val report: String)

/**
 * The way from an archive to an ext4 image, without root and without a mount:
 *
 * 1. the nodes are staged as plain files and links, see ext4Tree
 * 2. mke2fs -d makes an image that is large enough
 * 3. debugfs sets owner, mode, label and capability of every node, and the superblock says how much is used by now
 * 4. both of them again, for an image of exactly that size and the reserve
 * 5. e2fsck reads the image and changes nothing
 *
 * All of it happens twice, each time in a directory of its own and from a tree of its own. Then a separate reader takes over.
 */
/** [budget] is the most bytes that the image may have. */
internal class Ext4Writer(private val order: Ext4Order, private val programs: Ext4Programs, private val reader: String, private val budget: Long = MOST_IMAGE) {
    init { require(budget > 0) { "No budget of $budget bytes for an image" } }


    fun write(scratch: Scratch, archive: Path, archiveSha256: String, items: List<Ext4Item>): Ext4Written {
        require(hash(archive) == archiveSha256) { "Not the archive that was handed over" }
        val configuration = Files.writeString(scratch.dir.resolve("mke2fs.conf"), Ext4Tool.CONFIGURATION, CREATE_NEW, WRITE)
        val variables = Ext4Tool.variables(configuration, order.epochSeconds)
        val (maker, editor, checker) = programs.all.map { Ext4Tool(it, programs.limit, variables, programs.library) }
        // Empty for the pinned programs. A result that was made by another one says so itself.
        val standIns = programs.all.zip(listOf(maker, editor, checker)).map { (pin, tool) -> Triple(pin.name, pin.sha, tool.verifyIdentity()) }.filter { it.second != it.third }
        for (tool in listOf(maker, editor, checker)) tool.verifyVersion(scratch)

        val (first, second) = listOf("a", "b").map { name ->
            run(scratch.nested("run-$name"), archive, items, maker, editor, checker).also {
                check(hash(archive) == archiveSha256) { "The archive was changed while it was packed" }
            }
        }
        check(first.size == second.size && Files.mismatch(first.image, second.image) == -1L) { "Two runs wrote different images: ${hash(first.image)} and ${hash(second.image)}" }
        Files.delete(second.image) // room for whoever comes next

        val sha256 = hash(first.image)
        val seen = read(scratch.nested("reader"), first.image)
        check(seen.sha256 == sha256) { "The separate reader read another image" }
        val bytes = Files.size(first.image)
        check(bytes == seen.blocks * Ext4Order.BLOCK) { "The image is longer than its file system" }
        seen.requireOrder(order, bytes)
        val files = seen.requireNodes(first.items)
        val capabilities = first.items.count { it.capability != 0uL }
        val report = buildString {
            appendLine("archiveSha256=$archiveSha256\nimageSha256=$sha256\nimageBytes=$bytes\nimageBudget=$budget")
            for (pin in programs.all + programs.library) appendLine("${pin.name}Sha256=${pin.sha}")
            for ((name, _, ran) in standIns) appendLine("standIn.${name}Sha256=$ran")
            appendLine("version=$E2FS_VERSION\narguments=${order.mke2fsArguments("tree", "image", first.size).joinToString(" ")}")
            appendLine("epoch=${order.epochSeconds}\nuuid=${order.uuid}\nhashSeed=${order.hashSeed}\nreserve=${order.reserve}")
            appendLine("blocks=${seen.blocks}\nfreeBlocks=${seen.freeBlocks}\ninodes=${seen.inodes}\nequalRuns=2\nequalNodes=${items.size}\nequalContents=$files\ncapabilities=$capabilities")
        }
        return Ext4Written(first.image, sha256, items.size, files, capabilities, seen.freeBlocks, report)
    }

    private class Run(val image: Path, val size: Ext4Size, val items: List<Ext4Item>)

    private fun run(own: Scratch, archive: Path, items: List<Ext4Item>, maker: Ext4Tool, editor: Ext4Tool, checker: Ext4Tool): Run {
        val tree = own.dir.resolve(TREE)
        val sized = ext4Tree(archive, items, tree, order.epochSeconds)
        fun make(size: Ext4Size): Path {
            require(size.blocks <= budget / Ext4Order.BLOCK) { "Image of ${size.blocks} blocks, at most ${budget / Ext4Order.BLOCK}" }
            maker.run(own, *order.mke2fsArguments(TREE, IMAGE, size).toTypedArray())
            return own.dir.resolve(IMAGE)
        }
        val values = Ext4Values(sized, own.dir)
        val commands = ext4Commands(sized, values.labels, values.capabilities)
        Files.write(own.dir.resolve(COMMANDS), commands, CREATE_NEW, WRITE)
        fun edit() = requireEdited(editor.run(own, "-w", "-f", COMMANDS, IMAGE), commands)

        val trial = make(Ext4Size.estimate(sized, order.reserve))
        edit() // an attribute that does not fit into its inode takes a block
        val size = Ext4Size.fitted(Ext4Used.of(trial), order.reserve)
        Files.delete(trial)
        val image = make(size)
        delete(tree)
        edit()

        // mke2fs leaves the last group out if it would have hardly more than its own tables. So did the one of the Android build.
        require(regular(image, singleLink = true).size().let { it % Ext4Order.BLOCK == 0L && it / Ext4Order.BLOCK in size.blocks - Ext4Size.LEAST_GROUP..size.blocks }) { "The image has another size than ordered" }
        val before = hash(image)
        requireClean(checker.run(own, "-f", "-n", IMAGE))
        check(hash(image) == before) { "e2fsck must not change image bytes" }
        return Run(image, size, sized)
    }

    /** debugfs ends with 0 whatever its commands came to. It says every command again, and anything between them is a complaint. */
    private fun requireEdited(run: ToolRun, commands: List<String>) {
        val said = Files.readAllLines(run.transcript, Charsets.ISO_8859_1)
        val wanted = listOf(DEBUGFS_HEAD) + commands.map { "debugfs: $it" }
        val other = programs.debugfs.anyVersion || programs.library.anyVersion
        val at = said.zip(wanted).withIndex().indexOfFirst { (index, both) -> both.first != both.second && !(index == 0 && other && both.first.startsWith("debugfs ")) }.takeIf { it >= 0 } ?: minOf(said.size, wanted.size)
        if (said.size != wanted.size || at < wanted.size) throw ToolFailure("debugfs did not do what it was told: ${said.getOrNull(at)?.take(200) ?: "it ended early"}", run.transcript)
    }

    /** Exit 0 alone also stands for an image that is only marked as clean, but -f reads all of it. Its five passes and one line are all that it may say. */
    private fun requireClean(run: ToolRun) {
        val said = Files.readAllLines(run.transcript, Charsets.ISO_8859_1).filter { it.isNotBlank() }
        val ok = said.size == PASSES + 2 && (1..PASSES).all { said[it].startsWith("Pass $it: ") } && SUMMARY.matches(said.last())
        if (!ok) throw ToolFailure("e2fsck found something: ${said.firstOrNull { !it.startsWith("Pass ") && !it.startsWith("e2fsck ") && !SUMMARY.matches(it) }?.take(200)}", run.transcript)
    }

    private fun read(own: Scratch, image: Path): Ext4Read {
        val table = own.dir.resolve("nodes.tsv")
        val java = Path.of(System.getProperty("java.home"), "bin", "java")
        val command = listOf("$java", "-Xmx512m", "-XX:ActiveProcessorCount=2", "-XX:-UsePerfData", "-cp", reader, READER, "$image", "$table")
        try {
            launch(own, "The separate reader", command, READ_LIMIT, "C.UTF-8")
        } catch (failure: ToolFailure) {
            val reason = failure.said().lines().firstOrNull { it.startsWith("REFUSED ") } ?: throw failure
            throw ToolFailure("The separate reader refused the image: ${reason.removePrefix("REFUSED ")}", failure.transcript)
        }
        return Ext4Read.of(Files.readString(table))
    }

    private fun delete(tree: Path) {
        Files.walkFileTree(tree, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Files.delete(file) }
            override fun postVisitDirectory(dir: Path, exc: java.io.IOException?) = FileVisitResult.CONTINUE.also { Files.delete(dir) }
        })
        check(Files.notExists(tree, NOFOLLOW_LINKS)) { "The staged tree is still there" }
    }

    companion object {
        const val MOST_ARCHIVE = 4L * 1024 * 1024 * 1024
        /** The one of a local EROFS image, for a model that has none of its own. */
        const val MOST_IMAGE = PaxErofsBounds.LOCAL_IMAGE
        private const val READER = "org.lumen.imageplan.ext4seen.Ext4SeenKt"
        private val READ_LIMIT = Duration.ofMinutes(5)
        private const val TREE = "tree"
        private const val IMAGE = "out.ext4"
        private const val COMMANDS = "commands"
        private const val PASSES = 5
        private val SUMMARY = Regex("/: [0-9]+/[0-9]+ files \\([0-9.]+% non-contiguous\\), [0-9]+/[0-9]+ blocks")
    }
}
