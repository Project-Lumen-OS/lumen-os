import java.net.URLEncoder

// The reviewed cases of every suite. A suite gets its own rows and compares them itself at its end, in every run, see GateReceipt.kt. They are an input of it, so a
// changed row of one suite leaves the answers of all others as they are. packaging-tasks is a build of its own beside the list. Without the list no suite would
// compare anything. Apply it after the tasks are registered: it tells compilers from checks by their main class.
val caseList = listOf("ci", "../ci").map { layout.projectDirectory.file("$it/suite-cases.tsv") }.firstOrNull { it.asFile.isFile }
    ?: error("BLOCKED: ci/suite-cases.tsv is missing, and without it no suite notices that it lost a case")
val suiteCases: Map<String, List<String>> = providers.fileContents(caseList).asText.get().removeSuffix("\n").split('\n').map { it.split('\t') }.let { rows ->
    require(rows.first() == listOf("suite", "case") && rows.all { row -> row.size == 2 && row.none(String::isBlank) } && rows.distinct().size == rows.size) { "BLOCKED: ci/suite-cases.tsv has a damaged or a repeated row" }
    rows.drop(1).groupBy({ it[0] }) { it[1] }
}
// ci/local.gradle.kts says who compares his cases. One of them without a row is refused by itself. A row of nobody is what a lost suite leaves.
@Suppress("UNCHECKED_CAST")
val caseOwners = if (extra.has("caseOwners")) extra["caseOwners"] as Set<String> else null
if (caseOwners != null) (suiteCases.keys - caseOwners).let { require(it.isEmpty()) { "BLOCKED: ci/suite-cases.tsv has rows of $it, and no such check is in this build" } }
fun cases(name: String) = (suiteCases[name] ?: emptyList<String>().takeIf { caseOwners != null && name in caseOwners })
    ?.let { (listOf(name) + it).joinToString("\t") { word -> URLEncoder.encode(word, Charsets.UTF_8) } } // whatever the locale of the host makes of an argument
// For tasks that compare inside Gradle or start a JVM of their own, see Receipts in plan-conventions.gradle.kts. A JavaExec hands them to its JVM.
tasks.configureEach { cases(name)?.let { extensions.extraProperties["gatecases"] = it } }
tasks.withType<JavaExec>().configureEach { if (mainClass.orNull != "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler") cases(name)?.let { systemProperty("gatecases", it) } }
