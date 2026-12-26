// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.imageanswers.RecordVersion
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Decision
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.models.Verdict
import org.lumen.models.VersionCode

internal fun Planner.liveChecks() {
    val models = registry.profiles.values
    for (p in models) policy.refused(p).keys.let { check(it.isEmpty()) { "revisions.tsv opens nothing for ${p.id} on ${it.joinToString(" ")}" } }
    check(models.flatMap { p -> p.versions.map { policy.review(p, p.id, it) } }.toSet() == Verdict.entries.toSet() - Verdict.REFUSE)
    // The versions of a stock are those of its own model, and a similar one is none of them.
    for ((model, foreign) in listOf("g0082" to "v1.2.11", "g0171" to "v6.15.58", "g0168" to "v1.2.11", "g0082" to "v6.15.59")) check(policy.review(registry.model(model), model, foreign) == Verdict.REFUSE) { "$model $foreign" }
    val owners = registry.profiles.values.flatMap { p -> p.members.map { it to p } }.toMap()
    val reordered = LivePolicy(policy.rows.reversed())
    for (r in policy.rows) {
        val p = owners.getValue(r.member)
        for (one in listOf(policy, reordered)) check(one.review(p, r.member, r.version) == r.verdict && one.review(p, r.member, "v${r.version}") == r.verdict)
        // A stock that nobody has decided about is refused.
        for (other in listOf("", "v", "v1.2", "vv6.17.12", "v0.0.0", "V0.0.0", "ANY")) check(policy.review(p, r.member, other) == Verdict.REFUSE)
        check(policy.review(p, "unknown", r.version) == Verdict.REFUSE)
    }
    val hb = owners.getValue("g0130")
    for (member in listOf("g0118", "g0148")) {
        check(owners.getValue(member) == hb)
        for (stock in listOf("v6.17.12", "v6.17.18")) check(policy.review(hb, member, stock) == Verdict.LIVE)
        check(policy.review(hb, member, "v6.16.24") == Verdict.REFUSE)
        check(policy.review(owners.getValue("g0082"), member, "v6.17.12") == Verdict.REFUSE)
    }
    check(policy.review(hb, hb.id, "v6.16.24") == Verdict.LIVE)
    // Stocks that are open and stocks that were only tried.
    for ((model, stock, verdict) in listOf(Triple("g0082", "v6.15.58", Verdict.LIVE), Triple("g0082", "v6.15.19", Verdict.DRY), Triple("g0171", "v1.2.11", Verdict.LIVE),
        Triple("g0171", "v1.1.78", Verdict.DRY), Triple("g0171", "v1.1.66", Verdict.DRY))) check(policy.review(owners.getValue(model), model, stock) == verdict) { "$model $stock" }
    for (m in listOf("g0104", "g0109", "g0110", "g0058")) {
        val p = owners.getValue(m)
        check(p.versions.all { policy.review(p, m, it) == Verdict.EXPLICIT_REFUSAL })
    }
    for (m in listOf("g0147", "g0153", "kd11cn")) {
        val p = owners.getValue(m)
        check(p.versions.all { policy.review(p, m, it) == Verdict.NO_PROFILE })
    }
    rejects("conflicting revision") { LivePolicy(policy.rows + policy.rows.first().copy(verdict = Verdict.REFUSE)) }
    rejects("no rules") { LivePolicy(emptyList()) }
    // The same from the table, with the line of the row that is wrong. A note and the header are the first ones.
    val table = policy.rows.map { listOf(it.profile, it.member, it.version, it.verdict.name) }
    fun parsed(all: List<List<String>>) = LivePolicy.parse((listOf(listOf("# a note"), listOf("header")) + all).joinToString("") { it.joinToString("\t", postfix = "\n") })
    check(parsed(table).rows == policy.rows)
    fun refused(line: Int, reason: String, all: List<List<String>>) = rejects("revisions.tsv line $line: $reason") { parsed(all) }
    fun cell(line: Int, column: Int, value: String) = table.mapIndexed { index, row -> if (index + 3 == line) row.mapIndexed { at, cell -> if (at == column) value else cell } else row }
    refused(4, "4 cells are needed", table.mapIndexed { index, row -> if (index == 1) row.drop(1) else row })
    for (word in listOf("LIV", "EXPLICIT_REFUSAL", "NO_PROFILE")) refused(4, "unknown verdict $word", cell(4, 3, word))
    for (version in listOf("ANY", "v1.6.52", "1.6", "")) refused(5, "$version is no version", cell(5, 2, version))
    refused(table.size + 3, "conflicting revision", table + listOf(table[0].dropLast(1) + "REFUSE"))
}

internal fun Planner.architectureChecks() {
    val profiles = registry.profiles
    check(profiles.getValue("g0058").capabilities.abi == Target.ARM32)
    check(profiles.getValue("kd11cn").capabilities.abi == Target.ARM64)
    check(profiles.getValue("g0171").capabilities.abi == Target.ARM32)
    check(profiles.getValue("g0082").capabilities.abi == Target.ARM64)
    check(profiles.values.groupBy { it.hardware.platform }.values.any { group -> group.map { it.capabilities.abi }.distinct().size == 2 })
    for (p in profiles.values) {
        val cpu = p.capabilities.abi
        val other = Target.entries.single { it != cpu }.primary
        check(cpu.appAbis == setOf(cpu.primary))
        cpu.requireLibrary(cpu.primary)
        cpu.requireApplication(null)
        cpu.requireApplication(setOf(other, cpu.primary))
        rejects("incompatible native app") { cpu.requireApplication(emptySet()) }
        rejects("incompatible native app") { cpu.requireApplication(setOf(other)) }
        rejects("incompatible system library") { cpu.requireLibrary(other) }
    }
}

internal fun Planner.componentChecks() {
    val profiles = registry.profiles
    val common = profiles.getValue("g0171").capabilities.component
    val dangbei = profiles.getValue("g0153")
    check(dangbei.hardware.brand == "dangbei" && dangbei.hardware.vendor == "xgimi")
    check(dangbei.parts.projector == ProjectorCase.MT_S9)
    check(common == dangbei.capabilities.component && profiles.getValue("kd11cn").capabilities.component != common)
    val prior = registry.profiles.keys.map { plan(it, StoreState(3, 1, setOf("prior"))) }
    val next = replanComponent(prior, common, 2)
    val changed = prior.zip(next).filter { (old, new) ->
        check(old.profile == new.profile && old.store == new.store)
        check(old.events.filterNot { it.action == "component" } == new.events.filterNot { it.action == "component" })
        val dependent = old.profile.capabilities.component == common
        if (dependent) check(new.events.single { it.action == "component" }.output == "2")
        else check(old === new)
        old != new
    }
    check(changed.map { it.first.profile } == registry.profiles.values.filter { it.capabilities.component == common })
    check(changed.map { it.first.profile.capabilities.abi }.toSet() == Target.entries.toSet())
    rejects("invalid component revision") { replanComponent(prior, common, 0) }
    rejects("incomplete or foreign matrix") { replanComponent(prior.drop(1), common, 2) }
    rejects("unknown component") { replanComponent(prior, Component("unknown", "unknown"), 2) }
    val affected = changed.map { it.first.profile.id }.toSet()
    check(affected.containsAll(setOf("g0100", "g0104", "g0109", "g0110", "g0111", "g0114", "g0115", "g0124", "g0125",
        "g0153", "g0155", "g0168", "g0169", "g0170", "g0171", "h0061", "h0062", "h0063")))
}

internal fun Registry.betaChecks(teaching: Registry) {
    versionCodeChecks()
    refusedBetas("g0058" to Beta.OUTSIDE_WAVE)
    // No real model is never published or on hold today, and the teaching tables have one of each.
    teaching.refusedBetas("other000" to Beta.DENY_BETA, "ext4000" to Beta.OUTSIDE_WAVE, "held000" to Beta.HOLD)
    check(betaCandidates(Request.GROUP, "xgimi").containsAll(setOf("g0082", "g0171")))
    rejects("unknown beta selector") { betaCandidates(Request.RETRY, "g0092") }
}

/** No way of asking gives a beta to one of these models, and each of them is refused with its own reason. */
private fun Registry.refusedBetas(vararg refused: Pair<String, Beta>) {
    val existing = refused.associate { (id, _) -> id to "previous" }.toMutableMap()
    val snapshot = existing.toMap()
    for ((id, reason) in refused) {
        for (request in Request.entries) {
            val selector = when (request) {
                Request.ALL -> ""
                Request.GROUP -> profiles.getValue(id).hardware.brand
                else -> id
            }
            check(betaReview(request, selector)[id] == reason)
            val candidates = betaCandidates(request, selector)
            check(id !in candidates)
            if (request != Request.ALL && request != Request.GROUP) check(candidates.isEmpty())
            for (candidate in candidates) if (candidate in existing) existing[candidate] = "unexpected"
            check(existing == snapshot)
        }
    }
    // Nobody is in it by accident and nobody is left out without a decision.
    check(betaCandidates(Request.ALL, "") == profiles.filterValues { it.decision == Decision.OPEN || it.decision == Decision.LIVE_ONLY }.keys)
    for (brand in profiles.values.map { it.hardware.brand }.distinct())
        check(betaCandidates(Request.GROUP, brand) == betaCandidates(Request.ALL, "").filter { profiles.getValue(it).hardware.brand == brand }.toSet())
}

internal fun Planner.storeChecks() {
    val prior = StoreState(4, 7, setOf("prior", "premium"))
    for (row in registry.profiles.values) {
        val result = plan(row.id, prior)
        check(result.store == prior)
        check(result.events.single { it.action == "store" } ==
            Event(true, "store", "LumenStore", "external", "preserve", "*", "contract"))
        val store = result.events.filter { it.enabled && it.item == "LumenStore" }
        val count = if (row.boundary == Boundary.HOLD) 0 else 1
        check(store.count { it.action == "require" } == count)
        check(store.count { it.action == "install" || it.action == "place" } == count)
    }

    var runs = 0
    for (p in registry.profiles.values) {
        val original = plan(p.id)
        for (format in listOf(null, 1, 2, 3, 4)) for (installed in listOf(null, 1, 2)) {
            for (rights in listOf(emptySet(), setOf("prior"))) {
                val state = StoreState(format, installed, rights)
                val after = plan(p.id, state)
                check(after.events == original.events && after.store == state)
                val own = setOf(p.id)
                val primary = setOf(p.capabilities.abi.primary)
                val other = setOf(Target.entries.single { it != p.capabilities.abi }.primary)
                if (format == null) check(after.store.reviewEntry(p, own, null) == StoreMatch.ABSENT)
                else {
                    check(after.store.reviewEntry(p, own, null) == StoreMatch.ABI_UNSPECIFIED)
                    check(after.store.reviewEntry(p, setOf("other"), null) == StoreMatch.OTHER_MODEL)
                    rejects("invalid Store models") { state.reviewEntry(p, own + "*", null) }
                    if (format == 4) {
                        check(state.reviewEntry(p, own, primary) == StoreMatch.MATCH)
                        check(state.reviewEntry(p, setOf("*"), primary + other) == StoreMatch.MATCH)
                        check(state.reviewEntry(p, own, other) == StoreMatch.OTHER_ABI)
                        check(state.reviewEntry(p, setOf("other"), primary) == StoreMatch.OTHER_MODEL)
                        rejects("invalid Store ABI field") { state.reviewEntry(p, own, emptySet()) }
                    } else rejects("invalid Store ABI field") { state.reviewEntry(p, own, primary) }
                }
                check(after.store.installed == installed && after.store.rights == rights)
                runs++
            }
        }
        rejects("unknown Store format") { plan(p.id, StoreState(5, 1, emptySet())) }
    }
    check(runs == registry.profiles.size * 30)
}

internal fun Planner.operationChecks() {
    val plans = registry.profiles.keys.map { plan(it) }
    val events = plans.flatMap { it.events }
    val packages = registry.planned().sumOf { it.apps.placed(ImageVariant.PUBLIC).size }
    check(events.count { it.action == "require" } == packages)
    check(events.count { it.enabled && it.action in setOf("place", "install") } == packages)
    check(events.filterNot { it.enabled }.none { it.action == "require" })
    // The rows for a system without the parts of the other vendor belong to the vendor and not to one model.
    fun Plan.jmgo() = this.events.count { it.enabled && it.origin.startsWith("jmgo:") }
    check(plans.single { it.profile.id == "kd11cn" }.jmgo() == 4)
    check(plans.all { (it.jmgo() > 0) == (it.profile.hardware.vendor == "jmgo") })
    val first = rules.first { it.source == "play6" && it.action == Action.install }
    val p = registry.profiles.getValue("g0058")
    fun altered(change: (Rule) -> Rule) = Planner(registry, policy, rules.map { if (it == first) change(it) else it })
        .plan(p.id)
    rejects("incomplete placements") { altered { it.copy(guard = "image") } }
    rejects("unknown condition") { altered { it.copy(guard = "image,unknown") } }
    rejects("conflicting condition") { altered { it.copy(guard = "image,!image") } }
    rejects("undeclared input") { altered { it.copy(item = "Unknown") } }
    rejects("missing operation fields") { altered { it.copy(input = "-") } }
    rejects("include cycle") { altered { it.copy(action = Action.include, item = "play6", input = "-", output = "-") } }
    rejects("unordered operations") { Planner(registry, policy, rules.reversed()) }
    // The same from the table, with the line of the row that is wrong. The header is the first one.
    val table = rules.map { listOf(it.source, "${it.line}", "${it.column}", it.guard, it.action.name, it.item, it.input, it.output) }
    fun parsed(all: List<List<String>>) = Planner.rules((listOf(listOf("header")) + all).joinToString("") { it.joinToString("\t", postfix = "\n") })
    check(parsed(table) == rules)
    fun refused(line: Int, reason: String, all: List<List<String>>) = rejects("app-operations.tsv line $line: $reason") { parsed(all) }
    fun cell(line: Int, column: Int, value: String) = table.mapIndexed { index, row -> if (index + 2 == line) row.mapIndexed { at, cell -> if (at == column) value else cell } else row }
    val own = rules.indexOfFirst { it.source == first.source } + 3 // the second row of its recipe
    refused(own, "8 cells are needed", table.mapIndexed { index, row -> if (index + 2 == own) row.dropLast(1) else row })
    refused(own, "unknown number x", cell(own, 1, "x"))
    refused(own, "unknown operation plase", cell(own, 4, "plase"))
    refused(own, "missing operation fields", cell(own, 6, "-"))
    refused(rules.indexOfFirst { it.action == Action.include } + 2, "invalid include", cell(rules.indexOfFirst { it.action == Action.include } + 2, 5, "nobody"))
    // The row that is out of its order is named, and not the one below it.
    refused(own, "unordered operations", cell(own, 1, "9999"))
    refused(own, "unordered operations", cell(own, 1, "0"))
    refused(table.size + 2, "unordered operations", table + listOf(table[own - 2]))
}

/**
 * The tables beside [input] with a sister of every model: its table under another name, rows of its own in revisions.tsv and no history. What a
 * case says about a model by its name has to hold beside all of them, so a case that would want an edit for a new model fails here first.
 */
internal fun sisters(input: Path): Planner {
    val registry = Files.readString(input)
    val tables = registry.trimEnd('\n').split("\n\n").filter { it.startsWith("[model_") }.joinToString("") { table ->
        table.lines().filterNot { it == "versionCode = '${VersionCode.ORDERED_LATE}'" }.joinToString("\n", "\n", "\n") { line ->
            val (key, value) = line.substringBefore(" = ") to line.substringAfter(" = ").trim('\'')
            when {
                line.startsWith('[') -> line.replace("]", "s]")
                key == "members" -> "members = '${value.split(' ').joinToString(" ") { "${it}s" }}'"
                key == "revision" && value !in setOf("refused", "unmapped") -> "revision = '${value}s'"
                else -> line
            }
        }
    }
    val revisions = Files.readString(input.resolveSibling("revisions.tsv"))
    val rules = LivePolicy.parse(revisions).rows.joinToString("") { "${it.profile}s\t${it.member}s\t${it.version}\t${it.verdict}\n" }
    return Planner.parse(registry + tables, revisions + rules, Files.readString(input.resolveSibling("app-operations.tsv")))
}

/** This registry with [old] changed in its [table]. A model that says the same in a table of its own changes nothing here. */
internal fun String.planted(table: String, old: String, new: String): String {
    val from = indexOf("[$table]\n").also { check(it >= 0) { "no table $table for a planted fault" } }
    val end = indexOf("\n[", from).let { if (it < 0) length else it + 1 }
    val own = substring(from, end)
    check(own.split(old).size == 2) { "a planted fault does not apply once in $table: $old" }
    return replaceRange(from, end, own.replace(old, new))
}

/** The rows of one [table]. */
private fun String.table(table: String): List<String> = substringAfter("[$table]\n").substringBefore("\n[").lines()

/** What code used to ask by the name of a model is a word of the registry. Each word that is wrong or gone is refused when it is read. */
internal fun registryFactChecks(text: String, teaching: String) {
    fun refused(reason: String, table: String, old: String, new: String, by: String = text) = rejects(reason) { Registry.parse(by.planted(table, old, new)) }
    // One word is the decision, and it is always there. A held model has more marks, so the word alone does not lift a hold.
    for ((model, by) in listOf("g0153" to text, "g0058" to text, "held000" to teaching, "other000" to teaching)) by.lines().first { it in Decision.entries.map { one -> "decision = '$one'" } && it in by.table("model_$model") }.let { own ->
        refused("missing field", "model_$model", "$own\n", "", by)
    }
    refused("unknown decision", "model_g0153", "decision = 'LIVE_ONLY'", "decision = 'LIVE'")
    refused("unknown image policy", "model_held000", "decision = 'HOLD'", "decision = 'OPEN'", teaching)
    refused("hold contract", "model_g0171", "decision = 'LIVE_ONLY'", "decision = 'HOLD'", teaching)
    // A build of the Projector that nobody has, one for another vendor interface, or none.
    refused("unknown Projector build", "model_g0063", "projector = 'rs20-312'", "projector = 'rs20-399'")
    refused("Projector build for another vendor interface", "model_kd11cn", "projector = 'kd11cn'", "projector = 'mt9681-x50'")
    refused("no Projector build named, or one without its app", "model_g0082", "projector = 'g0082'\n", "")
    // Whether the rule is the one of the texts of the recipe is asked by the contract of the layer.
    refused("unknown version rule", "model_g0058", "versionCode = 'UNMARKED'", "versionCode = 'NONE'")
    // A model of a brand that is new here needs its table and nothing else.
    val other = """
        [model_ab7x2]
        brand = 'other'
        vendor = 'other'
        platform = 'soc1'
        abi = 'arm64'
        fs = 'erofs'
        hal = 'hidl-gmpf'
        transport = 'hidl'
        slots = 'ab-virtual'
        flow = 'live'
        engine = 'none'
        buildApps = 'LumenProjector LumenHome LumenStore'
        stock = '4.0.1.17'
        members = 'ab7x2 ab7x3'
        recipe = 'rs20'
        revision = 'unmapped'
        decision = 'OPEN'
        projector = 'rs20-312'
    """.trimIndent() + "\n"
    val more = Registry.parse(text + "\n" + other)
    check(more.planned().size == Registry.parse(text).planned().size + 1 && more.model("ab7x2").boundary == Boundary.DECLARATION_ONLY)
    check(more.betaCandidates(Request.GROUP, "other") == setOf("ab7x2"))
    for (wrong in listOf("AB7x2", "other", "ab", "7ab2", "ab7-x2", "ab7")) rejects("invalid table") { Registry.parse(text + "\n" + other.replace("[model_ab7x2]", "[model_$wrong]")) }
    for (wrong in listOf("4.0.17", "v4.0.1.17", "4.0.1", "latest")) rejects("invalid stock") { Registry.parse(text + "\n" + other.replace("4.0.1.17", wrong)) }
    rejects("excluded model") { Registry.parse(text + "\n" + other.replace("[model_ab7x2]", "[model_g0092]")) }
}

/** This registry without a candidate, and then with [entries] as those of [model]. What the reviewed one allows today is no part of a case. */
internal fun String.allowing(model: String? = null, vararg entries: String): String = lines().filterNot { it.startsWith("candidates = ") }.joinToString("\n")
    .let { text -> if (model == null) text else text.planted("model_$model", "[model_$model]\n", "[model_$model]\ncandidates = [${entries.joinToString { "'$it'" }}]\n") }

/** The version of a release needs an entry of the registry with the version and the decision. */
internal fun candidateChecks(text: String, teaching: String) {
    // No entry for a model that can have no beta, and those of today by their names. One that is only for Lumen Live has its betas too.
    for ((tables, shut, open) in listOf(Triple(text, listOf("g0058"), listOf("g0153", "g0171", "kd11cn")), Triple(teaching, listOf("other000", "held000", "ext4000"), listOf("g0171")))) {
        val none = Registry.parse(tables.allowing())
        check(none.profiles.values.all { it.candidates.isEmpty() })
        val closed = none.profiles.values.filter { it.decision != Decision.OPEN && it.decision != Decision.LIVE_ONLY }
        check(closed.map { it.id }.run { containsAll(shut) && open.none(::contains) })
        for (one in none.profiles.values) tables.allowing(one.id, "1.0.12 10-NEUTRAL").let { entry ->
            if (one in closed) rejects("a candidate of a model with the decision ${one.decision}") { Registry.parse(entry) }
            // Nothing but that word closes a model. Its way of delivery does not: G0147 has only Live, and the plan of a release asks for its open rule.
            else check(Registry.parse(entry).profiles.getValue(one.id).candidates == listOf(Candidate("1.0.12", "10-NEUTRAL"))) { one.id }
        }
    }

    val exact = "1.0.12-beta1 10-NEUTRAL"
    val one = Registry.parse(text.allowing("g0111", exact, "1.0.12 the words of a decision"))
    check(one.profiles.getValue("g0111").candidates.size == 2 && one.profiles.values.all { it.id == "g0111" || it.candidates.isEmpty() })

    fun refused(reason: String, vararg entries: String, model: String = "g0111") = rejects(reason) { Registry.parse(text.allowing(model, *entries)) }
    refused("two candidates for one version", exact, exact.replace("10-NEUTRAL", "10-OTHER"))
    for (short in listOf("1.0.12", "1.0.12 ", "1.0.12 -", "1.0.12  10-NEUTRAL")) refused("a candidate without its decision", short)
    for (version in listOf("0.0.0", "0.0.0-beta1", "1.0", "01.0.12", "v1.0.12", "1.0.12-beta", "1.0.12-r2")) refused("$version is no version of a release", "$version 10-NEUTRAL")
    for (version in listOf("1.0.12-beta50", "1.0.12-rc49")) refused("$version has no code: a beta goes to 49 and a candidate to 48", "$version 10-NEUTRAL")
    refused("g0082 had the code 10012 for 1.0.10, and an image that is made now has 1001099", "1.0.10 10-NEUTRAL", model = "g0082")
    refused("invalid list")
    val sound = text.allowing("g0111", exact)
    rejects("invalid value type") { Registry.parse(sound.replace("['$exact']", "'$exact'")) }
    rejects("unknown or duplicate field") { Registry.parse(sound.replace("candidates = ['$exact']\n", "candidates = ['$exact']\ncandidates = ['$exact']\n")) }
    rejects("invalid table") { Registry.parse(text.allowing().planted("excluded", "[excluded]\n", "[excluded]\ncandidates = ['$exact']\n")) }
}

/**
 * The numbers stand here as they were published or refused, not worked out again. The layer has its own calculation of the ones that it writes
 * into an image, and the case version of layerEditsTest holds it to the same numbers.
 */
private fun Registry.versionCodeChecks() {
    // The only model whose first releases had other numbers. Whatever comes later begins with the rule of its recipe.
    check(profiles.filterValues { it.parts.versionCode == VersionCode.ORDERED_LATE }.keys == setOf("g0082"))
    check(profiles.values.all { (it.parts.versionCode == VersionCode.UNMARKED) == (it.recipe == "play6") })
    fun version(name: String) = checkNotNull(ReleaseVersion.read(name)) { name }
    check(VersionCode.ORDERED.inside(version("999.99.99")) == 999999999)
    for ((name, code) in mapOf("0.0.0" to 0, "1.0.10" to 10010, "1.0.10-beta5" to 10010, "1.0.10-beta50" to 10010))
        check(VersionCode.UNMARKED.inside(version(name)) == code) { name }
    val early = mapOf("1.0.7" to 10008, "1.0.9" to 10011, "1.0.10" to 10012, "1.0.10-beta1" to 10012, "1.0.11-beta1" to 10013, "1.0.11-beta2" to null, "1.0.11" to null, "2.0.0" to null)
    for ((name, code) in early) check(VersionCode.entries.map { it.before(version(name)) } == listOf(null, code, null)) { name }
    // An image that is made now under such a name would have another number than the release that has it.
    fun said(model: String, name: String) = RecordVersion.uncounted(name, model, profiles.getValue(model).parts.versionCode)
    check(said("g0082", "1.0.10") == "g0082 had the code 10012 for 1.0.10, and an image that is made now has 1001099" && said("g0082", "1.0.11-beta1") != null)
    check(listOf("g0082" to "1.0.11-beta2", "g0111" to "1.0.10", "g0058" to "1.0.10-beta50").all { (model, name) -> said(model, name) == null } && "has no code" in said("g0111", "1.0.10-beta50").orEmpty())
    // A trial takes no number of a release away, so registry.toml can allow none.
    check("no version of a release" in said("g0082", "1.1.0-beta21-trial1").orEmpty())
    fun untried(model: String, name: String) = RecordVersion.untried(checkNotNull(TrialVersion.read(name)) { name }, model, profiles.getValue(model).parts.versionCode)
    check(listOf("g0082" to "1.1.0-beta21-trial1", "g0111" to "1.0.11-trial1", "g0058" to "1.0.11-beta1-trial3").all { (model, name) -> untried(model, name) == null } && "has no code" in untried("g0111", "1.0.10-beta50-trial1").orEmpty())
    for (wrong in listOf("", "1.0", "1.0.10-test", "1.0.10-beta", "1.0.10-beta0", "1.0.10-beta100", "1000.0.0", "v1.0.10", "1.0.10 ")) check(ReleaseVersion.read(wrong) == null) { wrong }
}

/** The table that every program with a rule for the code of a version is held to. "-" stands for a version that has none. */
internal fun versionCodeTable(table: Path) {
    val examples = Files.readAllLines(table).filterNot { it.startsWith("#") }.map { it.split('\t') }
    check(examples.size > 15 && examples.all { it.size == 2 })
    for ((name, code) in examples) for (rule in listOf(VersionCode.ORDERED, VersionCode.ORDERED_LATE))
        check(rule.inside(name) == code.takeIf { it != "-" }?.toInt()) { "$rule $name" }
}
