// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Directories that a build and the Python tools make for themselves. Everything else below the root of a checkout is a source. */
private val made = setOf("build", ".gradle", ".kotlin", ".git", "__pycache__")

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

/** On a neutral tree. What is left out here would be missing in a rehearsal, and would not be searched for private words. */
internal fun sourceCases() = scratch(tmpRoot()) { root ->
    val sources = setOf("settings.gradle.kts", "build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties", "part/build.gradle.kts",
        // "build" is a name like any other for a package, for a folder that is no project, and for a file.
        "part/src/main/kotlin/neutral/build/Note.kt", "part/src/main/java/neutral/build/inner/build/Note.java", "part/contracts/build/note.txt", "part/contracts/plain/build",
        // A project of its own below src, as the graphs of some tests.
        "part/src/test/graph/build.gradle.kts", "part/src/test/graph/gradle/wrapper/gradle-wrapper.jar")
    val left = setOf("gradle/wrapper/gradle-wrapper.jar", ".git/HEAD", ".gradle/9.8.0/neutral.lock", ".kotlin/sessions/neutral", "tools/__pycache__/neutral.cpython-314.pyc", "build/neutral.txt", "part/.gradle/neutral.lock",
        "part/build/classes/neutral/build/Note.class", "part/src/test/graph/build/neutral.txt",
        // A copy of sources that a test has made is still an output.
        "part/build/tmp/copy/build.gradle.kts", "part/build/tmp/copy/src/neutral/build/Note.kt")
    for (file in sources + left) root.resolve(file).let { Files.createDirectories(it.parent); Files.writeString(it, "neutral\n") }
    val seen = sourcesOf(root)
    check(seen == sources) { "lost ${sources - seen}, not a source ${seen - sources}" }
}
