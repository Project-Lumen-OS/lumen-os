// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import org.gradle.api.GradleException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.refusal

class InputStoreTest {
    @TempDir
    lateinit var dir: File
    private val content = ByteArray(300_000) { (it * 31 + it / 7).toByte() }
    private val asked = ArrayList<String?>()
    private lateinit var answer: (HttpExchange) -> Unit
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            asked += exchange.requestHeaders.getFirst("Range")
            exchange.use { answer(it) }
        }
        start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun fingerprint(bytes: ByteArray) = File(dir, "fingerprint").run { writeBytes(bytes); Fingerprint(length(), InputStore.sha256(this)) }
    private fun input(bytes: ByteArray = content, inside: ByteArray? = null) = InputFile("thing", "thing.bin", fingerprint(bytes), inside?.let(::fingerprint), "none",
        "http://${server.address.hostString}:${server.address.port}/thing.bin", "a thing for a test")
    private fun store(offer: File? = null, offline: Boolean = false) = InputStore(File(dir, "store"), offer, offline, Download(pauseMs = 1, silenceMs = 5000))
    private fun kept() = File(dir, "store").list().orEmpty().filter { it != ".lock" }.sorted()

    /** Sends [bytes], or only the first [stop] of them and then nothing more, and understands Range if [ranges]. */
    private fun HttpExchange.send(bytes: ByteArray, stop: Int = bytes.size, ranges: Boolean = true) {
        val from = requestHeaders.getFirst("Range")?.takeIf { ranges }?.removeSurrounding("bytes=", "-")?.toInt() ?: 0
        if (from > 0) responseHeaders.add("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
        sendResponseHeaders(if (from > 0) 206 else 200, (bytes.size - from).toLong())
        runCatching { responseBody.write(bytes, from, maxOf(0, stop - from)) }
    }

    @Test
    fun `a file is downloaded once and kept under its digest`() {
        answer = { it.send(content) }
        val (store, file) = store() to input()
        assertEquals(InputState.MISSING, store.state(file))
        store.fetch(listOf(file))
        store.fetch(listOf(file))
        assertEquals(listOf<String?>(null), asked)
        assertArrayEquals(content, store.place(file).readBytes())
        assertEquals(listOf(file.packed.sha256), kept())
        assertEquals(InputState.THERE, store.state(file))
    }

    @Test
    fun `a broken download goes on where it stopped`() {
        answer = { it.send(content, stop = 100_000 * asked.size) }
        store().fetch(listOf(input()))
        assertEquals(3, asked.size)
        assertEquals(null, asked.first())
        assertTrue(asked.drop(1).all { it!!.matches(Regex("bytes=[1-9][0-9]*-")) }, "$asked")
        assertArrayEquals(content, store().place(input()).readBytes())
    }

    @Test
    fun `a server that cannot continue sends everything again`() {
        val file = input()
        File(dir, "store").mkdirs()
        File(dir, "store/${file.packed.sha256}.part").writeBytes(content.copyOf(1000))
        answer = { it.send(content, ranges = false) }
        store().fetch(listOf(file))
        assertArrayEquals(content, store().place(file).readBytes())
    }

    @Test
    fun `a part of another file is thrown away`() {
        val file = input()
        File(dir, "store").mkdirs()
        File(dir, "store/${file.packed.sha256}.part").writeBytes(ByteArray(1000))
        answer = { it.send(content) }
        store().fetch(listOf(file))
        assertEquals(listOf("bytes=1000-", null), asked)
        assertArrayEquals(content, store().place(file).readBytes())
    }

    @Test
    fun `another file at the address is refused and leaves nothing`() {
        answer = { it.send(content.reversedArray()) }
        val text = refusal<GradleException> { store().fetch(listOf(input())) }
        assertTrue("SHA-256 ${input().packed.sha256}" in text && "-PlumenInputs" in text && "a thing for a test" in text, text)
        assertEquals(emptyList<String>(), kept())
        assertEquals(1, asked.size)
    }

    @Test
    fun `an address without the file is asked once`() {
        answer = { it.sendResponseHeaders(404, -1) }
        val text = refusal<GradleException> { store().fetch(listOf(input())) }
        assertTrue("answers 404" in text, text)
        assertEquals(1, asked.size)
    }

    @Test
    fun `a directory of the person takes the place of the network`() {
        val file = input()
        for (name in listOf(file.file, file.packed.sha256)) {
            val offer = File(dir, "offer-$name").apply { mkdirs() }
            File(offer, name).writeBytes(content)
            File(dir, "store").deleteRecursively()
            store(offer).fetch(listOf(file))
            assertEquals(InputState.THERE, store().state(file))
        }
        assertEquals(emptyList<String?>(), asked)
    }

    @Test
    fun `a wrong file of the person is named and not taken`() {
        val offer = File(dir, "offer").apply { mkdirs() }
        File(offer, "thing.bin").writeBytes(content + 0)
        assertTrue("more than ${content.size}" in refusal<GradleException> { store(offer).fetch(listOf(input())) })
        File(offer, "thing.bin").writeBytes(content.copyOf(5))
        assertTrue("has 5 bytes" in refusal<GradleException> { store(offer).fetch(listOf(input())) })
        File(offer, "thing.bin").delete()
        assertTrue("not in $offer" in refusal<GradleException> { store(offer).fetch(listOf(input())) })
        assertEquals(emptyList<String>(), kept())
    }

    @Test
    fun `an offline build asks nobody`() {
        assertTrue("offline" in refusal<GradleException> { store(offline = true).fetch(listOf(input())) })
        assertEquals(emptyList<String?>(), asked)
    }

    @Test
    fun `a stored file that has changed is fetched again`() {
        answer = { it.send(content) }
        val (store, file) = store() to input()
        store.fetch(listOf(file))
        store.place(file).apply { setWritable(true) }.writeBytes(content.reversedArray())
        assertEquals(InputState.WRONG, store.state(file))
        store.fetch(listOf(file))
        assertEquals(InputState.THERE, store.state(file))
    }

    @Test
    fun `only the content of a packed file is kept`() {
        val packed = File(dir, "packed.zst")
        File(dir, "plain").writeBytes(content)
        assumeTrue(runCatching { ProcessBuilder("zstd", "-q", "-f", "${dir}/plain", "-o", "$packed").start().waitFor() }.getOrNull() == 0, "this computer has no zstd")
        answer = { it.send(packed.readBytes()) }
        val file = input(packed.readBytes(), content)
        store().fetch(listOf(file))
        assertEquals(listOf(file.used.sha256), kept())
        assertArrayEquals(content, store().place(file).readBytes())

        File(dir, "store").deleteRecursively()
        val other = input(packed.readBytes(), content.reversedArray())
        assertTrue("the content of" in refusal<GradleException> { store().fetch(listOf(other)) })
        assertTrue(kept().all { it.endsWith(".part") }, "${kept()}")
    }

    /** A file without an address comes from a directory of the person or not at all, and nobody is asked for it in the network. */
    @Test
    fun `a file that is not given out is never downloaded`() {
        val own = input().copy(address = null)
        val text = refusal<GradleException> { store().fetch(listOf(own)) }
        assertTrue("does not give this file out" in text && "docs/BASE.md" in text && "by hand" !in text, text)
        assertEquals(emptyList<String?>(), asked)
        val offer = File(dir, "offer").apply { mkdirs() }
        assertEquals(listOf(true, false, false), listOf(store().reachable(input()), store().reachable(own), store(offer).reachable(own)))
        File(offer, own.file).writeBytes(content)
        assertTrue(store(offer).reachable(own))
        store(offer).fetch(listOf(own))
        assertArrayEquals(content, store().place(own).readBytes())
        assertTrue(store().reachable(own))
        store().fetch(listOf(own))
        assertEquals(emptyList<String?>(), asked)
    }
}
