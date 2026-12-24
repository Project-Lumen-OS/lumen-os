// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files

/**
 * Gets one file over HTTP. A part that is there already is continued, also that of an earlier build, if the server can do
 * that. Whether the parts belong together is decided by the SHA-256 of the whole file at the end: if it is wrong, the file
 * is taken once more from its beginning.
 */
class Download(private val attempts: Int = 5, private val pauseMs: Long = 2000, private val silenceMs: Int = 60_000) {
    /** Leaves the complete and verified file in [part], or throws and leaves what came so far. */
    fun fetch(address: String, part: File, wanted: Fingerprint) {
        var fault: IOException? = null
        for (attempt in 0 until attempts) {
            if (attempt > 0) Thread.sleep(pauseMs * attempt)
            val had = part.length()
            try {
                if (had < wanted.size) receive(address, part, wanted.size)
                InputStore.demand(Fingerprint(part.length(), if (part.length() == wanted.size) InputStore.sha256(part) else ""), wanted, address)
                return
            } catch (e: Refused) {
                throw e // the same question gets the same answer
            } catch (e: IOException) {
                fault = e
                // complete or too long and still wrong: its beginning belongs to another file
                if (part.length() >= wanted.size) {
                    Files.delete(part.toPath())
                    if (had == 0L) throw e // all of it came in one piece, so the server has another file
                }
            }
        }
        throw NotAvailable("no complete file after $attempts attempts: ${fault?.message ?: fault}")
    }

    private fun receive(address: String, part: File, size: Long) {
        val had = part.length()
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = silenceMs
        connection.readTimeout = silenceMs
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (had > 0) connection.setRequestProperty("Range", "bytes=$had-")
        try {
            val code = connection.responseCode
            val continued = code == HttpURLConnection.HTTP_PARTIAL &&
                connection.getHeaderField("Content-Range").orEmpty().startsWith("bytes $had-")
            when {
                continued || code == HttpURLConnection.HTTP_OK -> {}
                code == RANGE_REFUSED -> {
                    Files.delete(part.toPath())
                    throw IOException("$address cannot be continued")
                }
                code >= 500 || code == TOO_MANY -> throw IOException("$address answers $code")
                else -> throw Refused("$address answers $code")
            }
            connection.inputStream.use { input ->
                FileOutputStream(part, continued).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    var length = if (continued) had else 0L
                    while (length <= size) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        length += n
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /** The server has answered, and another attempt would not change it. */
    private class Refused(message: String) : IOException(message)

    private companion object {
        const val RANGE_REFUSED = 416
        const val TOO_MANY = 429
    }
}
