// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.hdr

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/**
 * kt lumen-hdr: the tables header, the kernel export table, the ELF reader, the load gate and the Python text forms
 * the gate record and the reports keep (the parity with the Python scripts on the real stock files: the branch's
 * proof in tools/kt; here synthetic inputs that pin each rule).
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
    fun roundingIsPythons() {
        assertThat(LumenHdr.pyRound(2.5)).isEqualTo(2L)
        assertThat(LumenHdr.pyRound(3.5)).isEqualTo(4L)
        assertThat(LumenHdr.pyRound(-0.5)).isEqualTo(0L)
        assertThat(Py.f(0.125, 2)).isEqualTo("0.12")
        assertThat(Py.f(1.005, 2)).isEqualTo("1.00")   // the exact binary value is below 1.005
        assertThat(Py.f(-0.001, 2)).isEqualTo("-0.00")
        assertThat(Py.f(100.5, 0)).isEqualTo("100")
        assertThat(Py.f(4.0, 1)).isEqualTo("4.0")
    }

    @Test
    fun pythonTextForms() {
        assertThat(Py.repr(linkedMapOf("init_module" to 328L, "cleanup_module" to 872L))).isEqualTo("{'init_module': 328, 'cleanup_module': 872}")
        assertThat(Py.repr(null)).isEqualTo("None")
        assertThat(Py.repr(listOf("a", null, true))).isEqualTo("['a', None, True]")
        assertThat(Py.repr(linkedMapOf<String?, Int>("vmlinux" to 40, null to 1))).isEqualTo("{'vmlinux': 40, None: 1}")
        assertThat(Py.repr("it's")).isEqualTo("\"it's\"")
        assertThat(Py.repr("a'b\"c")).isEqualTo("'a\\'b\"c'")
        assertThat(Py.str("x")).isEqualTo("x")
        assertThat(Py.floatRepr(1.0)).isEqualTo("1.0")
        assertThat(Py.floatRepr(0.1)).isEqualTo("0.1")
        assertThat(Py.floatRepr(1e-05)).isEqualTo("1e-05")
        assertThat(Py.json(linkedMapOf("ko" to "a/b.ko", "checks" to listOf(linkedMapOf("ok" to true, "detail" to emptyList<String>())),
            "n" to 47L, "x" to null, "u" to "é"), 1)).isEqualTo(
            "{\n \"ko\": \"a/b.ko\",\n \"checks\": [\n  {\n   \"ok\": true,\n   \"detail\": []\n  }\n ],\n \"n\": 47,\n \"x\": null,\n \"u\": \"\\u00e9\"\n}")
        assertThat(Py.json(linkedMapOf("b" to "2", "a" to "1"), 1, sortKeys = true)).isEqualTo("{\n \"a\": \"1\",\n \"b\": \"2\"\n}")
        assertThat(Py.left("ab", 4) + "|").isEqualTo("ab  |")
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
    fun kernelExportTable() {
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
        val f = Files.createTempFile("boot", ".img").toFile()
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

    /** A minimal ELF64 .ko: sections .symtab/.strtab/.shstrtab, .modinfo, __versions, this_module + its RELA. */
    private fun ko(syms: List<Triple<String, Long, Int>>, modinfo: List<String>, versions: List<Pair<String, Long>>,
                   thisSize: Int, rela: List<Pair<String, Long>>): ByteArray {
        val strtab = StringBuilder("\u0000")
        val symOff = ArrayList<Int>()
        val all = listOf(Triple("", 0L, 0)) + syms
        for (s in all) { symOff += if (s.first.isEmpty()) 0 else strtab.length; if (s.first.isNotEmpty()) strtab.append(s.first).append('\u0000') }
        val names = listOf("", ".symtab", ".strtab", ".shstrtab", ".modinfo", "__versions", ".gnu.linkonce.this_module", ".rela.gnu.linkonce.this_module")
        val shstr = StringBuilder()
        val nameOff = names.map { val o = shstr.length; shstr.append(it).append('\u0000'); o }
        val symtab = ByteBuffer.allocate(24 * all.size).order(ByteOrder.LITTLE_ENDIAN)
        for ((i, s) in all.withIndex()) {
            symtab.putInt(24 * i, symOff[i])
            symtab.put(24 * i + 4, ((if (s.first.startsWith("local_")) 0 else 1) shl 4).toByte())   // STB_LOCAL / STB_GLOBAL
            symtab.putShort(24 * i + 6, s.third.toShort())
            symtab.putLong(24 * i + 8, s.second)
        }
        val mi = modinfo.joinToString("\u0000", postfix = "\u0000").toByteArray()
        val ver = ByteBuffer.allocate(64 * versions.size).order(ByteOrder.LITTLE_ENDIAN)
        for ((i, v) in versions.withIndex()) { ver.putLong(64 * i, v.second); v.first.toByteArray().copyInto(ver.array(), 64 * i + 8) }
        val rel = ByteBuffer.allocate(24 * rela.size).order(ByteOrder.LITTLE_ENDIAN)
        for ((i, r) in rela.withIndex()) { rel.putLong(24 * i, r.second); rel.putLong(24 * i + 8, (all.indexOfFirst { it.first == r.first }.toLong() shl 32) or 257) }
        val blobs = listOf(ByteArray(0), symtab.array(), strtab.toString().toByteArray(), shstr.toString().toByteArray(), mi, ver.array(),
            ByteArray(thisSize), rel.array())
        val types = listOf(0, 2, 3, 3, 1, 1, 1, 4)
        var off = 64
        val offs = blobs.map { val o = off; off += it.size; o }
        val shoff = off
        val out = ByteBuffer.allocate(shoff + 64 * blobs.size).order(ByteOrder.LITTLE_ENDIAN)
        byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1).copyInto(out.array())
        out.putLong(0x28, shoff.toLong()); out.putShort(0x3a, 64); out.putShort(0x3c, blobs.size.toShort()); out.putShort(0x3e, 3)
        for ((i, b) in blobs.withIndex()) {
            b.copyInto(out.array(), offs[i])
            val o = shoff + 64 * i
            out.putInt(o, nameOff[i]); out.putInt(o + 4, types[i]); out.putLong(o + 0x18, offs[i].toLong()); out.putLong(o + 0x20, b.size.toLong())
            if (i == 1) { out.putInt(o + 0x28, 2); out.putLong(o + 0x38, 24) }
            if (i == 7) { out.putInt(o + 0x28, 1); out.putInt(o + 0x2c, 6); out.putLong(o + 0x38, 24) }
        }
        return out.array()
    }

    @Test
    fun theLoadGate() {
        val dir = Files.createTempDirectory("kogate").toFile()
        val image = File(dir, "Image").apply { writeBytes(kernel(listOf("module_layout", "printk"), listOf("kfree"), listOf(0x22, 0x11, 0x33))) }
        val vm = "vermagic=5.15.192 SMP preempt mod_unload modversions aarch64"
        val ref = File(dir, "ref.ko").apply { writeBytes(ko(listOf(Triple("init_module", 0, 5), Triple("cleanup_module", 0, 5)), listOf(vm), emptyList(), 896,
            listOf("init_module" to 328L, "cleanup_module" to 872L))) }
        // an export entry without its __crc_ symbol is no versioned export (left out of Module.symvers)
        val mik = File(dir, "mik.ko").apply { writeBytes(ko(listOf(Triple("__crc_KDrv_Read", 0x44, 0xfff1), Triple("__ksymtab_KDrv_Read", 0, 3),
            Triple("__ksymtab_KDrv_NoCrc", 0, 3)),
            listOf(vm), emptyList(), 896, emptyList())) }
        fun mine(crcKfree: Long, depends: String) = ko(listOf(Triple("printk", 0, 0), Triple("kfree", 0, 0), Triple("KDrv_Read", 0, 0),
            Triple("local_undefined", 0, 0),
            Triple("init_module", 0, 5), Triple("cleanup_module", 0, 5), Triple("__cfi_check", 0, 2)),
            listOf("license=GPL", depends, vm), listOf("module_layout" to 0x22L, "printk" to 0x11L, "kfree" to crcKfree, "KDrv_Read" to 0x44L), 896,
            listOf("init_module" to 328L, "cleanup_module" to 872L))
        val good = File(dir, "lumen_hdr.ko").apply { writeBytes(mine(0x33, "depends=mik")) }
        val o = ByteArrayOutputStream()
        val rc = KoGate.verify(good.path, image.path, ref.path, listOf(mik.path), PrintStream(o, true))
        val text = o.toString(Charsets.UTF_8)
        assertThat(rc).isEqualTo(0)
        assertThat(text).contains(Py.left("init/exit offsets equal stock", 50) + " OK   {'init_module': 328, 'cleanup_module': 872} vs {'init_module': 328, 'cleanup_module': 872}\n")
        assertThat(text).contains(Py.left("every CRC equals stock", 50) + " OK   \n")
        assertThat(text).contains("imports 4, by source {'mik': 1, 'vmlinux': 3}, CRC equal 4\n")
        assertThat(text).endsWith("GATE GREEN\n")
        val rec = File(dir, "lumen_hdr.ko.gate.json").readText()
        assertThat(rec).startsWith("{\n \"ko\": \"${good.path}\",\n \"checks\": [\n  {\n   \"check\": \"vermagic equals stock ref.ko\",")
        assertThat(rec).contains("   \"detail\": [\n    \"depends=mik\"\n   ]")
        assertThat(rec).endsWith("\n ],\n \"ok\": true\n}")
        // a CRC that differs and a dependency on a module not given turn it RED
        val badKo = File(dir, "bad.ko").apply { writeBytes(mine(0x99, "depends=mik,other")) }
        val o2 = ByteArrayOutputStream()
        assertThat(KoGate.verify(badKo.path, image.path, ref.path, listOf(mik.path), PrintStream(o2, true))).isEqualTo(1)
        val t2 = o2.toString(Charsets.UTF_8)
        assertThat(t2).contains(Py.left("every CRC equals stock", 50) + " FAIL ['kfree']")
        assertThat(t2).contains(Py.left("depends only on given stock modules", 50) + " FAIL ['depends=mik,other']")
        assertThat(t2).endsWith("GATE RED\n")
        // Module.symvers: the kernel's rows, then the module's exports
        val (sv, n, v) = LumenHdr.symvers(image, listOf(mik))
        assertThat(sv).isEqualTo("0x00000022\tmodule_layout\tvmlinux\tEXPORT_SYMBOL\t\n0x00000011\tprintk\tvmlinux\tEXPORT_SYMBOL\t\n" +
            "0x00000033\tkfree\tvmlinux\tEXPORT_SYMBOL_GPL\t\n0x00000044\tKDrv_Read\tmik\tEXPORT_SYMBOL\t\n")
        assertThat(n to v).isEqualTo(4 to 3)
    }
}
