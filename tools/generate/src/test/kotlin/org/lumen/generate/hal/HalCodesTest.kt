// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.hal

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.Tree
import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Models
import org.lumen.models.Table

/** A made-up vendor with two adapters. That on HIDL has three firmwares, and each of them counts the calls in its own way. */
class HalCodesTest {
    @TempDir lateinit var root: File

    private val sound = mapOf(
        "vendors/v/hal-tables/h/codes.tsv" to """
            service method signature first second third
            ILamp get - 1 1 1
            ILamp set int 2 2 2
            ILens go int 7 8 9
            ILens rest - - - 7
            ILens memory - - 5 -""",
        "vendors/v/hal-tables/h/firmwares.tsv" to """
            firmware interface answer read
            one-v1.0 first 1111 x
            two-v2.0 second 2222 x
            two-v2.0.1 third 3333 x""",
        "vendors/v/hal/lamp/calls.tsv" to """
            service name method signature answer values firmwares why
            ILamp LAMP_GET get - readInt32 none - x
            ILamp LAMP_SET set int readBool 0..3 - x
            ILens LENS_GO go int - client - x
            ILens LENS_MEMORY memory - - none second x
            IBase BASE_CHAIN getHashChain - - client - x""",
        "vendors/v/hal-tables/a/codes.tsv" to "service method signature only\nTvManager longName int(int) 12",
        "vendors/v/hal-tables/a/firmwares.tsv" to "firmware interface answer read\nthree-v3.0 only 4444 x",
        "vendors/v/hal/tv/calls.tsv" to """
            service name code method values firmware ban why
            - GET_VERSION 0x00FFFFFF getInterfaceVersion client - - x
            TvManager LONG_NAME 12 longName 1|2 NEW - x""")

    private fun model(id: String, family: String, table: String, firmwares: String) = File(root, "devices/$id/model.toml").run { parentFile.mkdirs(); writeText("[device]\nmodels = '${id.uppercase()}'\nvendor = 'v'\nhal_family = '$family'\nhal_tables = 'vendors/v/hal-tables/$table'\nhal_firmwares = '$firmwares'\n") }

    /** The files of the checkout with some texts [change]d. A blank stands for a tab. */
    private fun tree(vararg change: Pair<String, (String) -> String>): Tree {
        val changes = change.toMap()
        for ((name, rows) in sound) File(root, name).run { parentFile.mkdirs(); writeText(rows.trimIndent().lines().joinToString("") { (changes[name]?.invoke(it) ?: it).replace(' ', '\t') + "\n" }) }
        File(root, "vendors/v/hal/tv/src/org/two").mkdirs()
        File(root, "vendors/v/hal/tv/src/org/two/GmpfIface.java").writeText("enum GmpfIface {\n    TV(\"vendor.hal.ITvManager\");\n}\n")
        model("m2", "lamp", "h", "two-v2.0 two-v2.0.1")
        model("m1", "lamp", "h", "one-v1.0")
        model("m3", "tv", "a", "three-v3.0")
        return Tree(root)
    }

    /** The class HalCodes in the package of the model [id]. */
    private fun packaged(tree: Tree, id: String): List<String> = HalClasses.hidl(Table.read(LIST, tree.text(LIST)), Models(listOf("m1", "m2"), tree::find)[id].hal!!).lines()

    @Test fun `the class beside an adapter has the numbers of the first firmware`() {
        val lines = HalCodes.make(tree()).getValue("vendors/v/hal/lamp/src/org/lumen/projector/hal/HalCodes.java")!!.lines()
        assertThat(lines).containsAtLeast("package org.lumen.projector.hal;", "final class HalCodes {", "    static final String LIBRARY = \"1111\";", "    static final String[] OTHER_LIBRARIES = {", "            \"2222\",", "            \"3333\"", "    // ILamp", "    static final HidlCode LAMP_GET = new HidlCode(1, \"get\", \"-\");",
            "    static final HidlCode LAMP_SET = new HidlCode(2, \"set\", \"0..3\");", "    // ILens", "    static final HidlCode LENS_GO = new HidlCode(7, \"go\", null);", "    static final HidlCode LENS_MEMORY = null;",
            "    // IBase", "    static final HidlCode BASE_CHAIN = new HidlCode(0x0f485348, \"getHashChain\", null);", "}").inOrder()
    }

    @Test fun `the package of a model has the numbers of its own firmwares`() {
        val lines = packaged(tree(), "m2")
        // ILamp has the same numbers on both, so its calls need no second constant.
        assertThat(lines).containsAtLeast("    static final HidlCode LENS_GO = new HidlCode(8, \"go\", null);", "    static final HidlCode LENS_MEMORY = new HidlCode(5, \"memory\", \"-\");", "    // ILens on v2.0.1", "    static final HidlCode LENS_GO_V201 = new HidlCode(9, \"go\", null);", "}").inOrder()
        assertThat(lines.count { "_V201" in it }).isEqualTo(1)
        // Such an app asks the vendor which of them it has.
        assertThat(lines.none { "LIBRARY" in it }).isTrue()
    }

    @Test fun `the enum of an adapter on AIDL is its list`() {
        val lines = HalCodes.make(tree()).getValue("vendors/v/hal/tv/src/org/two/GmpfCall.java")!!.lines()
        assertThat(lines).containsAtLeast("package org.two;", "public enum GmpfCall implements AidlTransport.Method {", "    GET_VERSION(null, 0x00FFFFFF, \"getInterfaceVersion\", null, null),",
            "    LONG_NAME(GmpfIface.TV, 12, \"longName\", \"1|2\", GmpfFirmware.NEW);", "    GmpfCall(GmpfIface iface, int code, String method, String args, GmpfFirmware firmware) {", "}").inOrder()
    }

    @Test fun `what a program cannot decide is refused with what to write`() {
        fun change(old: String, new: String): (String) -> String = { it.replace(old, new) }
        val refused = listOf(
            Triple(LIST, change("ILens LENS_GO go int", "ILens LENS_GO go float"), "$LIST:4: ILens of one-v1.0 has no go(float). If the projectors can do without it, name in the column firmwares those that have it"),
            Triple(LIST, change("client - x", "client second x"), null),
            Triple(LIST, change("none second x", "none - x"), "ILens of one-v1.0 has no memory()"),
            Triple(LIST, change("getHashChain", "ping"), "ping is no question that every HIDL service answers"),
            Triple("vendors/v/hal/tv/calls.tsv", change("TvManager LONG", "LampManager LONG"), "vendors/v/hal/tv/calls.tsv:3: GmpfIface has no service LampManager. There is TvManager"),
            Triple("vendors/v/hal-tables/h/codes.tsv", change("ILens go int 7", "ILens go int seven"), "seven in the column first is no number"),
        )
        for ((file, change, why) in refused) {
            val wrong = runCatching { HalCodes.make(tree(file to change)) }.exceptionOrNull()
            if (why == null) assertThat(wrong).isNull() else {
                assertWithMessage(why).that(wrong).isInstanceOf(IllegalArgumentException::class.java)
                assertThat(wrong).hasMessageThat().contains(why)
            }
        }
    }

    private companion object { const val LIST = "vendors/v/hal/lamp/calls.tsv" }
}
