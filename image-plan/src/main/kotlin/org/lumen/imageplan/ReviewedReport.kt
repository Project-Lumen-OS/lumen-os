// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Verdict

// Writes Reviewed.kt as the tables would need it now, for a person who compares it with the one in the sources and copies it. It reads the tables without asking for their review, so nothing here is a plan, and only this program may do that.

private val TABLES = listOf("registry.toml", "app-operations.tsv", "revisions.tsv")
private val REPORTS = listOf("apps", "hardware", "installer-review", "live-rules", "trace").map { "$it.tsv" }

/** What the matrix adds up to, for a person who has changed the registry and knows how many models, stocks and packages came with it. Nobody holds a build to these numbers. */
private fun Planner.counted(): Map<String, Any> {
    val models = registry.profiles.values.toList()
    val layouts = registry.planned().map { AppLayout.resolve(this, it.id) }
    val labelled = layouts.filter { layout -> layout.entries.any { it.attributes.label != null } }
    val beta = models.filter { it.beta == Beta.REVIEW_ONLY }
    val plans = models.map { plan(it.id) }
    val verdicts = models.flatMap { model -> model.versions.map { model to policy.review(model, model.id, it) } }
    fun <T> List<T>.by(word: (T) -> String): Map<String, Int> = groupingBy(word).eachCount().toSortedMap()
    return linkedMapOf(
        "models" to models.size, "their stocks" to verdicts.size, "held models" to models.count { it.boundary == Boundary.HOLD }, "only for Lumen Live" to models.count { it.boundary == Boundary.LIVE_ONLY },
        "layouts" to layouts.size, "of them with EROFS" to layouts.count { it.profile.capabilities.fs == "erofs" }, "with LumenEyeGuard" to layouts.count { "LumenEyeGuard" in it.profile.apps.build },
        "packages of all layouts" to layouts.sumOf { it.entries.size }, "layouts with owner and label" to labelled.size, "their packages" to labelled.sumOf { it.entries.size },
        "models that a beta may have" to beta.size, "their stocks to be installed for good" to verdicts.count { (model, verdict) -> model in beta && verdict == Verdict.LIVE },
        "rows of all recipes" to plans.sumOf { it.events.size }, "rules of revisions.tsv" to policy.rows.size, "layouts of each Projector build" to layouts.by { it.projector().id },
        "models of each vendor interface" to models.by { model -> model.capabilities.component.run { "$hal/$transport" } }, "verdicts" to verdicts.by { (_, verdict) -> verdict.name })
}

/** What the tables of [module] give, as the files that a person copies, in the empty directory [out]. */
private fun reviewedNow(module: Path, out: Path) {
    val work = Files.createDirectory(out.resolve("reports"))
    val text = { name: String -> Files.readString(module.resolve(name)) }
    val planner = Planner.parse(text("registry.toml"), text("revisions.tsv"), text("app-operations.tsv"))
    planner.render(work)
    val digests = TABLES.map { it to digest(text(it)) } + REPORTS.map { it to digest(Files.readString(work.resolve(it))) }
    val changed = digests.filter { (name, now) -> Reviewed.digests[name] != now }
    for ((name, now) in changed) println("REVIEW $name was ${Reviewed.digests[name]}, now $now")
    for ((what, count) in planner.counted()) println("REVIEW COUNT $what: $count")
    println("REVIEWED changed=${changed.size}")
    val edits = digests.map { (name, now) -> { line: String -> if (line.trimStart().startsWith("\"$name\" to ")) line.replace(Regex("\"[0-9a-f]{64}\""), "\"$now\"") else null } }
    val source = Files.readAllLines(module.resolve("src/main/kotlin/org/lumen/imageplan/Reviewed.kt"))
    for (edit in edits) check(source.count { edit(it) != null } == 1) { "Reviewed.kt has lost a row" }
    Files.writeString(out.resolve("Reviewed.kt"), source.joinToString("\n", postfix = "\n") { line -> edits.firstNotNullOfOrNull { it(line) } ?: line })
}

/** Arguments: the module, an empty directory. */
fun main(args: Array<String>) {
    val (module, out) = args.map { Path.of(it) }
    reviewedNow(module, out)
}
