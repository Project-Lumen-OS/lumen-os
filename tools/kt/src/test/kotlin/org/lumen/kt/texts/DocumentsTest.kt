// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test

/** [Documents] on a small tree that is all in memory: what a document may name, and each way to name something that is not there. */
class DocumentsTest {
    private val tree = mapOf(
        "apps/home/README.md" to "", "apps/home/src/Home.java" to "", "apps/home/tools/icons.py" to "", "apps/clock/build.gradle.kts" to "tasks.register(\"clockFaces\")\n",
        "devices/g1/model.toml" to "", "devices/g2/model.toml" to "", "devices/g2/menu.json" to "", "patches/hdmi/0002-standby.patch" to "", "tools/suites.tsv" to "# name\tkind\nforks\ttest\t-\tx\n",
        "build-logic/src/main/kotlin/Guards.kt" to "register(\"guards\")\n",
    )

    private fun faults(file: String, text: String, vararg examples: String) = Documents((tree + (file to text)).keys, TextRules(emptyList(), examples.map { listOf("example", it, "why") }), { (tree + (file to text)).getValue(it) }) { places ->
        places.filter { "build" in it.split('/') }.toSet()
    }.faults()

    private fun good(text: String, file: String = "docs/GUIDE.md") = assertWithMessage(text).that(faults(file, text)).isEmpty()
    private fun bad(text: String, what: String, file: String = "docs/GUIDE.md") = assertWithMessage(text).that(faults(file, text)).containsExactly("$file:1: there is no $what")

    @Test
    fun aDocumentNamesWhatIsThere() {
        good("See `apps/home/README.md`, apps/home/, and (devices/g1/model.toml).")
        bad("See `apps/home/GONE.md`.", "apps/home/GONE.md")
        bad("The folder apps/radio/ has it.", "apps/radio")
        bad("Two: apps/home/src/Home.java, tools/gone.sh.", "tools/gone.sh")
    }

    @Test
    fun aPathOfAModuleBeginsAtItsFolder() {
        good("Run tools/icons.py here.", "apps/home/README.md")
        bad("Run tools/icons.py here.", "tools/icons.py", "apps/clock/README.md")
    }

    @Test
    fun aPlaceholderStandsForSomethingThatIsThere() {
        for (text in listOf("devices/<code>/model.toml", "devices/*/menu.json", "devices/NEW/menu.json", "devices/{code}/model.toml", "apps/.../Home.java", "devices/{g1,g2}/model.toml", "patches/hdmi/0002")) good(text)
        bad("devices/<code>/ota.conf", "devices/<code>/ota.conf")
        bad("devices/{g1,g2}/menu.json", "devices/g1/menu.json")
        bad("patches/hdmi/0003", "patches/hdmi/0003")
        bad("apps/.../Gone.java", "apps/.../Gone.java")
    }

    @Test
    fun aLinkGoesFromItsOwnFolder() {
        good("[home](../apps/home/README.md#icons) [web](https://example.com/apps/x) [here](#top)")
        bad("[icons](icons.py)", "icons.py", "apps/home/GUIDE.md")
        bad("[home](../apps/GONE.md)", "../apps/GONE.md")
    }

    @Test
    fun aTaskIsThere() {
        good("`./gradlew guards clockFaces -Papp=x --info`, `./gradlew :clock:check`, `./gradlew suite-forks`, `./gradlew suite-<name>` and `./gradlew suite-NAME`")
        good("Then ./gradlew guards asks for it.")
        good("`./gradlew guards -Pfrom=<a folder of yours>`")
        bad("  ./gradlew guards gone", "task gone")
        for ((text, task) in listOf("`./gradlew guards gone`" to "gone", "`./gradlew :radio:check`" to ":radio:check", "`./gradlew suite-gone`" to "suite-gone")) bad(text, "task $task")
    }

    @Test
    fun aCommentIsADocument() {
        bad("// made by tools/gone.py", "tools/gone.py", "apps/home/src/Gone.java")
        bad(" * see apps/radio", "apps/radio", "apps/home/src/Gone.java")
        bad("# tools/gone.py", "tools/gone.py", "devices/g1/x.toml")
        bad("<!-- tools/gone.py -->", "tools/gone.py", "devices/g1/x.xml")
        bad("# ./gradlew gone writes it anew", "task gone", "devices/g1/x.toml")
        good("# ./gradlew guards writes it anew", "devices/g1/x.toml")
    }

    @Test
    fun aProgramNamesFilesThatAreThere() {
        for (line in listOf("sh tools/gone.sh", "sh \"\$G/tools/gone.sh\" x", "exec python3 \${ROOT}/tools/gone.sh", "./tools/gone.sh")) bad(line, "tools/gone.sh", "apps/home/run.sh")
        bad("open(\"tools/gone.tsv\")", "tools/gone.tsv", "tools/x.py")
        bad("File(root, \"tools/gone.tsv\")", "tools/gone.tsv", "build-logic/src/main/kotlin/Other.kt")
        good("python3 tools/icons.py", "apps/home/run.sh")
        // a folder of its own, a name with a part that is not known yet, a folder, and what stands behind the line as a comment
        for (line in listOf("cp x \"\$OUT/tools/gone.sh\"", "sh tools/\$NAME.sh", "ls devices/*/gone.toml", "mkdir -p tools/gone", "true # tools/gone.sh")) good(line, "apps/home/run.sh")
        good("tools/gone.sh\ttest", "apps/home/table.tsv")
    }

    @Test
    fun whatIsMadeLaterMayBeNamed() = good("The list is in apps/home/build/list.txt.")

    @Test
    fun historyAndEvidenceStayAsTheyAre() {
        val text = "# tools/gone.sh"
        for (file in listOf("CHANGELOG.md", "changes/1.md", "devices/g1/research/notes.md", "apps/home/test/x.sh")) good(text, file)
        good("# Proof\n\n> A record of 2026-12.\n\ntools/gone.sh")
        assertThat(faults("docs/GUIDE.md", "# Proof\n\ntools/gone.sh")).hasSize(1)
    }

    @Test
    fun anInventedPathHasItsRow() {
        assertThat(faults("docs/GUIDE.md", "mkdir devices/g9; edit devices/g9/model.toml", "devices/g9")).isEmpty()
        assertThat(faults("docs/GUIDE.md", "nothing", "devices/g9")).containsExactly("${TextRules.RULES}: no document invents devices/g9 any more")
        assertThat(faults("docs/GUIDE.md", "devices/g1", "devices/g1")).containsExactly("${TextRules.RULES}: devices/g1 is there, so it is no example")
    }
}
