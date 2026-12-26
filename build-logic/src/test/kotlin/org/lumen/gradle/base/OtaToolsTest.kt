// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class OtaToolsTest {
    @TempDir lateinit var dir: File

    /** A program for 64 bit that has nothing but the names of what it loads. */
    private fun program(vararg loads: String): ByteArray {
        val names = loads.fold("\u0000") { all, one -> "$all$one\u0000" }
        val all = ByteBuffer.allocate(1024).order(LITTLE_ENDIAN)
        all.putInt(0, 0x464c457f).put(4, 2).putLong(32, 64).putShort(54, 56).putShort(56, 2)
        for ((at, words) in listOf(64 to listOf(1L, 0L, 0x4000L, 1024L), 120 to listOf(2L, 512L, 0x4200L, 16L * (loads.size + 2)))) { all.putInt(at, words[0].toInt()); all.putLong(at + 8, words[1]); all.putLong(at + 16, words[2]); all.putLong(at + 32, words[3]) }
        all.putLong(512, 5).putLong(520, 0x4000L + 256)
        var name = 1L
        loads.forEachIndexed { index, one -> all.putLong(528 + 16 * index, 1).putLong(536 + 16 * index, name); name += one.length + 1 }
        names.toByteArray().copyInto(all.array(), 256)
        return all.array()
    }
    private fun write(name: String, bytes: ByteArray) = File(dir, name).apply { parentFile.mkdirs() }.writeBytes(bytes)

    @Test fun `the programs come with what they load, and the archive is that of tar`() {
        write("bin/delta_generator", program("libone.so", "libc.so.6"))
        write("bin/ota_extractor", program("libone.so"))
        write("lib64/libone.so", program("libtwo.so"))
        write("lib64/libtwo.so", program())
        write("lib64/libnobody.so", program())
        val files = OtaTools.files(dir)
        assertEquals(listOf("bin/delta_generator", "bin/ota_extractor", "lib64/libone.so", "lib64/libtwo.so"), files.keys.toList())
        val archive = ByteArrayOutputStream().also { OtaTools.archive(files, it) }.toByteArray()
        assertEquals(0, archive.size % 10240)
        val tar = File(dir, "tools.tar").apply { writeBytes(archive) }
        val out = File(dir, "out").apply { mkdirs() }
        assertEquals(0, ProcessBuilder("tar", "-xf", tar.path, "-C", out.path).inheritIO().start().waitFor())
        for ((name, file) in files) assertTrue(File(out, name).run { canExecute() && readBytes().contentEquals(file.readBytes()) }) { name }
        File(dir, "bin/ota_extractor").delete()
        assertTrue("ota_extractor" in assertThrows(GradleException::class.java) { OtaTools.files(dir) }.message.orEmpty())
        assertThrows(GradleException::class.java) { OtaTools.needed("no program".toByteArray(), "x") }
    }
}
