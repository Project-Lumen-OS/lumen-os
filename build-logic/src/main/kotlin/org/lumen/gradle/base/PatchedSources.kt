// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.gradle.api.GradleException
import org.lumen.gradle.erase
import org.lumen.gradle.inputs.InputStore

/**
 * The patches of a recipe over sources that are only read. Every changed file is a copy in `overrides`, which the container
 * mounts over the original. So one tree of sources serves every base.
 *
 *     overrides/<path>        the patched copy
 *     overrides.sha256        its SHA-256 as sha256sum writes it. The container checks it before the build, so sources without a patch are never built
 *
 * If a patch makes a file that the sources do not have, its directory is copied and mounted whole.
 * A copy that comes out as before keeps its time, so the next build of the same directory makes only what a changed patch touches.
 */
class PatchedSources(private val sources: File, private val out: File) {
    private val overrides = File(out, "overrides")
    private val list = File(out, "overrides.sha256")

    /** The places to mount, each a path below the source tree. */
    fun make(patches: List<Pair<String, File>>): List<String> {
        val new = File(out, "overrides.new")
        new.erase()
        list.delete()
        new.mkdirs()
        val directories = sortedSetOf<String>()
        for ((name, patch) in patches) {
            try {
                for (change in SourcePatch.parse(patch.readBytes()).files) apply(name, change, new, directories)
            } catch (e: PatchRefused) {
                throw GradleException("$name does not apply to $sources. ${e.message}")
            }
        }
        val paths = new.walk().filter { it.isFile }.map { it.relativeTo(new).path }.sorted().toList()
        for (path in paths) {
            val (now, before) = File(new, path) to File(overrides, path)
            if (before.isFile && Files.mismatch(now.toPath(), before.toPath()) == -1L) now.setLastModified(before.lastModified())
        }
        overrides.erase()
        Files.move(new.toPath(), overrides.toPath())
        list.writeText(paths.joinToString("") { "${InputStore.sha256(File(overrides, it))}  $it\n" })
        return mounts(directories, paths)
    }

    private fun apply(name: String, change: SourcePatch.FilePatch, new: File, directories: MutableSet<String>) {
        val (copy, original) = File(new, change.path) to File(sources, change.path)
        val directory = change.path.substringBeforeLast('/', "")
        if (!copy.isFile) {
            if (original.isFile) {
                copy.parentFile.mkdirs()
                Files.copy(original.toPath(), copy.toPath(), COPY_ATTRIBUTES)
                copy.setLastModified(System.currentTimeMillis())
            } else if (change.creates) {
                if (directory.isEmpty() || !File(sources, directory).isDirectory) throw GradleException("$name: ${change.path} is new, and its directory is not in $sources")
                if (directories.add(directory)) fill(File(sources, directory), File(new, directory))
            } else throw GradleException("$name: ${change.path} is not in $sources")
        } else if (change.creates) throw PatchRefused("${change.path}: the patch makes a file that is there already")
        copy.writeBytes(change.apply(if (copy.isFile) copy.readBytes() else ByteArray(0)))
    }

    companion object {
        /** The places that [make] names for these patches, without the sources: a patch that makes a file has its whole directory. */
        fun mounts(patches: List<Pair<String, File>>): List<String> {
            val changes = patches.flatMap { (_, file) -> SourcePatch.parse(file.readBytes()).files }
            return mounts(changes.filter { it.creates }.map { it.path.substringBeforeLast('/', "") }.toSortedSet(), changes.map { it.path }.distinct().sorted())
        }

        private fun mounts(directories: Set<String>, paths: List<String>) = directories.toList() + paths.filter { path -> directories.none { path.startsWith("$it/") } }
    }

    /** Copies [from] to [to] with its links as links, but leaves the files that a patch has changed already. */
    private fun fill(from: File, to: File) {
        Files.walk(from.toPath()).use { all ->
            for (path in all) {
                val target = to.toPath().resolve(from.toPath().relativize(path).toString())
                if (Files.isDirectory(path, NOFOLLOW_LINKS)) Files.createDirectories(target)
                else if (!Files.exists(target, NOFOLLOW_LINKS)) Files.copy(path, target, NOFOLLOW_LINKS, COPY_ATTRIBUTES, REPLACE_EXISTING)
            }
        }
    }
}
