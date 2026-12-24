// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import org.lumen.control.vcontrol.Json
import org.lumen.kt.hdr.Py

/**
 * The gate of Lumen client kernel modules: the kernel modules of a Store module that register on the hub's stages. Every
 * row of a vendor module's kmod.rows (vendors/<vendor>/modules/<module>/assets/lumen_kmod/kmod.rows, the grammar of
 * lumen-core KmodRows) has its built file in assets/lumen_kmod/ and a record kernel/prebuilt/<file>.gate.json, written
 * on a build host by [record] from the insmod model ({@link Accept}) run against EVERY profiled stock build of the row's
 * profile with the tree's hub of that profile loaded before it, and checked in CI by [gate] without any stock file:
 *  - the file's sha256 is the row's and the record's; the record names the row's module and profile;
 *  - the client's source (the module's kernel/ folder: Kbuild, *.c, *.h; the hub API header lumen_port.h; the hub's
 *    builds.tsv row of the profile, whose kernel tree it is built in) is the source the file was built from;
 *  - what Lumen Core checks on the unit before it asks the root loader (lumen-core KernelModules.check): the profile's
 *    arch, struct module size and module_layout; the row's module name; a GPL-compatible licence; imports only of the
 *    kernel and the hub (depends, namespaces, hub symbols of the row's API major, the image's hub API for the profile);
 *  - the row's parameters are parameters of the module (parmtype) and its stages are the ones the module declares
 *    (MODULE_INFO lumen_stage);
 *  - every kernel row of the profile has a recorded stock build and every recorded build is a kernel row;
 *  - the insmod model, run again with the tree's hub of the profile as the module loaded before it, accepts the file
 *    against each recorded stock build with exactly the recorded checks.
 */
object ClientGate {
    const val ROWS = "assets/lumen_kmod/kmod.rows"
    const val HUB_NS = "LUMEN_PORT"

    class Row(val name: String, val profile: String, val asset: String, val sha: String, val api: Int, val params: List<String>,
        val stages: List<String>)

    /** kmod.rows: "ko NAME PROFILE ASSET SHA256 [api=N] [params=K,K] [stage=STAGE:PRIORITY,...]" ('#' comments). */
    fun rows(f: File): List<Row> {
        val out = ArrayList<Row>()
        for ((i, raw) in f.readLines().withIndex()) {
            val l = raw.substringBefore('#').trim()
            if (l.isEmpty()) continue
            val w = l.split(Regex("[ \t]+"))
            if (w[0] != "ko" || w.size < 5) throw IllegalStateException("${f.path}:${i + 1}: not a ko row")
            if (!Regex("lumen_kmod/[A-Za-z0-9_][A-Za-z0-9_.-]{0,80}\\.ko").matches(w[3]) || !Regex("[0-9a-f]{64}").matches(w[4])) {
                throw IllegalStateException("${f.path}:${i + 1}: bad asset or sha256")
            }
            val opt = LinkedHashMap<String, String>()
            for (o in w.drop(5)) {
                val eq = o.indexOf('=')
                if (eq <= 0 || opt.put(o.substring(0, eq), o.substring(eq + 1)) != null) throw IllegalStateException("${f.path}:${i + 1}: bad option $o")
            }
            if (!opt.keys.all { it in setOf("api", "params", "stage") }) throw IllegalStateException("${f.path}:${i + 1}: unknown option")
            fun list(k: String) = opt[k]?.split(',') ?: emptyList()
            out.add(Row(w[1], w[2], w[3], w[4], opt["api"]?.toInt() ?: 0, list("params"), list("stage")))
        }
        return out
    }

    /** The vendor modules of the tree with kernel modules (a kmod.rows). */
    fun modules(root: File): List<File> = (File(root, "vendors").listFiles() ?: emptyArray()).sortedBy { it.name }.flatMap { v ->
        (File(v, "modules").listFiles() ?: emptyArray()).sortedBy { it.name }.filter { File(it, ROWS).isFile }
    }

    private fun vendorDir(mod: File) = mod.parentFile.parentFile

    private fun hubDir(mod: File) = File(vendorDir(mod), "kernel/lumen_port")

    fun recordFile(mod: File, row: Row) = File(mod, "kernel/prebuilt/${File(row.asset).name}.gate.json")

    /** The files a client is built from, path -> sha256: its kernel/ folder, the hub API header, the hub's recipe row. */
    fun sources(root: File, mod: File, profile: String): Map<String, String> {
        val out = java.util.TreeMap<String, String>()
        fun put(f: File) { out[f.relativeTo(root).path] = HubGate.sha256(f.readBytes()) }
        for (f in File(mod, "kernel").listFiles()?.sortedBy { it.name } ?: emptyList()) {
            if (f.isFile && (f.name.endsWith(".c") || f.name.endsWith(".h") || f.name == "Kbuild")) put(f)
        }
        put(File(root, "${HubGate.CORE_DIR}/lumen_port.h"))
        out["builds.tsv:$profile"] = HubGate.sha256((HubGate.recipe(hubDir(mod), profile) ?: "").toByteArray())
        return out
    }

    /** What lumen-core KernelModules.check refuses on the unit, statically (empty = Core would hand it to the loader). */
    fun coreRules(ko: Ko, row: Row, prow: List<String>?, hubApi: Int?): List<String> {
        val bad = ArrayList<String>()
        if (prow == null || prow.size != 5) return listOf("no profile row ${row.profile}")
        val arch = if (ko.is64 && ko.machine == Ko.EM_AARCH64) "arm64" else if (!ko.is64 && ko.machine == Ko.EM_ARM) "arm32" else "?"
        if (arch != prow[2]) bad.add("arch: file is $arch, profile ${row.profile} is ${prow[2]}")
        if (ko.thisModuleSize?.toString() != prow[3]) bad.add("struct_module: ${ko.thisModuleSize} is not the profile's ${prow[3]}")
        if (ko.versions["module_layout"]?.let { "%08x".format(it) } != prow[4]) bad.add("module_layout: not the profile's ${prow[4]}")
        if (ko.info["name"] != row.name) bad.add("name: the module is ${ko.info["name"]}, the row says ${row.name}")
        if (ko.license !in Ko.GPL_OK) bad.add("license: ${ko.license}")
        for (d in ko.depends) if (d != HubGate.HUB || row.api == 0) bad.add("vendor_import: depends on $d")
        for (ns in ko.importNs) if (ns != HUB_NS || row.api == 0) bad.add("namespace: imports $ns")
        val own = "${HubGate.HUB}_v${row.api}_"
        for ((s, _) in ko.undef) if (s.startsWith(HubGate.HUB + "_") && (row.api == 0 || !s.startsWith(own))) bad.add("api: imports $s")
        if (row.api > 0 && HubGate.HUB !in ko.depends) bad.add("api: declares hub API ${row.api} but does not import the hub")
        if (row.api > 0 && hubApi != row.api) bad.add("no_hub: the image's hub of ${row.profile} has API $hubApi, the row needs ${row.api}")
        val parms = ko.infoAll["parmtype"].orEmpty().map { it.substringBefore(':') }.toSet()
        for (p in row.params) if (p !in parms) bad.add("param: $p is no parameter of the module")
        val declared = ko.infoAll["lumen_stage"].orEmpty().toSet()
        if (declared != row.stages.toSet()) bad.add("stage: the row says ${row.stages}, the module declares ${declared.sorted()}")
        return bad
    }

    // ---- the record (build host)

    /**
     * Runs the insmod model for every row of [mod]'s kmod.rows against every profiled stock build under [stockRoot] whose
     * banner is a kernel row of the row's profile, with the tree's hub of that profile loaded before it ([modsyms]: the
     * hub's Module.symvers for its namespaces), and writes each record. Returns the lines and whether all are green.
     */
    fun record(root: File, mod: File, stockRoot: File, cmdline: File?, modsyms: List<File>, commit: String): Pair<List<String>, Boolean> {
        val t = HubGate.tables(File(vendorDir(mod), "image/kprofiles.tsv"))
        val lines = ArrayList<String>()
        var ok = true
        for (row in rows(File(mod, ROWS))) {
            val ko = Ko.read(File(mod, "assets/${row.asset}"))
            val hubFile = File(hubDir(mod), "prebuilt/${HubGate.HUB}_${row.profile}.ko")
            val banners = t.kernels[row.profile] ?: throw IllegalArgumentException("no kernel rows of ${row.profile} in kprofiles.tsv")
            val rules = coreRules(ko, row, t.profiles[row.profile], t.hubs[row.profile]?.getOrNull(2)?.toIntOrNull())
            for (r in rules) lines.add("CORE REFUSES ${row.name}: $r")
            val builds = ArrayList<Map<String, Any?>>()
            val covered = HashSet<String>()
            var rok = rules.isEmpty()
            for (dir in (stockRoot.listFiles() ?: emptyArray()).sortedBy { it.name }) {
                val pj = File(dir, "profile.json")
                if (!pj.isFile || !File(dir, "ref.ko").isFile) continue
                @Suppress("UNCHECKED_CAST")
                val banner = ((Json.parse(pj.readText()) as Map<String, Any?>)["banner"] as? String)?.trim() ?: continue
                if (banner !in banners) continue
                @Suppress("UNCHECKED_CAST")
                val prof = Json.parse(pj.readText()) as Map<String, Any?>
                val s = Accept.stock(dir, cmdline, listOf(hubFile), modsyms)
                val r = Accept.check(s, listOf(ko)).single()
                lines.add(r.line(dir.name))
                rok = rok && r.ok
                covered.add(banner)
                builds.add(linkedMapOf("stock" to dir.name, "kernel" to banner, "kernel_sha256" to prof["sha256"]?.toString(),
                    "result" to if (r.ok) "ACCEPT" else "REFUSE", "checks" to r.checks.mapValues { listOf(it.value.status, it.value.detail) },
                    "ref" to linkedMapOf("elf_class" to s.ref.elfClass, "machine" to s.ref.machine, "this_module_size" to s.ref.thisModuleSize,
                        "init_exit" to s.ref.initExit, "vermagic" to s.ref.vermagic, "module_layout" to s.ref.moduleLayout?.let { "%08x".format(it) }),
                    "policy" to HubGate.policy(s.policy), "imports" to HubGate.imports(ko, s, r.importsFrom)))
            }
            val missing = banners.filter { it !in covered }
            for (m in missing) lines.add("NO STOCK BUILD for kernel row of ${row.profile}: $m")
            rok = rok && missing.isEmpty() && builds.isNotEmpty()
            val src = sources(root, mod, row.profile)
            val rec = linkedMapOf<String, Any?>(
                "client" to row.name, "file" to File(row.asset).name, "sha256" to HubGate.sha256(ko.data), "profile" to row.profile,
                "api" to row.api, "hub" to linkedMapOf("file" to hubFile.name, "sha256" to HubGate.sha256(hubFile.readBytes())),
                "source" to linkedMapOf("digest" to HubGate.digest(src), "files" to src),
                "build" to linkedMapOf("commit" to commit, "recipe" to (HubGate.recipe(hubDir(mod), row.profile) ?: "").split('\t').joinToString(" "),
                    "reproducible" to "built twice in fresh folders by the hub's build.sh (CLIENTS): the same sha256"),
                "kernel_rows" to banners.size, "stock_builds" to builds.size, "accepted" to builds.count { it["result"] == "ACCEPT" },
                "builds" to builds)
            val rf = recordFile(mod, row)
            rf.parentFile.mkdirs()
            rf.writeText(Py.json(rec, 1) + "\n")
            lines.add("${if (rok) "GATE GREEN" else "GATE RED"} ${rf.name.removeSuffix(".gate.json")}: ${rec["accepted"]}/${builds.size} stock builds, " +
                "${banners.size - missing.size}/${banners.size} kernel rows")
            ok = ok && rok
        }
        return lines to ok
    }

    // ---- the check (CI)

    @Suppress("UNCHECKED_CAST")
    private fun map(v: Any?): Map<String, Any?> = v as? Map<String, Any?> ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    private fun list(v: Any?): List<Any?> = v as? List<Any?> ?: emptyList()

    private fun norm(v: Any?): Any? = when (v) {
        is Json.Num -> v.text
        is Number -> v.toString()
        is List<*> -> v.map { norm(it) }
        is Map<*, *> -> v.entries.associate { it.key.toString() to norm(it.value) }
        else -> v
    }

    /** Every client of the tree; the lines to print and whether all are green. */
    fun gate(root: File): Pair<List<String>, Boolean> {
        val lines = ArrayList<String>()
        var ok = true
        for (mod in modules(root)) {
            val t = HubGate.tables(File(vendorDir(mod), "image/kprofiles.tsv"))
            val rows = try {
                rows(File(mod, ROWS))
            } catch (e: IllegalStateException) {
                lines.add("RED ${mod.name}: ${e.message}")
                ok = false
                continue
            }
            if (rows.isEmpty()) { lines.add("RED ${mod.name}: kmod.rows has no row"); ok = false }
            val assets = (File(mod, "assets/lumen_kmod").listFiles { f -> f.name.endsWith(".ko") } ?: emptyArray()).map { "lumen_kmod/${it.name}" }
            for (a in assets) if (rows.none { it.asset == a }) { lines.add("RED ${mod.name}: $a is no row of kmod.rows"); ok = false }
            for (row in rows) {
                val p = check(root, mod, row, t)
                lines.add(if (p.isEmpty()) "GREEN ${mod.name} ${File(row.asset).name}: ${summary(mod, row)}"
                    else "RED ${mod.name} ${File(row.asset).name}: " + p.joinToString("; "))
                ok = ok && p.isEmpty()
            }
        }
        return lines to ok
    }

    private fun summary(mod: File, row: Row): String {
        val rec = map(Json.parse(recordFile(mod, row).readText()))
        return "${norm(rec["accepted"])}/${norm(rec["stock_builds"])} stock builds of ${norm(rec["kernel_rows"])} kernel rows, hub ${row.profile} loaded first"
    }

    /** The problems of one kmod.rows row (empty = green). */
    fun check(root: File, mod: File, row: Row, t: HubGate.Tables): List<String> {
        val bad = ArrayList<String>()
        val f = File(mod, "assets/${row.asset}")
        val rf = recordFile(mod, row)
        if (!f.isFile || !rf.isFile) return listOf("no file ${row.asset} or its record ${rf.name}")
        val data = f.readBytes()
        val sha = HubGate.sha256(data)
        if (sha != row.sha) bad.add("kmod.rows sha256 ${row.sha} is not the file's $sha")
        val rec = map(Json.parse(rf.readText()))
        if (rec["sha256"] != sha) bad.add("record sha256 ${rec["sha256"]} is not the file's $sha")
        if (rec["client"] != row.name || rec["profile"] != row.profile || norm(rec["api"]) != row.api.toString()) {
            bad.add("record names another module, profile or API")
        }
        val src = sources(root, mod, row.profile)
        val rsrc = map(rec["source"])
        if (rsrc["digest"] != HubGate.digest(src)) {
            val was = map(rsrc["files"])
            val diff = (src.keys + was.keys).toSortedSet().filter { src[it] != was[it] }
            bad.add("built from another source than the tree's (rebuild with build.sh CLIENTS and record again): ${diff.joinToString(", ")}")
        }
        val ko = Ko(f.path, data)
        bad.addAll(coreRules(ko, row, t.profiles[row.profile], t.hubs[row.profile]?.getOrNull(2)?.toIntOrNull()))
        val hubFile = File(hubDir(mod), "prebuilt/${HubGate.HUB}_${row.profile}.ko")
        val hub = if (row.api > 0) {
            if (!hubFile.isFile) return bad + "no hub ${hubFile.name} in the tree"
            listOf(Ko.read(hubFile))
        } else emptyList()
        val builds = list(rec["builds"]).map { map(it) }
        val banners = t.kernels[row.profile] ?: emptyList()
        val recorded = builds.map { it["kernel"] as? String ?: "" }.toSet()
        for (b in banners) if (b !in recorded) bad.add("kernel row without a recorded stock build: ${b.take(60)}")
        for (b in recorded) if (b !in banners) bad.add("recorded stock build is no kernel row of ${row.profile}: ${b.take(60)}")
        if (builds.isEmpty()) bad.add("no stock build recorded")
        for (b in builds) {
            val r = Accept.check(HubGate.stockOf(b, hub), listOf(ko)).single()
            if (!r.ok) bad.add("${b["stock"]}: refused (${r.checks.filter { it.value.status == "FAIL" }.keys.joinToString(",")})")
            else if (b["result"] != "ACCEPT") bad.add("${b["stock"]}: recorded ${b["result"]}")
            else if (norm(r.checks.mapValues { listOf(it.value.status, it.value.detail) }) != norm(b["checks"])) {
                bad.add("${b["stock"]}: checks differ from the record")
            }
        }
        return bad
    }
}
