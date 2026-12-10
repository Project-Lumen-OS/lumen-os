// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.hdr

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The little-endian ELF64 files the Lumen HDR load gate reads (a kernel module .ko, aarch64): sections by name, the
 * symbols of .symtab in file order (index 0, the null symbol, included) and the relocations of a SHT_REL / SHT_RELA
 * section, the subset the gate's Python version read through pyelftools.
 */
class Elf(val data: ByteArray) {
    class Section(val index: Int, val name: String, val type: Int, val offset: Long, val size: Long, val link: Int, val info: Int, val entsize: Long)

    /** A symbol: [shndx] 0 is SHN_UNDEF, [bind] 0 is STB_LOCAL. */
    class Symbol(val name: String, val value: Long, val shndx: Int, val bind: Int)

    class Reloc(val offset: Long, val sym: Int)

    private val b: ByteBuffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val sections: List<Section>

    init {
        require(data.size > 64 && data[0] == 0x7f.toByte() && data[1] == 'E'.code.toByte() && data[4] == 2.toByte() && data[5] == 1.toByte()) {
            "not a little-endian ELF64 file"
        }
        val shoff = b.getLong(0x28)
        val shentsize = u16(0x3a)
        val shnum = u16(0x3c)
        val shstrndx = u16(0x3e)
        val raw = (0 until shnum).map { i ->
            val o = (shoff + i.toLong() * shentsize).toInt()
            longArrayOf(u32(o), u32(o + 4), b.getLong(o + 0x18), b.getLong(o + 0x20), u32(o + 0x28), u32(o + 0x2c), b.getLong(o + 0x38))
        }
        val strOff = raw[shstrndx][2]
        sections = raw.mapIndexed { i, r -> Section(i, cstr(strOff + r[0]), r[1].toInt(), r[2], r[3], r[4].toInt(), r[5].toInt(), r[6]) }
    }

    private fun u16(o: Int) = b.getShort(o).toInt() and 0xffff
    private fun u32(o: Int) = b.getInt(o).toLong() and 0xffffffffL

    fun cstr(at: Long): String {
        var e = at.toInt()
        while (data[e] != 0.toByte()) e++
        return String(data, at.toInt(), e - at.toInt(), Charsets.UTF_8)
    }

    fun section(name: String): Section? = sections.firstOrNull { it.name == name }

    fun bytes(s: Section): ByteArray = if (s.type == SHT_NOBITS) ByteArray(0) else data.copyOfRange(s.offset.toInt(), (s.offset + s.size).toInt())

    /** The symbols of .symtab in file order. */
    val symbols: List<Symbol> by lazy {
        val st = section(".symtab") ?: throw IllegalArgumentException("no .symtab")
        val strtab = sections[st.link]
        (0 until (st.size / 24).toInt()).map { i ->
            val o = (st.offset + i * 24L).toInt()
            val info = data[o + 4].toInt() and 0xff
            Symbol(cstr(strtab.offset + u32(o)), b.getLong(o + 8), u16(o + 6), info shr 4)
        }
    }

    fun relocs(s: Section): List<Reloc> {
        val ent = if (s.type == SHT_RELA) 24 else 16
        return (0 until (s.size / ent).toInt()).map { i ->
            val o = (s.offset + i.toLong() * ent).toInt()
            Reloc(b.getLong(o), (b.getLong(o + 8) ushr 32).toInt())
        }
    }

    companion object {
        const val SHT_RELA = 4
        const val SHT_NOBITS = 8
        const val SHT_REL = 9

        fun read(f: File) = Elf(f.readBytes())
    }
}
