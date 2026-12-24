// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** A file of its own at exactly this place: no link, no directory, and no second name by which somebody could change it. */
internal fun regular(file: Path): Path {
    require(Files.isRegularFile(file, NOFOLLOW_LINKS) && file.toRealPath() == file &&
        Files.getAttribute(file, "unix:nlink", NOFOLLOW_LINKS) == 1) { "missing or unsafe file" }
    return file
}
