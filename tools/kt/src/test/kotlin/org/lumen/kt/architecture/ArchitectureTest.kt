// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.architecture

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.ToolError

/** A small tree of its own: two shared modules, an app, the projector app and two makers. */
class ArchitectureTest {
    @TempDir lateinit var root: File

    private val rules = """
        [[layer]]
        name = "shared"
        folders = ["apps/core/*"]
        knows = ["shared"]
        why = "Shared."
        [[layer]]
        name = "app"
        folders = ["apps/*"]
        knows = ["shared"]
        why = "Alone."
        [[layer]]
        name = "adapter"
        folders = ["vendors/*/hal/*"]
        knows = ["shared"]
        why = "One in an app."
        [[seam]]
        type = "org.p.Family"
        why = "each adapter has one"
        [[only]]
        types = ["android.os.HwBinder"]
        layers = ["adapter"]
        why = "Calls go through an adapter."
        [texts]
        layers = ["shared"]
        why = "Ask for a property."
    """.trimIndent() + "\n"

    private fun write(path: String, text: String) = File(root, path).run { parentFile.mkdirs(); writeText(text) }
    private fun source(part: String, type: String, body: String = "", imports: String = "") {
        val (pkg, name) = type.substringBeforeLast('.') to type.substringAfterLast('.')
        write("$part/src/${type.replace('.', '/')}.java", "package $pkg;\n${imports.split(' ').filter { it.isNotEmpty() }.joinToString("") { "import $it;\n" }}public class $name { $body }\n")
    }
    private fun faults(more: String = ""): List<String> { write(Architecture.RULES, rules + more); return Code.of(root, Rules.read(File(root, Architecture.RULES))).faults() }

    @BeforeEach fun aSoundTree() {
        write("apps/core/low/module.conf", "# low\nname=low\npackage=org.low\n")
        write("apps/core/high/module.conf", "name=high\npackage=org.high\ndepends=low\n")
        source("apps/core/low", "org.low.Low")
        source("apps/core/high", "org.high.High", "Low low; org.p.Family family;", "org.low.Low")
        source("apps/clock", "org.clock.Clock", "org.high.High high;")
        for (maker in listOf("a", "b")) {
            source("vendors/$maker/hal/one", "org.p.Family")
            source("vendors/$maker/hal/one", "org.$maker.Call", "HwBinder binder;", "android.os.HwBinder")
        }
        write("devices/m0001/model.toml", "")
        assertThat(faults()).isEmpty()
    }

    @Test fun `a shared module that names a maker or an app is refused, however it names it`() {
        for ((body, imports) in listOf("Call c;" to "org.a.Call", "org.a.Call c;" to "", "Object o = Call.class;" to "org.a.*", "" to "org.a.Call.Inner", "int x = org.a.Call.NUMBER;" to "", "java.util.List<Call> c;" to "org.a.Call")) {
            source("apps/core/low", "org.low.Low", body, imports)
            assertThat(faults().single()).isEqualTo("apps/core/low/src/org/low/Low.java: org.a.Call is of vendors/a/hal/one, and apps/core/low (shared) may know shared. Shared.")
        }
        // A word in a comment or in a text is no knowledge, and neither is a type of the same name.
        source("apps/core/low", "org.low.Low", "/** {@link org.a.Call} */ String s = \"org.a.Call\"; Call c;", "java.util.concurrent.Callable")
        assertThat(faults()).isEmpty()
        source("apps/core/low", "org.low.Low", "org.clock.Clock c;")
        assertThat(faults().single()).contains("org.clock.Clock is of apps/clock")
    }

    @Test fun `an adapter knows no other one, and a type of its own package may lie elsewhere`() {
        source("vendors/a/hal/two", "org.a.Other", "Call c;")
        assertThat(faults().single()).startsWith("vendors/a/hal/two/src/org/a/Other.java: org.a.Call is of vendors/a/hal/one")
        source("vendors/a/hal/two", "org.a.Other", "class Call {} Call c;")
        assertThat(faults()).isEmpty()
    }

    @Test fun `depends says what a module needs, and leads into no circle`() {
        write("apps/core/high/module.conf", "name=high\npackage=org.high\n")
        assertThat(faults().single()).isEqualTo("apps/core/high/module.conf: its classes name types of low, and depends does not lead there. Write it down, or do without it")
        // By way of a module without a class.
        write("apps/core/high/module.conf", "name=high\ndepends=words\n")
        write("apps/core/words/module.conf", "name=words\ndepends=low\n")
        assertThat(faults()).isEmpty()
        write("apps/core/low/module.conf", "name=low\ndepends=high\n")
        source("apps/core/low", "org.low.Low", "org.high.High high;")
        val said = faults()
        assertThat(said.filter { "depends on itself" in it }).hasSize(3)
        assertThat(said.single { it.startsWith("a circle") }).contains("apps/core/high names org.low.Low; apps/core/low names org.high.High")
    }

    @Test fun `a call to the hardware and the name of a model stay out of shared code`() {
        source("apps/core/low", "org.low.Low", "HwBinder b;", "android.os.HwBinder")
        assertThat(faults().single()).contains("android.os.HwBinder is for adapter, and apps/core/low is of shared. Calls go through an adapter.")
        source("apps/core/low", "org.low.Low", "\n boolean is(String model) { return model.equals(\"M0001\"); }")
        assertThat(faults().single()).isEqualTo("apps/core/low/src/org/low/Low.java:3: the text \"M0001\" names the model or the line m0001. Ask for a property.")
        source("apps/core/low", "org.low.Low", "String s = \"m00012 xm0001\";")
        assertThat(faults()).isEmpty()
    }

    @Test fun `an exception has a reason, and goes when nobody needs it`() {
        source("apps/core/low", "org.low.Low", "org.a.Call c; String s = \"old m0001\";")
        val both = "[[exception]]\nfrom = \"apps/core/low\"\ntype = \"org.a.Call\"\nwhy = \"x\"\n[[text]]\nfile = \"apps/core/low/src/org/low/Low.java\"\nword = \"m0001\"\nwhy = \"x\"\n"
        assertThat(faults(both)).isEmpty()
        source("apps/core/low", "org.low.Low")
        assertThat(faults(both).map { it.substringAfter(": ") }).containsExactly("apps/core/low does not name org.a.Call any more, so the exception goes", "apps/core/low/src/org/low/Low.java has no text with m0001 any more, so the exception goes")
        assertThat(faults("[[seam]]\ntype = \"org.p.Gone\"\nwhy = \"x\"\n").single()).contains("there is no type org.p.Gone any more")
        for ((more, said) in listOf("[[exception]]\nfrom = \"a\"\ntype = \"b\"\n" to "[exception] needs why", "[[layer]]\nname = \"x\"\nfolders = [\"z\"]\nknows = [\"y\"]\nwhy = \"x\"\n" to "there is no layer y", "[[other]]\nwhy = \"x\"\n" to "nobody knows [other]"))
            assertThat(assertThrows<ToolError> { faults(more) }).hasMessageThat().contains(said)
    }

    @Test fun `a folder without a layer and a file that is no Java are named`() {
        source("platform/new", "org.x.X")
        assertThat(faults().single()).startsWith("platform/new/src/org/x/X.java: no layer of tools/kt/architecture.toml has this folder")
        File(root, "platform").deleteRecursively()
        write("apps/core/low/src/org/low/Broken.java", "package org.low; class {")
        assertThat(assertThrows<ToolError> { faults() }).hasMessageThat().contains("Broken.java:1")
    }
}
