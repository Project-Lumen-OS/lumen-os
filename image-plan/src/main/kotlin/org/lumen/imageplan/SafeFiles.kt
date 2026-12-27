// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions

/** A file of its own at exactly this place: no link, no directory, and no second name by which somebody could change it. */
internal fun regular(file: Path): Path {
    require(Files.isRegularFile(file, NOFOLLOW_LINKS) && file.toRealPath() == file &&
        Files.getAttribute(file, "unix:nlink", NOFOLLOW_LINKS) == 1) { "missing or unsafe file" }
    return file
}

// The mode is a part of the call that creates the node, so no wider umask ever shows it to somebody else. A node that is there already is refused.
private fun ownerOnly(mode: String) = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(mode))
internal fun createPrivateDirectory(path: Path): Path = Files.createDirectory(path, ownerOnly("rwx------"))
internal fun createPrivateFile(path: Path): OutputStream = Channels.newOutputStream(Files.newByteChannel(path, setOf(CREATE_NEW, WRITE, NOFOLLOW_LINKS), ownerOnly("rw-------")))

/** Deletes [root] and everything in it. A link goes itself, and not what is behind it. */
internal fun discard(root: Path) = Files.walk(root).use { paths -> paths.toList().asReversed().forEach(Files::delete) }
