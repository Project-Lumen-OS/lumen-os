// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Files, paths and git of a checkout, with the meaning the ported Python tools gave them (os.path, shutil). */
object Tree {
    /** git -C ROOT ARGS: its standard output; red (ToolError) on a non-zero exit, with git's own message. */
    fun git(root: File, vararg args: String): String = String(gitBytes(root, *args), Charsets.UTF_8)

    fun gitBytes(root: File, vararg args: String): ByteArray {
        val r = exec(listOf("git", "-C", root.path) + args, null)
        if (r.rc != 0) throw ToolError("git ${args.joinToString(" ")} exited ${r.rc}: ${String(r.err, Charsets.UTF_8).trim()}")
        return r.out
    }

    /** git -C ROOT ARGS whatever its exit (git worktree list in a tree that is not a checkout: empty). */
    fun gitLoose(root: File, vararg args: String): String =
        String(exec(listOf("git", "-C", root.path) + args, null).out, Charsets.UTF_8)

    class Result(val rc: Int, val out: ByteArray, val err: ByteArray)

    /** Runs CMD (in DIR, else here) to its end: exit code, standard output and error. */
    fun exec(cmd: List<String>, dir: File?, env: Map<String, String> = emptyMap()): Result {
        val pb = ProcessBuilder(cmd)
        if (dir != null) pb.directory(dir)
        pb.environment().putAll(env)
        val p = pb.start()
        p.outputStream.close()
        var err = ByteArray(0)
        val t = Thread { err = p.errorStream.readBytes() }
        t.start()
        val out = p.inputStream.readBytes()
        t.join()
        return Result(p.waitFor(), out, err)
    }

    /** Every path git tracks in ROOT (git ls-files -z), relative to ROOT. */
    fun tracked(root: File): Set<String> =
        String(gitBytes(root, "ls-files", "-z"), Charsets.UTF_8).split('\u0000').toSet()

    /** The sha256 of a file, lower-case hex. */
    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** A regular file (a link to one counts), as os.path.isfile. */
    fun isFile(f: File): Boolean = f.isFile

    /** A link, broken or not, as os.path.islink. */
    fun isLink(f: File): Boolean = Files.isSymbolicLink(f.toPath())

    /** Something at that path, a broken link too, as os.path.lexists. */
    fun lexists(f: File): Boolean = Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)

    /**
     * shutil.copy2 as the tools used it: the folder of DST made, a file or link at DST removed first, then the
     * content of SRC (a link followed) with its permission bits and times.
     */
    fun copy(src: File, dst: File) {
        val parent = dst.absoluteFile.parentFile
        if (parent != null) Files.createDirectories(parent.toPath())
        if (lexists(dst)) Files.delete(dst.toPath())
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
    }

    /** os.path.normpath (POSIX): no empty, "." or resolvable ".." parts; "." for an empty path. */
    fun normpath(path: String): String {
        if (path.isEmpty()) return "."
        val initial = when {
            path.startsWith("//") && !path.startsWith("///") -> 2
            path.startsWith("/") -> 1
            else -> 0
        }
        val parts = ArrayList<String>()
        for (c in path.split('/')) {
            if (c.isEmpty() || c == ".") continue
            if (c != ".." || (initial == 0 && parts.isEmpty()) || (parts.isNotEmpty() && parts.last() == "..")) parts.add(c)
            else if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
        }
        val s = "/".repeat(initial) + parts.joinToString("/")
        return s.ifEmpty { "." }
    }

    /** os.path.join of two POSIX parts: B when it is absolute, else A/B (no slash doubled). */
    fun join(a: String, b: String): String = when {
        b.startsWith("/") -> b
        a.isEmpty() || a.endsWith("/") -> a + b
        else -> "$a/$b"
    }

    /** os.path.abspath: the path from the current folder, normalized (links not resolved). */
    fun abspath(path: String): String =
        normpath(if (path.startsWith("/")) path else join(File("").absolutePath, path))

    /** os.path.expanduser of ~ and ~/... (the home of this user). */
    fun expanduser(path: String): String {
        val home = System.getProperty("user.home")
        return when {
            path == "~" -> home
            path.startsWith("~/") -> home.trimEnd('/') + path.substring(1)
            else -> path
        }
    }

    /** os.path.relpath(PATH, START) of two paths. */
    fun relpath(path: String, start: String): String {
        val a = abspath(path).split('/').filter { it.isNotEmpty() }
        val b = abspath(start).split('/').filter { it.isNotEmpty() }
        var i = 0
        while (i < a.size && i < b.size && a[i] == b[i]) i++
        val rel = List(b.size - i) { ".." } + a.drop(i)
        return if (rel.isEmpty()) "." else rel.joinToString("/")
    }

    /**
     * os.walk(TOP) top-down without following linked folders, each folder's entries sorted by name: (folder, its
     * sub-folders, its files); a link to a folder is a sub-folder that is not entered, any other entry a file.
     */
    fun walk(top: File): Sequence<Triple<File, List<String>, List<String>>> = sequence {
        if (!top.isDirectory) return@sequence
        val names = top.list()?.sorted() ?: return@sequence
        val dirs = names.filter { File(top, it).isDirectory }
        val files = names.filter { !File(top, it).isDirectory }
        yield(Triple(top, dirs, files))
        for (d in dirs) {
            val f = File(top, d)
            if (!isLink(f)) yieldAll(walk(f))
        }
    }

    /** A list of strings as Python prints one: ['a', 'b']. */
    fun pyList(items: Iterable<String>): String = items.joinToString(", ", "[", "]") { "'" + it + "'" }
}
