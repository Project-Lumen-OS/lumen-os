// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant

/**
 * The finished images of all computers, each one under its SHA-256, in LUMEN_IMAGE_STORE. The artifacts of GitHub have only the records about them: the
 * space there ends before the first dozen images. When the store is full, the files of a check go first, and then those of a trial or a release that are older than [KEEP] or have a newer image of
 * their model beside them, which is no check: so one wave of all models always finds room behind another one, on the same day too. [usable] is what the disk has free, in bytes.
 */
internal class ImageStore(private val root: Path, private val limitMib: Long, private val usable: () -> Long = { Files.getFileStore(root).usableSpace }, private val now: () -> Instant = Instant::now) {
    init { need(root.isAbsolute && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, "the store of the images is missing or linked") }

    private class Kept(val file: Path, val note: Path, val model: String, val size: Long, val kind: Kind, val since: Instant)

    fun file(sha256: String): Path = root.resolve("$sha256.img").also { need(sha256.matches(SHA), "not a digest") }

    /**
     * Puts [image] there and says whether it is there now. A store without room keeps what it has, and the image is made again by whoever needs it. With [ahead] the images of checks go as long as the disk
     * has not so many MiB free for what comes behind this one.
     */
    fun put(image: Path, seen: Seen, kind: Kind, model: String, ahead: Long = 0): Boolean {
        val to = file(seen.sha256)
        val note = to.resolveSibling("${seen.sha256}.tsv")
        if (!Files.exists(to, NOFOLLOW_LINKS) || look(to) != seen) {
            if (!makeRoom(seen.size, kind, model, ahead shl 20)) return false
            place(to) { draft ->
                Files.copy(image, draft)
                need(look(draft) == seen, "the store of the images has written something else than $model")
            }
        }
        // The same bytes may be a check first and a release later. Then they are kept as a release.
        val before = if (Files.exists(note)) Kind.valueOf(Table.read(NOTE, note).one("kind")) else Kind.CHECK
        place(note) { draft -> Files.writeString(draft, Table(NOTE, listOf(listOf("model", model), listOf("kind", maxOf(before, kind).name), listOf("size", "${seen.size}"), listOf("since", "${now().epochSecond}"))).text) }
        return true
    }

    /** Several computers may write the same name at once, two runs with one image do that. Each has a draft of its own, and the last move stays. */
    private fun place(to: Path, write: (Path) -> Unit) {
        val draft = to.resolveSibling(".${java.util.UUID.randomUUID()}.draft")
        try {
            write(draft)
            Files.setPosixFilePermissions(draft, PosixFilePermissions.fromString("rw-r--r--")) // whoever signs has an account of his own
            Files.move(draft, to, ATOMIC_MOVE)
        } finally { Files.deleteIfExists(draft) }
    }

    private fun kept(): List<Kept> = Files.list(root).use { it.toList() }.filter { "${it.fileName}".endsWith(".tsv") && !"${it.fileName}".startsWith(".") }.mapNotNull { note ->
        val file = note.resolveSibling("${note.fileName}".removeSuffix(".tsv") + ".img")
        // Another computer may take it away meanwhile.
        try { Table.read(NOTE, note).let { Kept(file, note, it.one("model"), Files.size(file), Kind.valueOf(it.one("kind")), Instant.ofEpochSecond(it.one("since").toLong())) } } catch (_: Exception) { null }
    }

    /** What the images of checks take there, all of which may go for a release, in MiB. */
    fun checksMib(): Long = kept().filter { it.kind == Kind.CHECK }.sumOf { it.size } shr 20

    private fun makeRoom(size: Long, kind: Kind, model: String, ahead: Long): Boolean {
        val limit = limitMib shl 20
        val kept = kept()
        /** Whether another image has come behind [one] that takes its place, or is coming now. */
        fun followed(one: Kept) = kind != Kind.CHECK && one.model == model || kept.any { it.model == one.model && it.kind != Kind.CHECK && it.since > one.since }
        var used = kept.sumOf { it.size }
        val open = kept.filter { it.kind == Kind.CHECK || Duration.between(it.since, now()) > KEEP || followed(it) }.sortedWith(compareBy({ it.kind }, { it.since }))
        if (size > limit || used - open.sumOf { it.size } + size > limit) return false
        for (one in open) if (used + size > limit || one.kind == Kind.CHECK && usable() < ahead + size) { Files.deleteIfExists(one.file); Files.deleteIfExists(one.note); used -= one.size }
        return usable() > size + (RESERVE_MIB shl 20)
    }

    companion object {
        private const val NOTE = "imagestore-v1"
        /** The first stage of a release copies its images out of here, and `trialUpdate` takes the image of a trial. */
        val KEEP: Duration = Duration.ofDays(3)
        /** What stays free on the disk of the store whatever its limit is. */
        private const val RESERVE_MIB = 16_384L

        fun of(env: Map<String, String>): ImageStore? = env["LUMEN_IMAGE_STORE"]?.takeIf { it.isNotBlank() }?.let { place ->
            ImageStore(Path.of(place), env["LUMEN_IMAGE_STORE_MIB"]?.let { it.toLongOrNull()?.takeIf { size -> size > 0 } ?: refuse("LUMEN_IMAGE_STORE_MIB is a number") } ?: 40_960)
        }
    }
}
