// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

// SHA-256 in small hexadecimal digits, as every table of ours has it.
internal val SHA256 = Regex("[0-9a-f]{64}")

internal fun hex(bytes: ByteArray): String = HexFormat.of().formatHex(bytes)
internal fun digest(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
internal fun digest(text: String): String = digest(text.encodeToByteArray())
internal fun digest(file: Path): String = Files.newInputStream(file, NOFOLLOW_LINKS).use { it.measured().second }

/** The length and the SHA-256 of everything that is left in this stream. It goes to [out] on its way. */
internal fun InputStream.measured(out: OutputStream = OutputStream.nullOutputStream()): Pair<Long, String> {
    val sha = MessageDigest.getInstance("SHA-256")
    val length = DigestInputStream(this, sha).transferTo(out)
    return length to hex(sha.digest())
}
