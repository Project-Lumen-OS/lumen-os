// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import java.io.File
import java.util.zip.ZipFile
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.Tree
import org.lumen.kt.UsageError

/**
 * kt hal-codes: the number of every call of the vendor HAL gmpf, read out of the files of an unpacked stock firmware, without a projector.
 *
 *   kt hal-codes hidl LIB [INTERFACE...]   vendor/lib/xgimi.hardware.gmpf@1.0.so. The interfaces are Gmpf and Gmpf2
 *   kt hal-codes aidl LIB JAR              vendor/lib/xgimi.hardware.gmpf-V1-ndk.so, the one of 32 bit, and system_ext/framework/com.xgimi.middle.jar
 *
 * The table goes to the standard output. That of HIDL lies in vendors/xgimi/hal-tables/gmpf-hidl, and ./gradlew generateHalCodes takes the numbers for the apps out of it. That of AIDL is
 * research/aidl_codes*.tsv of the model, and `hal_codes` in its [device] names it. The list of the calls that nobody may send (`hal_banned`) is kept by hand: look there first at every method that a
 * new firmware has more. [ask] starts a program of the NDK or the SDK and gives its lines.
 */
class HalCodes(private val ask: (String, List<String>) -> List<String> = { tool, words -> OutsideTool(tool).lines(*words.toTypedArray()) }) {
    fun main(args: List<String>, io: Io): Int {
        val files = args.drop(1).map(::File)
        when {
            args.firstOrNull() == "hidl" && args.size > 1 -> io.out.print(hidl(files[0], args.drop(2).ifEmpty { listOf("Gmpf", "Gmpf2") }))
            args.firstOrNull() == "aidl" && args.size == 3 -> io.out.print(aidl(files[0], files[1]))
            else -> throw UsageError("usage: kt hal-codes (hidl LIB [INTERFACE...] | aidl LIB JAR)", "a firmware is needed")
        }
        return 0
    }

    // ---- HIDL

    /**
     * hidl-gen numbers the methods of an interface 1, 2, ... in their order and writes the functions of the proxy in the same one, so the order of their addresses in the library is the number of
     * each. The functions of the stub are a second witness where the library has them.
     */
    private fun hidl(lib: File, interfaces: List<String>): String {
        val found = ask("llvm-nm", listOf("-D", "--defined-only", "-C", "-n", lib.path)).mapNotNull { hidlMethod.matchEntire(it.trim())?.destructured?.toList() }
        val methods = interfaces.associateWith { name ->
            val proxy = found.filter { it[0] == "BpHw" && it[1] == name }.distinctBy { it[2] }.map { it[2] to arguments(it[3]) }
            if (proxy.isEmpty()) throw ToolError("$lib has no proxy BpHw$name")
            proxy.firstOrNull { it.second.take(2) != own }?.let { throw ToolError("$lib: BpHw$name::_hidl_${it.first} does not begin with ${own.joinToString(", ")}") }
            val stub = found.filter { it[0] == "BnHw" && it[1] == name }.map { it[2] }.distinct()
            if (stub.isNotEmpty() && stub != proxy.map { it.first }) throw ToolError("$lib: the stub of $name has its methods in another order than the proxy, so nobody can say their numbers")
            proxy
        }
        return (listOf("# ${lib.name}: stock HIDL code table read by kt hal-codes (code = position of the proxy function)", "# library ${lib.name} sha256 ${Tree.sha256(lib)}") +
            methods.map { (name, all) -> "# BpHw$name: ${all.size} methods" } + "# proxy\tcode\tmethod(wire arguments)" +
            methods.flatMap { (name, all) -> all.mapIndexed { index, (method, arguments) -> "BpHw$name\t${index + 1}\t_hidl_$method(${arguments.drop(2).joinToString(", ")})" } }).joinToString("") { "$it\n" }
    }

    /** The arguments of a C++ function. A comma inside of <> or () belongs to a type. */
    private fun arguments(text: String): List<String> {
        var depth = 0
        return text.map { sign -> if (sign in "<(") depth++ else if (sign in ">)") depth--; if (sign == ',' && depth == 0) '\n' else sign }.joinToString("").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    // ---- AIDL

    private data class Method(val service: String, val name: String)
    /** [code] is null if the function sends no number of its own. */
    private class Proxy(val code: Int?, val arguments: String)
    private class Stub(val code: Int, val signature: String)

    /** The numbers stand in both files, written by two compilers. A table on which they do not agree is refused. */
    private fun aidl(lib: File, jar: File): String {
        val (proxies, stubs) = proxies(lib) to stubs(jar)
        val wrong = (proxies.keys + stubs.keys).sortedWith(compareBy({ it.service }, { it.name })).mapNotNull { method ->
            val (proxy, stub) = proxies[method] to stubs[method]
            if (proxy == null || stub == null) "${method.service}.${method.name} is only in ${if (proxy == null) jar.name else lib.name}"
            else if (proxy.code == null && method.name !in meta) "${method.service}.${method.name}: nobody can say its number in ${lib.name}"
            else if (proxy.code != null && proxy.code != stub.code) "${method.service}.${method.name} is ${proxy.code} in ${lib.name} and ${stub.code} in ${jar.name}" else null
        }
        if (stubs.isEmpty() || wrong.isNotEmpty()) throw ToolError(wrong.ifEmpty { listOf("$jar has no stub of $PACKAGE") }.joinToString("\n"))
        return "# ${lib.name} sha256 ${Tree.sha256(lib)}\n# ${jar.name} sha256 ${Tree.sha256(jar)}\n# service\tcode\tmethod\tsignature\tndk_proxy_args\tkind\tsource\n" +
            stubs.entries.sortedWith(compareBy({ it.key.service }, { it.value.code })).joinToString("") { (method, stub) ->
                val proxy = proxies.getValue(method)
                val kind = if (method.name in meta) "meta" else if (method.service.endsWith("Callback")) "callback" else "method"
                "${method.service}\t${stub.code}\t${method.name}\t${stub.signature}\t${proxy.arguments}\t$kind\t${if (proxy.code == null) "java" else "ndk+java"}\n"
            }
    }

    /** Where a call of the function [name] of another library goes: its entry of 16 bytes in the table .plt, behind a head of 32, in the order of the relocations. */
    private fun jump(lib: File, name: String): Long {
        val table = ask("llvm-readelf", listOf("-S", "-W", lib.path)).firstNotNullOfOrNull { plt.find(it) } ?: throw ToolError("$lib has no table .plt")
        val index = ask("llvm-readelf", listOf("-r", "-W", lib.path)).filter { "R_ARM_JUMP_SLOT" in it }.indexOfFirst { it.trim().split(Regex("\\s+")).last().substringBefore('@') == name }
        if (index < 0) throw ToolError("$lib never calls $name")
        return table.groupValues[1].toLong(16) + 32 + 16 * index
    }

    /** Every method of a proxy sends its number as the second argument of AIBinder_transact, which is the register r1. */
    private fun proxies(lib: File): Map<Method, Proxy> {
        val transact = jump(lib, "AIBinder_transact")
        val functions = ask("llvm-nm", listOf("-D", "--defined-only", "-C", lib.path)).mapNotNull { line ->
            aidlMethod.matchEntire(line.trim())?.destructured?.let { (address, service, name, arguments) -> if (name == "Bp$service") null else address.toLong(16) and 1L.inv() to (Method(service, name) to plain(arguments)) }
        }.toMap()
        val codes = HashMap<Long, Int?>()
        var (function, register) = 0L to null as Int?
        for (line in ask("llvm-objdump", listOf("-d", "--triple=thumbv7-linux-androideabi", "--no-show-raw-insn", lib.path))) {
            val head = start.matchEntire(line)
            if (head != null) { function = head.groupValues[1].toLong(16); register = null; continue }
            val set = setsCode.find(line)
            if (set != null) register = Integer.decode(set.groupValues[1])
            else if (writesCode.containsMatchIn(line)) register = null
            else if (function in functions && function !in codes && calls.find(line)?.groupValues?.get(1)?.toLong(16) == transact) codes[function] = register
        }
        return functions.entries.associate { (address, of) -> of.first to Proxy(codes[address], of.second) }
    }

    /** The names of C++ without what every type of the standard library says about itself. */
    private fun plain(arguments: String): String {
        var text = arguments.replace("std::__1::", "std::").replace("std::basic_string<char, std::char_traits<char>, std::allocator<char>>", "std::string")
        repeat(3) { text = text.replace(vector, "std::vector<$1>") }
        return text.replace("aidl::${PACKAGE.replace(".", "::")}::", "")
    }

    /** The constants TRANSACTION_<method> of the classes I<service>$Stub, and the methods of I<service> with their types. */
    private fun stubs(jar: File): Map<Method, Stub> {
        val dex = File.createTempFile("stubs", ".dex")
        val lines = try {
            ZipFile(jar).use { zip -> dex.writeBytes(zip.getInputStream(zip.getEntry("classes.dex") ?: throw ToolError("$jar has no classes.dex")).readAllBytes()) }
            ask("dexdump", listOf("-f", dex.path))
        } finally { dex.delete() }
        val (codes, signatures) = HashMap<Method, Int>() to HashMap<Method, String>()
        var (owner, member, name) = Triple("", "", "")
        for (line in lines.map { it.trim() }) {
            val (word, value) = said.matchEntire(line)?.destructured ?: run { members.firstOrNull(line::startsWith)?.let { member = it }; null } ?: continue
            when (word) {
                "Class descriptor" -> owner = value.removeSurrounding("'").removePrefix("L${PACKAGE.replace('.', '/')}/I").let { if (it.startsWith("'") || '/' in it) "" else it.removeSuffix(";") }
                "name" -> name = value.removeSurrounding("'")
                "type" -> if (owner.isNotEmpty() && '$' !in owner && member == VIRTUAL) signatures[Method(owner, name)] = signature(value.removeSurrounding("'"))
                "value" -> if (owner.endsWith("\$Stub") && member == STATIC && name.startsWith(TRANSACTION)) codes[Method(owner.removeSuffix("\$Stub"), name.removePrefix(TRANSACTION))] = value.toInt()
            }
        }
        return codes.mapValues { (method, code) -> Stub(code, signatures[method] ?: "?") }
    }

    /** `(I[Ljava/lang/String;)Z` as `boolean(int, String[])`. */
    private fun signature(descriptor: String): String {
        fun names(text: String) = type.findAll(text).map { found -> (found.groupValues[2].substringAfterLast('/').replace('$', '.').ifEmpty { types.getValue(found.groupValues[3][0]) }) + "[]".repeat(found.groupValues[1].length) }.toList()
        return "${names(descriptor.substringAfter(')')).single()}(${names(descriptor.substringAfter('(').substringBefore(')')).joinToString(", ")})"
    }

    private companion object {
        const val PACKAGE = "xgimi.hardware.gmpf"
        const val TRANSACTION = "TRANSACTION_"
        const val STATIC = "Static fields"
        const val VIRTUAL = "Virtual methods"
        val hidlMethod = Regex("[0-9a-fA-F]+ [TtWw] (?:[\\w:]+::)?(BpHw|BnHw)(\\w+)::_hidl_(\\w+)\\((.*)\\)")
        val own = listOf("android::hardware::IInterface*", "android::hardware::details::HidlInstrumentor*")
        /** What every AIDL interface answers. The library sends these through a helper, so their numbers stand in the jar alone. */
        val meta = setOf("getInterfaceVersion", "getInterfaceHash")
        val aidlMethod = Regex("([0-9a-fA-F]+) [Tt] aidl::${PACKAGE.replace(".", "::")}::Bp(\\w+)::(\\w+)\\((.*)\\)")
        val setsCode = Regex("\\bmov(?:s|\\.w|w)?\\s+r1, #(0x[0-9a-f]+|\\d+)")
        val writesCode = Regex("\\b(?:mov|ldr|add|sub)[\\w.]*\\s+r1,")
        val calls = Regex("\\bblx?\\s+0x([0-9a-f]+)")
        val plt = Regex("\\] \\.plt\\s+PROGBITS\\s+([0-9a-f]+)")
        val start = Regex("([0-9a-f]+) <.*>:")
        val vector = Regex("std::vector<([^<>]+), std::allocator<\\1>>")
        val said = Regex("(Class descriptor|name|type|value)\\s*: (.*)")
        val members = listOf(STATIC, "Instance fields", "Direct methods", VIRTUAL)
        val types = mapOf('V' to "void", 'Z' to "boolean", 'B' to "byte", 'C' to "char", 'S' to "short", 'I' to "int", 'J' to "long", 'F' to "float", 'D' to "double")
        val type = Regex("(\\[*)(?:L([^;]+);|([VZBCSIJFD]))")
    }
}
