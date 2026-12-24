// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

// Ephemeral work only. Never pass an existing run, a report or the durable journal as the target.
internal fun <T> scratch(parent: Path, action: (Path) -> T): T {
    require(parent.isAbsolute && parent.toRealPath() == parent)
    val tmp = Files.createTempDirectory(parent, "lumen-test-",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    fun identity() = Files.readAttributes(tmp, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()
    val key = checkNotNull(identity())
    try { return action(tmp) }
    finally {
        check(tmp.toRealPath() == tmp && identity() == key)
        Files.walkFileTree(tmp, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }
}
internal fun tmpRoot(): Path = Path.of(System.getProperty("java.io.tmpdir")).toRealPath()
internal fun scratchChecks() = scratch(tmpRoot()) { root ->
    val foreign = Files.writeString(root.resolve("foreign"), "preserve")
    val report = root.resolve("receipt")
    for (abort in listOf(false, true)) {
        lateinit var own: Path
        val result = runCatching { scratch(root) { tmp ->
            own = tmp
            Files.createSymbolicLink(tmp.resolve("foreign-link"), foreign)
            ZipOutputStream(Files.newOutputStream(tmp.resolve("test.zip"))).use { zip ->
                zip.putNextEntry(ZipEntry("res/raw/pad.bin")); zip.write(ByteArray(1024)); zip.closeEntry()
            }
            Files.writeString(report, "run=$abort")
            if (abort) error("controlled-stop")
        } }
        check(if (abort) result.exceptionOrNull()?.message == "controlled-stop" else result.isSuccess)
        check(!Files.exists(own, LinkOption.NOFOLLOW_LINKS))
        check(Files.readString(foreign) == "preserve" && Files.readString(report) == "run=$abort")
        println("CASE own scratch abort=$abort removed=true report=true foreign=true OK")
    }
}
