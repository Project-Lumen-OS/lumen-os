// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import org.lumen.kt.Tree

/**
 * The gate of Lumen client kernel modules: the kernel modules of a Store module that register on the stages of the hub. Every row of a module's kmod.rows (vendors/<vendor>/modules/<module>/assets/lumen_kmod/kmod.rows,
 * the grammar of lumen-core KmodRows) has its built file in assets/lumen_kmod/ and a record kernel/prebuilt/<file>.gate.json ([GateRecord]). The hub of the tree for that profile is loaded before the client.
 *
 * A client is built from the kernel/ folder of its module, the API header of the hub and the row of the hub in builds.tsv, whose kernel tree it is built in. What Lumen Core checks on the unit before
 * it asks the root loader (lumen-core KernelModules.check) is asked here too, see [coreRules].
 */
object ClientGate {
    const val ROWS = "assets/lumen_kmod/kmod.rows"
    const val HUB_NS = "LUMEN_PORT"

    /** A client of the profile [profile]. [api] is that of the hub, 0 for a module that takes nothing of it. */
    class Row(val name: String, val profile: String, val asset: String, val sha: String, val api: Int, val params: List<String>, val stages: List<String>)

    private val form = Regex("ko\\s+(\\S+)\\s+(\\S+)\\s+(lumen_kmod/\\w[\\w.-]{0,80}\\.ko)\\s+([0-9a-f]{64})((?:\\s+(?:api|params|stage)=\\S*)*)")

    /** kmod.rows: "ko NAME PROFILE ASSET SHA256 [api=N] [params=K,K] [stage=STAGE:PRIORITY,...]" ('#' comments). */
    fun rows(file: File): List<Row> = file.readLines().withIndex().map { (index, line) -> index + 1 to line.substringBefore('#').trim() }.filter { it.second.isNotEmpty() }.map { (number, line) ->
        val (name, profile, asset, sha, more) = form.matchEntire(line)?.destructured ?: throw IllegalStateException("${file.path}:$number: no row \"ko NAME PROFILE ASSET SHA256 [api=N] [params=K,K] [stage=STAGE:PRIORITY,...]\"")
        val options = more.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.substringBefore('=') to it.substringAfter('=') }
        check(options.distinctBy { it.first }.size == options.size) { "${file.path}:$number: an option twice" }
        fun list(key: String) = options.toMap()[key]?.split(',').orEmpty()
        Row(name, profile, asset, sha, list("api").singleOrNull()?.toInt() ?: 0, list("params"), list("stage"))
    }

    /** What belongs to one row. */
    private class Client(root: File, val module: File, val row: Row) {
        val vendor: File = module.parentFile.parentFile
        val file = File(module, "assets/${row.asset}")
        val hub = HubGate.file(vendor, row.profile)
        val profiles = HubGate.profiles(vendor)
        val record = GateRecord(File(module, "kernel/prebuilt/${file.name}${GateRecord.ENDING}"), row.profile, profiles.kernels[row.profile].orEmpty(), GateRecord.sources(root, File(module, "kernel")) +
            GateRecord.sources(root, File(root, HubGate.CORE_DIR)) { it.name == "lumen_port.h" } + HubGate.recipeDigest(vendor, row.profile))

        fun head(ko: Ko) = mapOf("client" to row.name, "file" to file.name, "sha256" to Tree.sha256(ko.data), "profile" to row.profile, "api" to row.api)
        fun coreRules(ko: Ko) = coreRules(ko, row, profiles.profiles[row.profile], profiles.hubs[row.profile]?.api?.toIntOrNull())

        fun faults(): List<String> {
            if (!file.isFile || !record.exists) return listOf("no file ${row.asset} or its record")
            val ko = Ko.read(file)
            val head = head(ko)
            val known = listOfNotNull("kmod.rows sha256 ${row.sha} is not the file's ${head["sha256"]}".takeIf { row.sha != head["sha256"] }) + coreRules(ko)
            if (row.api > 0 && !hub.isFile) return known + "no hub ${hub.name} in the tree"
            return known + record.faults(ko, head, if (row.api > 0) listOf(Ko.read(hub)) else emptyList())
        }
    }

    /** What lumen-core KernelModules.check refuses on the unit, statically (empty = Core would hand it to the loader). */
    internal fun coreRules(ko: Ko, row: Row, profile: KernelProfiles.Profile?, hubApi: Int?): List<String> {
        if (profile == null) return listOf("no profile row ${row.profile}")
        // A module without an API takes nothing of the hub.
        val hub = row.api > 0
        val symbols = ko.undef.map { it.first }.filter { it.startsWith("${HubGate.HUB}_") }
        val stages = ko.infoAll["lumen_stage"].orEmpty().toSet()
        return profile.faults(ko) +
            listOfNotNull("name: the module is ${ko.info["name"]}, the row says ${row.name}".takeIf { ko.info["name"] != row.name }, "license: ${ko.license}".takeIf { ko.proprietary }) +
            ko.depends.filter { !hub || it != HubGate.HUB }.map { "vendor_import: depends on $it" } +
            ko.importNs.filter { !hub || it != HUB_NS }.map { "namespace: imports $it" } +
            symbols.filter { !hub || !it.startsWith("${HubGate.HUB}_v${row.api}_") }.map { "api: imports $it" } +
            listOfNotNull("api: declares hub API ${row.api} but does not import the hub".takeIf { hub && HubGate.HUB !in ko.depends },
                "no_hub: the image's hub of ${row.profile} has API $hubApi, the row needs ${row.api}".takeIf { hub && hubApi != row.api }) +
            (row.params - ko.infoAll["parmtype"].orEmpty().map { it.substringBefore(':') }.toSet()).map { "param: $it is no parameter of the module" } +
            listOfNotNull("stage: the row says ${row.stages}, the module declares ${stages.sorted()}".takeIf { stages != row.stages.toSet() })
    }

    /** Writes the record of every client of [module] on a build host, see [GateRecord.write]. [modsyms] is the Module.symvers of the hub for its namespaces. */
    fun record(root: File, module: File, stockRoot: File, cmdline: File?, modsyms: List<File>, commit: String): Pair<List<String>, Boolean> {
        val said = rows(File(module, ROWS)).map { row -> Client(root, module, row) }.map { client ->
            require(client.row.profile in client.profiles.kernels) { "no kernel rows of ${client.row.profile} in kprofiles.tsv" }
            val ko = Ko.read(client.file)
            client.record.write(ko, client.head(ko) + ("hub" to mapOf("file" to client.hub.name, "sha256" to Tree.sha256(client.hub.readBytes()))),
                mapOf("commit" to commit, "recipe" to HubGate.recipe(client.vendor, client.row.profile).joinToString(" "), "reproducible" to "built twice in fresh folders by the hub's build.sh (CLIENTS): the same sha256"),
                stockRoot, client.coreRules(ko).map { "CORE REFUSES ${client.row.name}: $it" }) { build -> Accept.stock(build, cmdline, listOf(client.hub), modsyms) }
        }
        return said.flatMap { it.first } to said.all { it.second }
    }

    /** Every client of the tree: the lines to print, and whether all are green. */
    fun gate(root: File): Pair<List<String>, Boolean> {
        val modules = File(root, "vendors").listFiles().orEmpty().sorted().flatMap { File(it, "modules").listFiles().orEmpty().sorted() }.filter { File(it, ROWS).isFile }
        val said = modules.flatMap { module ->
            val rows = try { rows(File(module, ROWS)) } catch (wrong: IllegalStateException) { return@flatMap listOf("${HubGate.RED} ${module.name}: ${wrong.message}") }
            val strangers = File(module, "assets/lumen_kmod").listFiles { file -> file.extension == "ko" }.orEmpty().map { "lumen_kmod/${it.name}" } - rows.map { it.asset }.toSet()
            strangers.map { "${HubGate.RED} ${module.name}: $it is no row of kmod.rows" } + (if (rows.isEmpty()) listOf("${HubGate.RED} ${module.name}: kmod.rows has no row") else emptyList()) +
                rows.map { Client(root, module, it) }.map { client ->
                    val faults = client.faults()
                    if (faults.isEmpty()) "GREEN ${module.name} ${client.file.name}: ${client.record.summary}, hub ${client.row.profile} loaded first" else "${HubGate.RED} ${module.name} ${client.file.name}: ${faults.joinToString("; ")}"
                }
        }
        return said to said.none { it.startsWith(HubGate.RED) }
    }
}
