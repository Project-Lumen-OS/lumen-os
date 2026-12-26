// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.kmod

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Io
import org.lumen.kt.Kt

/** Made-up arm32 kernels with 1200 symbols in boot images. The real tables have as many thousands (Kabi has the tests of the arm64 one). */
class StockKernelTest {
    @TempDir lateinit var dir: File
    private val config = "CONFIG_ARM=y\nCONFIG_MODULES=y\n"
    private val free = (0 until 700).map { "f_%04d".format(it) } + "f_0699"      // the last name is there twice, as in a real one
    private val gpl = (0 until 500).map { "a_%04d".format(it) }

    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private fun words(vararg all: Int) = ByteBuffer.allocate(4 * all.size).order(ByteOrder.LITTLE_ENDIAN).also { out -> all.forEach(out::putInt) }.array()

    /** The names, the table that points at them, the CRCs, then banner and config. */
    private fun kernel(release: String, base: Int, namespace: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ByteArray(64))
        val at = (free + gpl + "NS_ONE").distinct().associateWith { name -> (base + out.size()).also { out.write(name.toByteArray() + 0) } }
        while (out.size() % 4 != 0) out.write(0)
        val all = free + gpl
        for ((index, name) in all.withIndex()) out.write(if (namespace) words(base + 4, at.getValue(name), if (index == 2) at.getValue("NS_ONE") else 0) else words(base + 4, at.getValue(name)))
        for (index in all.indices) out.write(words(0x1000 + index))
        out.write(ByteArray(8))
        out.write("Linux version %s\u0000 Linux version $release (a@b) (clang) #1 SMP Tue\n\u0000".toByteArray())
        out.write("IKCFG_ST".toByteArray() + gzip(config.toByteArray()) + "IKCFG_ED".toByteArray() + ByteArray(8))
        return out.toByteArray()
    }

    private fun cpio(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        for ((name, data) in files.asList() + ("TRAILER!!!" to ByteArray(0))) {
            val fields = IntArray(13).also { it[1] = 0x81a4; it[6] = data.size; it[11] = name.length + 1 }
            out.write(("070701" + fields.joinToString("") { "%08x".format(it) } + name + "\u0000").toByteArray())
            while (out.size() % 4 != 0) out.write(0)
            out.write(data)
            while (out.size() % 4 != 0) out.write(0)
        }
    }.toByteArray()

    private fun boot(kernel: ByteArray, ramdisk: ByteArray): File {
        val page = 2048
        fun paged(bytes: ByteArray) = bytes.copyOf((bytes.size + page - 1) / page * page)
        val head = ByteBuffer.allocate(page).order(ByteOrder.LITTLE_ENDIAN).put("ANDROID!".toByteArray()).putInt(8, kernel.size).putInt(16, ramdisk.size).putInt(36, page).putInt(40, 2).array()
        return File(dir, "boot.img").also { it.writeBytes(head + paged(kernel) + paged(ramdisk)) }
    }

    @Test fun `a stock kernel says what a module for it is built against`() {
        val kernel = StockKernel.read(boot(kernel("5.15.189-android13", 0xc0008000.toInt(), true), gzip(cpio("lib/big.ko" to ByteArray(9), "init" to ByteArray(1), "lib/small.ko" to ByteArray(5) { 7 }))))
        assertThat(kernel.banner).isEqualTo("Linux version 5.15.189-android13 (a@b) (clang) #1 SMP Tue")
        assertThat(kernel.is64).isFalse()
        assertThat(kernel.config).isEqualTo(config)
        assertThat(kernel.exports).hasSize(1200)
        val rows = kernel.symvers.lines()
        assertThat(rows[0]).isEqualTo("0x${"%08x".format(0x1000 + 701)}\ta_0000\tvmlinux\tEXPORT_SYMBOL_GPL\t")
        assertThat(rows[502]).isEqualTo("0x00001002\tf_0002\tvmlinux\tEXPORT_SYMBOL\tNS_ONE")
        assertThat(rows.single { "\tf_0699\t" in it }).startsWith("0x${"%08x".format(0x1000 + 699)}\t")
        val folder = kernel.write(dir)
        assertThat(folder.name).isEqualTo("5.15.189-android13_${kernel.sha256.take(8)}")
        assertThat(File(folder, "ref.ko").readBytes()).isEqualTo(ByteArray(5) { 7 })
        assertThat(File(folder, "profile.json").readText()).contains("\"banner\": \"${kernel.banner}\"")
    }

    @Test fun `an older one at another address has no namespaces, and can be packed or alone`() {
        val old = kernel("4.19.116+", 0x80008000.toInt(), false)
        for (file in listOf(boot(gzip(old), ByteArray(0)), File(dir, "Image").also { it.writeBytes(old) })) {
            val kernel = StockKernel.read(file)
            assertThat(kernel.exports.map { it.name }).containsExactlyElementsIn((free + gpl).distinct().sorted()).inOrder()
            assertThat(kernel.exports.count { it.gpl }).isEqualTo(500)
            assertThat(kernel.module).isNull()
        }
    }

    @Test fun `what is no kernel is refused`() {
        val (out, err) = ByteArrayOutputStream() to ByteArrayOutputStream()
        val io = Io(PrintStream(out, true), PrintStream(err, true))
        val other = File(dir, "other").also { it.writeBytes(ByteArray(5000)) }
        assertThat(Kt.run(listOf("kmod", "profile", "--out", dir.path, other.path), io)).isEqualTo(1)
        assertThat(err.toString()).contains("no kernel that can be read")
        assertThat(Kt.run(listOf("kmod", "config", boot(kernel("4.19.1", 0xc0008000.toInt(), false), ByteArray(0)).path), io)).isEqualTo(0)
        assertThat(out.toString()).isEqualTo(config)
        assertThat(Kt.run(listOf("kmod", "profile", other.path), io)).isEqualTo(2)
    }
}
