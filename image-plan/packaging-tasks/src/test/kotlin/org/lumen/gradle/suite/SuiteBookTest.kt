// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.net.URLEncoder
import org.lumen.gradle.suite.SuiteKind.CI
import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteKind.PLANNER
import org.lumen.tracks.gateproof.GateReceipt

// The book of the suites, the names of their cases, the isolated inputs and what checkAll asks and leaves out. Values and small files only, no build.

private lateinit var scratch: File
private var serial = 0

/** A module with a suite of the planner, one around packaging, one of ci.jar and a check that is no suite, each with its task and its source. */
private class Module(change: MutableMap<String, String>.() -> Unit = {}) {
    val root = scratch.resolve("${serial++}/image-plan")
    var suites = listOf(Suite("firstTest", PLANNER, listOf("neutral.FirstTestKt")), Suite("tableCheck", PACKAGING, listOf("neutral.table.TableCheckKt")), Suite("ciTest", CI, emptyList()))
    var apart = listOf(Apart("toolCheck", "It starts a program.", "tableCheck", listOf("neutral.tool.ToolCheckKt")))
    var tasks = mapOf<String, String?>("firstTest" to null, "tableCheck" to "neutral.table.TableCheckKt", "ciTest" to "neutral.EntryKt", "toolCheck" to "neutral.tool.ToolCheckKt", "build" to null,
        "compileTest" to null, "render" to "neutral.RenderKt")

    init {
        val compares = "fun main() { GateReceipt.asked()?.write(cases, cases) }\n"
        val files = mutableMapOf("src/test/kotlin/neutral/FirstTest.kt" to compares, "src/packaging/kotlin/neutral/table/TableCheck.kt" to compares, "ci/src/neutral/Entry.kt" to compares,
            "src/packagingTest/kotlin/neutral/tool/ToolCheck.kt" to "fun main() { }\n", "src/main/kotlin/neutral/Render.kt" to "fun main() { }\n")
        files.change()
        for ((path, text) in files) root.resolve(path).run { parentFile.mkdirs(); writeText(text) }
    }

    fun faults(vararg expected: String, runs: Set<String> = emptySet()) = bookFaults(suites, apart, tasks, runs, root).let { check(it == expected.asList()) { "found $it\nand not ${expected.asList()}" } }
}

private val cases = linkedMapOf<String, () -> Unit>(
    "book" to {
        Module().faults()
        // Whoever looks like a suite by his name, his type or the class that he starts has his place in the book.
        fun lost(name: String) = "$name looks like a suite and is not in the book: add it, or say with apart why it is none"
        Module().run {
            suites = suites.drop(1)
            faults(lost("firstTest"))
        }
        Module().run {
            tasks = tasks + mapOf("render" to "neutral.FirstTestKt", "other" to null)
            faults(lost("other"), lost("render"), runs = setOf("other"))
        }
        // An entry without its task, with another class than that of the task, or beside nobody.
        Module().run {
            tasks = tasks - "ciTest" + ("tableCheck" to "neutral.FirstTestKt")
            apart = listOf(Apart("toolCheck", "It starts a program.", "goneTest", emptyList()))
            faults("ciTest is in the book and no task", "tableCheck runs neutral.FirstTestKt and says it starts [neutral.table.TableCheckKt]", "toolCheck is near goneTest, which is no suite")
        }
        Module { remove("src/packagingTest/kotlin/neutral/tool/ToolCheck.kt"); remove("ci/src/neutral/Entry.kt") }.faults(
            "ciTest starts neutral.EntryKt, which no source has", "toolCheck starts neutral.tool.ToolCheckKt, which no source has")
        // Without the comparison a suite could lose a case and nobody would say so.
        Module { for (path in listOf("src/test/kotlin/neutral/FirstTest.kt", "ci/src/neutral/Entry.kt")) put(path, "fun main() { }\n") }.faults(
            "firstTest starts neutral.FirstTestKt, which never compares its cases with ci/suite-cases.tsv", "ciTest starts neutral.EntryKt, which never compares its cases with ci/suite-cases.tsv")
    },
    "names" to {
        // The names of the cases stand in a list that a person reviews, and the suite compares them itself, also if only some of them ran.
        fun suite(vararg names: String) = GateReceipt.asked((listOf("neutral") + names).joinToString("\t") { URLEncoder.encode(it, Charsets.UTF_8) })!!
        suite("path bin/\u0431", "a+b %").write(listOf("a+b %", "path bin/\u0431"), emptyList())
        suite("a", "b").write(listOf("b", "a"), listOf("a"))
        for (names in listOf(listOf("*"), listOf("a", "*"))) suite(*names.toTypedArray()).write(listOf("a", "g0001-v1"), emptyList())
        fun refused(text: String, block: () -> Unit) = runCatching(block).exceptionOrNull().let { check(it?.message == "BLOCKED: $text") { "$text: $it" } }
        val differ = "the cases of neutral are not those of ci/suite-cases.tsv."
        refused("$differ Lost, or take the row away:\nneutral\tb") { suite("a", "b").write(listOf("a"), listOf("a")) }
        refused("$differ\nNew, add the row:\nneutral\tb") { suite("a").write(listOf("a", "b"), listOf("a")) }
        refused("$differ\nNew, add the row:\nneutral\ta") { suite().write(listOf("a"), listOf("a")) }
        refused("$differ Lost, or take the row away:\nneutral\ta") { suite("a", "*").write(listOf("g0001-v1"), emptyList()) }
        for (names in listOf(listOf("*"), listOf("a"), emptyList())) refused("neutral has no case at all") { suite(*names.toTypedArray()).write(emptyList(), emptyList()) }
        refused("passed but not declared [b]") { suite("a").write(listOf("a"), listOf("a", "b")) }
        check(GateReceipt.asked(null) == null)
    },
    "isolated" to {
        // An input from outside that a script reads past isolated would be missing in the list of its readers.
        fun faults(vararg lines: String, path: String = "gradle/some.gradle.kts") = isolatedFaults(mapOf(path to lines.joinToString("\n")), setOf("sdkPlace", "StoreSources"),
            list = "tools/List.kt")
        fun refused(line: String, name: String, path: String = "gradle/some.gradle.kts") =
            faults("", line, path = path).let { check(it == listOf("$path:2 reads $name without isolated(...)")) { "$line: $it" } }
        val sound = listOf("val a = isolated(\"sdkPlace\")", "val a = isolated(\"\${name}Sources\")", "val a = providers.gradleProperty(\"storeCase\")", "// reads \"sdkPlace\"",
            "val a = providers.gradleProperty(\"base\$it\")", "providers.gradlePropertiesPrefixedBy(\"\").get().keys.none { true }", "error(\"sdkPlace is missing\")",
            "tasks.named(\"\$name\")", "val own = extensions.extraProperties", "val a = lazy { inputs.properties }")
        for (line in sound) check(faults(line).isEmpty()) { "$line: ${faults(line)}" }
        refused("val a = providers.gradleProperty(\"sdkPlace\")", "sdkPlace")
        refused("val a = providers.gradleProperty(\"\${name}Sources\").get()", "\${name}Sources")
        refused("val a = providers.gradleProperty(\"\$name\")", "gradleProperty(\"\$name\"")
        refused("listOf(\"sdkPlace\").map { providers.gradleProperty(it) }", "sdkPlace")
        refused("val a = given(\"\${name}Sources\")", "\${name}Sources")
        refused("    *listOf(providers.gradleProperty(\"sdkPlace\")).toTypedArray()", "sdkPlace")
        refused("val a = project.findProperty(name)", "findProperty")
        refused("providers.gradlePropertiesPrefixedBy(\"\").get().values", "gradlePropertiesPrefixedBy(")
        // A delegate takes the name from the variable.
        for (from in listOf("project", "rootProject", "settings", "extra")) refused("val sdkPlace: String? by $from", "by $from")
        refused("val all = project.properties.values", "project.properties")
        refused("val all = properties.values", "properties.values")
        refused("val a = extra[\"sdkPlace\"]", "sdkPlace")
        refused("System.getProperty(\"org.gradle.project.sdkPlace\")", "org.gradle.project.")
        // A note hides what is in it, and nothing behind it.
        check(faults("/*", " * reads \"sdkPlace\"", " */").isEmpty())
        check(faults("/* a", " * b */ val a = given(\"sdkPlace\")", "val b = given(\"sdkPlace\")").size == 2)
        // The list names them as data. It is a list and no script.
        check(faults("val all = listOf(\"sdkPlace\")", path = "tools/List.kt").isEmpty())
    },
    "readers" to {
        // Every input of a complete run has a task of it that asks. Without one a complete run would ask for an input that nobody reads.
        val all = IsolatedInputs.complete.keys
        val asked = mapOf("first" to all - "paxExportSmall", "last" to setOf("paxExportSmall"), "aside" to setOf("labCommit"))
        fun faults(asked: Map<String, Set<String>>, open: Boolean = false, vararg part: String = arrayOf("first", "last")) = IsolatedInputs.faults(asked, part.toSet(), open)
        check(faults(asked).isEmpty())
        // The read is replaced by its default.
        for (open in listOf(false, true)) check(faults(asked - "last", open) == listOf("no task asks for paxExportSmall any more"))
        // Its reader is no longer in the run. As long as a task of the run cannot be followed, the reader may stand behind that one.
        check(faults(asked, false, "first") == listOf("only last asks for paxExportSmall, and no complete run has that"))
        check(faults(asked, true, "first").isEmpty())
        // The name is not the right one: isolated refuses it at once.
        check(all.all(IsolatedInputs::contains) && "paxExportSmal" !in IsolatedInputs)
    },
    "shapes" to {
        val place = scratch.resolve("${serial++}").apply { mkdirs() }
        val file = place.resolve("file").apply { writeText("a") }.path
        val empty = place.resolve("empty").apply { mkdirs() }.path
        val blank = place.resolve("blank").apply { writeText("") }.path
        val link = java.nio.file.Files.createSymbolicLink(place.toPath().resolve("link"), place.toPath().resolve("file")).toString()
        val values = listOf(file, place.path, empty, blank, link, "$place/none", "$place/../${place.name}", "file", "run-1_a", "a".repeat(41), "0".repeat(40), "1".repeat(40), "A".repeat(40), " ")
        fun taken(shape: InputShape) = values.filter(shape::accepts)
        check(taken(InputShape.FILE) == listOf(file)) { taken(InputShape.FILE) }
        check(taken(InputShape.DIRECTORY) == listOf(place.path)) { taken(InputShape.DIRECTORY) }
        check(taken(InputShape.RUN) == listOf("file", "run-1_a", "0".repeat(40), "1".repeat(40), "A".repeat(40))) { taken(InputShape.RUN) }
        check(taken(InputShape.COMMIT) == listOf("1".repeat(40))) { taken(InputShape.COMMIT) }
        // Neither a socket nor a file system of its own is here.
        check(taken(InputShape.SOCKET).isEmpty() && taken(InputShape.SMALL_VOLUME).isEmpty())
    },
    "check-all" to {
        // Whoever has his inputs is asked, and every other one is named with what he misses. Nobody is left out without a word.
        val needs = mapOf<String, Map<String, String?>>("sourceTest" to emptyMap(), "laneTest" to mapOf("testLibraries" to null), "sdkTest" to mapOf("androidSdk" to null, "appRun" to null, "treeRun" to ""),
            "treeTest" to mapOf("treeRun" to ""), "diskTest" to mapOf("paxExportSmall" to "its group full, which needs a disk without room"))
        fun plan(vararg given: String) = CheckAllPlan(needs, given.toSet(), if ("testLibraries" in given) emptySet() else setOf("laneTest"))
        fun same(seen: List<String>, vararg expected: String) = check(seen == expected.asList()) { "found $seen\nand not ${expected.asList()}" }
        val shorter = "SHORTER diskTest: without paxExportSmall it leaves out its group full, which needs a disk without room"
        val lane = "NOT RUN laneTest: missing testLibraries, and what stands behind that is not known yet"
        plan().run {
            check(runs == setOf("diskTest", "sourceTest", "treeTest")) { "$runs" }
            same(left, shorter, lane, "NOT RUN sdkTest: missing androidSdk, appRun")
        }
        same(plan("androidSdk", "paxExportSmall").left, lane, "NOT RUN sdkTest: missing appRun")
        // The end says the same, whether everything went well or the first failure has stopped the others.
        plan("androidSdk", "appRun").run {
            check(runs == needs.keys - "laneTest") { "$runs" }
            same(summary(runs.associateWith { TaskEnd.RAN } + ("sourceTest" to TaskEnd.KEPT)), shorter, lane, "of 5 suites and gates 3 ran, 1 kept their answer for the same inputs, 0 failed, 1 did not run")
            same(summary(mapOf("diskTest" to TaskEnd.FAILED, "sdkTest" to TaskEnd.PASSED_OVER, "sourceTest" to TaskEnd.RAN, "foreignTest" to TaskEnd.RAN)), "FAILED diskTest", "NOT RUN sdkTest: Gradle has passed it over",
                "NOT RUN treeTest: something before it failed. With --continue the others are asked all the same", shorter, lane, "of 5 suites and gates 1 ran, 0 kept their answer for the same inputs, 1 failed, 3 did not run")
        }
        // A suite of several parts leaves out those whose inputs are missing, and says it for each.
        val parts = mapOf("partTest" to mapOf("abiProbes" to "the libraries", "androidSdk" to "every build"))
        same(CheckAllPlan(parts, emptySet(), emptySet()).left, "SHORTER partTest: without abiProbes it leaves out the libraries; without androidSdk it leaves out every build")
        same(CheckAllPlan(parts, setOf("androidSdk"), emptySet()).left, "SHORTER partTest: without abiProbes it leaves out the libraries")
        // Only then a release has everything.
        check(plan("testLibraries", "androidSdk", "appRun", "paxExportSmall").run { left.isEmpty() && runs == needs.keys })
        // A task that cannot be followed although it has its inputs is refused, for Gradle would run it without what stands behind.
        val said = runCatching { CheckAllPlan(needs, setOf("testLibraries"), setOf("laneTest")) }.exceptionOrNull()?.message
        check(said == "BLOCKED: laneTest cannot say what stands behind, and no input is missing there") { "$said" }
        // The reviewed list of the cases knows every suite, and the lanes by the rows of contractChecks. So one that is gone from the book is missed.
        check(CheckAllPlan.listed(listOf("sourceTest\tone", "sourceTest\ttwo", "contractChecks\tlens", "treeTest\t*")) == setOf("sourceTest", "contractChecks", "lensTest", "treeTest"))
    },
)

/** Arguments: an empty directory, then "all" or case names. */
fun main(args: Array<String>) {
    scratch = File(args[0]).canonicalFile
    val asked = args.drop(1)
    val names = if (asked == listOf("all")) cases.keys else asked.toSet()
    require(names.isNotEmpty() && names.all(cases::containsKey)) { "unknown selection" }
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)()
    }
    println("SUITEBOOK ${names.size}/${cases.size}")
    GateReceipt.asked()?.write(cases.keys, names)
}
