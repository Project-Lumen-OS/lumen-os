// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.hdr

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * kt lumen-hdr: the tables header, and the kernel export table that kt kmod reads.
 */
class LumenHdrTest {
    @Test
    fun tablesHeader() {
        val t = LumenHdr.tables()
        assertThat(t).startsWith("/* SPDX-License-" + "Identifier: GPL-2.0 */\n")
        assertThat(t).contains("static const unsigned int lh_pq2nits[1025] = {\n\t0, ")
        assertThat(t).contains("static const unsigned int lh_code2lin[1024] = {\n\t0, ")
        assertThat(t).endsWith("};\n\n#endif\n")
        // the PQ EOTF at full signal is 10000 nits = 40960000 in 1/4096 nit; gamma 2.2 at full code is 1 << 24
        val pq = t.substringAfter("lh_pq2nits[1025] = {\n").substringBefore("};").split(Regex("[,\\s]+")).filter { it.isNotEmpty() }
        assertThat(pq).hasSize(1025)
        assertThat(pq.last()).isEqualTo("40960000")
        val g = t.substringAfter("lh_code2lin[1024] = {\n").substringBefore("};").split(Regex("[,\\s]+")).filter { it.isNotEmpty() }
        assertThat(g).hasSize(1024)
        assertThat(g.last()).isEqualTo((1 shl 24).toString())
        // 8 values a row, the last row of the 1025 table holds one
        assertThat(t).contains("\n\t40960000,\n};")
    }

    @Test
    fun aHalfIsRoundedToTheEvenNumber() {
        assertThat(LumenHdr.round(2.5)).isEqualTo(2L)
        assertThat(LumenHdr.round(3.5)).isEqualTo(4L)
        assertThat(LumenHdr.round(-0.5)).isEqualTo(0L)
    }

    /** A kernel blob with a ksymtab of [names] (std first, then gpl after one sort reset) and their CRCs. */
    private fun kernel(std: List<String>, gpl: List<String>, crcs: List<Int>): ByteArray {
        val names = std + gpl
        val pad = 64
        val strings = StringBuilder()
        val at = ArrayList<Int>()
        val tabLen = 12 * names.size + 4 * names.size
        val strBase = pad + tabLen + 16
        for (n in names) { at += strBase + strings.length; strings.append(n).append('\u0000') }
        val nsZero = strBase + strings.length
        strings.append('\u0000')
        val k = ByteArray(strBase + strings.length + 64)
        val b = ByteBuffer.wrap(k).order(ByteOrder.LITTLE_ENDIAN)
        for ((j, _) in names.withIndex()) {
            val e = pad + 12 * j
            b.putInt(e, 0)
            b.putInt(e + 4, at[j] - (e + 4))
            b.putInt(e + 8, nsZero - (e + 8))
        }
        for ((j, c) in crcs.withIndex()) b.putInt(pad + 12 * names.size + 4 * j, c)
        strings.toString().toByteArray(Charsets.ISO_8859_1).copyInto(k, strBase)
        return k
    }

    @Test
    fun kernelExportTable(@TempDir dir: File) {
        val k = kernel(listOf("alpha", "beta", "gamma"), listOf("a_gpl", "z_gpl"), listOf(1, 2, 3, 4, -1))
        val t = Kabi.table(k)
        assertThat(t.count).isEqualTo(5)
        assertThat(t.normal).isEqualTo(3)
        assertThat(t.rows.map { it.name }).containsExactly("alpha", "beta", "gamma", "a_gpl", "z_gpl").inOrder()
        assertThat(t.rows.map { it.gpl }).containsExactly(false, false, false, true, true).inOrder()
        assertThat(t.rows.last().crc).isEqualTo(0xffffffffL)
        assertThat(t.rows.first().ns).isEmpty()
        // a boot image: the kernel after the page (header v3: 4096)
        val boot = ByteArray(4096 + k.size)
        "ANDROID!".toByteArray().copyInto(boot)
        ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN).putInt(8, k.size).putInt(40, 3)
        k.copyInto(boot, 4096)
        val f = dir.resolve("boot.img")
        f.writeBytes(boot)
        assertThat(Kabi.kernelBytes(f)).isEqualTo(k)
        // two sort resets: not the layout this reader knows
        // b, c, a (a reset), d, b2 (a second one): not the layout this reader knows
        assertThrows(IllegalStateException::class.java) { Kabi.table(kernel(listOf("b", "c"), listOf("a", "d", "b2"), listOf(1, 2, 3, 4, 5))) }
    }

    @Test
    fun identifiers() {
        val k = "\u0000abc_1.x\$\u0000-no\u00009bad\u0000".toByteArray(Charsets.ISO_8859_1)
        assertThat(Kabi.ident(k, 1)).isEqualTo("abc_1.x\$")
        assertThat(Kabi.ident(k, 10)).isNull()
        assertThat(Kabi.ident(k, 14)).isNull()
        assertThat(Kabi.ident(k, 0)).isNull()
    }
}
