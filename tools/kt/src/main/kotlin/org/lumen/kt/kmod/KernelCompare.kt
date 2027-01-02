// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import java.io.PrintStream

/** Offline ABI diagnostics. Never modify inputs, import a stock CRC table or attempt to load a driver. */
internal object KernelCompare {
    /** Each kernel name counts once. Two drivers asking for different versions cannot both pass. */
    fun mismatches(kernel: Map<String, Accept.Symbol>, needs: List<Map<String, Long>>, provided: Set<String>): Map<String, String?> {
        val expected = sortedMapOf<String, MutableSet<Long>>()
        for (driver in needs) for ((name, crc) in driver) {
            if (name !in provided || name in kernel) expected.getOrPut(name) { sortedSetOf() }.add(crc)
        }
        return expected.mapValues { (name, versions) ->
            val actual = kernel[name]?.crc
            when {
                versions.size > 1 -> "conflict " + versions.joinToString("/") { Accept.crc(it) }
                actual == null -> "missing"
                actual != versions.single() -> "want ${Accept.crc(versions.single())} got ${Accept.crc(actual)}"
                else -> null
            }
        }
    }

    /** Require providers before consumers. Never treat a refused driver's exports as available. */
    fun order(dependencies: Map<String, Set<String>>): List<String> {
        val pending = dependencies.toSortedMap()
        val result = mutableListOf<String>()
        while (pending.isNotEmpty()) {
            val ready = pending.filterValues { deps -> deps.none { it in pending } }.keys
            require(ready.isNotEmpty()) { "cyclic module dependencies: ${pending.keys}" }
            result.addAll(ready)
            ready.forEach(pending::remove)
        }
        return result
    }

    /** A distribution may contain mutually exclusive radios with identical exports. Use each driver's
     * declared dependency closure, never the union of exports of all variants on disk. */
    fun closure(name: String, dependencies: Map<String, Set<String>>): Set<String> {
        val needed = mutableSetOf<String>()
        fun visit(key: String) {
            if (needed.add(key)) dependencies[key].orEmpty().forEach(::visit)
        }
        visit(name)
        return needed
    }

    // Some vendor drivers omit real dependencies from modinfo. Infer only unambiguous ones.
    // Where several radios export the same name, the declared dependency selects the variant.
    fun dependencies(declared: Set<String>, imports: List<String>, providers: Map<String, List<String>>): Set<String> =
        declared + imports.mapNotNull { providers[it]?.singleOrNull() }

    fun report(dir: File, reference: File, files: List<File>, out: PrintStream): Boolean {
        require(files.isNotEmpty()) { "no drivers" }
        require(reference.canonicalFile.toPath().startsWith(dir.canonicalFile.toPath())) { "reference must be built in candidate tree" }
        val build = Accept.stock(dir, null, emptyList(), emptyList(), buildModule = reference)
        require(build.policy.modversions) { "candidate .config must enable CONFIG_MODVERSIONS" }
        val ref = build.ref
        require(ref.thisModuleSize != null && ref.vermagic != null && ref.moduleLayout != null &&
            ref.moduleLayout == build.kernel["module_layout"]?.crc) { "missing or inconsistent candidate layout" }
        fun key(name: String) = name.replace('-', '_')
        val drivers = files.map(Ko::read).associateBy { key(it.name) }
        require(drivers.size == files.size) { "duplicate module names, compare one firmware at a time" }
        val providers = drivers.flatMap { (name, driver) -> driver.exports.keys.map { it to name } }.groupBy({ it.first }, { it.second })
        val deps = drivers.mapValues { (_, driver) ->
            val imports = driver.undef.filterNot { it.second || it.first in build.kernel }.map { it.first }
            dependencies(driver.depends.map(::key).toSet(), imports, providers)
        }
        val sorted = order(deps)
        val symbols = mismatches(build.kernel, drivers.values.map { it.versions }, providers.keys)
        out.println("candidate layout=${Accept.crc(ref.moduleLayout)} size=${ref.thisModuleSize} vermagic=${ref.vermagic}")
        out.println("driver\tcheck\tdetail")
        var passed = 0
        for (name in sorted) {
            val needed = closure(name, deps)
            val group = sorted.filter { it in needed }.map(drivers::getValue)
            val checks = Accept.check(build, group)
            val result = checks.last()
            val faults = result.failed.map { "$it\t${result.checks.getValue(it).detail}" }.toMutableList()
            val refused = checks.dropLast(1).filterNot { it.ok }.map { it.ko }
            val missing = needed - drivers.keys
            if (missing.isNotEmpty()) faults.add("missing modules\t$missing")
            if (refused.isNotEmpty()) faults.add("refused dependencies\t$refused")
            for (symbol in drivers.getValue(name).versions.keys.sorted()) {
                symbols[symbol]?.let { faults.add("version\t$symbol $it") }
            }
            if (faults.isEmpty()) passed++ else faults.forEach { out.println("${result.ko}\t$it") }
        }
        out.println("kernel symbols ${symbols.values.count { it == null }}/${symbols.size}, static checks $passed/${drivers.size}, " +
            "exact vermagic ${drivers.values.count { it.vermagic == ref.vermagic }}/${drivers.size}")
        return passed == drivers.size
    }
}
