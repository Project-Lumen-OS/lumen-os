// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.hdr

import java.io.File
import java.io.PrintStream

/**
 * The offline load gate of lumen_hdr.ko against a projector's stock kernel and its stock vendor modules (REF_KO gives
 * vermagic and the struct module layout): vermagic, struct module size and init/exit offsets equal to stock, every
 * undefined symbol versioned, every CRC equal to the stock export, every import found in stock vmlinux or one of the
 * given modules (exported there), depends only on them, the CFI check function present. Writes KO.gate.json and the
 * report lines exactly as the Python gate did (the record prebuilt/lumen_hdr_k5.15.192.ko.gate.json is one).
 */
object KoGate {
    private fun modinfo(f: Elf): List<String> {
        val s = f.section(".modinfo") ?: throw IllegalArgumentException("no .modinfo")
        return String(f.bytes(s), Charsets.UTF_8).split('\u0000').filter { it.isNotEmpty() }
    }

    private fun versions(f: Elf): LinkedHashMap<String, Long> {
        val d = f.section("__versions")?.let { f.bytes(it) } ?: ByteArray(0)
        val out = LinkedHashMap<String, Long>()
        var i = 0
        while (i < d.size) {
            var crc = 0L
            for (j in 7 downTo 0) crc = (crc shl 8) or (d[i + j].toLong() and 0xff)
            var e = i + 8
            val end = minOf(i + 64, d.size)
            while (e < end && d[e] != 0.toByte()) e++
            out[String(d, i + 8, e - i - 8, Charsets.UTF_8)] = crc
            i += 64
        }
        return out
    }

    /** sh_size of .gnu.linkonce.this_module and {symbol: offset} of its relocations (null: none). */
    private fun thisModule(f: Elf): Pair<Long, Map<String, Long>?> {
        val s = f.section(".gnu.linkonce.this_module") ?: throw IllegalArgumentException("no .gnu.linkonce.this_module")
        val syms = f.symbols
        var rel: LinkedHashMap<String, Long>? = null
        for (sec in f.sections) {
            if ((sec.type == Elf.SHT_REL || sec.type == Elf.SHT_RELA) && f.sections[sec.info].name == ".gnu.linkonce.this_module") {
                val m = LinkedHashMap<String, Long>()
                for (r in f.relocs(sec)) m[syms[r.sym].name] = r.offset
                rel = m
            }
        }
        return s.size to rel
    }

    private fun exports(path: String): Map<String, Long> {
        val syms = Elf.read(File(path)).symbols
        val crc = HashMap<String, Long>()
        for (x in syms) if (x.name.startsWith("__crc_")) crc[x.name.substring(6)] = x.value
        val out = LinkedHashMap<String, Long>()
        for (x in syms) if (x.name.startsWith("__ksymtab_") && x.name.substring(10) in crc) out[x.name.substring(10)] = crc[x.name.substring(10)]!!
        return out
    }

    private fun base(p: String) = p.substringAfterLast('/')

    fun verify(ko: String, image: String, refKo: String, mods: List<String>, out: PrintStream): Int {
        val checks = ArrayList<LinkedHashMap<String, Any?>>()
        var ok = true
        fun chk(name: String, cond: Boolean, detail: Any?) {
            ok = ok && cond
            checks += linkedMapOf("check" to name, "ok" to cond, "detail" to detail)
        }
        val f = Elf.read(File(ko))
        val ref = Elf.read(File(refKo))
        val mi = modinfo(f)
        val vm = mi.first { it.startsWith("vermagic=") }
        val rvm = modinfo(ref).first { it.startsWith("vermagic=") }
        chk("vermagic equals stock " + base(refKo), vm == rvm, vm)
        val namesMod = LinkedHashMap<String, Map<String, Long>>()
        for (m in mods) namesMod[base(m).dropLast(3)] = exports(m)
        val dep = mi.filter { it.startsWith("depends=") }
        val deps = if (dep.isNotEmpty() && dep[0].length > 8) dep[0].substring(8).split(',').toSet() else emptySet()
        chk("depends only on given stock modules", namesMod.keys.containsAll(deps), dep)
        val (sz, rel) = thisModule(f)
        val (rsz, rrel) = thisModule(ref)
        chk("struct module size equals stock", sz == rsz, "%d vs %d".format(sz, rsz))
        chk("init/exit offsets equal stock", rel == rrel, "%s vs %s".format(Py.repr(rel), Py.repr(rrel)))

        val stock = HashMap<String, Long>()
        for (r in Kabi.table(Kabi.kernelBytes(File(image))).rows) stock[r.name] = r.crc
        val ver = versions(f)
        val und = f.symbols.filter { it.shndx == 0 && it.name.isNotEmpty() && it.bind != 0 }.map { it.name }.toSortedSet().toList()
        val rows = ArrayList<LinkedHashMap<String, Any?>>()
        for (n in (und.toSet() + ver.keys).toSortedSet()) {
            val src = if (n in stock) "vmlinux" else namesMod.entries.firstOrNull { n in it.value }?.key
            val want = if (n in stock) stock[n] else src?.let { namesMod[it]!![n] }
            rows += linkedMapOf("sym" to n, "from" to src, "crc" to ver[n]?.let { "%08x".format(it) },
                "stock" to want?.let { "%08x".format(it) }, "equal" to (n in ver && want != null && ver[n] == want))
        }
        chk("every undefined symbol versioned", und.all { it in ver }, und.filter { it !in ver })
        chk("every import resolves in stock vmlinux or the given modules", rows.all { it["from"] != null }, rows.filter { it["from"] == null }.map { it["sym"] })
        chk("every CRC equals stock", rows.all { it["equal"] == true }, rows.filter { it["equal"] != true }.map { it["sym"] })
        chk("module_layout versioned", "module_layout" in ver, ver["module_layout"])
        val names = f.symbols.map { it.name }.toSet()
        chk("__cfi_check present (CFI_CLANG)", "__cfi_check" in names, "")
        val res = linkedMapOf<String, Any?>("ko" to ko, "checks" to checks, "imports" to rows, "ok" to ok)
        File("$ko.gate.json").writeText(Py.json(res, 1))
        for (c in checks) {
            val name = c["check"] as String
            val good = c["ok"] as Boolean
            val show = !good || name.startsWith("vermagic") || name.startsWith("struct") || name.startsWith("init")
            out.println(Py.left(name, 50) + " " + (if (good) "OK  " else "FAIL") + " " + (if (show) Py.str(c["detail"]) else ""))
        }
        val by = LinkedHashMap<String?, Int>()
        for (r in rows) by[r["from"] as String?] = (by[r["from"] as String?] ?: 0) + 1
        out.println("imports %d, by source %s, CRC equal %d".format(rows.size, Py.repr(by), rows.count { it["equal"] == true }))
        out.println("GATE " + if (ok) "GREEN" else "RED")
        return if (ok) 0 else 1
    }
}
