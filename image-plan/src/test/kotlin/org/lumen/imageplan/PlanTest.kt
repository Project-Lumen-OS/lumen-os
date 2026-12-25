// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.tracks.imageanswers.RecordVersion

internal fun Planner.liveChecks() {
    val rows = registry.matrix()
    policy.refused(rows).let { refused -> check(refused.isEmpty()) { "revisions.tsv refuses ${refused.map { (pair, row) -> "${pair.profile.id}-${pair.stock} by its row ${row.version}" }}" } }
    check(rows.map { policy.review(it.profile, it.profile.id, it.stock).verdict }.toSet() == Verdict.entries.toSet() - Verdict.REFUSE)
    val owners = registry.profiles.values.flatMap { p -> p.members.map { it to p } }.toMap()
    val off = LivePolicy(policy.rows, mapOf(131 to false, 164 to false))
    val firstOnly = LivePolicy(policy.rows, mapOf(131 to true, 164 to false))
    val secondOnly = LivePolicy(policy.rows, mapOf(131 to false, 164 to true))
    val reordered = LivePolicy(policy.rows.sortedBy { it.version != "ANY" }, mapOf(131 to true, 164 to true))
    check(policy.rows.count { it.switch != 0 } == 3)
    for (r in policy.rows) {
        val p = owners.getValue(r.member)
        val version = if (r.version == "ANY") "v0.0.0" else r.version
        val expect = Finding(r.outcome ?: Verdict.LIVE, r.source)
        check(policy.review(p, r.member, version) == expect)
        check(reordered.review(p, r.member, version) == expect)
        check(off.review(p, r.member, version) == Finding(r.outcome ?: Verdict.DRY, r.source))
        for ((key, single) in listOf(131 to firstOnly, 164 to secondOnly)) {
            val verdict = r.outcome ?: if (r.switch == key) Verdict.LIVE else Verdict.DRY
            check(single.review(p, r.member, version) == Finding(verdict, r.source))
        }
        if (r.version == "ANY") for (bad in listOf("", "v", "v1.2", "vv6.17.12", "V0.0.0")) {
            check(policy.review(p, r.member, bad).verdict == Verdict.REFUSE)
        }
        check(policy.review(p, "unknown", version).verdict == Verdict.REFUSE)
    }
    val hb = owners.getValue("g0130")
    for (member in listOf("g0118", "g0148")) {
        check(owners.getValue(member) == hb)
        check(policy.review(hb, member, "v6.17.12").verdict == Verdict.LIVE)
        check(policy.review(hb, member, "v6.16.24").verdict == Verdict.REFUSE)
        check(policy.review(owners.getValue("g0082"), member, "v6.17.12").verdict == Verdict.REFUSE)
    }
    check(policy.review(hb, hb.id, "v6.16.24").verdict == Verdict.LIVE)
    check(policy.review(owners.getValue("g0082"), "g0082", "SPECIAL_REFUSAL") == Finding(Verdict.REFUSE, 224))
    // The two devices that DeviceProof knows, and which of their stocks were only tried. The suites about packaging ask this rule of the teaching tables alone.
    for ((model, stock, verdict) in listOf(Triple("g0082", "v6.15.58", Verdict.LIVE), Triple("g0082", "v6.15.19", Verdict.DRY), Triple("g0171", "v1.2.11", Verdict.LIVE),
        Triple("g0171", "v1.1.78", Verdict.DRY), Triple("g0171", "v1.1.66", Verdict.DRY))) check(policy.review(owners.getValue(model), model, stock).verdict == verdict) { "$model $stock" }
    for (m in listOf("g0104", "g0109", "g0110", "g0058")) {
        val p = owners.getValue(m)
        check(p.versions.all { policy.review(p, m, it).verdict == Verdict.EXPLICIT_REFUSAL })
    }
    for (m in listOf("g0147", "g0153", "kd11cn")) {
        val p = owners.getValue(m)
        check(p.versions.all { policy.review(p, m, it).verdict == Verdict.NO_PROFILE })
    }
    rejects("conflicting revision") { LivePolicy(policy.rows + policy.rows.first().copy(source = 9999), emptyMap()) }
    rejects("missing refusal") { LivePolicy(policy.rows.filterNot { it.version == "ANY" }, emptyMap()) }
    rejects("unknown switch") { LivePolicy(policy.rows, emptyMap()) }
    // The same from the table, with the line of the row that is wrong. The header is the first one.
    val table = policy.rows.map { listOf(it.profile, it.member, it.version, it.outcome?.name ?: "CONDITIONAL", "${it.source}", "${it.switch}") }
    fun parsed(all: List<List<String>>) = LivePolicy.parse((listOf(listOf("header")) + all).joinToString("") { it.joinToString("\t", postfix = "\n") })
    check(parsed(table).rows == policy.rows)
    fun refused(line: Int, reason: String, all: List<List<String>>) = rejects("revisions.tsv line $line: $reason") { parsed(all) }
    fun cell(line: Int, column: Int, value: String) = table.mapIndexed { index, row -> if (index + 2 == line) row.mapIndexed { at, cell -> if (at == column) value else cell } else row }
    refused(3, "6 cells are needed", table.mapIndexed { index, row -> if (index == 1) row.drop(1) else row })
    refused(3, "unknown verdict LIV", cell(3, 3, "LIV"))
    refused(4, "unknown number x", cell(4, 4, "x"))
    refused(4, "unknown number ", cell(4, 5, ""))
    refused(3, "unknown switch", cell(3, 5, "7"))
    refused(table.size + 2, "ambiguous rule source", table + listOf(table[0]))
    refused(table.size + 2, "conflicting revision", table + listOf(table[0].toMutableList().also { it[4] = "9999" }))
    val any = policy.rows.indexOfFirst { it.version == "ANY" }
    refused(any + 2, "missing refusal", cell(any + 2, 3, "DRY"))
    // Without the row for any stock it is the last one of its member.
    val last = policy.rows.indexOfLast { it.member == policy.rows[any].member && it.version != "ANY" }
    refused((if (last > any) last - 1 else last) + 2, "missing refusal", table.filterIndexed { index, _ -> index != any })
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
    check(dangbei.origins["projector"] == "layer_mt9681" && dangbei.origins["deviceApps"] == "model_g0153")
    check(common == dangbei.capabilities.component && profiles.getValue("kd11cn").capabilities.component != common)
    val prior = registry.matrix().map { plan(it.profile.id, it.stock, StoreState(3, 1, setOf("prior"))) }
    val next = replanComponent(prior, common, 2)
    val changed = prior.zip(next).filter { (old, new) ->
        check(old.finding == new.finding && old.declaration == new.declaration && old.store == new.store)
        check(old.events.filterNot { it.action == "component" } == new.events.filterNot { it.action == "component" })
        val dependent = old.declaration.profile.capabilities.component == common
        if (dependent) check(new.events.single { it.action == "component" }.output == "2")
        else check(old === new)
        old != new
    }
    check(changed.map { it.first.declaration } == registry.matrix().filter { it.profile.capabilities.component == common })
    check(changed.map { it.first.declaration.profile.capabilities.abi }.toSet() == Target.entries.toSet())
    rejects("invalid component revision") { replanComponent(prior, common, 0) }
    rejects("incomplete or foreign matrix") { replanComponent(prior.drop(1), common, 2) }
    rejects("unknown component") { replanComponent(prior, Component("unknown", "unknown"), 2) }
    val affected = changed.map { it.first.declaration.profile.id }.toSet()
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
    for (row in registry.matrix()) {
        val result = plan(row.profile.id, row.stock, prior)
        check(result.store == prior)
        check(result.events.single { it.action == "store" } ==
            Event(true, "store", "LumenStore", "external", "preserve", "*", "contract"))
        val store = result.events.filter { it.enabled && it.item == "LumenStore" }
        val count = if (row.boundary == Boundary.HOLD) 0 else 1
        check(store.count { it.action == "require" } == count)
        check(store.count { it.action == "install" || it.action == "place" } == count)
    }

    var runs = 0
    for (r in registry.matrix()) {
        val original = plan(r.profile.id, r.stock)
        for (format in listOf(null, 1, 2, 3, 4)) for (installed in listOf(null, 1, 2)) {
            for (rights in listOf(emptySet(), setOf("prior"))) {
                val state = StoreState(format, installed, rights)
                val after = plan(r.profile.id, r.stock, state)
                check(after.events == original.events && after.store == state && after.finding == original.finding)
                val p = r.profile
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
        rejects("unknown Store format") { plan(r.profile.id, r.stock, StoreState(5, 1, emptySet())) }
    }
    check(runs == registry.matrix().size * 30)
}

internal fun Planner.operationChecks() {
    val plans = registry.matrix().map { plan(it.profile.id, it.stock) }
    val events = plans.flatMap { it.events }
    val packages = registry.planned().sumOf { it.profile.apps.placed(ImageVariant.PUBLIC).size }
    check(events.count { it.action == "require" } == packages)
    check(events.count { it.enabled && it.action in setOf("place", "install") } == packages)
    check(events.filterNot { it.enabled }.none { it.action == "require" })
    // The rows for a system without the parts of the other vendor belong to the vendor and not to one model.
    fun Plan.jmgo() = this.events.count { it.enabled && it.origin.startsWith("jmgo:") }
    check(plans.filter { it.declaration.profile.id == "kd11cn" }.let { own -> own.isNotEmpty() && own.all { it.jmgo() == 4 } })
    check(plans.all { (it.jmgo() > 0) == (it.declaration.profile.hardware.vendor == "jmgo") })
    val first = rules.first { it.source == "play6" && it.action == Action.install }
    val p = registry.profiles.getValue("g0058")
    fun altered(change: (Rule) -> Rule) = Planner(registry, policy, rules.map { if (it == first) change(it) else it })
        .plan(p.id, p.versions.first())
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
        table.lines().filterNot { it.startsWith("versionCode = ") }.joinToString("\n", "\n", "\n") { line ->
            val (key, value) = line.substringBefore(" = ") to line.substringAfter(" = ").trim('\'')
            when {
                line.startsWith('[') -> line.replace("]", "s]")
                key == "members" -> "members = '${value.split(' ').joinToString(" ") { "${it}s" }}'"
                key == "revision" && value !in setOf("refused", "unmapped") -> "revision = '${value}s'"
                else -> line
            }
        }
    }
    val revisions = Files.readString(input.resolveSibling("revisions.tsv")).trimEnd('\n')
    val rules = revisions.lines().drop(1).joinToString("\n") { row ->
        val (owner, member, version, verdict, source) = row.split('\t')
        listOf("${owner}s", "${member}s", version, if (verdict == "CONDITIONAL") "DRY" else verdict, "${source.toInt() + 100_000}", "0").joinToString("\t")
    }
    return Planner.parse(registry + tables, "$revisions\n$rules\n", Files.readString(input.resolveSibling("app-operations.tsv")))
}

/** This registry with [old] changed in its [table]. A model that says the same in a table of its own changes nothing here. */
internal fun String.planted(table: String, old: String, new: String): String {
    val from = indexOf("[$table]\n").also { check(it >= 0) { "no table $table for a planted fault" } }
    val end = indexOf("\n[", from).let { if (it < 0) length else it + 1 }
    val own = substring(from, end)
    check(own.split(old).size == 2) { "a planted fault does not apply once in $table: $old" }
    return replaceRange(from, end, own.replace(old, new))
}

/** What code used to ask by the name of a model is a word of the registry. Each word that is wrong or gone is refused when it is read. */
internal fun registryFactChecks(text: String, teaching: String) {
    fun refused(reason: String, table: String, old: String, new: String, by: String = text) = rejects(reason) { Registry.parse(by.planted(table, old, new)) }
    // No single word lifts a hold, and a held model has more marks.
    fun decided(model: String, old: String, by: String = text) = Registry.parse(by.planted("model_$model", old, "")).profiles.getValue(model).decision
    check(decided("held000", "boundary = 'HOLD'\n", teaching) == Decision.HOLD && decided("other000", "boundary = 'NEVER_PUBLISHED'\n", teaching) == Decision.NEVER_PUBLISHED)
    refused("unsafe beta policy", "model_held000", "boundary = 'HOLD'", "boundary = 'LIVE_ONLY'", teaching)
    refused("unsafe beta policy", "model_held000", "beta = 'HOLD'", "beta = 'REVIEW_ONLY'", teaching)
    rejects("unknown image policy") { Registry.parse(teaching.planted("model_held000", "boundary = 'HOLD'\n", "").planted("model_held000", "beta = 'HOLD'", "beta = 'REVIEW_ONLY'")) }
    refused("unsafe beta policy", "model_other000", "beta = 'DENY_BETA'", "beta = 'REVIEW_ONLY'", teaching)
    refused("unsafe beta policy", "model_kd11cn", "boundary = 'LIVE_ONLY'", "boundary = 'NEVER_PUBLISHED'")
    refused("unsafe beta policy", "model_g0058", "boundary = 'OUTSIDE_WAVE'", "boundary = 'OPEN'")
    refused("unexpected device list", "model_g0058", "boundary = 'OUTSIDE_WAVE'", "boundary = 'OUTSIDE_WAVE'\ndeviceApps = 'LumenHome'")
    refused("unknown boundary", "model_g0153", "boundary = 'LIVE_ONLY'", "boundary = 'LIVE'")
    refused("inherited policy", "layer_rs30_flagship", "line = ", "boundary = 'HOLD'\nline = ")
    check(decided("g0153", "boundary = 'LIVE_ONLY'\n") == Decision.OPEN) // beta does not know it: the digest of the registry does
    // A build of the Projector that nobody has, one for another vendor interface, or none.
    refused("unknown Projector build", "layer_gmpf_hidl_312", "projector = 'rs20-312'", "projector = 'rs20-399'")
    refused("Projector build for another vendor interface", "model_kd11cn", "projector = 'kd11cn'", "projector = 'mt9681'")
    refused("no Projector build named, or one without its app", "model_g0082", "projector = 'g0082'\n", "")
    refused("empty selection or unused layer", "recipe_play6", "[recipe_play6]\n", "[recipe_next]\nversionCode = 'ORDERED'\n[recipe_play6]\n")
    // The recipe has the rule of the number, and only a model has a history.
    refused("unknown version rule", "recipe_play6", "versionCode = 'UNMARKED'", "versionCode = 'NONE'")
    refused("the history of a model in its recipe", "recipe_play6", "versionCode = 'UNMARKED'", "versionCode = 'ORDERED_LATE'")
    refused("another version rule than the one of the recipe", "model_g0082", "versionCode = 'ORDERED_LATE'", "versionCode = 'UNMARKED'")
    refused("another version rule than the one of the recipe", "model_g0058", "projector = 'g0058'", "projector = 'g0058'\nversionCode = 'ORDERED_LATE'")
    refused("inherited policy", "layer_z9x", "line = 'z9x'", "line = 'z9x'\nversionCode = 'ORDERED_LATE'")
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
        deviceApps = 'LumenHome'
        stock = '4.0.1.17'
        members = 'ab7x2 ab7x3'
        recipe = 'rs20'
        revision = 'unmapped'
        beta = 'REVIEW_ONLY'
        projector = 'rs20-312'
    """.trimIndent() + "\n"
    val more = Registry.parse(text + "\n" + other)
    check(more.planned().size == Registry.parse(text).planned().size + 1 && more.plan("ab7x2", "4.0.1.17").boundary == Boundary.DECLARATION_ONLY)
    check(more.betaCandidates(Request.GROUP, "other") == setOf("ab7x2"))
    for (wrong in listOf("AB7x2", "other", "ab", "7ab2", "ab7-x2", "ab7")) rejects("invalid table") { Registry.parse(text + "\n" + other.replace("[model_ab7x2]", "[model_$wrong]")) }
    for (wrong in listOf("4.0.17", "v4.0.1.17", "4.0.1", "latest")) rejects("invalid stock") { Registry.parse(text + "\n" + other.replace("4.0.1.17", wrong)) }
    rejects("excluded model") { Registry.parse(text + "\n" + other.replace("[model_ab7x2]", "[model_g0092]")) }
}

/** This registry without a candidate, and then with [entries] as those of [model]. What the reviewed one allows today is no part of a case. */
internal fun String.allowing(model: String? = null, vararg entries: String): String = lines().filterNot { it.startsWith("candidates = ") }.joinToString("\n")
    .let { text -> if (model == null) text else text.planted("model_$model", "[model_$model]\n", "[model_$model]\ncandidates = [${entries.joinToString { "'$it'" }}]\n") }

/** The version of a release needs an entry of the registry with the stock, the version and the decision. */
internal fun candidateChecks(text: String, teaching: String) {
    // No entry for a model that can have no beta, and those of today by their names. One that is only for Lumen Live has its betas too.
    for ((tables, shut, open) in listOf(Triple(text, listOf("g0058"), listOf("g0153", "g0171", "kd11cn")), Triple(teaching, listOf("other000", "held000", "ext4000"), listOf("g0171")))) {
        val none = Registry.parse(tables.allowing())
        check(none.profiles.values.all { it.candidates.isEmpty() })
        val closed = none.profiles.values.filter { it.decision != Decision.OPEN && it.decision != Decision.LIVE_ONLY }
        check(closed.map { it.id }.run { containsAll(shut) && open.none(::contains) })
        for (one in none.profiles.values) tables.allowing(one.id, "${one.versions.first()} 1.0.12 10-NEUTRAL").let { entry ->
            if (one in closed) rejects("a candidate of a model with the decision ${one.decision}") { Registry.parse(entry) }
            // Nothing but that word closes a model. Its way of delivery does not: G0147 has only Live, and the plan of a release asks for its open rule.
            else check(Registry.parse(entry).profiles.getValue(one.id).candidates == listOf(Candidate(one.versions.first(), "1.0.12", "10-NEUTRAL"))) { one.id }
        }
    }

    val exact = "v1.3.38 1.0.12-beta1 10-NEUTRAL"
    val one = Registry.parse(text.allowing("g0111", exact, "v1.2.64 1.0.12-beta1 10-NEUTRAL", "v1.3.38 1.0.12 the words of a decision"))
    check(one.profiles.getValue("g0111").candidates.size == 3 && one.profiles.values.all { it.id == "g0111" || it.candidates.isEmpty() })

    fun refused(reason: String, vararg entries: String, model: String = "g0111") = rejects(reason) { Registry.parse(text.allowing(model, *entries)) }
    refused("a candidate for an unknown stock", "v1.7.116 1.0.12 10-NEUTRAL")
    refused("two candidates for one stock and version", exact, exact.replace("10-NEUTRAL", "10-OTHER"))
    for (short in listOf("v1.3.38 1.0.12", "v1.3.38 1.0.12 ", "v1.3.38 1.0.12 -", "v1.3.38 1.0.12  10-NEUTRAL", "v1.3.38")) refused("a candidate without its decision", short)
    for (version in listOf("0.0.0", "0.0.0-beta1", "1.0", "01.0.12", "v1.0.12", "1.0.12-beta", "1.0.12-r2")) refused("$version is no version of a release", "v1.3.38 $version 10-NEUTRAL")
    for (version in listOf("1.0.12-beta50", "1.0.12-rc49")) refused("$version has no code: a beta goes to 49 and a candidate to 48", "v1.3.38 $version 10-NEUTRAL")
    refused("g0082 had the code 10012 for 1.0.10, and an image that is made now has 1001099", "v6.15.58 1.0.10 10-NEUTRAL", model = "g0082")
    refused("invalid list")
    val sound = text.allowing("g0111", exact)
    rejects("invalid value type") { Registry.parse(sound.replace("['$exact']", "'$exact'")) }
    rejects("unknown or duplicate field") { Registry.parse(sound.replace("candidates = ['$exact']\n", "candidates = ['$exact']\ncandidates = ['$exact']\n")) }
    for (table in listOf("layer_x50_ultra", "recipe_play6", "excluded")) rejects("inherited policy") { Registry.parse(text.allowing().planted(table, "[$table]\n", "[$table]\ncandidates = ['$exact']\n")) }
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
    for (wrong in listOf("", "1.0", "1.0.10-test", "1.0.10-beta", "1.0.10-beta0", "1.0.10-beta100", "1000.0.0", "v1.0.10", "1.0.10 ")) check(ReleaseVersion.read(wrong) == null) { wrong }
}

/** The table that every program with a rule for the code of a version is held to. "-" stands for a version that has none. */
internal fun versionCodeTable(table: Path) {
    val examples = Files.readAllLines(table).filterNot { it.startsWith("#") }.map { it.split('\t') }
    check(examples.size > 15 && examples.all { it.size == 2 })
    for ((name, code) in examples) for (rule in listOf(VersionCode.ORDERED, VersionCode.ORDERED_LATE))
        check(ReleaseVersion.read(name)?.let(rule::inside) == code.takeIf { it != "-" }?.toInt()) { "$rule $name" }
}
