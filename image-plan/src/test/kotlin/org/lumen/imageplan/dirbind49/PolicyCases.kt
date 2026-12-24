// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirbind49

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Issue
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.bind.BindLab
import org.lumen.imageplan.bind.SYSTEM_FILE
import org.lumen.imageplan.bind.apps
import org.lumen.imageplan.bind.census
import org.lumen.imageplan.bind.pair
import org.lumen.imageplan.bind.tree
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.DirPolicyBase
import org.lumen.imageplan.dirpolicy.DirPolicyBaseFact
import org.lumen.imageplan.dirpolicy.DirPolicyEntry
import org.lumen.imageplan.dirpolicy.DirPolicyException
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.DirPolicyIssue
import org.lumen.imageplan.dirpolicy.DirPolicyPlace
import org.lumen.imageplan.dirpolicy.DirPolicyReason
import org.lumen.imageplan.dirpolicy.DirPolicyResult
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.DirPolicyStop
import org.lumen.imageplan.dirpolicy.dirPolicy
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.dirpolicy.report
import org.lumen.imageplan.rejects
import org.lumen.imageplan.treebind.TreeBindRoot

// Layouts of the teaching tables and the real metadata writer. Base images, policies and exceptions below are synthetic, and the norm is a proposal.
private val baseSha = digest("synthetic base image")
private val evidence = digest("synthetic decision")
private val present = DirPolicyBaseFact.Present(Kind.DIRECTORY, ImageAttributes("0755", 0, 0, SYSTEM_FILE))

private fun rejects(issue: Issue, action: () -> Unit) {
    val failure = runCatching(action).exceptionOrNull()
    check(failure is ImageMetadataWriter.Rejected && failure.issue == issue) { "expected $issue, got $failure" }
}

/** One synthetic target. By default the base has the stock keyboard directory and none of the application ones. */
private class Target(lab: BindLab, layout: AppLayout, prefix: String) : Directories(lab, layout, prefix) {
    private val root = if (prefix.isEmpty()) TreeBindRoot.PARTITION else TreeBindRoot.BELOW
    val inventory = tree(apps(layout, root = root)).census(Binding(layout.identity, baseSha, "system"), setOf("system_file", "synthetic_app_file"))
    val binding = inventory.binding
    val base = DirPolicyBase(binding, directories.associate {
        at(it.path) to if (it.place == DirPolicyPlace.OWN) DirPolicyBaseFact.Absent else present
    })

    fun base(path: String, fact: DirPolicyBaseFact?) =
        base.copy(facts = if (fact == null) base.facts - at(path) else base.facts + (at(path) to fact))
    fun node(path: String, change: (ImageMetadataWriter.VerifiedNode) -> ImageMetadataWriter.VerifiedNode?) =
        inventory.copy(nodes = inventory.nodes.mapNotNull { if (it.relativePath == at(path)) change(it) else it })

    fun run(inventory: ImageMetadataWriter.VerifiedInventory = this.inventory, base: DirPolicyBase = this.base,
            rules: List<DirPolicyRule> = emptyList(), exceptions: List<DirPolicyException> = emptyList()) =
        dirPolicy(layout, prefix, inventory, base, rules, if (exceptions.isEmpty()) none else DirPolicyExceptions.of(planner, exceptions))

    /** Stand-in for the other declaration sources: files and directories outside this rule. */
    fun others(result: DirPolicyResult) = (listOf("") + (if (prefix.isEmpty()) emptyList() else listOf(prefix)) +
        result.outside.map(::at)).map { ImageMetadataWriter.Declaration(it, present.attributes) } +
        layout.entries.map { ImageMetadataWriter.Declaration(at(it.path), ImageAttributes("0644", 0, 0, SYSTEM_FILE)) }

    fun write(result: DirPolicyResult, inventory: ImageMetadataWriter.VerifiedInventory = this.inventory) =
        ImageMetadataWriter.render(inventory, ImageMetadataWriter.Declarations(binding, others(result) + result.declarations()))
}

private fun DirPolicyResult.outcome(path: String) = outcomes.single { it.directory.path == path }
private fun DirPolicyResult.entry(path: String) = outcome(path) as DirPolicyEntry
private fun DirPolicyResult.stopsWith(path: String, issue: DirPolicyIssue) {
    check(stops == listOf(DirPolicyStop(outcome(path).directory, issue))) { "expected $issue for $path, got $stops" }
    rejects("directory attributes need a decision") { declarations() }
}
private fun rule(path: String, mode: String? = null, uid: Int? = null, gid: Int? = null, label: String? = null,
                 source: String = "synthetic:1", open: Set<String> = emptySet()) =
    DirPolicyRule(path, mode, uid, gid, label, source, open)

private fun BindLab.target(model: String, stock: String, prefix: String = "") = Target(this, layout(model to stock), prefix)

/** Every resolvable layout: what the rule covers and what it leaves alone. */
private fun BindLab.scope() {
    val held = planner.registry.matrix().filter { it.boundary == Boundary.HOLD }
    for (row in held) rejects("held profile") { AppLayout.resolve(planner, row.profile.id, row.stock) }
    for (layout in layouts) {
        val t = Target(this, layout, "")
        val (mine, other) = t.directories.partition { it.place == DirPolicyPlace.OWN }
        check(mine.isNotEmpty() && mine.all { it.path == "app/${it.app}" || it.path == "priv-app/${it.app}" })
        check(other.map { it.path to it.app } == listOf(KEYBOARD to "LumenKeyboard"))
        val overlays = t.layout.entries.count { it.path == "product/overlay/${it.app}.apk" }
        check(overlays > 0 && mine.size + other.size + overlays == t.layout.entries.size)
        val result = t.run()
        check(result.outside == listOf("app", "priv-app", "product", "product/app", "product/overlay"))
        // Nothing is added: exactly the assigned directories, no optional application.
        check(result.declarations().map { it.relativePath }.toSet() == t.directories.map { it.path }.toSet())
    }
    check(layouts.isNotEmpty() && held.isNotEmpty())
}

private fun BindLab.norm() {
    // Every recipe of the teaching tables, two makers, arm32 and arm64, ext4 and erofs, a Live-only profile. The slot of the
    // projector differs between them and comes only from the assignment.
    val picks = listOf(Triple("ext4000", "v1.0.2", "app"), Triple("line000", "v1.0.1", "app"), Triple("g0082", "v6.15.62", "app"),
        Triple("eye000", "v1.0.2", "priv-app"), Triple("hb000", "v1.0.2", "priv-app"),
        Triple("g0171", "v1.2.11", "priv-app"), Triple("other000", "1.0.0.1", "priv-app"))
    val profiles = picks.map { planner.registry.profiles.getValue(it.first) }
    check(profiles.map { it.hardware.brand }.toSet() == setOf("xgimi", "other") && profiles.map { it.recipe }.toSet() == planner.registry.profiles.values.map { it.recipe }.toSet())
    check(profiles.map { it.capabilities.abi.system }.toSet() == setOf("arm32", "arm64"))
    check(profiles.map { it.capabilities.fs }.toSet() == setOf("ext4", "erofs"))
    for ((model, stock, slot) in picks) for (prefix in listOf("", "system")) {
        val t = target(model, stock, prefix)
        val result = t.run()
        val projector = "$slot/LumenProjector"
        check(result.outcomes.single { it.directory.app == "LumenProjector" }.directory.path == projector)
        val out = t.write(result)
        val fs = out.fsConfig.decodeToString().lines()
        val contexts = out.fileContexts.decodeToString().lines()
        val at = if (prefix.isEmpty()) "system" else "system/system"
        for (path in listOf(INPUT, HOME, projector)) {
            val entry = result.entry(path)
            check(entry.attributes == ImageAttributes("0755", 0, 0, SYSTEM_FILE) && entry.reason == DirPolicyReason.Norm)
            check(entry.directory.origin == t.layout.entries.single { it.app == entry.directory.app }.origin)
            check("$at/$path 0 0 0755 capabilities=0x0" in fs && "/$at/$path\\z -d $SYSTEM_FILE" in contexts)
        }
        check(result.entry(KEYBOARD).reason == DirPolicyReason.Inherited(baseSha))
    }
}

private fun BindLab.inherited() {
    for (t in listOf(target("g0171", "v1.2.11"), target("eye000", "v1.0.2", "system"))) {
        val old = ImageAttributes("0751", 0, 2000, "u:object_r:synthetic_app_file:s0")
        val kept = t.run(base = t.base(INPUT, DirPolicyBaseFact.Present(Kind.DIRECTORY, old)))
        check(kept.entry(INPUT).attributes == old && kept.entry(INPUT).reason == DirPolicyReason.Inherited(baseSha))
        check(kept.entry(HOME).reason == DirPolicyReason.Norm)
        check("${if (t.prefix.isEmpty()) "system" else "system/system"}/$INPUT 0 2000 0751 capabilities=0x0" in
            t.write(kept).fsConfig.decodeToString().lines())
        // Unknown origin stops, even when the recipe states every field.
        val unknown = t.base(INPUT, null)
        t.run(base = unknown).stopsWith(INPUT, DirPolicyIssue.ORIGIN_UNKNOWN)
        t.run(base = unknown, rules = listOf(rule(INPUT, "0755", 0, 0, SYSTEM_FILE)))
            .stopsWith(INPUT, DirPolicyIssue.ORIGIN_UNKNOWN)
        for (partial in listOf(old.copy(uid = null), old.copy(gid = null), old.copy(label = null)))
            t.run(base = t.base(INPUT, DirPolicyBaseFact.Present(Kind.DIRECTORY, partial)))
                .stopsWith(INPUT, DirPolicyIssue.BASE_INCOMPLETE)
        for (kind in Kind.entries - Kind.DIRECTORY)
            t.run(base = t.base(INPUT, DirPolicyBaseFact.Present(kind, old))).stopsWith(INPUT, DirPolicyIssue.BASE_NOT_DIRECTORY)
        // The recipe may confirm the base. A different value is a conflict, not a silent winner.
        val existing = t.base(INPUT, DirPolicyBaseFact.Present(Kind.DIRECTORY, old))
        check(t.run(base = existing, rules = listOf(rule(INPUT, "0751"))).entry(INPUT).attributes == old)
        t.run(base = existing, rules = listOf(rule(INPUT, "0755"))).stopsWith(INPUT, DirPolicyIssue.CONFLICT)
    }
}

private fun BindLab.recipe() {
    val t = target("line000", "v1.0.1", "system")
    // The earlier mode stays; only the silent fields are proposed, and the reason says which ones.
    val partial = t.run(rules = listOf(rule(INPUT, "0750", source = "synthetic:51"))).entry(INPUT)
    check(partial.attributes == ImageAttributes("0750", 0, 0, SYSTEM_FILE))
    check(partial.reason == DirPolicyReason.Recipe(listOf("synthetic:51"),
        setOf(DirPolicyField.UID, DirPolicyField.GID, DirPolicyField.LABEL)))
    val full = rule(INPUT, "0711", 1000, 1000, "u:object_r:synthetic_app_file:s0", "synthetic:52")
    val stated = t.run(rules = listOf(full, rule(INPUT, "0711", source = "synthetic:51"))).entry(INPUT)
    check(stated.attributes == ImageAttributes("0711", 1000, 1000, "u:object_r:synthetic_app_file:s0"))
    check(stated.reason == DirPolicyReason.Recipe(listOf("synthetic:52", "synthetic:51"), emptySet()))
    for (other in listOf(rule(INPUT, mode = "0755"), rule(INPUT, uid = 0), rule(INPUT, gid = 0), rule(INPUT, label = SYSTEM_FILE)))
        t.run(rules = listOf(full, other)).stopsWith(INPUT, DirPolicyIssue.CONFLICT)
    t.run(rules = listOf(full.copy(open = setOf("public")))).stopsWith(INPUT, DirPolicyIssue.OPEN_CONDITION)
    t.run(rules = listOf(rule(INPUT, "0755", 0, 0, "{LABEL}"))).stopsWith(INPUT, DirPolicyIssue.SYMBOLIC_LABEL)
}

private fun BindLab.exceptions() {
    check(dirPolicyRegister.isEmpty()) { "a real exception needs its own review" }
    val special = ImageAttributes("0750", 0, 1000, "u:object_r:synthetic_app_file:s0")
    val exception = DirPolicyException("g0171", INPUT, special, "synthetic justification", evidence)
    val t = target("g0171", "v1.2.11")
    val used = t.run(exceptions = listOf(exception))
    check(used.entry(INPUT).attributes == special && used.entry(HOME).reason == DirPolicyReason.Norm)
    check(used.entry(INPUT).reason == DirPolicyReason.Exception("synthetic justification", evidence))
    // Same recipe, same assignments, another profile: no carry-over.
    val sibling = target("twin000", "v1.2.11")
    check(sibling.layout.entries == t.layout.entries)
    check(sibling.run(exceptions = listOf(exception)).entry(INPUT).reason == DirPolicyReason.Norm)

    check(t.run(rules = listOf(rule(INPUT, "0750")), exceptions = listOf(exception)).entry(INPUT).attributes == special)
    t.run(rules = listOf(rule(INPUT, "0755")), exceptions = listOf(exception)).stopsWith(INPUT, DirPolicyIssue.CONFLICT)
    t.run(base = t.base(INPUT, DirPolicyBaseFact.Present(Kind.DIRECTORY, special)), exceptions = listOf(exception))
        .stopsWith(INPUT, DirPolicyIssue.CONFLICT)

    // A new directory that does not carry the application name is disputed until someone decides on it.
    val fresh = t.base(KEYBOARD, DirPolicyBaseFact.Absent)
    t.run(base = fresh).stopsWith(KEYBOARD, DirPolicyIssue.NEEDS_DECISION)
    t.run(base = fresh, rules = listOf(rule(KEYBOARD, "0755"))).stopsWith(KEYBOARD, DirPolicyIssue.NEEDS_DECISION)
    check(t.run(base = fresh, exceptions = listOf(exception.copy(path = KEYBOARD))).entry(KEYBOARD).attributes == special)
    check(t.run(base = fresh, rules = listOf(rule(KEYBOARD, "0755", 0, 0, SYSTEM_FILE))).entry(KEYBOARD).reason.proposed.isEmpty())

    fun invalid(reason: String, vararg entries: DirPolicyException) = rejects(reason) { DirPolicyExceptions.of(planner, entries.toList()) }
    invalid("exception for an unknown profile", exception.copy(model = "gone000"))
    invalid("held profile", exception.copy(model = "held000"))
    for (path in listOf("", "app", "product/overlay", "app/LumenHome", "app/LumenProjector", "app/LumenTvInput/", "app/LumenTvInput2", "etc", "app/LumenTvInput/LumenTvInput.apk"))
        invalid("exception outside application directories", exception.copy(path = path))
    // EyeGuard is not part of the application set of the other maker, so it cannot be introduced by an exception.
    invalid("exception outside application directories", exception.copy(model = "other000", path = "app/LumenEyeGuard"))
    invalid("exception outside application directories", exception.copy(model = "other000", path = "priv-app/LumenEyeGuard"))
    invalid("duplicate exception", exception, exception)
    invalid("duplicate exception", exception, exception.copy(attributes = special.copy(mode = "0755")))
    invalid("unjustified exception", exception.copy(justification = " "))
    invalid("unjustified exception", exception.copy(justification = "a\tb"))
    invalid("unjustified exception", exception.copy(evidenceSha256 = "approved"))
    for (bad in listOf(special.copy(uid = null), special.copy(gid = null), special.copy(label = null), special.copy(mode = "755")))
        invalid("incomplete exception attributes", exception.copy(attributes = bad))
}

private fun BindLab.evidence() {
    val t = target("g0171", "v1.2.11")
    val sibling = target("twin000", "v1.2.11")
    // Equal assignments do not make another profile's evidence usable.
    rejects("foreign directory layout") { t.run(inventory = sibling.inventory, base = sibling.base) }
    rejects("foreign base evidence") { t.run(base = sibling.base) }
    rejects("foreign base evidence") { t.run(base = t.base.copy(binding = t.binding.copy(baseArtifactSha256 = digest("another image")))) }
    val vendor = t.binding.copy(partition = "vendor")
    rejects("not the system image") { t.run(inventory = t.inventory.copy(binding = vendor), base = t.base.copy(binding = vendor)) }
    rejects("unknown system prefix") { Target(this, t.layout, "product").run() }
    rejects("duplicate image node") { t.run(inventory = t.inventory.copy(nodes = t.inventory.nodes + t.inventory.nodes.first())) }
    // The norm is conditional on the policy of this target, and so are explicit values.
    val narrow = t.run(inventory = t.inventory.copy(resolvedSelinuxTypes = setOf("synthetic_app_file")),
        rules = listOf(rule(HOME, label = "u:object_r:synthetic_app_file:s0")))
    check(narrow.entry(HOME).attributes.label == "u:object_r:synthetic_app_file:s0")
    check(narrow.stops.size == t.directories.size - 1 && narrow.stops.all { it.issue == DirPolicyIssue.TYPE_NOT_ALLOWED })
    rejects("directory attributes need a decision") { narrow.declarations() }
    t.run(rules = listOf(rule(HOME, label = "u:object_r:absent_file:s0"))).stopsWith(HOME, DirPolicyIssue.TYPE_NOT_ALLOWED)
}

private fun BindLab.paths() {
    for (t in listOf(target("g0171", "v1.2.11"), target("other000", "1.0.0.1", "system"))) {
        for (kind in Kind.entries - Kind.DIRECTORY)
            t.run(inventory = t.node(INPUT) { it.copy(kind = kind) }).stopsWith(INPUT, DirPolicyIssue.NOT_DIRECTORY)
        t.run(inventory = t.node(INPUT) { null }).stopsWith(INPUT, DirPolicyIssue.NOT_IN_IMAGE)
        for (path in listOf("", "app", "priv-app", "product/overlay", "app/LumenHome", "app/LumenProjector", "app/LumenTvInput2", "app/Unknown",
            "app/LumenTvInput/", "app/LumenTvInput/LumenTvInput.apk", "system/$INPUT", "../$INPUT"))
            rejects("rule outside application directories") { t.run(rules = listOf(rule(path, "0755"))) }
        // A Lumen-looking directory that nobody assigned gets no attributes from here; the writer reports it.
        val stray = t.inventory.copy(nodes = t.inventory.nodes +
            ImageMetadataWriter.VerifiedNode(t.at("app/LumenTvInput2"), Kind.DIRECTORY, 0uL))
        val result = t.run(inventory = stray)
        check(result.outcomes == t.run().outcomes)
        rejects(Issue.MISSING_DECLARATION) { t.write(result, stray) }
    }
}

private fun BindLab.writerGuards() {
    val t = target("eye000", "v1.0.2", "system")
    for ((mask, issue) in listOf(null to Issue.CAPABILITY_UNPROVEN, 1uL to Issue.CAPABILITY_UNSUPPORTED)) {
        val changed = t.node(INPUT) { it.copy(verifiedCapabilityMask = mask) }
        rejects(issue) { t.write(t.run(inventory = changed), changed) }
    }
    val result = t.run()
    fun render(entries: List<ImageMetadataWriter.Declaration>) =
        ImageMetadataWriter.render(t.inventory, ImageMetadataWriter.Declarations(t.binding, entries))
    val all = t.others(result) + result.declarations()
    render(all)
    val own = result.declarations().single { it.relativePath == t.at(INPUT) }
    rejects(Issue.DUPLICATE_DECLARATION) { render(all + own) }
    rejects(Issue.CONFLICTING_DECLARATION) { render(all + own.copy(attributes = own.attributes.copy(mode = "0750"))) }
    // Parents and files are not supplied by this rule.
    rejects(Issue.MISSING_DECLARATION) { render(result.declarations()) }
    // Recipe syntax is not repaired on the way to the writer.
    val odd = t.run(rules = listOf(rule(INPUT, "755")))
    rejects(Issue.MODE) { t.write(odd) }
}

/** One synthetic target that shows every basis side by side. */
private fun BindLab.report() {
    val t = target("g0171", "v1.2.11")
    val facts = t.base.facts + (t.at(HOME) to DirPolicyBaseFact.Present(Kind.DIRECTORY, ImageAttributes("0751", 0, 0, SYSTEM_FILE))) -
        t.at("app/LumenEyeGuard") - t.at("priv-app/LumenEyeGuard")
    val apps = t.directories.filter { it.place == DirPolicyPlace.OWN && it.app !in setOf("LumenHome", "LumenEyeGuard") }.map { it.path }
    val rows = t.run(base = t.base.copy(facts = facts), rules = listOf(rule(apps[0], "0750", source = "synthetic:7")),
        exceptions = listOf(DirPolicyException("g0171", apps[1], ImageAttributes("0711", 0, 0, SYSTEM_FILE), "synthetic justification", evidence))
    ).report().trimEnd().lines().map { it.split('\t') }
    check(rows.all { it.size == 13 } && rows.drop(1).map { it[6] }.toSet() ==
        setOf("PROPOSED_NORM", "OBSERVED_IN_BASE", "RECIPE", "EXCEPTION", "STOPPED", "OUTSIDE"))
    check(rows.single { it[6] == "RECIPE" }.let { it[7] == "0750" && it[11] == "UID,GID,LABEL" && it[12] == "synthetic:7" })
    check(rows.filter { it[6] in setOf("OBSERVED_IN_BASE", "EXCEPTION", "STOPPED", "OUTSIDE") }.all { it[11] == "-" })
}

/** The attributes of new application directories are decided, or the decision stops. */
internal class PolicyCases(lab: BindLab) {
    val all = linkedMapOf<String, () -> Unit>("scope" to lab::scope, "norm" to lab::norm, "policy-inherited" to lab::inherited, "recipe" to lab::recipe,
        "exceptions" to lab::exceptions, "policy-evidence" to lab::evidence, "paths" to lab::paths, "writer" to lab::writerGuards, "report" to lab::report)
}
