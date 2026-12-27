// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.hal

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.Refused
import org.lumen.generate.Tree

/** A small projector whose table has four calls, and a second firmware that numbers three of them in another way, does not know the last one and has one of its own. */
class HalCodesTest {
    @TempDir lateinit var root: File

    private val spec = "vendors/v/tables/other/hal/codes.from"
    private val sound = mapOf(
        TABLE to """
            java App vendors/v/hal/src/org/one/HalCodes.java
            stock IGmpf stock/first.tsv BpHwGmpf
            stock IGmpf2 stock/first.tsv BpHwGmpf2
            IGmpf GMPF_GET_A 1 getA W= get App why
            IGmpf GMPF_SET_A 2 setA W=writeInt32 set App why 0..3
            IGmpf2 GMPF2_GET_B 7 getB W= get App why
            IBase BASE_PING 0x0f ping W= meta App why
            IGmpf GMPF_SET_C 3 setC W=writeInt32 set App why""",
        "stock/first.tsv" to """
            BpHwGmpf 1 _hidl_getA()
            BpHwGmpf 2 _hidl_setA(int)
            BpHwGmpf 3 _hidl_setC(int)
            BpHwGmpf2 7 _hidl_getB()""",
        "stock/second.tsv" to """
            BpHwGmpf 4 _hidl_getA()
            BpHwGmpf 5 _hidl_setA(int)
            BpHwGmpf 6 _hidl_own(bool)
            BpHwGmpf2 8 _hidl_getB()""",
        spec to """
            calls $TABLE
            stock IGmpf stock/second.tsv BpHwGmpf
            stock IGmpf2 stock/second.tsv BpHwGmpf2
            java App@other vendors/v/tables/other/src/org/one/HalCodes.java
            own IGmpf GMPF_OWN own W=writeBool set OWN seen 0|1
            map vendors/v/OpCodes.java vendors/v/tables/other/src/org/one/OpCodes.java
            menu vendors/v/tables/other/other.menu.json devices/_menu/base.menu.json""",
        "vendors/xgimi/hal-tables/gmpf-hidl/needs.tsv" to """
            row.c IGmpf getA|setC seen
            row.a IGmpf getA seen
            row.none IGmpf setC seen""")
    private val opCodes = """
        // SPDX
        class OpCodes {
            Object A = new Object()
                    .put(GET_A, HalCodes.GMPF_GET_A)
                    .put(SET_A, HalCodes.GMPF_SET_A)
                    .put(SET_C, HalCodes.GMPF_SET_C);
            Object B = new Object()
                    .put(GET_B, HalCodes.GMPF2_GET_B);
        }
    """.trimIndent() + "\n"

    private fun made(vararg change: Pair<String, (String) -> String>): Map<String, String?> {
        fun put(name: String, text: String) = File(root, name).also { it.parentFile.mkdirs() }.writeText(text)
        val changes = change.toMap()
        for ((name, rows) in sound) put(name, rows.trimIndent().lines().joinToString("") { (changes[name]?.invoke(it) ?: it).replace(' ', '\t').replace('|', ' ') + "\n" }.replace("0 1", "0|1"))
        put("vendors/v/OpCodes.java", opCodes)
        put("devices/_menu/base.menu.json", "{\"features\": {\"row.a\": {}, \"row.c\": {}}, \"off\": {\"row.none\": \"no such thing\"}}")
        return HalCodes.make(Tree(root))
    }

    private fun row(text: String?, method: String) = text!!.lines().single { "\t$method\t" in it }

    @Test fun `each app gets a class with its calls`() {
        val lines = made().getValue("vendors/v/hal/src/org/one/HalCodes.java")!!.lines()
        assertThat(lines).containsAtLeast("package org.one;", "final class HalCodes {", "    // IGmpf",
            "    static final HidlCode GMPF_GET_A = new HidlCode(1, \"getA\", null);", "    static final HidlCode GMPF_SET_A = new HidlCode(2, \"setA\", \"0..3\");",
            "    // android.hidl.base@1.0::IBase", "    static final HidlCode BASE_PING = new HidlCode(0x0f, \"ping\", null);", "}").inOrder()
    }

    /** The app compares them with the library of its projector before the first call. */
    @Test fun `a class names the library that its numbers are from and those of the other tables`() {
        fun library(sum: Char): (String) -> String = { if (it.startsWith("BpHwGmpf ") && ("_getA" in it)) "#|library|lib.so|sha256|${"$sum".repeat(64)}\n$it" else it }
        val both = made("stock/first.tsv" to library('a'), "stock/second.tsv" to library('b'))
        for ((path, sums) in mapOf("vendors/v/hal/src/org/one/HalCodes.java" to "ab", "vendors/v/tables/other/src/org/one/HalCodes.java" to "ba")) {
            val (own, other) = sums.map { "$it".repeat(64) }
            assertThat(both.getValue(path)).contains("\n    static final String LIBRARY = \"$own\";\n    static final String[] OTHER_LIBRARIES = {\n            \"$other\"\n    };\n\n    // IGmpf\n")
        }
        assertThat(made().getValue("vendors/v/hal/src/org/one/HalCodes.java")).doesNotContain("LIBRARY")
    }

    @Test fun `a call of AIDL is a number, and a class can be for everybody`() {
        File(root, "devices/x/hal").mkdirs()
        File(root, "devices/x/hal/codes.tsv").writeText("java\tApp\tapp/src/org/two/Codes.java\tpublic\nTvManager\tTV_LONG_NAME\t12\tlongName\tint\tget\tApp,Other\twhy\n-\tMETA\t0xff\tmeta\t-\tmeta\tApp\twhy\nTvManager\tTV_NO\t3\tno\t-\tget\tOther\twhy\n")
        val lines = HalCodes.make(Tree(root)).getValue("app/src/org/two/Codes.java")!!.lines()
        assertThat(lines).containsAtLeast("public final class Codes {", "    public static final int TV_LONG_NAME = 12; // longName  int", "    // AIDL meta calls (every interface)", "    public static final int META = 0xff;       // meta").inOrder()
        assertThat(lines.none { "TV_NO" in it }).isTrue()
    }

    @Test fun `the call of an older firmware takes the values of the one that it stands for`() {
        val old = "IGmpf GMPF_SET_A_V7 9 setA W=writeInt32 set App why"
        val lines = made(TABLE to { if (it.startsWith("stock IGmpf2")) "$it\nvariant V7 stock/old.tsv BpHwGmpf\n$old" else it }, spec to { if (it.startsWith("calls")) "calls devices/none/hal/codes.tsv" else it }, only = "devices/x/hal/codes.tsv").getValue("vendors/v/hal/src/org/one/HalCodes.java")!!.lines()
        assertThat(lines).contains("    static final HidlCode GMPF_SET_A_V7 = new HidlCode(9, \"setA\", \"0..3\");")
    }

    /** Without the second firmware, which cannot follow a table with a call of an older one. */
    private fun made(vararg change: Pair<String, (String) -> String>, only: String): Map<String, String?> {
        runCatching { made(*change) }
        File(root, spec).delete()
        check(File(root, only).isFile)
        return HalCodes.make(Tree(root))
    }

    @Test fun `another firmware gets the same calls with its own numbers`() {
        val table = made().getValue("vendors/v/tables/other/hal/codes.tsv")
        assertThat(row(table, "getA")).isEqualTo("IGmpf\tGMPF_GET_A\t4\tgetA\tW=\tget\tApp@other\tstock stock/second.tsv by name ($TABLE 1)")
        assertThat(row(table, "setA")).endsWith("\t0..3")
        assertThat(row(table, "getB")).startsWith("IGmpf2\tGMPF2_GET_B\t8\t")
        assertThat(row(table, "ping")).startsWith("IBase\tBASE_PING\t0x0f\t")
        assertThat(row(table, "own")).isEqualTo("IGmpf\tGMPF_OWN\t6\town\tW=writeBool\tset\tApp@other\tstock stock/second.tsv by name; seen\t0|1")
        val struct = made(spec to { it.replace("seen 0|1", "seen client") })
        assertWithMessage("a struct has no list").that(row(struct.getValue("vendors/v/tables/other/hal/codes.tsv"), "own")).endsWith("\tstock stock/second.tsv by name; seen")
        assertThat(row(table, "setC")).isEqualTo("# absent\tIGmpf\tGMPF_SET_C\tsetC\t($TABLE 3)")
        assertThat(made().getValue("vendors/v/tables/other/src/org/one/HalCodes.java")).contains("GMPF_GET_A = new HidlCode(4, ")
    }

    @Test fun `the map loses the call that is not there and gets the own one`() {
        assertThat(made().getValue("vendors/v/tables/other/src/org/one/OpCodes.java")!!.lines().drop(2).joinToString("\n")).isEqualTo("""
            class OpCodes {
                Object A = new Object()
                        .put(GET_A, HalCodes.GMPF_GET_A)
                        .put(SET_A, HalCodes.GMPF_SET_A)
                        .put(OWN, HalCodes.GMPF_OWN);
                Object B = new Object()
                        .put(GET_B, HalCodes.GMPF2_GET_B);
            }
        """.trimIndent() + "\n")
    }

    @Test fun `a row of the menu that needs a missing call is off`() {
        val layer = made().getValue("vendors/v/tables/other/other.menu.json")!!
        assertThat(layer).contains("  \"include\": \"devices/_menu/base.menu.json\",\n")
        assertThat(layer).contains("  \"off\": {\n    \"row.c\": \"the stock HAL has no IGmpf setC ($spec; seen)\"\n  }\n}\n")
    }

    @Test fun `what a program cannot decide is refused`() {
        fun change(old: String, new: String): (String) -> String = { it.replace(old, new) }
        val refused = listOf(
            Triple(TABLE, change("GMPF_GET_A 1 ", "GMPF_GET_A 9 "), "9 is not the number of getA"),
            Triple("stock/second.tsv", change("setA(int)", "setA(float)"), "a changed call needs a person"),
            Triple(spec, change("stock IGmpf stock", "stock IGmpf stock/first.tsv BpHwGmpf\nstock IGmpf stock"), "It needs two tables"),
            Triple(spec, change("own IGmpf GMPF_OWN own", "own IGmpf GMPF_GET_A getA"), "so it is no own call"),
            Triple(spec, change("GMPF_OWN own", "GMPF_OWN other"), "no table of this firmware has other"),
            Triple(spec, change("menu ", "unknown "), "cannot read"),
            Triple(spec, change("java App@other", "map a"), "one line java is needed"),
            Triple("stock/second.tsv", change("4 _hidl_getA()", "four _hidl_getA()"), "cannot read"),
            Triple("stock/second.tsv", change("_hidl_own(bool)", "_hidl_getA()"), "is there twice"),
            Triple("stock/second.tsv", change("BpHwGmpf2", "BpHwOther"), "no row of BpHwGmpf2"),
            Triple(TABLE, change("GMPF_GET_A 1 ", "GMPF_GET_A one "), "one is no code"),
            Triple(TABLE, change("IGmpf2 GMPF2_GET_B 7 getB W= get App why", "TvManager GMPF2_GET_B 7 getB W= get App why 0..3"), "a call has 8 cells"),
            Triple(TABLE, change("java App vendors/v/hal/src/", "java App vendors/v/hal/"), "cannot read the line java"),
            Triple(TABLE, change("GMPF_SET_C", "GMPF_SET_D"), "names GMPF_SET_C"),
        )
        for ((file, change, why) in refused) {
            val wrong = runCatching { made(file to change) }.exceptionOrNull()
            assertWithMessage(why).that(wrong).isInstanceOf(Refused::class.java)
            assertThat(wrong).hasMessageThat().contains(why)
        }
    }

    private companion object { const val TABLE = "devices/x/hal/codes.tsv" }
}
