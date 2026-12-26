// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Deletes a work folder and nothing else. `File.deleteRecursively` of Kotlin goes through links to folders: behind one of them may be the sources. */
internal fun File.erase() {
    if (!Files.exists(toPath(), LinkOption.NOFOLLOW_LINKS)) return
    Files.walkFileTree(toPath(), object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attributes: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Files.delete(file) }

        override fun postVisitDirectory(folder: Path, failure: IOException?) = FileVisitResult.CONTINUE.also { Files.delete(folder) }
    })
}
