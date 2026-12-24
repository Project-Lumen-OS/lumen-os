// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal enum class Action { need, listed, place, install, same, include }
internal data class Rule(
    val source: String, val line: Int, val column: Int, val guard: String,
    val action: Action, val item: String, val input: String, val output: String
)

/** Which guards hold for a model with these [apps]. */
private fun guards(p: Profile, apps: List<String>): (String) -> Boolean {
    // Flags describe only package membership. They cannot request an update, install or release.
    val flags = mapOf("image" to false, "unsigned" to false, "lumen" to true,
        "xgimi" to (p.hardware.vendor == "xgimi"), "ota" to ("LumenUpdater" in apps),
        "install" to ("LumenDsuInstall" in apps), "info" to ("LumenInfo" in apps))
    return { guard ->
        val terms = if (guard == "*") emptyList() else guard.split(',')
        require(terms.distinctBy { it.removePrefix("!") }.size == terms.size) { "conflicting condition" }
        terms.map { term ->
            val value = requireNotNull(flags[term.removePrefix("!")]) { "unknown condition" }
            value != term.startsWith('!')
        }.all { it }
    }
}

data class Event(val enabled: Boolean, val action: String, val item: String, val input: String,
                 val output: String, val guard: String, val origin: String)
data class Plan(val declaration: Declaration, val finding: Finding, val events: List<Event>, val store: StoreState,
                val variant: ImageVariant = ImageVariant.PUBLIC)

/** A pure review of app inputs and destination fields; no file mutations or executable steps. */
class Planner internal constructor(val registry: Registry, val policy: LivePolicy, internal val rules: List<Rule>) {
    private val recipes = rules.groupBy(Rule::source)
    init {
        require(recipes.isNotEmpty()) { "missing operations" }
        fault(rules)?.let { (_, what) -> throw IllegalArgumentException(what) }
        val all = registry.profiles.values
        require(all.filter { it.routes.revision !in setOf("refused", "unmapped") }
            .flatMap { p -> p.members.map { p.routes.revision to it } }.toSet() ==
            policy.rows.map { it.profile to it.member }.toSet()) { "profile and revision mismatch" }
    }

    fun plan(model: String, stock: String, store: StoreState = StoreState(null, null, emptySet()),
             componentVersions: Map<Component, Int> = emptyMap(), variant: ImageVariant = ImageVariant.PUBLIC): Plan {
        val row = registry.plan(model, stock)
        val p = row.profile
        val c = p.capabilities
        val version = componentVersions.getOrDefault(c.component, 1)
        require(version > 0) { "invalid component revision" }
        val finding = policy.review(p, model, stock)
        store.checkBoundary()
        require(variant == ImageVariant.PUBLIC || p.apps.test.isNotEmpty()) { "no test image" }
        val apps = p.apps.placed(variant)
        require("LumenStore" in apps) { "missing Store client" }
        val events = mutableListOf<Event>()
        fun add(action: String, name: String, input: String, output: String) {
            events += Event(true, action, name, input, output, "*", "contract")
        }
        add("select", model, stock, p.recipe)
        add("target", c.abi.system, p.hardware.platform, c.abi.primary)
        add("component", c.component.hal, c.component.transport, version.toString())
        val profile = p.routes.revision.takeUnless { it == "refused" || it == "unmapped" } ?: "-"
        add("review", profile, finding.verdict.name, row.boundary.name)
        add("store", "LumenStore", "external", "preserve")
        if (row.boundary == Boundary.HOLD) {
            add("hold", model, requireNotNull(p.routes.image), "reference-required")
        } else {
            apps.forEach { add("require", it, "build.apps", "$it.apk") }
            expand(p, apps, events)
            add("inventory", c.fs, apps.size.toString(), "review")
        }
        return Plan(row, finding, events.toList(), store, variant)
    }

    /** A component revision is a change to shared logic, not a cross-ABI library or a grant.
     * Only valid for a change of this one input within the same registry snapshot. */
    fun replanComponent(plans: List<Plan>, component: Component, revision: Int): List<Plan> {
        require(revision > 0) { "invalid component revision" }
        require(plans.map { it.declaration } == registry.matrix()) { "incomplete or foreign matrix" }
        require(plans.any { it.declaration.profile.capabilities.component == component }) { "unknown component" }
        return plans.map { prior ->
            val row = prior.declaration
            if (row.profile.capabilities.component != component) prior
            else plan(row.profile.id, row.stock, prior.store, mapOf(component to revision), prior.variant)
        }
    }

    private fun expand(p: Profile, apps: List<String>, events: MutableList<Event>) {
        val enabled = guards(p, apps)
        val placements = mutableSetOf<String>()
        fun visit(name: String, active: Boolean, stack: Set<String>) {
            require(name !in stack) { "include cycle" }
            val group = requireNotNull(recipes[name]) { "missing recipe" }
            for (rule in group) {
                val on = enabled(rule.guard) && active
                val source = "${rule.source}:${rule.line}:${rule.column}"
                events += Event(on, rule.action.name, rule.item, rule.input, rule.output, rule.guard, source)
                if (rule.action == Action.include) {
                    visit(rule.item, on, stack + name)
                } else if (on) {
                    require(rule.item in apps) { "undeclared input" }
                    when (rule.action) {
                        Action.place, Action.install -> require(placements.add(rule.item)) { "duplicate placement" }
                        Action.same -> require(rule.item in placements) { "check before placement" }
                        else -> Unit
                    }
                }
            }
        }
        visit(p.recipe, true, emptySet())
        require(placements == apps.toSet()) { "incomplete placements" }
    }

    companion object {
        fun load(input: Path): Planner {
            val registry = Registry.load(input)
            val policy = LivePolicy.load(input.resolveSibling(LivePolicy.TABLE))
            return Planner(registry, policy, operations(input.resolveSibling(TABLE)))
        }

        /** The same without asking for their review, for the suites that are about packaging and take the teaching tables. No build asks for it. */
        internal fun unreviewed(input: Path): Planner {
            fun text(table: String) = Files.readString(input.resolveSibling(table))
            return parse(Files.readString(input), text(LivePolicy.TABLE), text(TABLE))
        }

        /** Tables that nobody has reviewed yet, for the report about them. */
        internal fun parse(registry: String, revisions: String, operations: String) = Planner(Registry.parse(registry), LivePolicy.parse(revisions), rules(operations))

        internal const val TABLE = "app-operations.tsv"
        private val sha256 = Regex("[a-f0-9]{64}")

        internal fun operations(input: Path): List<Rule> = rules(reviewed(input, "operations", Reviewed.digests.getValue(TABLE)))

        internal fun rules(text: String): List<Rule> {
            val rules = text.trimEnd().lines().withIndex().drop(1).map { (index, line) ->
                atRow(TABLE, index + 1) {
                    val v = line.split('\t')
                    require(v.size == 8) { "8 cells are needed" }
                    fun number(cell: String) = requireNotNull(cell.toIntOrNull()) { "unknown number $cell" }
                    Rule(v[0], number(v[1]), number(v[2]), v[3], requireNotNull(Action.entries.singleOrNull { it.name == v[4] }) { "unknown operation ${v[4]}" }, v[5], v[6], v[7])
                }
            }
            fault(rules)?.let { (index, what) -> throw RowRefused(TABLE, index + 2, what) }
            return rules
        }

        /** The recipes whose rows a model takes: its own one and every one that is included for it. */
        internal fun recipes(p: Profile, rules: List<Rule>): Set<String> {
            val enabled = guards(p, p.apps.placed(ImageVariant.PUBLIC))
            return generateSequence(setOf(p.recipe)) { names ->
                (names + rules.filter { it.source in names && it.action == Action.include && enabled(it.guard) }.map { it.item }).takeIf { it != names }
            }.last()
        }

        /** The index of the first row that is wrong in its recipe, and why. */
        private fun fault(rules: List<Rule>): Pair<Int, String>? {
            fun Rule.above(other: Rule) = line < other.line || line == other.line && column < other.column
            val recipes = rules.withIndex().groupBy { it.value.source }
            for (group in recipes.values) {
                val late = (1 until group.size).firstOrNull { !group[it - 1].value.above(group[it].value) }
                if (late != null) {
                    // Of two rows in the wrong order the lower one is at fault if the next one fits without it.
                    val lower = late + 1 == group.size || group[late - 1].value.above(group[late + 1].value)
                    return group[if (lower) late else late - 1].index to "unordered operations"
                }
                for ((index, r) in group) try {
                    if (r.action == Action.include) {
                        require(r.item in recipes && r.input == "-" && r.output == "-") { "invalid include" }
                    } else {
                        require(sha256.matches(r.input) && if (r.action == Action.need) r.output == "-" else sha256.matches(r.output)) { "missing operation fields" }
                    }
                } catch (refused: IllegalArgumentException) { return index to "${refused.message}" }
            }
            return null
        }
    }
}

internal fun Planner.render(dir: Path) {
    val plans = registry.matrix().map { plan(it.profile.id, it.stock) }
    Files.createDirectories(dir)
    require(Files.isDirectory(dir, NOFOLLOW_LINKS)) { "invalid destination" }
    fun write(name: String, header: String, rows: List<List<String>>) {
        val file = dir.resolve("$name.tsv")
        require(!Files.isSymbolicLink(file)) { "linked output" }
        Files.writeString(file, rows.joinToString("\n", header.replace(' ', '\t') + "\n", "\n") { it.joinToString("\t") })
    }
    fun view(name: String, columns: String, values: (Plan, Profile) -> List<String>) {
        write(name, "model stock $columns", plans.map { plan ->
            val row = plan.declaration
            listOf(row.profile.id, row.stock) + values(plan, row.profile)
        })
    }
    view("hardware", "brand vendor platform line family abi primaryAppAbi fs hal transport slots") { _, p ->
        val h = p.hardware
        val c = p.capabilities
        listOf(h.brand, h.vendor, h.platform, h.line.orEmpty(), h.family.orEmpty(), c.abi.system, c.abi.primary,
            c.fs, c.component.hal, c.component.transport, c.slots)
    }
    view("installer-review", "declaredFlow declaredEngine reviewBoundary profile revision sourceLine beta authorization") { plan, p ->
        val routes = p.routes
        listOf(routes.flow, routes.engine, plan.declaration.boundary.name, plan.events.single { it.action == "review" }.item,
            plan.finding.verdict.name, plan.finding.sourceLine.toString(), p.beta.name, "NOT_GRANTED")
    }
    view("apps", "buildApps deviceApps") { _, p -> listOf(p.apps.build.joinToString(" "), p.apps.device.joinToString(" ")) }
    write("trace", "model stock number state action item input output guard origin", plans.flatMap { plan ->
        plan.events.mapIndexed { i, e ->
            listOf(plan.declaration.profile.id, plan.declaration.stock, (i + 1).toString(), if (e.enabled) "ON" else "OFF",
                e.action, e.item, e.input, e.output, e.guard, e.origin)
        }
    })
    write("live-rules", "profile member version verdict line switch", policy.rows.map { r ->
        listOf(r.profile, r.member, r.version, policy.evaluate(r).verdict.name, r.source.toString(), r.switch.toString())
    })
    println("PLANS models=${registry.profiles.size} pairs=${plans.size} events=${plans.sumOf { it.events.size }} authorization=NOT_GRANTED")
}
