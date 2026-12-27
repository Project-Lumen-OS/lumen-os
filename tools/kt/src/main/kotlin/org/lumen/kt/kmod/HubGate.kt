// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import org.lumen.kt.Tree

/**
 * The gate of the prebuilt files of the Lumen kernel hub (lumen_port_<profile>.ko in vendors/<vendor>/kernel/lumen_port/prebuilt, README.md there). Each has a record beside it ([GateRecord]) and a row hub in
 * kprofiles.tsv with its SHA-256 and the API of lumen_port.h, and each such row has a file. The file fits the row of its profile.
 *
 * A hub is built from the generic core in platform/kernel/lumen_port, the sources of the binding objects of its row in builds.tsv with every header beside them (build.sh copies the same), and that row itself.
 * A binding takes symbols from the modules of the vendor, so each stock build is asked with its own ones loaded (STOCK_DIR/vendor).
 */
object HubGate {
    const val HUB = "lumen_port"
    const val CORE_DIR = "platform/kernel/lumen_port"

    /** The folder of the hubs in that of a vendor. */
    fun folder(vendor: File) = File(vendor, "kernel/lumen_port")
    fun file(vendor: File, profile: String) = File(folder(vendor), "prebuilt/${HUB}_$profile.ko")
    internal fun profiles(vendor: File) = KernelProfiles(File(vendor, "image/kprofiles.tsv"))

    /** The row of [profile] in builds.tsv, empty without one. A client is built with the kernel tree that it names. */
    fun recipe(vendor: File, profile: String): List<String> = File(folder(vendor), "builds.tsv").readLines().filter { !it.startsWith("#") }.map { it.split('\t') }.firstOrNull { it[0] == profile }.orEmpty()
    fun recipeDigest(vendor: File, profile: String): Map<String, String> = mapOf("builds.tsv:$profile" to Tree.sha256(recipe(vendor, profile).joinToString("\t").toByteArray()))

    private fun record(root: File, vendor: File, profile: String, profiles: KernelProfiles): GateRecord {
        val folder = folder(vendor)
        val bindings = recipe(vendor, profile).getOrElse(8) { "-" }.split(' ').filter { it.isNotEmpty() && it != "-" }.map { it.removeSuffix(".o") + ".c" }
        bindings.firstOrNull { !File(folder, it).isFile }?.let { throw IllegalStateException("builds.tsv $profile: no source $it of a binding") }
        val own = if (bindings.isEmpty()) emptyMap() else GateRecord.sources(root, folder) { it.name in bindings || it.extension == "h" }
        return GateRecord(File(folder, "prebuilt/${HUB}_$profile.ko${GateRecord.ENDING}"), profile, profiles.kernels[profile].orEmpty(), GateRecord.sources(root, File(root, CORE_DIR)) + own + recipeDigest(vendor, profile))
    }

    private fun head(ko: Ko, profile: String, api: String) = mapOf("hub" to HUB, "file" to File(ko.path).name, "sha256" to Tree.sha256(ko.data), "profile" to profile, "api" to api.toLong())

    /** LUMEN_PORT_API of lumen_port.h. */
    fun api(root: File): String = Regex("#define\\s+LUMEN_PORT_API\\s+(\\d+)").find(File(root, "$CORE_DIR/lumen_port.h").readText())?.groupValues?.get(1) ?: throw IllegalStateException("no LUMEN_PORT_API in lumen_port.h")

    /** Writes the record of the hub of [profile] on a build host, see [GateRecord.write]. */
    fun record(root: File, vendorName: String, profile: String, stockRoot: File, cmdline: File?, commit: String): Pair<List<String>, Boolean> {
        val vendor = File(root, "vendors/$vendorName")
        val profiles = profiles(vendor)
        require(profile in profiles.kernels) { "no kernel rows of $profile in kprofiles.tsv" }
        val ko = Ko.read(file(vendor, profile))
        return record(root, vendor, profile, profiles).write(ko, head(ko, profile, api(root)),
            mapOf("commit" to commit, "recipe" to recipe(vendor, profile).joinToString(" "), "reproducible" to "built twice in fresh folders by build.sh: the same sha256"), stockRoot) { build ->
            Accept.stock(build, cmdline, listOf(File(build, "vendor")).filter { it.isDirectory }, emptyList())
        }
    }

    /** Every hub of every vendor: the lines to print, and whether all are green. */
    fun gate(root: File): Pair<List<String>, Boolean> {
        val api = api(root)
        val said = File(root, "vendors").listFiles().orEmpty().sorted().filter { File(it, "image/kprofiles.tsv").isFile }.flatMap { vendor ->
            val profiles = profiles(vendor)
            val strangers = File(folder(vendor), "prebuilt").listFiles { file -> file.extension == "ko" }.orEmpty().map { it.name }.sorted() - profiles.hubs.values.map { it.file }.toSet()
            strangers.map { "$RED ${vendor.name}: $it has no hub row in kprofiles.tsv" } + profiles.hubs.map { (profile, hub) ->
                val record = record(root, vendor, profile, profiles)
                val faults = faults(vendor, profile, hub, profiles.profiles[profile], record, api)
                if (faults.isEmpty()) "GREEN ${vendor.name} ${hub.file}: ${record.summary}" else "$RED ${vendor.name} $profile: ${faults.joinToString("; ")}"
            }
        }
        return said.ifEmpty { listOf("no hub rows") } to said.none { it.startsWith(RED) }
    }

    private fun faults(vendor: File, name: String, hub: KernelProfiles.Hub, profile: KernelProfiles.Profile?, record: GateRecord, api: String): List<String> {
        val file = file(vendor, name)
        if (hub.file != file.name) return listOf("hub file ${hub.file} is not ${file.name}")
        if (!file.isFile || !record.exists) return listOf("no prebuilt ${file.name} or its gate record")
        val ko = Ko.read(file)
        val head = head(ko, name, api)
        return listOfNotNull("kprofiles sha256 ${hub.sha256} is not the file's ${head["sha256"]}".takeIf { hub.sha256 != head["sha256"] }, "hub API ${hub.api} is not lumen_port.h's $api".takeIf { hub.api != api }) +
            (profile?.faults(ko) ?: listOf("no profile row $name")) + record.faults(ko, head)
    }

    /** How a line about a fault begins. */
    internal const val RED = "RED"
}
