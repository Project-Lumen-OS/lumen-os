// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Directories that a build makes for itself. Everything else below the root of a checkout is a source. */
private val made = setOf("build", ".gradle", ".kotlin", ".git")

/** Gradle makes "build" beside the script of a project. Anywhere else it is a name like any other, for a package too. */
private fun isMade(dir: Path) =
    "${dir.fileName}" in made && ("${dir.fileName}" != "build" || Files.exists(dir.resolveSibling("build.gradle.kts")))

/** Only starts a download of the distribution. A run here has that already, and a copy for another host leaves the JAR out. */
private const val WRAPPER = "gradle/wrapper/gradle-wrapper.jar"

/** Every source of the checkout [root], in the order of the paths. */
internal fun sourcesOf(root: Path): Set<String> {
    val found = sortedSetOf<String>()
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attributes: BasicFileAttributes) =
            if (dir != root && isMade(dir)) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE

        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            val name = root.relativize(file).joinToString("/")
            require(attributes.isRegularFile && name.none(Char::isISOControl)) { "BLOCKED: not a plain source file $name" }
            if (name != WRAPPER) found += name
            return FileVisitResult.CONTINUE
        }
    })
    require(found.isNotEmpty()) { "BLOCKED: no sources" }
    return found
}
