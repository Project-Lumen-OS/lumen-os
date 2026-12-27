// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.kmod

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A Linux kernel module file (.ko, ELF32 or ELF64, little endian) as the kernel's load_module() reads it: class and
 * machine, .modinfo (name, license, vermagic, depends, import_ns), the __versions CRCs, the size of
 * .gnu.linkonce.this_module and where init_module / cleanup_module are relocated inside it, the undefined symbols, its
 * own exports (with the __crc_* of each), the relocation types it needs and whether a signature is appended. Read only.
 */
class Ko(val path: String, val data: ByteArray) {
    class Sec(val name: String, val type: Int, val off: Int, val size: Int, val link: Int, val info: Int)

    /** One export of the module: its CRC (null without __crc_*), EXPORT_SYMBOL_GPL. */
    class Export(val crc: Long?, val gpl: Boolean)

    val is64: Boolean
    val type: Int
    val machine: Int
    val secs: List<Sec>
    /** The first value of every .modinfo key, in file order. */
    val info: Map<String, String>
    /** Every value of every .modinfo key (parmtype, lumen_stage, ...), in file order. */
    val infoAll: Map<String, List<String>>
    val importNs: Set<String>
    val name: String
    val versions: Map<String, Long>
    val thisModuleSize: Int?
    /** Undefined global or weak symbols in symbol table order: name to weak. */
    val undef: List<Pair<String, Boolean>>
    val exports: Map<String, Export>
    val relocs: Set<Int>
    val hasRela: Boolean
    /** init_module / cleanup_module: their relocation offsets inside .gnu.linkonce.this_module. */
    val initExit: Map<String, Long>
    val signed: Boolean

    private val b: ByteBuffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

    init {
        require(data.size > 52 && data[0] == 0x7f.toByte() && data[1] == 'E'.code.toByte() && data[2] == 'L'.code.toByte() &&
            data[3] == 'F'.code.toByte()) { "$path: not an ELF file" }
        require(data[5] == 1.toByte()) { "$path: not little endian" }
        is64 = data[4] == 2.toByte()
        type = u16(16)
        machine = u16(18)
        val shoff = if (is64) b.getLong(0x28).toInt() else u32(0x20).toInt()
        val shentsize = u16(if (is64) 0x3a else 0x2e)
        val shnum = u16(if (is64) 0x3c else 0x30)
        val shstrndx = u16(if (is64) 0x3e else 0x32)
        val raw = (0 until shnum).map { i ->
            val o = shoff + i * shentsize
            if (is64) intArrayOf(u32(o).toInt(), u32(o + 4).toInt(), b.getLong(o + 0x18).toInt(), b.getLong(o + 0x20).toInt(),
                u32(o + 0x28).toInt(), u32(o + 0x2c).toInt())
            else intArrayOf(u32(o).toInt(), u32(o + 4).toInt(), u32(o + 0x10).toInt(), u32(o + 0x14).toInt(),
                u32(o + 0x18).toInt(), u32(o + 0x1c).toInt())
        }
        val so = raw[shstrndx][2]
        secs = raw.map { Sec(cstr(so + it[0]), it[1], it[2], it[3], it[4], it[5]) }
        val by = secs.associateBy { it.name }

        val inf = LinkedHashMap<String, String>()
        val all = LinkedHashMap<String, MutableList<String>>()
        val ns = LinkedHashSet<String>()
        by[".modinfo"]?.let { mi ->
            for (x in String(data, mi.off, mi.size, Charsets.ISO_8859_1).split('\u0000')) {
                val eq = x.indexOf('=')
                if (eq < 0) continue
                val k = x.substring(0, eq)
                val v = x.substring(eq + 1)
                if (k == "import_ns") ns.add(v)
                inf.putIfAbsent(k, v)
                all.getOrPut(k) { ArrayList() }.add(v)
            }
        }
        info = inf
        infoAll = all
        importNs = ns
        name = inf["name"] ?: File(path).name.removeSuffix(".ko").replace('-', '_')

        val ver = LinkedHashMap<String, Long>()
        by["__versions"]?.let { v ->
            var o = v.off
            while (o < v.off + v.size) {
                val crc = (if (is64) b.getLong(o) else u32(o)) and 0xffffffffL
                ver[cstr(o + if (is64) 8 else 4)] = crc
                o += 64
            }
        }
        versions = ver

        val tm = by[".gnu.linkonce.this_module"]
        thisModuleSize = tm?.size
        val tmi = if (tm == null) -1 else secs.indexOf(tm)
        val st = secs.first { it.type == SHT_SYMTAB }
        val strtab = secs[st.link]
        val esz = if (is64) 24 else 16
        val und = ArrayList<Pair<String, Boolean>>()
        val exp = LinkedHashMap<String, Boolean>()
        val crcs = HashMap<String, Long>()
        val symName = HashMap<Int, String>()
        for (i in 0 until st.size / esz) {
            val o = st.off + esz * i
            val no = u32(o).toInt()
            val inf8: Int
            val shndx: Int
            val value: Long
            if (is64) {
                inf8 = data[o + 4].toInt() and 0xff; shndx = u16(o + 6); value = b.getLong(o + 8)
            } else {
                value = u32(o + 4); inf8 = data[o + 12].toInt() and 0xff; shndx = u16(o + 14)
            }
            val nm = if (no != 0) cstr(strtab.off + no) else ""
            symName[i] = nm
            val bind = inf8 shr 4
            if (shndx == 0 && nm.isNotEmpty() && (bind == 1 || bind == 2)) und.add(nm to (bind == 2))
            if (nm.startsWith("__crc_") && shndx == SHN_ABS) crcs[nm.substring(6)] = value and 0xffffffffL
            if (nm.startsWith("__ksymtab_") && shndx != 0 && shndx != SHN_ABS && shndx < secs.size) {
                val sn = secs[shndx].name
                if (sn.startsWith("___ksymtab_gpl+") || sn == "__ksymtab_gpl") exp[nm.substring(10)] = true
                else if (sn.startsWith("___ksymtab+") || sn == "__ksymtab") exp[nm.substring(10)] = false
            }
        }
        undef = und
        exports = exp.mapValues { (k, gpl) -> Export(crcs[k], gpl) }

        val rel = java.util.TreeSet<Int>()
        var rela = false
        val ie = LinkedHashMap<String, Long>()
        for (s in secs) {
            if (s.type != SHT_RELA && s.type != SHT_REL) continue
            if (s.type == SHT_RELA) rela = true
            val rs = if (is64) (if (s.type == SHT_RELA) 24 else 16) else (if (s.type == SHT_RELA) 12 else 8)
            var o = s.off
            while (o < s.off + s.size) {
                val rOff: Long
                val t: Int
                val si: Int
                if (is64) {
                    rOff = b.getLong(o); val ri = b.getLong(o + 8); t = (ri and 0xffffffffL).toInt(); si = (ri ushr 32).toInt()
                } else {
                    rOff = u32(o); val ri = u32(o + 4); t = (ri and 0xff).toInt(); si = (ri ushr 8).toInt()
                }
                rel.add(t)
                val sn = symName[si]
                if (s.info == tmi && (sn == "init_module" || sn == "cleanup_module")) ie[sn] = rOff
                o += rs
            }
        }
        relocs = rel
        hasRela = rela
        initExit = ie
        val tail = "~Module signature appended~\n".toByteArray(Charsets.ISO_8859_1)
        signed = data.size >= tail.size && data.copyOfRange(data.size - tail.size, data.size).contentEquals(tail)
    }

    val license: String? get() = info["license"]
    val proprietary: Boolean get() = license !in GPL_OK
    val vermagic: String? get() = info["vermagic"]
    val depends: List<String> get() = info["depends"]?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()
    val elfClass: Int get() = if (is64) 2 else 1
    /** As kprofiles.tsv calls it, `?` for anything else. */
    val arch: String get() = if (is64 && machine == EM_AARCH64) "arm64" else if (!is64 && machine == EM_ARM) "arm32" else "?"
    val moduleLayout: Long? get() = versions["module_layout"]

    private fun u16(o: Int) = b.getShort(o).toInt() and 0xffff
    private fun u32(o: Int) = b.getInt(o).toLong() and 0xffffffffL

    private fun cstr(at: Int): String {
        var e = at
        while (data[e] != 0.toByte()) e++
        return String(data, at, e - at, Charsets.ISO_8859_1)
    }

    companion object {
        const val SHT_SYMTAB = 2
        const val SHT_RELA = 4
        const val SHT_REL = 9
        const val SHN_ABS = 0xfff1
        const val EM_ARM = 40
        const val EM_AARCH64 = 183
        /** The licences kernel/module.c license_is_gpl_compatible() takes. */
        val GPL_OK = setOf("GPL", "GPL v2", "GPL and additional rights", "Dual BSD/GPL", "Dual MIT/GPL", "Dual MPL/GPL")

        fun read(f: File) = Ko(f.path, f.readBytes())
    }
}
