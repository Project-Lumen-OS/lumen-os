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
 * space there ends before the first dozen images. The files of a check go first when the store is full, those of a release only after [KEEP].
 */
internal class ImageStore(private val root: Path, private val limitMib: Long, private val now: () -> Instant = Instant::now) {
    init { need(root.isAbsolute && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, "the store of the images is missing or linked") }

    private class Kept(val file: Path, val note: Path, val size: Long, val kind: Kind, val since: Instant)

    fun file(sha256: String): Path = root.resolve("$sha256.img").also { need(sha256.matches(SHA), "not a digest") }

    /** Puts [image] there and says whether it is there now. A store without room keeps what it has, and the image is made again by whoever needs it. */
    fun put(image: Path, seen: Seen, kind: Kind, model: String): Boolean {
        val to = file(seen.sha256)
        val note = to.resolveSibling("${seen.sha256}.tsv")
        if (!Files.exists(to, NOFOLLOW_LINKS) || look(to) != seen) {
            if (!makeRoom(seen.size)) return false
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

    private fun makeRoom(size: Long): Boolean {
        val limit = limitMib shl 20
        val kept = Files.list(root).use { it.toList() }.filter { "${it.fileName}".endsWith(".tsv") && !"${it.fileName}".startsWith(".") }.mapNotNull { note ->
            val file = note.resolveSibling("${note.fileName}".removeSuffix(".tsv") + ".img")
            // Another computer may take it away meanwhile.
            try { Table.read(NOTE, note).let { Kept(file, note, Files.size(file), Kind.valueOf(it.one("kind")), Instant.ofEpochSecond(it.one("since").toLong())) } } catch (_: Exception) { null }
        }
        var used = kept.sumOf { it.size }
        val open = kept.filter { it.kind == Kind.CHECK || Duration.between(it.since, now()) > KEEP }.sortedWith(compareBy({ it.kind }, { it.since }))
        if (size > limit || used - open.sumOf { it.size } + size > limit) return false
        for (one in open) if (used + size > limit) { Files.deleteIfExists(one.file); Files.deleteIfExists(one.note); used -= one.size }
        return Files.getFileStore(root).usableSpace > size + (RESERVE_MIB shl 20)
    }

    companion object {
        private const val NOTE = "imagestore-v1"
        /** The first stage of a release copies its images out of here. All models are 26 GB, so two waves in one week have to fit, one behind the other. */
        val KEEP: Duration = Duration.ofDays(3)
        /** What stays free on the disk of the store whatever its limit is. */
        private const val RESERVE_MIB = 16_384L

        fun of(env: Map<String, String>): ImageStore? = env["LUMEN_IMAGE_STORE"]?.takeIf { it.isNotBlank() }?.let { place ->
            ImageStore(Path.of(place), env["LUMEN_IMAGE_STORE_MIB"]?.let { it.toLongOrNull()?.takeIf { size -> size > 0 } ?: refuse("LUMEN_IMAGE_STORE_MIB is a number") } ?: 40_960)
        }
    }
}
