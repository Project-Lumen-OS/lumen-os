// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Io
import org.lumen.kt.ToolError

/** What the readers of a stock firmware make of the lines that the programs of the NDK and the SDK print. */
class StockFilesTest {
    @TempDir lateinit var dir: File

    private fun file(name: String, text: String = "") = File(dir, name).also { it.parentFile.mkdirs(); it.writeText(text) }
    private fun table(folder: String, name: String) = File(dir, "vendors/xgimi/hal-tables/$folder/$name")
    private fun run(tools: Map<String, String>, vararg words: String): String = ByteArrayOutputStream().also { out ->
        HalCodes(dir) { tool, said -> tools.getValue(listOf(tool, "$tool ${said[0]}").first { it in tools }).trimIndent().lines() }.main(words.asList(), Io(PrintStream(out, true), System.err))
    }.toString().trimEnd('\n')
    /** What the table [folder] says after a firmware came into it. Before, it knew one with [rows]. */
    private fun codes(folder: String, head: String, rows: String, tools: Map<String, String>, vararg words: String): List<String> {
        file("vendors/xgimi/hal-tables/$folder/codes.tsv", "# notes\n$head\told-v1.0\n$rows")
        file("vendors/xgimi/hal-tables/$folder/firmwares.tsv", "firmware\tinterface\tanswer\tread\nold-v1.0\told-v1.0\taaaa\tsomewhere\n")
        return run(tools, *words).lines() + table(folder, "codes.tsv").readLines()
    }

    private val both = "android::hardware::IInterface*, android::hardware::details::HidlInstrumentor*"
    private val hidl = """
        00001010 T vendor::V1_0::BpHwGmpf::_hidl_getB($both)
        00001020 T vendor::V1_0::BpHwGmpf::_hidl_setA($both, int, std::__1::function<void (int, bool)>)
        00001030 T vendor::V1_0::BpHwGmpf::getB()
        00001040 T vendor::V1_0::BpHwGmpf2::_hidl_only($both)
        00002010 W vendor::V1_0::BnHwGmpf::_hidl_getB(android::hidl::base::V1_0::BnHwBase*)
        00002020 W vendor::V1_0::BnHwGmpf::_hidl_setA(android::hidl::base::V1_0::BnHwBase*)
    """

    private val plain = "service\tmethod\tsignature"

    @Test fun `the place of a HIDL method is its number`() {
        val lib = file("vendor.so").path
        fun read(tool: String, rows: String = "IGmpf\tgetB\t-\t1\nIGmpf\tgone\t-\t2\nIGmpf\tsetA\tint\t3\n") = codes("gmpf-hidl", plain, rows, mapOf("llvm-nm" to tool), "hidl", lib, "new-v1.1", "a package")
        assertThat(read(hidl)).containsExactly("new-v1.1 has an interface of its own, next to old-v1.0: 1 calls are the same", "with other arguments: IGmpf.setA", "new: IGmpf2.only", "gone: IGmpf.gone",
            "# notes", "$plain\told-v1.0\tnew-v1.1", "IGmpf\tgetB\t-\t1\t1", "IGmpf\tgone\t-\t2\t-", "IGmpf\tsetA\tint\t3\t-", "IGmpf\tsetA\tint, std::function<void (int, bool)>\t-\t2", "IGmpf2\tonly\t-\t-\t1").inOrder()
        assertThat(table("gmpf-hidl", "firmwares.tsv").readLines().last()).matches("new-v1.1\tnew-v1.1\t[0-9a-f]{64}\ta package")
        // The same interface under another name has no column of its own.
        val same = "IGmpf\tgetB\t-\t1\nIGmpf\tsetA\tint, std::function<void (int, bool)>\t2\nIGmpf2\tonly\t-\t1\n"
        assertThat(read(hidl, same).take(3)).containsExactly("new-v1.1 has the interface old-v1.0", "# notes", "$plain\told-v1.0").inOrder()
        assertThat(table("gmpf-hidl", "firmwares.tsv").readLines().last()).startsWith("new-v1.1\told-v1.0\t")
        assertThat(runCatching { run(mapOf("llvm-nm" to hidl), "hidl", lib, "new-v1.1", "again") }.exceptionOrNull()).hasMessageThat().isEqualTo("new-v1.1 is there already")
        for ((old, new, why) in listOf(Triple("BnHwGmpf::_hidl_getB", "BnHwGmpf::_hidl_other", "in another order"), Triple("getB($both)", "getB(int)", "does not begin with"), Triple("BpHwGmpf2", "BpHwOther", "no proxy BpHwGmpf2"))) {
            val wrong = runCatching { read(hidl.replace(old, new)) }.exceptionOrNull()
            assertWithMessage(why).that(wrong).isInstanceOf(ToolError::class.java)
            assertThat(wrong).hasMessageThat().contains(why)
        }
    }

    private val aidl = mapOf(
        "llvm-readelf -S" to "  [ 9] .plt              PROGBITS        00000400 000400 000100 00  AX  0   0 16",
        "llvm-readelf -r" to "00001000  00000116 R_ARM_JUMP_SLOT        00000000   AParcel_create@LIBBINDER_NDK\n00001004  00000216 R_ARM_JUMP_SLOT        00000000   AIBinder_transact@LIBBINDER_NDK",
        "llvm-nm" to """
            00000101 T aidl::xgimi::hardware::gmpf::BpLampManager::BpLampManager(ndk::SpAIBinder const&)
            00000201 T aidl::xgimi::hardware::gmpf::BpLampManager::setLamp(int, std::__1::vector<int, std::__1::allocator<int>> const&, bool*)
            00000301 T aidl::xgimi::hardware::gmpf::BpLampManager::getInterfaceVersion(int*)
        """,
        "llvm-objdump" to """
            00000200 <_ZN7setLamp>:
                 200: movs    r1, #0x1
                 202: blx     0x420 <plt> @ imm = #0x100
                 206: movw    r1, #0x12d
                 20a: blx     0x430 <plt> @ imm = #0x100
            00000300 <_ZN7version>:
                 300: b.w     0x500
        """,
        "dexdump" to """
              Class descriptor  : 'Lxgimi/hardware/gmpf/ILampManager${'$'}Stub;'
              Static fields     -
                  name          : 'TRANSACTION_setLamp'
                  type          : 'I'
                  value         : 301
                  name          : 'TRANSACTION_getInterfaceVersion'
                  value         : 16777215
              Class descriptor  : 'Lxgimi/hardware/gmpf/ILampManager;'
              Virtual methods   -
                  name          : 'getInterfaceVersion'
                  type          : '()I'
                  name          : 'setLamp'
                  type          : '(I[ILxgimi/hardware/gmpf/IType${'$'}Point;)Z'
              Class descriptor  : 'Lcom/other/IThing${'$'}Stub;'
              Static fields     -
                  name          : 'TRANSACTION_other'
                  value         : 5
        """)

    @Test fun `an AIDL number stands in the library and in the jar`() {
        val (lib, jar) = file("vendor.so", "\u0000${"5ea1".repeat(10)}\u0000").path to File(dir, "middle.jar").also { ZipOutputStream(it.outputStream()).use { zip -> zip.putNextEntry(ZipEntry("classes.dex")) } }.path
        fun read(tools: Map<String, String>) = codes("gmpf-aidl", "$plain\tnative", "LampManager\tsetLamp\tvoid(int)\tint\t300\n", tools, "aidl", lib, jar, "new-v1.1", "a package")
        // The two questions that every service answers are no calls of this one.
        assertThat(read(aidl).takeLast(2)).containsExactly("LampManager\tsetLamp\tboolean(int, int[], IType.Point)\tint, std::vector<int> const&, bool*\t-\t301", "LampManager\tsetLamp\tvoid(int)\tint\t300\t-").inOrder()
        assertThat(table("gmpf-aidl", "firmwares.tsv").readLines().last()).isEqualTo("new-v1.1\tnew-v1.1\t${"5ea1".repeat(10)}\ta package")
        val faults = listOf(
            Triple("dexdump", "value         : 301" to "value         : 302", "LampManager.setLamp is 301 in vendor.so and 302 in middle.jar"),
            Triple("dexdump", "TRANSACTION_setLamp" to "TRANSACTION_other", "LampManager.other is only in middle.jar"),
            Triple("llvm-objdump", "movw    r1, #0x12d" to "ldr     r1, [r0]", "LampManager.setLamp: nobody can say its number in vendor.so"),
            Triple("llvm-readelf -r", "AIBinder_transact" to "AIBinder_other", "never calls AIBinder_transact"),
            Triple("dexdump", "ILampManager${'$'}Stub" to "ILampManager${'$'}Default", "is only in vendor.so"))
        for ((tool, change, why) in faults) {
            val wrong = runCatching { read(aidl + (tool to aidl.getValue(tool).also { check(change.first in it) }.replace(change.first, change.second))) }.exceptionOrNull()
            assertWithMessage(why).that(wrong).isInstanceOf(ToolError::class.java)
            assertThat(wrong).hasMessageThat().contains(why)
        }
    }

    @Test fun `a label that Android does not know leaves the key layout or gets a known one`() {
        val made = KeyLayouts.ours("Vendor_1_Product_2.kl", listOf("# notes", "key 116   JMGO_POWER   WAKE", "key 5     MIC_KEY", "key usage 0x0c006F BRIGHTNESS_UP", "key 6     HOME", "axis 0x00 X"), setOf("HOME", "POWER", "BRIGHTNESS_UP"), mapOf("JMGO_POWER" to "POWER"))
        assertThat(made.lines()).containsExactly("# Vendor_1_Product_2.kl of the stock JMGO vendor (kt key-layouts): the lines whose key label the Lumen", "# system knows; dropped: MIC_KEY",
            "# JMGO keys under the Lumen label of their stock action (vendors/jmgo/keylayout_map.tsv): JMGO_POWER=POWER", "# notes", "key 116   POWER   WAKE", "key usage 0x0c006F BRIGHTNESS_UP", "key 6     HOME", "axis 0x00 X", "").inOrder()
    }

    @Test fun `a map that names a label which the base does not know is refused`() {
        file("vendor/usr/keylayout/a.kl", "key 1 HOME\n")
        fun run(map: String) = KeyLayouts.main(listOf("$dir/vendor", file("labels", "HOME\nPOWER\n").path, "$dir/out", file("map.tsv", map).path), Io(PrintStream(ByteArrayOutputStream()), System.err))
        assertThat(run("JMGO_POWER\tPOWER WAKE\twhy\n")).isEqualTo(0)
        assertThat(File(dir, "out/jmgo_a.kl").readText()).contains("dropped: none")
        for (map in listOf("JMGO_POWER\tUNKNOWN\twhy\n", "JMGO_POWER\n", "A\tHOME\nA\tPOWER\n")) assertThat(runCatching { run(map) }.exceptionOrNull()).isInstanceOf(ToolError::class.java)
    }

    @Test fun `an overlay that names a resource by an old number is named`() {
        file("apps/overlays/one/stub/ids.txt", "com.app:string/title = 0x00110001\ncom.app:id/icon = 0x000a0002\n")
        file("apps/overlays/two/stub/ids.txt", "com.other:id/icon = 0x000a0009\n")
        val resources = listOf("    resource 0x7f110001 string/title", "      () \"Title\"", "    resource 0x7f0a0003 id/icon", "    resource 0x7f0a0002 id/icon_big")
        val sound = mutableListOf<String>()
        assertThat(StubIds.faults(dir, "com.app", resources, sound::add)).containsExactly("0x7f0a0002 id/icon (com.app has 0x7f0a0003)")
        assertThat(sound).containsExactly("0x7f110001 string/title")
        assertThat(runCatching { StubIds.faults(dir, "com.nobody", resources) {} }.exceptionOrNull()).hasMessageThat().contains("no overlay has a stub of com.nobody")
    }

    @Test fun `every language of the platform gets our name in its own translation`() {
        val dump = """
              resource 0x3f050000 integer/config_doubleTapOnHomeBehavior
                () 2
              resource 0x3f050001 integer/config_longPressOnHomeBehavior
                () 3
              resource 0x3f0b0001 string/lineage_version
                () "LineageOS version"
                (ru) "Версия LineageOS"
                (en-rXA) "[LineageOS]"
                (fr) "Version d\'LineageOS & co"
              resource 0x3f0b0002 string/lineage_updates
                () "Updates"
                (ast-rES) "LineageOS"
              resource 0x3f0b0003 string/lineageos_system_label
                () "LineageOS System"
              resource 0x3f0b0004 string/other
                () "LineageOS"
        """.trimIndent().lines()
        val made = LineageOverlay.files(dump)
        assertThat(made.keys).containsExactly("values/config.xml", "values/strings.xml", "values-ru/strings.xml", "values-fr/strings.xml", "values-b+ast+ES/strings.xml")
        assertThat(made.getValue("values/config.xml")).contains("Target values: config_doubleTapOnHomeBehavior=2, config_longPressOnHomeBehavior=3")
        assertThat(made.getValue("values/config.xml")).contains("<integer name=\"config_doubleTapOnHomeBehavior\">0</integer>")
        assertThat(made.getValue("values-ru/strings.xml")).contains("<string name=\"lineage_version\">Версия Lumen OS</string>")
        assertThat(made.getValue("values-fr/strings.xml")).contains(">Version d\\'Lumen OS &amp; co<")
        assertThat(made.getValue("values/strings.xml")).contains("<string name=\"lineage_updates\">Updates</string>")
        assertThat(runCatching { LineageOverlay.files(dump.filter { "lineage_updates" !in it }) }.exceptionOrNull()).hasMessageThat().contains("no string/lineage_updates any more")
    }
}
