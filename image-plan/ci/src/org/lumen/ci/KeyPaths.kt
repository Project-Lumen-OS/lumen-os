// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

// No secrets, credential files or trust stores are opened by the preflight.
internal fun validateLabDirectory(root: Path, fresh: Boolean) {
    require(System.getenv("CI") == null && System.getenv("GITHUB_ACTIONS") == null)
    require(root.isAbsolute && root.toRealPath() == root && Files.isDirectory(root, NOFOLLOW_LINKS))
    require(root.fileName.toString().startsWith("lumen-test-"))
    require(!root.startsWith(Path.of("").toRealPath().parent))
    require(generateSequence(root) { it.parent }.all { Files.notExists(it.resolve(".git"), NOFOLLOW_LINKS) })
    require(Files.getFileStore(root).type() == "tmpfs")
    require(Files.getPosixFilePermissions(root) == PosixFilePermissions.fromString("rwx------"))
    require(Files.getOwner(root) == Files.getOwner(Path.of("/proc/self")))
    if (fresh) require(Files.list(root).use { it.findAny().isEmpty })
}

fun main(args: Array<String>) {
    val ok = runCatching { validateLabDirectory(Path.of(args.single()), true) }.isSuccess
    check(ok) { "BLOCKED: unsafe test directory" }
    println("KEY PATHS: empty private tmpfs outside checkout, no keys generated")
}
