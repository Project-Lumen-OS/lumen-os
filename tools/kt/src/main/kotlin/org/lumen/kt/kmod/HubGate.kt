// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import java.io.File
import java.security.MessageDigest
import org.lumen.control.vcontrol.Json
import org.lumen.kt.hdr.Py

/**
 * The gate of the Lumen kernel hub's prebuilt files (lumen_port_<profile>.ko in vendors/<vendor>/kernel/lumen_port/prebuilt,
 * README.md there): each file has a record <file>.gate.json, written on a build host by {@link #record} from the
 * insmod model ({@link Accept}) run against EVERY profiled stock kernel build of its profile, and checked in CI by
 * {@link #gate} without any stock file:
 *  - the file's sha256 is the record's and the hub row of kprofiles.tsv (file, sha256, API = lumen_port.h's);
 *  - the hub's source (platform/kernel/lumen_port, the binding objects of its builds.tsv row with the headers next to
 *    them, the row itself) is the source the file was built from (a digest per file): an edit without a rebuild and a
 *    new record is red;
 *  - every kernel row of the profile in kprofiles.tsv has at least one stock build in the record and every recorded
 *    build is a kernel row of the profile;
 *  - the profile row (arch, struct module, module_layout) matches the file;
 *  - the insmod model, run again on the file against each recorded stock build (its reference facts, policy and the
 *    stock CRC of every symbol the file imports: of the kernel and, for a hub with a vendor binding, of the build's own
 *    vendor modules, profiled into STOCK_DIR/vendor/), accepts it with exactly the recorded checks.
 * Every hub row of kprofiles.tsv needs its prebuilt file and record, and every prebuilt file its hub row.
 */
object HubGate {
    const val HUB = "lumen_port"
    const val CORE_DIR = "platform/kernel/lumen_port"

    class Tables(val profiles: Map<String, List<String>>, val kernels: Map<String, MutableList<String>>, val hubs: Map<String, List<String>>)

    /** kprofiles.tsv: profile NAME ARCH STRUCT_MODULE MODULE_LAYOUT, kernel NAME BANNER, hub NAME API FILE SHA256. */
    fun tables(f: File): Tables {
        val p = LinkedHashMap<String, List<String>>()
        val k = LinkedHashMap<String, MutableList<String>>()
        val h = LinkedHashMap<String, List<String>>()
        for (l in f.readLines()) {
            if (l.isEmpty() || l.startsWith("#")) continue
            val w = l.split('\t')
            when (w[0]) {
                "profile" -> p[w[1]] = w
                "kernel" -> k.getOrPut(w[1]) { ArrayList() }.add(w[2])
                "hub" -> h[w[1]] = w
            }
        }
        return Tables(p, k, h)
    }

    fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** The builds.tsv row of a profile, null when none. */
    fun recipe(vendorDir: File, profile: String): String? =
        File(vendorDir, "builds.tsv").readLines().firstOrNull { !it.startsWith("#") && it.split('\t')[0] == profile }

    /** The binding objects of a profile's builds.tsv row (column 9, '-' none). */
    fun bindings(vendorDir: File, profile: String): List<String> =
        (recipe(vendorDir, profile)?.split('\t')?.getOrNull(8) ?: "-").split(' ').filter { it.isNotEmpty() && it != "-" }

    /**
     * The files a profile's hub is built from, path -> sha256 (build.sh copies the same): the generic core, the sources of
     * the profile's binding objects with every header of the vendor folder (none without a binding), its builds.tsv row.
     */
    fun sources(root: File, vendorDir: File, profile: String): Map<String, String> {
        val out = java.util.TreeMap<String, String>()
        fun put(f: File) { out[f.relativeTo(root).path] = sha256(f.readBytes()) }
        for (f in File(root, CORE_DIR).listFiles()?.sortedBy { it.name } ?: emptyList()) {
            if (f.isFile && (f.name.endsWith(".c") || f.name.endsWith(".h") || f.name == "Kbuild")) put(f)
        }
        val objs = bindings(vendorDir, profile)
        for (o in objs) File(vendorDir, o.removeSuffix(".o") + ".c").takeIf { it.isFile }?.let { put(it) }
            ?: throw IllegalStateException("builds.tsv $profile: no source of binding $o")
        if (objs.isNotEmpty()) for (f in vendorDir.listFiles()?.sortedBy { it.name } ?: emptyList()) if (f.isFile && f.name.endsWith(".h")) put(f)
        out["builds.tsv:$profile"] = sha256((recipe(vendorDir, profile) ?: "").toByteArray())
        return out
    }

    /** One import of a file as a record keeps it: from vmlinux, or from a vendor module of the build (with its sha256). */
    fun imports(ko: Ko, s: Accept.Stock, from: Map<String, String>): List<Map<String, Any?>> = ko.undef.mapNotNull { (nm, _) ->
        val k = s.ktab[nm]
        if (k != null) return@mapNotNull linkedMapOf("sym" to nm, "from" to (from[nm] ?: "vmlinux"), "crc" to k.crc?.let { "%08x".format(it) },
            "gpl" to k.gpl, "ns" to k.ns)
        val m = s.vendor.firstOrNull { nm in it.exports } ?: return@mapNotNull null
        val e = m.exports.getValue(nm)
        linkedMapOf("sym" to nm, "from" to m.name, "module_sha256" to sha256(m.data), "crc" to e.crc?.let { "%08x".format(it) },
            "gpl" to e.gpl, "ns" to (s.modns[nm] ?: ""), "proprietary" to m.proprietary)
    }

    /** The stock vendor modules of a profiled build (the .ko files of STOCK_DIR/vendor), none for a build without that folder. */
    fun vendorOf(dir: File): List<File> = listOf(File(dir, "vendor")).filter { it.isDirectory }

    fun digest(files: Map<String, String>): String =
        sha256(files.entries.sortedBy { it.key }.joinToString("") { "${it.value}  ${it.key}\n" }.toByteArray())

    /** LUMEN_PORT_API of lumen_port.h. */
    fun api(root: File): Int = Regex("#define\\s+LUMEN_PORT_API\\s+(\\d+)").find(File(root, "$CORE_DIR/lumen_port.h").readText())
        ?.groupValues?.get(1)?.toInt() ?: throw IllegalStateException("no LUMEN_PORT_API in lumen_port.h")

    // ---- the record (build host)

    /**
     * Runs the insmod model for the profile's prebuilt file against every profiled stock build under [stockRoot] whose
     * banner (profile.json) is a kernel row of the profile, and writes prebuilt/<file>.gate.json. Returns the lines to
     * print and whether every build accepted it and every kernel row had a build.
     */
    fun record(root: File, vendor: String, profile: String, stockRoot: File, cmdline: File?, commit: String): Pair<List<String>, Boolean> {
        val vdir = File(root, "vendors/$vendor/kernel/lumen_port")
        val t = tables(File(root, "vendors/$vendor/image/kprofiles.tsv"))
        val banners = t.kernels[profile] ?: throw IllegalArgumentException("no kernel rows of $profile in kprofiles.tsv")
        val file = "lumen_port_$profile.ko"
        val ko = Ko.read(File(vdir, "prebuilt/$file"))
        val lines = ArrayList<String>()
        val builds = ArrayList<Map<String, Any?>>()
        val covered = HashSet<String>()
        var ok = true
        for (dir in (stockRoot.listFiles() ?: emptyArray()).sortedBy { it.name }) {
            val pj = File(dir, "profile.json")
            if (!pj.isFile || !File(dir, "ref.ko").isFile) continue
            @Suppress("UNCHECKED_CAST")
            val prof = Json.parse(pj.readText()) as Map<String, Any?>
            val banner = (prof["banner"] as? String)?.trim() ?: continue
            if (banner !in banners) continue
            val s = Accept.stock(dir, cmdline, vendorOf(dir), emptyList())
            val r = Accept.check(s, listOf(ko)).single()
            lines.add(r.line(dir.name))
            ok = ok && r.ok
            covered.add(banner)
            builds.add(linkedMapOf(
                "stock" to dir.name, "kernel" to banner, "kernel_sha256" to prof["sha256"]?.toString(),
                "result" to if (r.ok) "ACCEPT" else "REFUSE",
                "checks" to r.checks.mapValues { listOf(it.value.status, it.value.detail) },
                "ref" to linkedMapOf("elf_class" to s.ref.elfClass, "machine" to s.ref.machine, "this_module_size" to s.ref.thisModuleSize,
                    "init_exit" to s.ref.initExit, "vermagic" to s.ref.vermagic, "module_layout" to s.ref.moduleLayout?.let { "%08x".format(it) }),
                "policy" to policy(s.policy),
                "imports" to imports(ko, s, r.importsFrom)))
        }
        val missing = banners.filter { it !in covered }
        for (m in missing) lines.add("NO STOCK BUILD for kernel row of $profile: $m")
        ok = ok && missing.isEmpty() && builds.isNotEmpty()
        val src = sources(root, vdir, profile)
        val rec = linkedMapOf<String, Any?>(
            "hub" to HUB, "file" to file, "sha256" to sha256(ko.data), "profile" to profile, "api" to api(root),
            "source" to linkedMapOf("digest" to digest(src), "files" to src),
            "build" to linkedMapOf("commit" to commit, "recipe" to (recipe(vdir, profile) ?: "").split('\t').joinToString(" "),
                "reproducible" to "built twice in fresh folders by build.sh: the same sha256"),
            "kernel_rows" to banners.size, "stock_builds" to builds.size, "accepted" to builds.count { it["result"] == "ACCEPT" },
            "builds" to builds)
        File(vdir, "prebuilt/$file.gate.json").writeText(Py.json(rec, 1) + "\n")
        lines.add("${if (ok) "GATE GREEN" else "GATE RED"} $file: ${rec["accepted"]}/${builds.size} stock builds, ${banners.size - missing.size}/${banners.size} kernel rows")
        return lines to ok
    }

    // ---- the check (CI)

    private fun num(v: Any?): Long? = when (v) {
        is Json.Num -> v.text.toLong()
        is Number -> v.toLong()
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun map(v: Any?): Map<String, Any?> = v as? Map<String, Any?> ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    private fun list(v: Any?): List<Any?> = v as? List<Any?> ?: emptyList()

    /** A stock kernel's load policy as a record keeps it. */
    fun policy(p: Accept.Policy): Map<String, Any?> = linkedMapOf("MODULE_SIG" to p.sigOn, "sig_force" to p.sigForce,
        "MODVERSIONS" to p.modversions, "LOCKDOWN_LSM" to p.lockdown, "LOADPIN" to p.loadpin, "proprietary_mix" to p.proprietaryMix)

    /**
     * The stock kernel of one recorded build, as far as the file's imports need it: the kernel's exports it imports and
     * the exports of the vendor modules it imports from (already loaded on the unit, as recorded), plus [loaded]: modules
     * of the tree loaded before it (the hub for a client), whose exports win over the recorded ones.
     */
    fun stockOf(b: Map<String, Any?>, loaded: List<Ko> = emptyList()): Accept.Stock {
        val ref = map(b["ref"])
        val pol = map(b["policy"])
        val ie = LinkedHashMap<String, Long>()
        for ((k, v) in map(ref["init_exit"])) ie[k] = num(v) ?: 0
        val ktab = LinkedHashMap<String, Accept.Sym>()
        val vex = LinkedHashMap<String, Accept.VExport>()
        val modns = LinkedHashMap<String, String>()
        for (i in list(b["imports"])) {
            val m = map(i)
            val sym = m["sym"] as String
            val crc = (m["crc"] as? String)?.toLong(16)
            if (m["from"] == "vmlinux") {
                ktab[sym] = Accept.Sym(crc, m["gpl"] == true, m["ns"] as? String ?: "")
                continue
            }
            (m["ns"] as? String)?.takeIf { it.isNotEmpty() }?.let { modns[sym] = it }
            if (m["module_sha256"] is String) vex[sym] = Accept.VExport(crc, m["gpl"] == true, m["from"] as String, m["proprietary"] == true)
        }
        return Accept.Stock(b["stock"] as? String ?: "?", ktab,
            Accept.Ref(num(ref["elf_class"])?.toInt() ?: 0, num(ref["machine"])?.toInt() ?: 0, num(ref["this_module_size"])?.toInt(), ie,
                ref["vermagic"] as? String, (ref["module_layout"] as? String)?.toLong(16)),
            Accept.Policy(pol["MODULE_SIG"] == true, pol["sig_force"] == true, pol["MODVERSIONS"] == true,
                pol["LOCKDOWN_LSM"] as? String ?: "n", pol["LOADPIN"] as? String ?: "n", pol["proprietary_mix"] == true),
            vendor = loaded, modns = modns, vexports = vex)
    }

    /** The record's checks in the same text form as a fresh run's (numbers as their text). */
    private fun norm(v: Any?): Any? = when (v) {
        is Json.Num -> v.text
        is Number -> v.toString()
        is List<*> -> v.map { norm(it) }
        is Map<*, *> -> v.entries.associate { it.key.toString() to norm(it.value) }
        else -> v
    }

    /** Every vendor's hubs; the lines to print and whether all are green. */
    fun gate(root: File): Pair<List<String>, Boolean> {
        val lines = ArrayList<String>()
        var ok = true
        val api = api(root)
        for (vdir in (File(root, "vendors").listFiles() ?: emptyArray()).sortedBy { it.name }) {
            val kp = File(vdir, "image/kprofiles.tsv")
            if (!kp.isFile) continue
            val t = tables(kp)
            val hdir = File(vdir, "kernel/lumen_port")
            val pre = File(hdir, "prebuilt")
            val files = (pre.listFiles { f -> f.name.endsWith(".ko") } ?: emptyArray()).map { it.name }.toSortedSet()
            for (f in files) if (t.hubs.values.none { it.getOrNull(3) == f }) { lines.add("RED ${vdir.name}: $f has no hub row in kprofiles.tsv"); ok = false }
            for ((profile, row) in t.hubs) {
                val p = check(root, hdir, t, profile, row, api)
                lines.add(if (p.isEmpty()) "GREEN ${vdir.name} ${row.getOrNull(3)}: ${summary(hdir, row)}" else "RED ${vdir.name} $profile: " + p.joinToString("; "))
                ok = ok && p.isEmpty()
            }
        }
        if (lines.isEmpty()) lines.add("no hub rows")
        return lines to ok
    }

    private fun summary(hdir: File, row: List<String>): String {
        val rec = map(Json.parse(File(hdir, "prebuilt/${row[3]}.gate.json").readText()))
        return "${norm(rec["accepted"])}/${norm(rec["stock_builds"])} stock builds of ${norm(rec["kernel_rows"])} kernel rows"
    }

    /** The problems of one hub row (empty = green). */
    fun check(root: File, hdir: File, t: Tables, profile: String, row: List<String>, api: Int): List<String> {
        val bad = ArrayList<String>()
        if (row.size != 5) return listOf("hub row needs NAME API FILE SHA256")
        val file = row[3]
        val ko = File(hdir, "prebuilt/$file")
        val gj = File(hdir, "prebuilt/$file.gate.json")
        if (file != "lumen_port_$profile.ko") bad.add("hub file $file is not lumen_port_$profile.ko")
        if (!ko.isFile || !gj.isFile) return bad + "no prebuilt $file or its gate record"
        val data = ko.readBytes()
        val sha = sha256(data)
        if (sha != row[4]) bad.add("kprofiles sha256 ${row[4]} is not the file's $sha")
        if (row[2] != api.toString()) bad.add("hub API ${row[2]} is not lumen_port.h's $api")
        val rec = map(Json.parse(gj.readText()))
        if (rec["sha256"] != sha) bad.add("record sha256 ${rec["sha256"]} is not the file's $sha")
        if (rec["profile"] != profile || rec["file"] != file || norm(rec["api"]) != api.toString()) bad.add("record names another profile, file or API")
        val src = sources(root, hdir, profile)
        val rsrc = map(rec["source"])
        if (rsrc["digest"] != digest(src)) {
            val was = map(rsrc["files"])
            val diff = (src.keys + was.keys).toSortedSet().filter { src[it] != was[it] }
            bad.add("built from another source than the tree's (rebuild with build.sh and record again): ${diff.joinToString(", ")}")
        }
        val k = Ko(ko.path, data)
        val prow = t.profiles[profile]
        if (prow == null || prow.size != 5) bad.add("no profile row $profile")
        else {
            val arch = if (k.is64 && k.machine == Ko.EM_AARCH64) "arm64" else if (!k.is64 && k.machine == Ko.EM_ARM) "arm32" else "?"
            if (prow[2] != arch) bad.add("file is $arch, profile $profile is ${prow[2]}")
            if (prow[3] != k.thisModuleSize?.toString()) bad.add("this_module ${k.thisModuleSize} is not the profile's ${prow[3]}")
            if (prow[4] != k.versions["module_layout"]?.let { "%08x".format(it) }) bad.add("module_layout is not the profile's ${prow[4]}")
        }
        val builds = list(rec["builds"]).map { map(it) }
        val banners = t.kernels[profile] ?: emptyList()
        val recorded = builds.map { it["kernel"] as? String ?: "" }.toSet()
        for (b in banners) if (b !in recorded) bad.add("kernel row without a recorded stock build: ${b.take(60)}")
        for (b in recorded) if (b !in banners) bad.add("recorded stock build is no kernel row of $profile: ${b.take(60)}")
        if (builds.isEmpty()) bad.add("no stock build recorded")
        for (b in builds) {
            val r = Accept.check(stockOf(b), listOf(k)).single()
            if (!r.ok) bad.add("${b["stock"]}: refused (${r.checks.filter { it.value.status == "FAIL" }.keys.joinToString(",")})")
            else if (b["result"] != "ACCEPT") bad.add("${b["stock"]}: recorded ${b["result"]}")
            else {
                val now = norm(r.checks.mapValues { listOf(it.value.status, it.value.detail) })
                if (now != norm(b["checks"])) bad.add("${b["stock"]}: checks differ from the record")
            }
        }
        return bad
    }
}
