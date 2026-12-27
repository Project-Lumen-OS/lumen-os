// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.lumen.kt.Io
import org.lumen.kt.Kt

/**
 * kt kmod: the module reader and the insmod model on the tree's prebuilt hubs, and the hub gate on a copy of the tree's
 * hub files (platform/kernel/lumen_port, vendors/xgimi/kernel/lumen_port, kprofiles.tsv; declared inputs of this
 * test task): green as recorded, red for each thing it guards. The k192 hub's vendor imports (the MT9681 picture
 * binding) against the recorded vendor modules of every build, and the client gate of Lumen HDR (its vendor module
 * vendors/xgimi/modules/lumen-hdr-mt9681, a declared input too) on a copy as well. The built modules are inputs that Git does
 * not hold: without them there is nothing to read, and the tests say so instead of failing.
 */
class KmodTest {
    private val root = File(System.getProperty("lumen.kmod.root") ?: "../..").canonicalFile
    private val hubDir = File(root, "vendors/xgimi/kernel/lumen_port")
    private val clientMod = "vendors/xgimi/modules/lumen-hdr-mt9681"

    @BeforeEach
    fun theModulesAreHere() = assumeTrue(File(hubDir, "prebuilt/lumen_port_k192.ko").isFile, "no built kernel hub here: ./gradlew fetchInputs")

    private fun theClientIsHere() = assumeTrue(File(root, "$clientMod/assets/lumen_kmod/lumen_hdr_k192.ko").isFile, "no built Lumen HDR module here")

    private fun hub(p: String) = Ko.read(File(hubDir, "prebuilt/lumen_port_$p.ko"))

    /** A scratch tree with the hub's files only. */
    private fun copy(): File {
        val t = Files.createTempDirectory("kmodgate").toFile()
        File(root, HubGate.CORE_DIR).copyRecursively(File(t, HubGate.CORE_DIR))
        hubDir.copyRecursively(File(t, "vendors/xgimi/kernel/lumen_port"))
        File(root, "vendors/xgimi/image/kprofiles.tsv").copyTo(File(t, "vendors/xgimi/image/kprofiles.tsv"))
        return t
    }

    /** A scratch tree with the hub's files and Lumen HDR's vendor module (the client gate's inputs). */
    private fun copyWithClient(): File {
        val t = copy()
        File(root, clientMod).copyRecursively(File(t, clientMod))
        return t
    }

    /** The recorded stock builds of the k192 hub. */
    @Suppress("UNCHECKED_CAST")
    private fun k192Builds(): List<Map<String, Any?>> {
        val rec = readRecord(File(hubDir, "prebuilt/lumen_port_k192.ko.gate.json"))
        return rec["builds"] as List<Map<String, Any?>>
    }

    private fun stockWith(s: Accept.Stock, kernel: Map<String, Accept.Symbol> = s.kernel, policy: Accept.Policy = s.policy, modules: Map<String, Accept.Symbol> = s.modules) =
        Accept.Stock(s.label, kernel, s.ref, policy, recorded = modules)

    private fun gate(t: File): Pair<List<String>, Boolean> = HubGate.gate(t)

    private fun edit(f: File, old: String, new: String) {
        val s = f.readText()
        assertThat(s).contains(old)
        f.writeText(s.replaceFirst(old, new))
    }

    @Test
    fun readsTheHubOfEveryProfile() {
        val k192 = hub("k192")
        assertThat(k192.is64).isTrue()
        assertThat(k192.machine).isEqualTo(Ko.EM_AARCH64)
        assertThat(k192.name).isEqualTo("lumen_port")
        assertThat(k192.license).isEqualTo("GPL")
        assertThat(k192.thisModuleSize).isEqualTo(896)
        assertThat(k192.versions["module_layout"]).isEqualTo(0x834ce987L)
        assertThat(k192.exports.keys).containsExactly("lumen_port_v1_register", "lumen_port_v1_unregister", "lumen_port_v1_stage_kind")
        assertThat(k192.exports.values.all { it.gpl }).isTrue()
        assertThat(k192.depends).containsExactly("utpa2k", "kdrv_xc", "mik")
        assertThat(k192.vermagic).endsWith(" SMP preempt mod_unload modversions aarch64")
        assertThat(k192.initExit.keys).containsExactly("init_module", "cleanup_module")
        assertThat(k192.signed).isFalse()
        val k189 = hub("k189")
        assertThat(k189.is64).isFalse()
        assertThat(k189.machine).isEqualTo(Ko.EM_ARM)
        assertThat(k189.thisModuleSize).isEqualTo(576)
        assertThat(k189.hasRela).isFalse()
        assertThat(hub("k167").thisModuleSize).isEqualTo(1024)
        assertThat(hub("k419").versions["module_layout"]).isEqualTo(0xe22991c4L)
        // the hubs without a binding import only the kernel; the k192 hub (the MT9681 picture binding) also the three
        // stock display driver modules; no hub imports a namespace
        for (p in listOf("k167", "k189", "k419")) assertThat(hub(p).depends).isEmpty()
        for (p in listOf("k192", "k167", "k189", "k419")) assertThat(hub(p).importNs).isEmpty()
    }

    @Test
    fun theTreesHubsAreGreen() {
        val (lines, ok) = gate(root)
        assertThat(lines.joinToString("\n")).doesNotContain("RED")
        assertThat(ok).isTrue()
        assertThat(lines.filter { it.startsWith("GREEN xgimi lumen_port_") }).hasSize(4)
    }

    @Test
    fun theModelRefusesAnotherProfilesHubAndAnUnknownSymbol() {
        val rec = readRecord(File(hubDir, "prebuilt/lumen_port_k192.ko.gate.json"))
        @Suppress("UNCHECKED_CAST")
        val b = (rec["builds"] as List<Map<String, Any?>>).first()
        val s = GateRecord.stockOf(b)
        assertThat(Accept.check(s, listOf(hub("k192"))).single().ok).isTrue()
        val other = Accept.check(s, listOf(hub("k167"))).single()
        assertThat(other.ok).isFalse()
        assertThat(other.checks["layout"]!!.status).isEqualTo("FAIL")
        assertThat(other.checks["modstruct"]!!.status).isEqualTo("FAIL")
        val arm32 = Accept.check(s, listOf(hub("k189"))).single()
        assertThat(arm32.checks["elf"]!!.status).isEqualTo("FAIL")
        // the kernel without one of the symbols the hub imports: insmod's "Unknown symbol"
        val less = stockWith(s, kernel = s.kernel.filterKeys { it != "kobject_put" })
        val r = Accept.check(less, listOf(hub("k192"))).single()
        assertThat(r.ok).isFalse()
        @Suppress("UNCHECKED_CAST")
        assertThat(r.checks["symbols"]!!.detail as List<String>).containsExactly("kobject_put: unknown symbol")
        // another CRC of one import: "disagrees about version"
        val r2 = Accept.check(stockWith(s, kernel = s.kernel + ("kobject_put" to Accept.Symbol(0x12345678L, false))), listOf(hub("k192"))).single()
        assertThat(r2.checks["symbols"]!!.status).isEqualTo("FAIL")
        // signature enforcement on: an unsigned module is refused
        val forced = Accept.Policy(true, true, true, "n", "n", true)
        assertThat(Accept.check(stockWith(s, policy = forced), listOf(hub("k192"))).single().checks["sig"]!!.status)
            .isEqualTo("FAIL")
    }

    /** The stock builds are made out of the records here: the symbols that the hub takes, the policy as a config, and the hub itself as the stock module. */
    @Test
    fun aRecordThatIsMadeAgainSaysTheSame() {
        val t = copy()
        for (p in listOf("k167", "k189", "k419")) {
            val record = File(t, "vendors/xgimi/kernel/lumen_port/prebuilt/lumen_port_$p.ko.gate.json")
            val before = record.readText()
            val said = readRecord(record)
            assertThat(recordText(said)).isEqualTo(before)
            val stocks = Files.createTempDirectory(t.toPath(), "stocks").toFile()
            @Suppress("UNCHECKED_CAST")
            for (b in said["builds"] as List<Map<String, Any?>>) File(stocks, "${b["stock"]}").also { it.mkdirs() }.let { folder ->
                val policy = b["policy"] as Map<String, Any?>
                File(folder, "profile.json").writeText(recordText(mapOf("banner" to b["kernel"], "sha256" to b["kernel_sha256"])))
                File(folder, "config").writeText(listOf("MODULE_SIG" to "MODULE_SIG", "sig_force" to "MODULE_SIG_FORCE", "MODVERSIONS" to "MODVERSIONS").filter { policy[it.first] == true }.joinToString("") { "CONFIG_${it.second}=y\n" } +
                    listOf("LOCKDOWN_LSM" to "SECURITY_LOCKDOWN_LSM", "LOADPIN" to "SECURITY_LOADPIN").filter { policy[it.first] != "n" }.joinToString("") { "CONFIG_${it.second}=${policy[it.first]}\n" })
                if (policy["proprietary_mix"] == true) File(folder, "inherit_taint").writeText("vendor_workaround\n")
                File(folder, "Module.symvers").writeText(GateRecord.stockOf(b).kernel.entries.joinToString("") { (name, symbol) -> "0x%08x\t%s\tvmlinux\t%s\t%s\n".format(symbol.crc, name, if (symbol.gpl) "EXPORT_SYMBOL_GPL" else "EXPORT_SYMBOL", symbol.ns) })
                File(hubDir, "prebuilt/lumen_port_$p.ko").copyTo(File(folder, "ref.ko"))
            }
            val (lines, ok) = HubGate.record(t, "xgimi", p, stocks, null, "${(said["build"] as Map<*, *>)["commit"]}")
            assertWithMessage(lines.joinToString("\n")).that(ok).isTrue()
            // what the real stock module says about itself: the version of its own kernel in front, and no cleanup_module
            fun plain(text: String) = text.replace(Regex("\"vermagic\": \"[^\"]*\"|\"init_exit\": \\{[^}]*\\}"), "")
            assertThat(plain(record.readText())).isEqualTo(plain(before))
        }
        t.deleteRecursively()
    }

    @Test
    fun aSourceEditWithoutARebuildIsRed() {
        val t = copy()
        edit(File(t, "${HubGate.CORE_DIR}/lumen_port_core.c"), "#define LP_ORDER_MAX 32", "#define LP_ORDER_MAX 33")
        val (lines, ok) = gate(t)
        assertThat(ok).isFalse()
        assertThat(lines.joinToString("\n")).contains("built from another source than the tree's")
        assertThat(lines.joinToString("\n")).contains("platform/kernel/lumen_port/lumen_port_core.c")
        t.deleteRecursively()
    }

    @Test
    fun aChangedRecipeRowIsRed() {
        val t = copy()
        edit(File(t, "vendors/xgimi/kernel/lumen_port/builds.tsv"), "k167\tarm64\tlineage\tclang-r487747c", "k167\tarm64\tlineage\tclang-r450784e")
        val (lines, ok) = gate(t)
        assertThat(ok).isFalse()
        assertThat(lines.single { it.startsWith("RED") }).contains("builds.tsv:k167")
        t.deleteRecursively()
    }

    @Test
    fun aWrongHubRowIsRed() {
        val t = copy()
        val kp = File(t, "vendors/xgimi/image/kprofiles.tsv")
        val row = kp.readLines().single { it.startsWith("hub\tk189\t") }
        edit(kp, row, row.substring(0, row.length - 4) + "0000")
        val (lines, ok) = gate(t)
        assertThat(ok).isFalse()
        assertThat(lines.joinToString("\n")).contains("kprofiles sha256")
        t.deleteRecursively()
    }

    @Test
    fun aKernelRowWithoutARecordedBuildIsRed() {
        val t = copy()
        val kp = File(t, "vendors/xgimi/image/kprofiles.tsv")
        kp.appendText("kernel\tk419\tLinux version 4.19.116+ (nobody@android-build) #1 SMP PREEMPT Mon Jan 1 00:00:00 CST 2027\n")
        val (lines, ok) = gate(t)
        assertThat(ok).isFalse()
        assertThat(lines.single { it.startsWith("RED") }).contains("kernel row without a recorded stock build")
        t.deleteRecursively()
    }

    @Test
    fun aTamperedRecordOrFileIsRed() {
        val t = copy()
        val rec = File(t, "vendors/xgimi/kernel/lumen_port/prebuilt/lumen_port_k192.ko.gate.json")
        val crc = Regex("\"sym\": \"kobject_put\",\\s*\"from\": \"vmlinux\",\\s*\"crc\": \"([0-9a-f]{8})\"").find(rec.readText())!!
        rec.writeText(rec.readText().replace(crc.value, crc.value.replace(crc.groupValues[1], "00000000")))
        val (lines, ok) = gate(t)
        assertThat(ok).isFalse()
        assertThat(lines.joinToString("\n")).contains("refused (symbols)")
        // a prebuilt file without its hub row
        val t2 = copy()
        File(t2, "vendors/xgimi/kernel/lumen_port/prebuilt/lumen_port_k419.ko")
            .copyTo(File(t2, "vendors/xgimi/kernel/lumen_port/prebuilt/lumen_port_k999.ko"))
        assertThat(gate(t2).first.joinToString("\n")).contains("lumen_port_k999.ko has no hub row")
        t.deleteRecursively()
        t2.deleteRecursively()
    }

    @Test
    fun theK192HubTakesItsVendorSymbolsFromEachBuildsOwnModules() {
        val vendorSyms = setOf("MI_DISP_GetHandle", "MI_DISP_GetAttr", "MI_DISP_SetAttr", "MI_DISP_GetPictureParam",
            "KDrv_XC_VR_ReadByte", "KDrv_XC_VR_WriteByte", "MApi_XC_HDR_Control")
        val k192 = hub("k192")
        assertThat(k192.undef.map { it.first }.filter { it in vendorSyms }).containsExactlyElementsIn(vendorSyms)
        val builds = k192Builds()
        assertThat(builds.size).isAtLeast(17)
        // every recorded build: the vendor modules export each of them, with one CRC in all builds
        val crcs = builds.map { b -> GateRecord.stockOf(b).modules.filterKeys { it in vendorSyms }.mapValues { it.value.crc } }
        assertThat(crcs.first().keys).containsExactlyElementsIn(vendorSyms)
        assertThat(crcs.distinct()).hasSize(1)
        val s = GateRecord.stockOf(builds.first())
        assertThat(Accept.check(s, listOf(k192)).single().ok).isTrue()
        // the display driver modules not loaded: insmod's "Unknown symbol" for each
        val bare = Accept.check(stockWith(s, modules = emptyMap()), listOf(k192)).single()
        assertThat(bare.ok).isFalse()
        @Suppress("UNCHECKED_CAST")
        assertThat(bare.checks["symbols"]!!.detail as List<String>).containsExactlyElementsIn(vendorSyms.map { "$it: unknown symbol" })
        // a driver set whose CRC of one of them differs: refused
        val old = s.modules.getValue("MI_DISP_SetAttr")
        val other = s.modules + ("MI_DISP_SetAttr" to Accept.Symbol(0x12345678L, old.gpl, from = old.from, proprietary = old.proprietary))
        assertThat(Accept.check(stockWith(s, modules = other), listOf(k192)).single().checks["symbols"]!!.status).isEqualTo("FAIL")
        // a kernel without the vendor's inherit_taint workaround: a GPL module with GPL-only symbols and symbols of the
        // proprietary kdrv_xc is refused (mainline 5.15); every recorded build has the workaround
        val mainline = Accept.check(stockWith(s, policy = s.policy.copy(proprietaryMix = false)), listOf(k192)).single()
        @Suppress("UNCHECKED_CAST")
        assertThat((mainline.checks["symbols"]!!.detail as List<String>).any { "inherit_taint" in it }).isTrue()
        assertThat(builds.all { GateRecord.stockOf(it).policy.proprietaryMix }).isTrue()
    }

    @Test
    fun theClientImportsOnlyTheKernelAndTheHubAndItsGateIsGreen() {
        theClientIsHere()
        val c = Ko.read(File(root, "$clientMod/assets/lumen_kmod/lumen_hdr_k192.ko"))
        assertThat(c.name).isEqualTo("lumen_hdr")
        assertThat(c.depends).containsExactly("lumen_port")
        assertThat(c.importNs).containsExactly(ClientGate.HUB_NS)
        assertThat(c.undef.map { it.first }.filter { it.startsWith("lumen_port") })
            .containsExactly("lumen_port_v1_register", "lumen_port_v1_unregister")
        assertThat(c.info["lumen_stage"]).isEqualTo("pq.tmo_lut:100")
        val row = ClientGate.rows(File(root, "$clientMod/${ClientGate.ROWS}")).single()
        assertThat(row.params.last()).isEqualTo("enable")
        assertThat(row.params.size).isAtMost(8)
        val t = copyWithClient()
        try {
            val (lines, ok) = ClientGate.gate(t)
            assertThat(ok).isTrue()
            // every stock build the hub's record holds (17 since X50 v1.2.66 and MIRA v1.4.3) accepts the client too
            val n = k192Builds().size
            assertThat(n).isAtLeast(17)
            assertThat(lines.joinToString("\n")).contains("lumen_hdr_k192.ko: $n/$n stock builds")
        } finally {
            t.deleteRecursively()
        }
        // without the hub loaded first: insmod's "Unknown symbol" for the hub's API
        val s = GateRecord.stockOf(k192Builds().first())
        val r = Accept.check(s, listOf(c)).single()
        assertThat(r.ok).isFalse()
        assertThat(Accept.check(s, listOf(hub("k192"), c)).all { it.ok }).isTrue()
    }

    @Test
    fun aClientEditWithoutARebuildOrAWrongRowIsRed() {
        theClientIsHere()
        val m = clientMod
        val cases = listOf<(File) -> Unit>(
            { t -> edit(File(t, "$m/kernel/lumen_hdr_main.c"), "static int min_delta = 2;", "static int min_delta = 3;") },
            { t -> edit(File(t, "$m/${ClientGate.ROWS}"), "api=1", "api=2") },
            { t -> edit(File(t, "$m/${ClientGate.ROWS}"), "params=mode,", "params=nosuch,mode,") },
            { t -> edit(File(t, "$m/${ClientGate.ROWS}"), "stage=pq.tmo_lut:100", "stage=pq.tmo_lut:50") },
            { t ->
                val f = File(t, "$m/assets/lumen_kmod/lumen_hdr_k192.ko")
                val b = f.readBytes()
                b[b.size - 1] = (b[b.size - 1].toInt() xor 1).toByte()
                f.writeBytes(b)
            },
        )
        for ((i, change) in cases.withIndex()) {
            val t = copyWithClient()
            try {
                change(t)
                assertWithMessage("case $i").that(ClientGate.gate(t).second).isFalse()
            } finally {
                t.deleteRecursively()
            }
        }
    }

    @Test
    fun symversRowsOfTheHubsExports() {
        val rows = Symvers.exportRows(listOf(hub("k192"))).trimEnd('\n').split('\n')
        assertThat(rows.map { it.split('\t')[1] }).containsExactly("lumen_port_v1_register", "lumen_port_v1_stage_kind",
            "lumen_port_v1_unregister").inOrder()
        assertThat(rows.all { r -> r.split('\t').let { w -> w.size == 5 && Regex("0x[0-9a-f]{8}").matches(w[0]) &&
            w[2] == "lumen_port" && w[3] == "EXPORT_SYMBOL_GPL" } }).isTrue()
        // a symbol two modules export: refused (the kernel would refuse the second module)
        val twice = runCatching { Symvers.exportRows(listOf(hub("k192"), hub("k192"))) }
        assertThat(twice.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun theCommandLine() {
        val o = ByteArrayOutputStream()
        val e = ByteArrayOutputStream()
        val io = Io(PrintStream(o, true), PrintStream(e, true))
        assertThat(Kt.run(listOf("kmod"), io)).isEqualTo(2)
        assertThat(Kt.run(listOf("kmod", "accept"), io)).isEqualTo(2)
        assertThat(Kt.run(listOf("kmod", "gate", "--bogus"), io)).isEqualTo(2)
        theClientIsHere()
        assertThat(Kt.run(listOf("kmod", "gate", "--root", root.path), io)).isEqualTo(0)
        assertThat(o.toString()).contains("kmod gate: GREEN")
    }
}
