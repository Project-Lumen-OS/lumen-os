// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.copyTo
import kotlin.io.path.createParentDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/** The files of the repository, by their path from its root. While a planted fault is asked about ([Faults]) its file is the broken one. */
object Tree {
    private val root: Path = Path.of(checkNotNull(System.getProperty("lumen.tree")) { "the test task does not say where the tree is: the plugin lumen.shell-test" })

    @Volatile internal var broken: Pair<String, Path>? = null

    /** What the tests have opened, so that a fault is only shown to those that read its file. */
    internal val opened: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun file(path: String): Path {
        opened += path
        return broken?.takeIf { it.first == path }?.second ?: root.resolve(path).also { check(it.exists()) { "$path is not in the tree" } }
    }

    fun text(path: String): String = file(path).readText()

    /** The files of [folder], by their path from the root. */
    fun files(folder: String): List<String> = Files.walk(root.resolve(folder)).use { all ->
        all.filter { it.isRegularFile() }.map { root.relativize(it).toString() }.sorted().toList()
    }

    /** Lays [folders] down below [to], each in its place, for a program that opens its neighbours by their path. */
    fun copy(to: Path, vararg folders: String) {
        for (path in folders.flatMap(::files)) file(path).copyTo(to.resolve(path).createParentDirectories(), overwrite = true)
    }
}
