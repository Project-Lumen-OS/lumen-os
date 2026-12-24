// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.*
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.security.*
import java.security.spec.*
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import com.google.gson.Gson

internal val json = Gson()
internal fun digest(data: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data))
internal fun Path.bytes(limit: Long = 2_000_000): ByteArray {
    require(Files.isRegularFile(this, NOFOLLOW_LINKS) && toRealPath() == this && Files.size(this) in 1..limit)
    return Files.readAllBytes(this)
}
internal fun Path.flushDir() = FileChannel.open(this, READ, NOFOLLOW_LINKS).use { it.force(true) }
internal fun Path.persist(data: ByteArray, replace: Boolean = false) {
    check(parent.toRealPath() == parent)
    if (!replace && Files.exists(this, NOFOLLOW_LINKS)) {
        check(bytes().contentEquals(data)) { "immutable conflict" }; return
    }
    val tmp = Files.createTempFile(parent, ".stage-", ".part")
    FileChannel.open(tmp, WRITE, NOFOLLOW_LINKS).use { channel ->
        val b = ByteBuffer.wrap(data)
        while (b.hasRemaining()) channel.write(b)
        channel.force(true)
    }
    if (replace) Files.move(tmp, this, ATOMIC_MOVE) else {
        Files.createLink(this, tmp)
        Files.delete(tmp)
    }
    parent.flushDir()
}
internal fun Path.sub(name: String): Path {
    require(name.matches(Regex("[A-Za-z0-9_-]+")))
    val child = resolve(name)
    if (!Files.exists(child, NOFOLLOW_LINKS)) { Files.createDirectory(child); flushDir() }
    check(Files.isDirectory(child, NOFOLLOW_LINKS) && child.toRealPath() == child)
    return child
}

// Only freshly generated, disposable credentials in a private directory outside the checkout.
internal class Lab(val root: Path, create: Boolean = false) {
    private val secret = root.resolve("test.pk8")
    private val pub = root.resolve("test.der")
    private val key: PublicKey
    init {
        validateLabDirectory(root, create)
        if (create) {
            val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
            secret.persist(keys.private.encoded); pub.persist(keys.public.encoded)
            root.resolve("lab-v1").persist(digest(keys.public.encoded).toByteArray())
            listOf("source", "index", "journal", "events", "reports", "objects", "attempts").forEach { root.sub(it) }
        }
        require(root.resolve("lab-v1").bytes().decodeToString() == digest(pub.bytes()))
        key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(pub.bytes()))
    }
    fun <T> exclusive(action: () -> T): T = FileChannel.open(root.resolve("writer.lock"), CREATE, WRITE, NOFOLLOW_LINKS)
        .use { ch -> ch.lock().use { action() } }
    fun checkSeal(domain: String, data: ByteArray, signature: ByteArray): Boolean = Signature.getInstance("Ed25519").run {
        initVerify(key); update((domain + "\n").toByteArray()); update(data); verify(signature)
    }
    fun seal(domain: String, data: ByteArray): ByteArray {
        require(domain in setOf("catalog.json", "catalog-v2.json", "catalog-v3.json", "metadata", "ota", "image", "receipt", "state"))
        val obj = root.sub("objects").resolve(digest((domain + "\n").toByteArray() + data))
        if (!Files.exists(obj, NOFOLLOW_LINKS)) {
            val signature = Signature.getInstance("Ed25519").run {
                initSign(KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(secret.bytes())))
                update((domain + "\n").toByteArray()); update(data); sign()
            }
            obj.persist(signature)
            println("PROOF signed $domain ${digest(data)}")
        }
        return obj.bytes().also { check(checkSeal(domain, data, it)) }
    }
    fun record(kind: String, body: ByteArray, file: Path) {
        file.persist(body);file.resolveSibling("${file.fileName}.sig").persist(seal(kind, body))
    }
    fun read(kind: String, file: Path): ByteArray = file.bytes().also {
        check(checkSeal(kind, it, file.resolveSibling("${file.fileName}.sig").bytes())) { "invalid $kind" }
    }
}

internal fun erofs(tool: String, vararg args: String) {
    val pin = when (tool) {
        "mkfs.erofs" -> "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d"
        "fsck.erofs" -> "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20"
        else -> error("tool")
    }
    val exe = Path.of("/usr/bin", tool)
    check(Files.isRegularFile(exe) && digest(exe.bytes()) == pin) { "missing or another $exe, the one of erofs-utils 1.9 (Ubuntu 26.04: erofs-utils 1.9.1-1) is wanted" }
    val pb = ProcessBuilder(exe.toString(), *args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
    pb.environment().clear()
    val p = pb.start()
    if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); error("erofs timeout") }
    check(p.exitValue() == 0) { "erofs invalid" }
}
