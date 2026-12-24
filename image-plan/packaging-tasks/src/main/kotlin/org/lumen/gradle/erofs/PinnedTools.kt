// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

import java.nio.channels.Channels
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.concurrent.TimeUnit

// What every task has in common that starts a pinned EROFS program: the programs, one private stage and plain files.

internal val PRIVATE_DIR = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
private val VERSION_TEXT = Regex("[0-9]+(?:\\.[0-9]+){1,2}")
private val HEX = HexFormat.of()

/**
 * Pins copied from image-plan/ci/src/org/lumen/ci/Lab.kt in the reviewed source export. Every task declares [sha] again.
 * [directory] and [bytes] differ only for a stand-in, by which the checks show a fault that the real program never has.
 * [library] is the one of the host that decides bytes of an image together with the program. [release] is where the real file comes
 * from: every refusal of it ends with that, because whoever has to install it may not know the file.
 * With [anyVersion] it is the program of a checking build that this computer happens to have, see [installed]: its version is not asked, and every answer names its real digest.
 */
internal class ToolPin(val name: String, val sha: String, private val directory: Path = Path.of("/usr/bin"), val bytes: String = sha, val library: ToolPin? = null, private val release: String? = null, val anyVersion: Boolean = false) {
    val path: Path = directory.resolve(name)
    val wanted = release?.let { ". Wanted: $path of $it" }.orEmpty()

    /**
     * For a checking build, which takes the program or library of this computer whatever its version is. The packer runs twice and a separate reader compares every node of the image, so
     * another version can make other bytes but no other content unseen. The same pin if it is the pinned one, null if it is not there at all.
     */
    fun installed(): ToolPin? {
        val real = runCatching { path.toRealPath() }.getOrNull()?.takeIf { Files.isRegularFile(it) } ?: return null
        val own = library?.installed()
        val found = hash(real)
        return if (found == bytes && own === library) this else ToolPin(name, sha, directory, found, own, release, anyVersion = true)
    }

    /** Why no release is made with this one, null if it is the pinned one. */
    fun other(): String? = if (bytes == sha) null else "$name is another one than ${release ?: "the pinned one"}, its SHA-256 is $bytes"

    fun need(ok: Boolean, what: String) = require(ok) { what + wanted }

    /** Returns the digest of the program that will run. Only for a stand-in it is not the pinned one. */
    fun requireProgram(library: ToolPin? = this.library): String {
        need(Files.isRegularFile(path, NOFOLLOW_LINKS), "Missing or no plain file: $name")
        need(path.toRealPath() == path && Files.isExecutable(path), "Not a pinned executable path")
        library?.requireLibrary()
        return hash(path).also { need(it == bytes, "Executable SHA-256 mismatch for $name") }
    }

    /** The loader takes the file that this name leads to, and no variable of the build can name another one, see [launch]. */
    fun requireLibrary() {
        need(Files.isRegularFile(path), "Missing library: $name")
        need(hash(path.toRealPath()) == bytes, "Library SHA-256 mismatch for $name")
    }
}
/** In the words of the tool itself and of the packages of Ubuntu 26.04, which have the pinned bytes. */
internal const val EROFS_RELEASE = "erofs-utils 1.9 (Ubuntu 26.04: erofs-utils 1.9.1-1)"
internal val HOST_LIBRARIES: Path = Path.of("/usr/lib/x86_64-linux-gnu")
/** LZ4 1.10.0. mkfs.erofs leaves the compression of every file to it. No other library of the host is pinned, among them libc, libuuid, libselinux, libxxhash and the compressors that no profile here asks for. */
internal val LIBLZ4 = ToolPin("liblz4.so.1", "45729d07db6c43e524c2e69d0c4aef81148a66e272c4f4e0e64b787e17fe1731", HOST_LIBRARIES, release = "LZ4 1.10.0 (Ubuntu 26.04: liblz4-1 1.10.0-8)")
internal val MKFS = ToolPin("mkfs.erofs", "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d", library = LIBLZ4, release = EROFS_RELEASE)
internal val FSCK = ToolPin("fsck.erofs", "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20", release = EROFS_RELEASE)

/** One finished process with exit 0. Times are nanoseconds of the wall clock. */
internal class ToolRun(val transcript: Path, val pid: Long, val startNs: Long, val endNs: Long)

/** The [transcript] is gone with its stage, so whoever wants to show it has to read it before. */
internal class ToolFailure(message: String, val transcript: Path) : IllegalStateException(message) {
    /**
     * The end of the transcript, at most 16 KiB of it. This failure is the reason that counts, so there is no output, however
     * long and whatever its bytes are, that lets this fail with another one.
     */
    fun said(): String = runCatching {
        Files.newByteChannel(transcript, NOFOLLOW_LINKS).use { file ->
            file.position(maxOf(0, file.size() - SAID_BYTES))
            // What is not UTF-8 becomes U+FFFD, and so does a control character, which would make a log of the build unreadable.
            String(Channels.newInputStream(file).readNBytes(SAID_BYTES), UTF_8).replace(CONTROL, "\uFFFD")
        }
    }.getOrElse { "The output cannot be read: $it" }

    private companion object {
        const val SAID_BYTES = 16 * 1024
        val CONTROL = Regex("[\\p{Cntrl}&&[^\\t\\r\\n]]")
    }
}

internal class ToolUse(
    private val pin: ToolPin, private val version: String, private val sha: String, private val limit: Duration,
) {
    fun verifyVersion(scratch: Scratch) {
        require(VERSION_TEXT.matches(version)) { "Invalid declared version for ${pin.name}" }
        val log = run(scratch, "-V").transcript
        // Enough for the only line that is accepted. Any other answer is a mismatch, whatever its bytes are.
        val actual = Files.newInputStream(log, NOFOLLOW_LINKS).use { String(it.readNBytes(256), UTF_8) }.lines().first()
        if (pin.anyVersion) return require(actual.startsWith("${pin.name} ")) { "${pin.path} does not say what it is: $actual" }
        require(actual == "${pin.name} (erofs-utils) $version") { "Version mismatch for ${pin.name}" }
    }

    /** Returns the digest of the program that will run. Only for a stand-in it is not the declared one. */
    fun verifyIdentity(): String {
        require(sha == pin.sha) { "Declared SHA-256 is not the fixed Lab pin for ${pin.name}" }
        return pin.requireProgram()
    }

    fun run(scratch: Scratch, vararg args: String): ToolRun {
        verifyIdentity()
        return launch(scratch, pin.name, listOf(pin.path.toString()) + args, limit)
    }
}

/** What [launch] was asked to start, whatever came of it. */
internal class ToolStart(val name: String, val command: List<String>, val limit: Duration)

/** Starts one program in the directory of [scratch], without a shell and with nothing but these variables and the given ones. */
internal fun launch(scratch: Scratch, name: String, command: List<String>, limit: Duration, locale: String = "C", variables: Map<String, String> = emptyMap()): ToolRun {
    scratch.started += ToolStart(name, command, limit)
    val transcript = Files.createTempFile(scratch.dir, "tool-", ".log")
    val builder = ProcessBuilder(command)
        .directory(scratch.dir.toFile()).redirectErrorStream(true).redirectOutput(transcript.toFile())
    builder.environment().apply {
        clear()
        put("LC_ALL", locale)
        put("TZ", "UTC")
        put("HOME", scratch.home.toString())
        put("GRADLE_USER_HOME", scratch.gradleHome.toString())
        put("TMPDIR", scratch.tmp.toString())
        putAll(variables)
    }
    val start = wallClock()
    val process = builder.start()
    try {
        process.outputStream.close()
        if (!process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) throw ToolFailure("Timed out: $name", transcript)
        if (process.exitValue() != 0) throw ToolFailure("$name exited ${process.exitValue()}", transcript)
        return ToolRun(transcript, process.pid(), start, wallClock())
    } finally {
        if (process.isAlive) {
            // Be conservative: never remove storage/lock for an unconfirmed live process.
            scratch.sealedForCleanup = false
            process.destroyForcibly()
            try {
                scratch.sealedForCleanup = process.waitFor(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}

private fun wallClock(): Long = Instant.now().let { it.epochSecond * 1_000_000_000 + it.nano }

internal fun checkedRoot(input: Path): Path {
    require(System.getProperty("os.name") == "Linux") { "Linux POSIX workspace required" }
    val path = input.toAbsolutePath()
    require(path != path.root && path == path.normalize() && path == path.toRealPath()) { "Invalid workspace path" }
    require(attrs(path).isDirectory && unixMode(path) == 0x1c0) { "Expected precreated POSIX mode 0700 workspace" }
    return path
}

internal fun attrs(path: Path): BasicFileAttributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
internal fun unixMode(path: Path): Int = (Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int) and 0xfff
internal fun regular(path: Path, singleLink: Boolean): BasicFileAttributes = attrs(path).also {
    require(it.isRegularFile) { "Expected plain regular file" }
    if (singleLink) require(Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) == 1) { "Hard links not permitted" }
}
internal fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")
internal fun hash(path: Path): String = Files.newInputStream(path, NOFOLLOW_LINKS).use { stream ->
    val d = sha256()
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = stream.read(buf)
        if (n < 0) break
        d.update(buf, 0, n)
    }
    HEX.formatHex(d.digest())
}

/** A private directory for the runs of one task. [nested] ones belong to the same cleanup. */
internal class Scratch private constructor(val dir: Path, private val outer: Scratch?) {
    constructor(dir: Path) : this(dir, null)

    val home: Path = Files.createDirectory(dir.resolve("home"), PRIVATE_DIR)
    val gradleHome: Path = Files.createDirectory(dir.resolve("gradle-home"), PRIVATE_DIR)
    val tmp: Path = Files.createDirectory(dir.resolve("tmp"), PRIVATE_DIR)
    /** Every program of this cleanup in its order. */
    val started: MutableList<ToolStart> = outer?.started ?: mutableListOf()
    var sealedForCleanup: Boolean = true
        get() = outer?.sealedForCleanup ?: field
        set(value) { if (outer == null) field = value else outer.sealedForCleanup = value }

    fun nested(name: String) = Scratch(Files.createDirectory(dir.resolve(name), PRIVATE_DIR), this)
}
internal fun stageLock(root: Path): Path = root.resolve(".erofs-lock")
internal fun inStage(root: Path, action: (Scratch) -> Unit) {
    val lock = Files.createDirectory(stageLock(root), PRIVATE_DIR)
    var temp: Path? = null
    var scratch: Scratch? = null
    try {
        val dir = Files.createTempDirectory(root, ".erofs-stage-", PRIVATE_DIR)
        temp = dir
        val stage = Scratch(dir)
        scratch = stage
        action(stage)
    } finally {
        if (scratch?.sealedForCleanup != false) {
            val dir = temp
            if (dir != null) runCatching { deleteStage(dir) }
            // Cleanup must never turn a completed atomic commit into a reported failure.
            runCatching { Files.delete(lock) }
        }
    }
}
private fun deleteStage(path: Path) {
    // walkFileTree without FOLLOW_LINKS also removes any symlink as a leaf.
    Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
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

/** fsck.erofs 1.9 ends with 0 after an error in the checksum of the superblock and looks at nothing else then. So an error that it prints counts like its exit code. */
private fun ToolUse.accept(scratch: Scratch, vararg args: String): ToolRun = run(scratch, *args).also { done ->
    val error = Files.newBufferedReader(done.transcript, ISO_8859_1).useLines { lines -> lines.any { "<E> erofs" in it } }
    if (error) throw ToolFailure("fsck.erofs reported an error and exited 0", done.transcript)
}

/** SHA-256 of an image that fsck accepted, and the first of the two processes that did. */
internal class CheckedImage(val sha256: String, val fsck: ToolRun)

/** [most] is the bound of the profile that the image was made with. */
internal fun verifyImage(checker: ToolUse, scratch: Scratch, image: Path, most: Long): CheckedImage {
    val size = regular(image, singleLink = true).size()
    require(size in 1L..most) { "Image of $size bytes, at most $most" }
    val original = hash(image)
    val structure = checker.accept(scratch, image.toString())
    checker.accept(scratch, "--extract", image.toString()) // Decode/check all payload without writing a destination.
    regular(image, singleLink = true)
    require(hash(image) == original) { "fsck must not change image bytes" }
    return CheckedImage(original, structure)
}
