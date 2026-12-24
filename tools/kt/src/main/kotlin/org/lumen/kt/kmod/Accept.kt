// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import org.lumen.kt.hdr.Py

/**
 * The static model of a STOCK kernel's insmod for Lumen kernel modules (no device): per module, in the order
 * kernel/module.c load_module() checks (5.15 and 4.19):
 *  sig       unsigned is refused only with CONFIG_MODULE_SIG_FORCE=y or module.sig_enforce=1 on the command line,
 *            otherwise it loads with the E taint
 *  elf       ELF class and machine of the stock module, ET_REL, arm32 only REL sections
 *  layout    .gnu.linkonce.this_module = sizeof(struct module) of the stock kernel, init/exit at the stock offsets
 *  modstruct module_layout CRC = the kernel's (MODVERSIONS)
 *  vermagic  under MODVERSIONS only the part after the first space must equal the stock module's
 *  license   GPL-compatible (else the P taint and no GPL-only symbol)
 *  symbols   every undefined non-weak symbol in the kernel's table or a module loaded before (vendor modules, then
 *            the ones checked before it); GPL-only rule; CRC equal; namespace imported (5.x); a module that uses
 *            GPL-only symbols and symbols of a proprietary module is refused (5.15 inherit_taint) unless the stock
 *            kernel carries the vendor's workaround that lets it load (Policy.proprietaryMix)
 *  exports   no export clashing with the kernel or a loaded module, none in the stock protected list
 *  relocs    every relocation type one the arch's apply_relocate(_add) handles
 * The stock kernel is a {@link Stock}: from a profiled stock build (its Module.symvers, a stock module, the config, the
 * MBOOT command line) or from a gate record (HubGate).
 */
object Accept {
    /** arch/arm64/kernel/module.c apply_relocate_add (5.15). */
    val REL_ARM64 = setOf(0, 257, 258, 259, 260, 261, 262, 263, 264, 265, 266, 267, 268, 269, 270, 271, 272, 273, 274, 275,
        276, 277, 278, 279, 280, 282, 283, 284, 285, 286, 287, 288, 289, 290, 291, 292, 293, 299)
    /** arch/arm/kernel/module.c apply_relocate (4.19 and 5.15). */
    val REL_ARM = setOf(0, 1, 2, 3, 10, 28, 29, 30, 38, 40, 42, 43, 44, 45, 46, 47, 48, 49, 50)

    /** An exported kernel symbol: CRC, EXPORT_SYMBOL_GPL, namespace ("" none). */
    class Sym(val crc: Long?, val gpl: Boolean, val ns: String)

    /** What the stock module of the kernel says (the reference every module is compared with). */
    class Ref(val elfClass: Int, val machine: Int, val thisModuleSize: Int?, val initExit: Map<String, Long>, val vermagic: String?,
        val moduleLayout: Long?) {
        companion object {
            fun of(k: Ko) = Ref(k.elfClass, k.machine, k.thisModuleSize, k.initExit, k.vermagic, k.versions["module_layout"])
        }
    }

    /**
     * proprietaryMix: the stock kernel loads a GPL module that uses GPL-only symbols and symbols of a proprietary
     * module (the vendor's inherit_taint workaround, "a workarond here. must fix!" next to the mainline refusal in the
     * kernel image; profiled into the stock build folder as the file inherit_taint = vendor_workaround).
     */
    class Policy(val sigOn: Boolean, val sigForce: Boolean, val modversions: Boolean, val lockdown: String, val loadpin: String,
        val proprietaryMix: Boolean = false)

    /** An export of a vendor module already loaded, as a gate record keeps it (no file). */
    class VExport(val crc: Long?, val gpl: Boolean, val module: String, val proprietary: Boolean)

    /** One stock kernel: its exported table (vmlinux), reference, policy, protected exports, vendor modules loaded. */
    class Stock(val label: String, val ktab: Map<String, Sym>, val ref: Ref, val policy: Policy, val protected: Set<String> = emptySet(),
        val vendor: List<Ko> = emptyList(), val modns: Map<String, String> = emptyMap(), val vexports: Map<String, VExport> = emptyMap())

    /** One check: ok, warn or FAIL, and its detail (a String, a Number or a List of Strings). */
    class Check(val status: String, val detail: Any)

    class Result(val ko: String, val name: String, val checks: LinkedHashMap<String, Check>, val importsFrom: Map<String, String>) {
        val ok: Boolean get() = checks.values.none { it.status == "FAIL" }

        fun line(label: String) = "%s %-30s %s  %s".format(if (ok) "ACCEPT" else "REFUSE", ko, label,
            checks.entries.joinToString("; ") { "${it.key}=${it.value.status}" })

        fun json(): Map<String, Any?> = linkedMapOf("checks" to checks.mapValues { listOf(it.value.status, it.value.detail) },
            "ko" to ko, "name" to name, "ok" to ok)
    }

    fun tail(vm: String?): String? = if (vm != null && vm.contains(' ')) vm.substring(vm.indexOf(' ')) else vm

    fun cfg(config: String, key: String): String =
        Regex("^CONFIG_$key=(.*)$", RegexOption.MULTILINE).find(config)?.groupValues?.get(1) ?: "n"

    /** A Module.symvers: the vmlinux rows (CRC, name, module, export type, namespace). */
    fun symvers(text: String): Map<String, Sym> {
        val t = LinkedHashMap<String, Sym>()
        for (line in text.split('\n')) {
            val f = line.split('\t')
            if (f.size < 4 || f[2] != "vmlinux") continue
            t[f[1]] = Sym(f[0].removePrefix("0x").toLong(16), f[3].endsWith("_GPL"), if (f.size > 4) f[4] else "")
        }
        return t
    }

    /** A profiled stock build folder (Module.symvers, ref.ko, config; cmdline and protected optional). */
    fun stock(dir: File, cmdline: File?, vendor: List<File>, modsyms: List<File>, label: String = dir.name): Stock {
        val config = File(dir, "config").takeIf { it.isFile }?.readText() ?: ""
        val cmd = (cmdline ?: File(dir, "cmdline")).takeIf { it.isFile }?.readText() ?: ""
        val sigForce = cfg(config, "MODULE_SIG_FORCE") == "y" || Regex("(^|\\s)module\\.sig_enforce=(1|y|Y)").containsMatchIn(cmd)
        val mix = File(dir, "inherit_taint").takeIf { it.isFile }?.readText()?.trim() == "vendor_workaround"
        val policy = Policy(cfg(config, "MODULE_SIG") == "y", sigForce, cfg(config, "MODVERSIONS") == "y",
            cfg(config, "SECURITY_LOCKDOWN_LSM"), cfg(config, "SECURITY_LOADPIN"), mix)
        val prot = File(dir, "protected").takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        val modns = LinkedHashMap<String, String>()
        for (f in modsyms) for (line in f.readLines()) {
            val x = line.split('\t')
            if (x.size >= 5 && x[4].isNotEmpty()) modns[x[1]] = x[4]
        }
        return Stock(label, symvers(File(dir, "Module.symvers").readText()), Ref.of(Ko.read(File(dir, "ref.ko"))), policy, prot,
            collect(vendor).map { Ko.read(it) }, modns)
    }

    fun collect(paths: List<File>): List<File> = paths.flatMap { p ->
        if (p.isDirectory) (p.listFiles { f -> f.name.endsWith(".ko") } ?: emptyArray()).sortedBy { it.name } else listOf(p)
    }

    /** The modules in load order against one stock kernel. */
    fun check(s: Stock, kos: List<Ko>): List<Result> {
        val exporters = LinkedHashMap<String, VExport>()
        for ((sym, e) in s.vexports) exporters[sym] = e
        for (m in s.vendor) for ((sym, e) in m.exports) exporters[sym] = VExport(e.crc, e.gpl, m.name, m.proprietary)
        val ref = s.ref
        val armRel = if (ref.machine == Ko.EM_AARCH64) REL_ARM64 else REL_ARM
        val out = ArrayList<Result>()
        for (m in kos) {
            val c = LinkedHashMap<String, Check>()
            c["sig"] = if (m.signed || !s.policy.sigForce) Check("ok", if (m.signed) "signed" else if (s.policy.sigOn) "unsigned: loads, taint E" else "MODULE_SIG off")
                else Check("FAIL", "unsigned and signature enforcement on")
            val elfBad = ArrayList<String>()
            if (m.elfClass != ref.elfClass) elfBad.add("class ${m.elfClass} != ${ref.elfClass}")
            if (m.machine != ref.machine) elfBad.add("machine ${m.machine} != ${ref.machine}")
            if (m.type != 1) elfBad.add("e_type ${m.type}")
            if (ref.machine == Ko.EM_ARM && m.hasRela) elfBad.add("RELA section on arm32")
            c["elf"] = if (elfBad.isNotEmpty()) Check("FAIL", elfBad) else Check("ok", "ELF${32 * m.elfClass} machine ${m.machine}")
            val lay = ArrayList<String>()
            if (m.thisModuleSize != ref.thisModuleSize) lay.add("this_module ${m.thisModuleSize} != stock ${ref.thisModuleSize}")
            for (k in listOf("init_module", "cleanup_module")) {
                val a = m.initExit[k]
                val b = ref.initExit[k]
                if (a != null && b != null && a != b) lay.add("$k at $a != stock $b")
            }
            c["layout"] = if (lay.isNotEmpty()) Check("FAIL", lay) else Check("ok", "struct module ${m.thisModuleSize} B, init/exit ${Py.repr(m.initExit)}")
            if (s.policy.modversions) {
                val ml = m.versions["module_layout"]
                val kl = s.ktab["module_layout"]?.crc ?: ref.moduleLayout
                c["modstruct"] = when {
                    ml == null -> Check("FAIL", "no __versions entry for module_layout (refused without MODULE_FORCE_LOAD)")
                    kl != null && ml != kl -> Check("FAIL", "module_layout %08x != kernel %08x".format(ml, kl))
                    else -> Check("ok", "module_layout %08x".format(ml))
                }
            }
            val vmOk = m.vermagic != null && (if (s.policy.modversions) tail(m.vermagic) == tail(ref.vermagic) else m.vermagic == ref.vermagic)
            c["vermagic"] = if (vmOk) Check("ok", m.vermagic!!) else Check("FAIL", "${Py.repr(m.vermagic)} vs stock ${Py.repr(ref.vermagic)}")
            c["license"] = if (!m.proprietary) Check("ok", m.license!!) else Check("warn", "proprietary: taint P, no GPL-only symbols")
            val bad = ArrayList<String>()
            val seen = LinkedHashMap<String, Int>()
            seen["vmlinux"] = 0
            val from = LinkedHashMap<String, String>()
            var usesGpl = false
            val propOwners = java.util.TreeSet<String>()
            for ((nm, weak) in m.undef) {
                val crc: Long?
                val gpl: Boolean
                val ns: String
                val src: String
                val k = s.ktab[nm]
                val e = exporters[nm]
                when {
                    k != null -> { crc = k.crc; gpl = k.gpl; ns = k.ns; src = "vmlinux" }
                    e != null -> { crc = e.crc; gpl = e.gpl; ns = s.modns[nm] ?: ""; src = e.module; if (e.proprietary) propOwners.add(e.module) }
                    else -> { if (!weak) bad.add("$nm: unknown symbol"); continue }
                }
                seen[src] = (seen[src] ?: 0) + 1
                from[nm] = src
                if (gpl && m.proprietary) { bad.add("$nm: GPL-only"); continue }
                if (gpl) usesGpl = true
                if (s.policy.modversions) {
                    val mine = m.versions[nm]
                    if (mine != null && crc != null && mine != crc) { bad.add("%s: CRC %08x != %s %08x".format(nm, mine, src, crc)); continue }
                }
                if (ns.isNotEmpty() && ns !in m.importNs) bad.add("$nm: namespace $ns not imported")
            }
            if (usesGpl && propOwners.isNotEmpty() && !s.policy.proprietaryMix) {
                bad.add("uses GPL-only symbols and symbols of proprietary module ${propOwners.joinToString(",")} (inherit_taint)")
            }
            c["symbols"] = if (bad.isNotEmpty()) Check("FAIL", bad) else Check("ok", "resolved ${Py.repr(seen)}")
            val clash = m.exports.keys.filter { it in s.ktab || it in exporters }
            val prot = m.exports.keys.filter { it in s.protected }
            c["exports"] = if (clash.isNotEmpty() || prot.isNotEmpty()) Check("FAIL", clash + prot) else Check("ok", "${m.exports.size} exports")
            val odd = m.relocs.filter { it !in armRel }.sorted()
            c["relocs"] = if (odd.isNotEmpty()) Check("FAIL", odd.map { it.toString() }) else Check("ok", "types ${Py.repr(m.relocs.sorted())}")
            val r = Result(File(m.path).name, m.name, c, from)
            if (r.ok) for ((sym, ex) in m.exports) exporters[sym] = VExport(ex.crc, ex.gpl, m.name, m.proprietary)
            out.add(r)
        }
        return out
    }

    /** The JSON of one run, the form ko_accept.py wrote (sorted keys, indent 1). */
    fun json(s: Stock, results: List<Result>, symversPath: String, refPath: String): String = Py.json(linkedMapOf(
        "label" to s.label, "kernel_symvers" to symversPath, "ref_ko" to refPath,
        "ref" to linkedMapOf("vermagic" to s.ref.vermagic, "this_module_size" to s.ref.thisModuleSize, "init_exit" to s.ref.initExit,
            "module_layout" to s.ref.moduleLayout?.let { "%08x".format(it) }),
        "policy" to linkedMapOf("MODULE_SIG" to s.policy.sigOn, "sig_force" to s.policy.sigForce, "MODVERSIONS" to s.policy.modversions,
            "LOCKDOWN_LSM" to s.policy.lockdown, "LOADPIN" to s.policy.loadpin, "PROPRIETARY_MIX" to s.policy.proprietaryMix),
        "vendor_loaded" to s.vendor.map { it.name }.sorted(), "results" to results.map { it.json() }, "ok" to results.all { it.ok }),
        1, sortKeys = true) + "\n"
}
