// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File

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
    const val KERNEL = "vmlinux"

    /** arch/arm64/kernel/module.c apply_relocate_add (5.15). */
    private val REL_ARM64 = setOf(0) + (257..280) + (282..293) + 299
    /** arch/arm/kernel/module.c apply_relocate (4.19 and 5.15). */
    private val REL_ARM = setOf(0, 1, 2, 3, 10, 28, 29, 30, 38, 40) + (42..50)

    /** What the kernel or a module that is loaded already exports: the CRC, whether it is for GPL modules only, the namespace ("" none), and who has it. */
    class Symbol(val crc: Long?, val gpl: Boolean, val ns: String = "", val from: String = KERNEL, val proprietary: Boolean = false)

    /** What the stock module of the kernel says (the reference every module is compared with). */
    class Ref(val elfClass: Int, val machine: Int, val thisModuleSize: Int?, val initExit: Map<String, Long>, val vermagic: String?, val moduleLayout: Long?) {
        constructor(stock: Ko) : this(stock.elfClass, stock.machine, stock.thisModuleSize, stock.initExit, stock.vermagic, stock.moduleLayout)
    }

    /**
     * proprietaryMix: the stock kernel loads a GPL module that uses GPL-only symbols and symbols of a proprietary
     * module (the vendor's inherit_taint workaround, "a workarond here. must fix!" next to the mainline refusal in the
     * kernel image; profiled into the stock build folder as the file inherit_taint = vendor_workaround).
     */
    data class Policy(val sigOn: Boolean, val sigForce: Boolean, val modversions: Boolean, val lockdown: String, val loadpin: String, val proprietaryMix: Boolean = false)

    /**
     * One stock kernel: its exported table [kernel], reference, policy and [protected] exports, and what is loaded before the first module that is asked: the modules [loaded], and those of which only
     * a gate record knows the exports ([recorded]). [namespaces] has the namespaces of the exports of modules.
     */
    class Stock(val label: String, val kernel: Map<String, Symbol>, val ref: Ref, val policy: Policy, val loaded: List<Ko> = emptyList(), private val recorded: Map<String, Symbol> = emptyMap(),
        private val namespaces: Map<String, String> = emptyMap(), val protected: Set<String> = emptySet()) {
        fun symbols(of: Ko): Map<String, Symbol> = of.exports.mapValues { (name, export) -> Symbol(export.crc, export.gpl, namespaces[name].orEmpty(), of.name, of.proprietary) }
        val modules: Map<String, Symbol> = loaded.fold(recorded) { all, ko -> all + symbols(ko) }
    }

    /** One check: ok, warn or FAIL, and its detail, a text or a list of texts. The records of the gates have both. */
    class Check(val status: String, val detail: Any)

    class Result(val ko: String, val checks: Map<String, Check>) {
        val failed: Set<String> get() = checks.filterValues { it.status == "FAIL" }.keys
        val ok: Boolean get() = failed.isEmpty()
        /** The checks as a gate record has them. */
        val said: Map<String, List<Any>> get() = checks.mapValues { (_, check) -> listOf(check.status, check.detail) }

        fun line(label: String) = "%s %-30s %s  %s".format(if (ok) "ACCEPT" else "REFUSE", ko, label, checks.entries.joinToString("; ") { "${it.key}=${it.value.status}" })
    }

    /** A profiled stock build folder (Module.symvers, ref.ko, config; cmdline, protected and inherit_taint optional). */
    fun stock(dir: File, cmdline: File?, loaded: List<File>, modsyms: List<File>, label: String = dir.name, buildModule: File? = null): Stock {
        fun text(name: String) = File(dir, name).takeIf { it.isFile }?.readText().orEmpty()
        val config = text(if (buildModule == null) "config" else ".config").lines().filter { it.startsWith("CONFIG_") }.associate { it.substringBefore('=').removePrefix("CONFIG_") to it.substringAfter('=', "n") }
        fun config(key: String) = config[key] ?: "n"
        val enforced = Regex("(^|\\s)module\\.sig_enforce=(1|y|Y)").containsMatchIn(cmdline?.readText() ?: text("cmdline"))
        val policy = Policy(config("MODULE_SIG") == "y", config("MODULE_SIG_FORCE") == "y" || enforced, config("MODVERSIONS") == "y", config("SECURITY_LOCKDOWN_LSM"), config("SECURITY_LOADPIN"),
            text("inherit_taint").trim() == "vendor_workaround")
        val kernel = symvers(File(dir, "Module.symvers")).filter { it[2] == KERNEL }.associate { it[1] to Symbol(it[0].removePrefix("0x").toLong(16), it[3].endsWith("_GPL"), it.getOrElse(4) { "" }) }
        val namespaces = modsyms.flatMap(::symvers).filter { it.size > 4 && it[4].isNotEmpty() }.associate { it[1] to it[4] }
        val modules = loaded.flatMap { if (it.isDirectory) it.listFiles { file -> file.extension == "ko" }.orEmpty().sorted() else listOf(it) }.map(Ko::read)
        return Stock(label, kernel, Ref(Ko.read(buildModule ?: File(dir, "ref.ko"))), policy, modules, namespaces = namespaces, protected = text("protected").lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet())
    }

    /** The rows of a Module.symvers: CRC, name, module, export type, namespace. */
    private fun symvers(file: File): List<List<String>> = file.readLines().map { it.split('\t') }.filter { it.size > 3 }

    /** The modules in load order against one stock kernel. One that is refused exports nothing to those behind it. */
    fun check(stock: Stock, kos: List<Ko>): List<Result> {
        val modules = stock.modules.toMutableMap()
        return kos.map { ko -> Loading(stock, ko, modules).result().also { if (it.ok) modules += stock.symbols(ko) } }
    }

    /** The kernel [stock], in which [modules] are loaded, gets the module [ko]. */
    private class Loading(private val stock: Stock, private val ko: Ko, private val modules: Map<String, Symbol>) {
        private val ref = stock.ref
        private val policy = stock.policy
        /** What the module needs and somebody has. */
        private val found: Map<String, Symbol> = ko.undef.mapNotNull { (name, _) -> (stock.kernel[name] ?: modules[name])?.let { name to it } }.toMap()

        /** In the order in which the kernel asks. */
        fun result() = Result(File(ko.path).name, listOfNotNull("sig" to signature(), "elf" to elf(), "layout" to layout(), if (policy.modversions) "modstruct" to modstruct() else null, "vermagic" to vermagic(),
            "license" to licence(), "symbols" to symbols(), "exports" to exports(), "relocs" to relocations()).toMap())

        private fun judged(faults: List<String>, sound: String) = if (faults.isEmpty()) Check("ok", sound) else Check("FAIL", faults)

        private fun signature() = when {
            ko.signed -> Check("ok", "signed")
            policy.sigForce -> Check("FAIL", "unsigned and signature enforcement on")
            else -> Check("ok", if (policy.sigOn) "unsigned: loads, taint E" else "MODULE_SIG off")
        }

        private fun elf() = judged(listOfNotNull(
            "class ${ko.elfClass} != ${ref.elfClass}".takeIf { ko.elfClass != ref.elfClass },
            "machine ${ko.machine} != ${ref.machine}".takeIf { ko.machine != ref.machine },
            "e_type ${ko.type}".takeIf { ko.type != 1 },
            "RELA section on arm32".takeIf { ref.machine == Ko.EM_ARM && ko.hasRela },
        ), "ELF${32 * ko.elfClass} machine ${ko.machine}")

        private fun layout() = judged(
            listOfNotNull("this_module ${ko.thisModuleSize} != stock ${ref.thisModuleSize}".takeIf { ko.thisModuleSize != ref.thisModuleSize }) +
                ko.initExit.filter { (name, at) -> ref.initExit[name].let { it != null && it != at } }.map { (name, at) -> "$name at $at != stock ${ref.initExit[name]}" },
            "struct module ${ko.thisModuleSize} B, init/exit ${said(ko.initExit)}")

        private fun modstruct(): Check {
            val (own, kernel) = ko.moduleLayout to (stock.kernel["module_layout"]?.crc ?: ref.moduleLayout)
            return when {
                own == null -> Check("FAIL", "no __versions entry for module_layout (refused without MODULE_FORCE_LOAD)")
                kernel != null && own != kernel -> Check("FAIL", "module_layout ${crc(own)} != kernel ${crc(kernel)}")
                else -> Check("ok", "module_layout ${crc(own)}")
            }
        }

        private fun vermagic(): Check {
            // With MODVERSIONS the version in front does not count.
            fun part(text: String?) = if (policy.modversions) text?.dropWhile { it != ' ' }?.ifEmpty { text } else text
            val own = ko.vermagic
            return if (own != null && part(own) == part(ref.vermagic)) Check("ok", own) else Check("FAIL", "'$own' vs stock '${ref.vermagic}'")
        }

        private fun licence() = if (ko.proprietary) Check("warn", "proprietary: taint P, no GPL-only symbols") else Check("ok", ko.license!!)

        private fun symbols(): Check {
            val faults = ko.undef.mapNotNull { (name, weak) -> when (val symbol = found[name]) { null -> "$name: unknown symbol".takeIf { !weak }; else -> fault(name, symbol) } }
            val owners = found.values.filter { it.proprietary }.map { it.from }.toSortedSet()
            val mixed = !ko.proprietary && !policy.proprietaryMix && owners.isNotEmpty() && found.values.any { it.gpl }
            return judged(faults + listOfNotNull("uses GPL-only symbols and symbols of proprietary module ${owners.joinToString(",")} (inherit_taint)".takeIf { mixed }),
                "resolved ${said(mapOf(KERNEL to 0) + found.values.groupingBy { it.from }.eachCount())}")
        }

        /** Why the module may not use [symbol], null if it may. */
        private fun fault(name: String, symbol: Symbol): String? {
            val own = ko.versions[name].takeIf { policy.modversions }
            return when {
                symbol.gpl && ko.proprietary -> "$name: GPL-only"
                own != null && symbol.crc != null && own != symbol.crc -> "$name: CRC ${crc(own)} != ${symbol.from} ${crc(symbol.crc)}"
                symbol.ns.isNotEmpty() && symbol.ns !in ko.importNs -> "$name: namespace ${symbol.ns} not imported"
                else -> null
            }
        }

        private fun exports() = judged(ko.exports.keys.filter { it in stock.kernel || it in modules } + ko.exports.keys.filter { it in stock.protected }, "${ko.exports.size} exports")

        private fun relocations(): Check {
            val known = if (ref.machine == Ko.EM_AARCH64) REL_ARM64 else REL_ARM
            return judged((ko.relocs - known).sorted().map { "$it" }, "types ${ko.relocs.sorted()}")
        }
    }

    /** The records that are committed have a table in this form. */
    private fun said(table: Map<String, Any>) = table.entries.joinToString(", ", "{", "}") { "'${it.key}': ${it.value}" }
    fun crc(value: Long): String = "%08x".format(value)
}
