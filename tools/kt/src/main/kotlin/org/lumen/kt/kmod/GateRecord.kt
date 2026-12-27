// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import com.google.gson.FormattingStyle
import com.google.gson.GsonBuilder
import com.google.gson.ToNumberPolicy
import com.google.gson.reflect.TypeToken
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat

private val gson = GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).serializeNulls().disableHtmlEscaping().setFormattingStyle(FormattingStyle.PRETTY.withIndent(" ")).create()

/** The record of a gate, or the profile of a stock kernel. */
internal fun readRecord(file: File): Map<String, Any?> = gson.fromJson(file.readText(), object : TypeToken<Map<String, Any?>>() {}) ?: emptyMap()
/** A record as it is committed. */
internal fun recordText(record: Map<String, Any?>): String = gson.toJson(record) + "\n"

@Suppress("UNCHECKED_CAST")
private fun table(value: Any?): Map<String, Any?> = value as? Map<String, Any?> ?: emptyMap()
private fun tables(value: Any?): List<Map<String, Any?>> = (value as? List<*>).orEmpty().map(::table)
private fun number(value: Any?): Long? = (value as? Number)?.toLong()
private fun crc(value: Any?): Long? = (value as? String)?.toLong(16)

/** kprofiles.tsv of a vendor. */
internal class KernelProfiles(private val file: File) {
    /** What every module for the kernels of a profile has to be. */
    class Profile(private val name: String, private val arch: String, private val structModule: String, private val moduleLayout: String) {
        /** What the kernels of the profile would refuse about [ko] at once. Lumen Core asks the same on the projector. */
        fun faults(ko: Ko): List<String> = listOfNotNull(
            "arch: file is ${ko.arch}, profile $name is $arch".takeIf { ko.arch != arch },
            "struct_module: ${ko.thisModuleSize} is not the profile's $structModule".takeIf { "${ko.thisModuleSize}" != structModule },
            "module_layout: not the profile's $moduleLayout".takeIf { ko.moduleLayout?.let(Accept::crc) != moduleLayout },
        )
    }

    class Hub(val api: String, val file: String, val sha256: String)

    private val rows = file.readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    private fun of(kind: String, cells: Int) = rows.filter { it[0] == kind }.onEach { check(it.size == cells) { "$file: a row $kind has $cells cells: ${it.joinToString(" ")}" } }

    val profiles: Map<String, Profile> = of("profile", 5).associate { (_, name, arch, structModule, moduleLayout) -> name to Profile(name, arch, structModule, moduleLayout) }
    /** The banners of the stock kernels of each profile. */
    val kernels: Map<String, List<String>> = of("kernel", 3).groupBy({ it[1] }, { it[2] })
    val hubs: Map<String, Hub> = of("hub", 5).associate { (_, name, api, hub, sha256) -> name to Hub(api, hub, sha256) }
}

/**
 * The record of a built kernel module, `<module>.gate.json`: that it was built from the sources of the tree (a digest for each), and what the insmod model ([Accept]) says to it on every profiled stock
 * build of its [profile], whose kernels are the [banners]. A build host writes it, and CI asks it again without any stock file. [HubGate] and [ClientGate] add what only a hub or a client has.
 */
internal class GateRecord(private val file: File, private val profile: String, private val banners: List<String>, sources: Map<String, String>) {
    private val name = file.name.removeSuffix(ENDING)
    private val sources = sources.toSortedMap()

    // ---- a build host

    /**
     * Asks the model about [ko] on every stock build under [stockRoot] whose kernel is one of the profile, and writes the record. [stock] reads such a build with what is loaded before the module.
     * [head] is what the record begins with, [build] how the module was built, and [refused] are faults that are known already. The lines to print, and whether all is well.
     */
    fun write(ko: Ko, head: Map<String, Any?>, build: Map<String, String>, stockRoot: File, refused: List<String> = emptyList(), stock: (File) -> Accept.Stock): Pair<List<String>, Boolean> {
        val asked = stockRoot.listFiles().orEmpty().sorted().filter { File(it, "profile.json").isFile && File(it, "ref.ko").isFile }.mapNotNull { folder ->
            val kernel = readRecord(File(folder, "profile.json"))
            val banner = (kernel["banner"] as? String)?.trim()?.takeIf { it in banners } ?: return@mapNotNull null
            val said = stock(folder)
            val result = Accept.check(said, listOf(ko)).single()
            Triple(result.line(folder.name), result.ok, linkedMapOf("stock" to folder.name, "kernel" to banner, "kernel_sha256" to kernel["sha256"], "result" to if (result.ok) ACCEPT else "REFUSE", "checks" to result.said,
                "ref" to reference(said.ref), "policy" to policy(said.policy), "imports" to imports(ko, said)))
        }
        val missing = banners - asked.map { "${it.third["kernel"]}" }.toSet()
        val accepted = asked.count { it.second }
        file.parentFile.mkdirs()
        file.writeText(recordText(head + mapOf("source" to mapOf("digest" to digest(sources), "files" to sources), "build" to build,
            "kernel_rows" to banners.size, "stock_builds" to asked.size, "accepted" to accepted, "builds" to asked.map { it.third })))
        val ok = refused.isEmpty() && missing.isEmpty() && asked.isNotEmpty() && accepted == asked.size
        return refused + asked.map { it.first } + missing.map { "NO STOCK BUILD for kernel row of $profile: $it" } +
            "GATE ${if (ok) "GREEN" else "RED"} $name: $accepted/${asked.size} stock builds, ${banners.size - missing.size}/${banners.size} kernel rows" to ok
    }

    private fun reference(ref: Accept.Ref) = linkedMapOf("elf_class" to ref.elfClass, "machine" to ref.machine, "this_module_size" to ref.thisModuleSize, "init_exit" to ref.initExit, "vermagic" to ref.vermagic,
        "module_layout" to ref.moduleLayout?.let(Accept::crc))

    private fun policy(policy: Accept.Policy) = linkedMapOf("MODULE_SIG" to policy.sigOn, "sig_force" to policy.sigForce, "MODVERSIONS" to policy.modversions, "LOCKDOWN_LSM" to policy.lockdown,
        "LOADPIN" to policy.loadpin, "proprietary_mix" to policy.proprietaryMix)

    /** Every symbol that the module takes from the kernel or, with its digest, from a module that is loaded. */
    private fun imports(ko: Ko, stock: Accept.Stock): List<Map<String, Any?>> = ko.undef.mapNotNull { (name, _) ->
        val symbol = stock.kernel[name] ?: stock.modules[name] ?: return@mapNotNull null
        val owner = stock.loaded.firstOrNull { it.name == symbol.from }?.takeIf { name !in stock.kernel }
        linkedMapOf("sym" to name, "from" to symbol.from) + (if (owner == null) emptyMap() else mapOf("module_sha256" to sha256(owner.data))) +
            mapOf("crc" to symbol.crc?.let(Accept::crc), "gpl" to symbol.gpl, "ns" to symbol.ns) + if (owner == null) emptyMap() else mapOf("proprietary" to symbol.proprietary)
    }

    // ---- CI

    val exists: Boolean get() = file.isFile
    private val said by lazy { readRecord(file) }

    /** How many stock builds accept the module. */
    val summary: String get() = "${said["accepted"]}/${said["stock_builds"]} stock builds of ${said["kernel_rows"]} kernel rows"

    /** What speaks against [ko]: the record is of another file ([head] is what it has to begin with), of other sources or of other kernels, or the model says something else today. [loaded] is there before the module. */
    fun faults(ko: Ko, head: Map<String, Any?>, loaded: List<Ko> = emptyList()): List<String> {
        val builds = tables(said["builds"])
        val recorded = builds.map { "${it["kernel"]}" }.toSet()
        return head.filter { (key, value) -> "${said[key]}" != "$value" }.map { (key, value) -> "the record says $key ${said[key]}, not $value" } + moved() +
            (banners - recorded).map { "kernel row without a recorded stock build: ${it.take(60)}" } + (recorded - banners.toSet()).map { "recorded stock build is no kernel row of $profile: ${it.take(60)}" } +
            (if (builds.isEmpty()) listOf("no stock build recorded") else emptyList()) + builds.mapNotNull { build -> again(ko, build, loaded)?.let { "${build["stock"]}: $it" } }
    }

    private fun moved(): List<String> {
        val source = table(said["source"])
        if (source["digest"] == digest(sources)) return emptyList()
        val built = table(source["files"])
        return listOf("built from another source than the tree's (rebuild with build.sh and record again): ${(sources.keys + built.keys).filter { sources[it] != built[it] }.sorted().joinToString(", ")}")
    }

    /** What the model says about [ko] on a recorded [build], if that is not what is recorded. */
    private fun again(ko: Ko, build: Map<String, Any?>, loaded: List<Ko>): String? {
        val result = Accept.check(stockOf(build, loaded), listOf(ko)).single()
        return when {
            !result.ok -> "refused (${result.failed.joinToString(",")})"
            build["result"] != ACCEPT -> "recorded ${build["result"]}"
            result.said != build["checks"] -> "checks differ from the record"
            else -> null
        }
    }

    companion object {
        const val ENDING = ".gate.json"
        private const val ACCEPT = "ACCEPT"

        /**
         * The stock kernel of one recorded [build], as far as the module needs it: what it takes from the kernel and from the modules of the vendor. The modules [loaded] are those of the tree, such as
         * the hub for a client, and what they export wins over what is recorded.
         */
        fun stockOf(build: Map<String, Any?>, loaded: List<Ko> = emptyList()): Accept.Stock {
            val (ref, policy) = table(build["ref"]) to table(build["policy"])
            val (kernel, modules) = tables(build["imports"]).partition { it["from"] == Accept.KERNEL }
            fun symbols(rows: List<Map<String, Any?>>) = rows.associate { "${it["sym"]}" to Accept.Symbol(crc(it["crc"]), it["gpl"] == true, it["ns"] as? String ?: "", "${it["from"]}", it["proprietary"] == true) }
            return Accept.Stock("${build["stock"]}", symbols(kernel),
                Accept.Ref(number(ref["elf_class"])?.toInt() ?: 0, number(ref["machine"])?.toInt() ?: 0, number(ref["this_module_size"])?.toInt(), table(ref["init_exit"]).mapValues { number(it.value) ?: 0 },
                    ref["vermagic"] as? String, crc(ref["module_layout"])),
                Accept.Policy(policy["MODULE_SIG"] == true, policy["sig_force"] == true, policy["MODVERSIONS"] == true, policy["LOCKDOWN_LSM"] as? String ?: "n", policy["LOADPIN"] as? String ?: "n",
                    policy["proprietary_mix"] == true),
                loaded, symbols(modules.filter { it["module_sha256"] is String }), modules.associate { "${it["sym"]}" to "${it["ns"] ?: ""}" })
        }

        fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

        /** The files of [folder] that a module is built of, by their names in the tree, each with its digest. */
        fun sources(root: File, folder: File, wanted: (File) -> Boolean = { it.extension in setOf("c", "h") || it.name == "Kbuild" }): Map<String, String> =
            folder.listFiles().orEmpty().filter { it.isFile && wanted(it) }.associate { it.relativeTo(root).path to sha256(it.readBytes()) }

        private fun digest(files: Map<String, String>): String = sha256(files.entries.joinToString("") { "${it.value}  ${it.key}\n" }.toByteArray())
    }
}
