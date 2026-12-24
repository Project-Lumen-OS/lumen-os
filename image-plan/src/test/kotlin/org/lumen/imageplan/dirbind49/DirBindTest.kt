// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirbind49

import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.bind.BindLab
import org.lumen.imageplan.bind.BindPair
import org.lumen.imageplan.bind.Nodes
import org.lumen.imageplan.bind.apps
import org.lumen.imageplan.bind.census
import org.lumen.imageplan.bind.file
import org.lumen.imageplan.bind.folder
import org.lumen.imageplan.bind.link
import org.lumen.imageplan.bind.pair
import org.lumen.imageplan.bind.together
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirbind49.DirBindIssue.*
import org.lumen.imageplan.dirpolicy.DirPolicyEntry
import org.lumen.imageplan.dirpolicy.DirPolicyException
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.DirPolicyField.*
import org.lumen.imageplan.dirpolicy.DirPolicyIssue
import org.lumen.imageplan.dirpolicy.DirPolicyPlace
import org.lumen.imageplan.dirpolicy.DirPolicyReason
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.dirPolicyDirectories
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.dirpolicy.dirPolicyNorm
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.tracks.gateproof.GateReceipt

// Layouts of the teaching tables with the real dirPolicy, bind and audit over neutral text files. No image or app is read.
// Bases, owners, labels, rules and exceptions are invented here. None of them is evidence or a decision.
internal const val INPUT = "app/LumenTvInput"
internal const val HOME = "priv-app/LumenHome"
internal const val KEYBOARD = "product/app/LeanbackIME"
private const val OVERLAYS = "product/overlay"

// Neither one is the norm, so taking the norm instead of the base or the rule cannot look right.
private val old = ImageAttributes("0751", 1000, 2000, "u:object_r:neutral_old_file:s0")
private val stated = ImageAttributes("0750", 0, 1001, "u:object_r:neutral_new_file:s0")
private val otherValue = mapOf<DirPolicyField, (ImageAttributes) -> ImageAttributes>(MODE to { it.copy(mode = "0700") },
    UID to { it.copy(uid = 7) }, GID to { it.copy(gid = 7) }, LABEL to { it.copy(label = "u:object_r:neutral_other_file:s0") })

private fun Nodes.with(path: String, change: (ImageAttributes) -> ImageAttributes) =
    this + (path to getValue(path).run { copy(attributes = change(attributes)) })

/** The application directories of one layout, with its system directory at [prefix] of the partition. */
internal open class Directories(val lab: BindLab, val layout: AppLayout, val prefix: String) {
    val planner = lab.planner
    val directories = dirPolicyDirectories(layout)
    val none = DirPolicyExceptions.of(planner, dirPolicyRegister)
    fun at(path: String) = dirPolicyKey(prefix, path)
}

/** One pair. The base has the slots, the stock keyboard and one application directory, all others are new. */
private class Sample(lab: BindLab, layout: AppLayout, val root: TreeBindRoot) : Directories(lab, layout, root.prefix) {
    val base: Nodes = (listOf("", prefix, at("app"), at("priv-app"), at("product"), at("product/app"), at("etc")).associateWith { folder() } +
        listOf(at(INPUT), at(KEYBOARD)).associateWith { folder(old) } + (at("etc/keep") to file("kept")))
    val fresh = directories.filter { at(it.path) !in base }.map { it.path }
    val final: Nodes = base + fresh.associate { at(it) to folder(stated) } + (at(OVERLAYS) to folder()) + apps(layout, root = root)
    val rules = fresh.map { stated.run { DirPolicyRule(it, mode, uid, gid, label, "neutral:1") } }
    private val sound = BindPair(lab, layout, base, final, root = root)
    val key = sound.key

    fun rules(path: String, change: (DirPolicyRule) -> DirPolicyRule?) = rules.mapNotNull { if (it.path == path) change(it) else it }
    fun declared(base: Nodes) = sound.declared(base)
    fun evidence(final: Nodes) = final.census(key.binding)

    // Attributes are not host metadata, so trees that differ only in them share a stage.
    private val stages = mutableMapOf<Map<String, Payload>, Path>()

    /** Everything up to the audit. The reviewer approves whatever the sample contains, faults included. */
    fun receipt(base: Nodes = this.base, final: Nodes = this.final): TreeBindReceipt = BindPair(lab, layout, base, final, root = root).run {
        val stage = stages.getOrPut(final.mapValues { it.value.payload }) { stage() }
        // Below "system" the audit is called directly, so that a fault of these directories reaches DirBind.
        if (this@Sample.root == TreeBindRoot.BELOW) audited(stage) else receipt(stage)
    }

    fun verify(
        base: Nodes = this.base, final: Nodes = this.final, rules: List<DirPolicyRule> = this.rules,
        exceptions: DirPolicyExceptions = none, receipt: TreeBindReceipt = receipt(base, final),
        inventory: TreeBindDeclared<BaseInventory> = declared(base), evidence: VerifiedInventory = evidence(final), layout: AppLayout = this.layout,
    ): DirBindReceipt = DirBind.check(layout, receipt, inventory, evidence, rules, exceptions)

    fun stop(path: String, issue: DirPolicyIssue) = DirBindFinding(at(path), stop = issue)
}

/** Every application directory of the audited tree against the reviewed base. */
private class BindCases(private val lab: BindLab) {
    private val roots = TreeBindRoot.entries
    private fun sample(root: TreeBindRoot, layout: AppLayout = lab.layout("g0171" to "v1.2.11")) = Sample(lab, layout, root)
    private fun both(block: Sample.() -> Unit) = roots.forEach { sample(it).block() }

    private fun refuses(issue: DirBindIssue, vararg findings: DirBindFinding, action: () -> Any) {
        val e = lab.refusal<DirBindRejected>(action)
        check(e.issue == issue && e.findings == findings.toList()) { "expected $issue ${findings.toList()}, got $e ${e.findings}" }
        check("Lumen" !in e.message.orEmpty() && "/" !in e.message.orEmpty()) { "a path in the default text" }
    }

    private fun refuses(reason: String, action: () -> Any) =
        lab.refusal<IllegalArgumentException>(action).let { check(it.message == reason) { "expected '$reason', got $it" } }

    /** What was accepted is exactly the audited tree, and every value has its confirmed reason. */
    private fun Sample.confirmed(receipt: DirBindReceipt, final: Map<String, Node> = this.final) {
        val result = receipt.directories
        check(result.prefix == prefix && result.outcomes.map { it.directory } == directories)
        check(result.declarations().associate { it.relativePath to it.attributes } ==
            directories.associate { at(it.path) to final.getValue(at(it.path)).attributes })
        for (entry in result.outcomes) {
            val expected = if (at(entry.directory.path) in base) DirPolicyReason.Inherited(key.binding.baseArtifactSha256)
                else DirPolicyReason.Recipe(listOf("neutral:1"), emptySet())
            check((entry as DirPolicyEntry).reason == expected) { "unexpected reason" }
        }
    }

    val all = linkedMapOf<String, () -> Unit>(
        // Two makers, both slots of the Projector, arm32 and arm64.
        "inherited" to {
            for (pair in listOf("g0171" to "v1.2.11", "line000" to "v1.0.1", "other000" to "1.0.0.1")) for (root in roots) sample(root, lab.layout(pair)).run {
                val receipt = receipt()
                val passed = verify(receipt = receipt)
                confirmed(passed)
                check(passed.tree === receipt && passed.undecided == listOf(at(OVERLAYS)))
                check(passed.directories.declarations().single { it.relativePath == at(INPUT) }.attributes == old)
                // A rule may repeat the base. Another value in it is a conflict, not a correction.
                confirmed(verify(rules = rules + DirPolicyRule(INPUT, old.mode, null, null, null, "neutral:2")))
                refuses(DIRECTORIES, stop(INPUT, DirPolicyIssue.CONFLICT)) {
                    verify(rules = rules + DirPolicyRule(INPUT, "0755", null, null, null, "neutral:2"))
                }
            }
        },
        // Each directory and field on its own: inherited values, stated values and the keyboard under another name.
        "different" to {
            both {
                for (directory in directories) for ((field, change) in otherValue) {
                    val path = at(directory.path)
                    refuses(DIRECTORIES, DirBindFinding(path, different = setOf(field))) { verify(final = final.with(path, change)) }
                }
                // Resetting an existing directory to the norm is a change like any other.
                refuses(DIRECTORIES, DirBindFinding(at(INPUT), different = DirPolicyField.entries.toSet())) {
                    verify(final = final.with(at(INPUT)) { dirPolicyNorm })
                }
                // Every fault is named at once.
                refuses(DIRECTORIES, DirBindFinding(at(INPUT), different = setOf(UID)), DirBindFinding(at(HOME), different = setOf(MODE, GID))) {
                    verify(final = final.with(at(INPUT)) { it.copy(uid = 0) }.with(at(HOME)) { it.copy(mode = "0755", gid = 0) })
                }
            }
        },
        "unconfirmed" to {
            both {
                // The tree agrees with the proposal in every field, and it is still only a proposal.
                val normal = final.with(at(HOME)) { dirPolicyNorm }
                refuses(DIRECTORIES, DirBindFinding(at(HOME), unconfirmed = DirPolicyField.entries.toSet())) {
                    verify(final = normal, rules = rules(HOME) { null })
                }
                refuses(DIRECTORIES, *fresh.map { DirBindFinding(at(it), unconfirmed = DirPolicyField.entries.toSet()) }.toTypedArray()) {
                    verify(final = fresh.fold(final) { tree, path -> tree.with(at(path)) { dirPolicyNorm } }, rules = emptyList())
                }
                val silent = rules(HOME) { it.copy(uid = null, label = null) }
                refuses(DIRECTORIES, DirBindFinding(at(HOME), unconfirmed = setOf(UID, LABEL))) {
                    verify(final = normal.with(at(HOME)) { it.copy(mode = stated.mode, gid = stated.gid) }, rules = silent)
                }
                refuses(DIRECTORIES, DirBindFinding(at(HOME), unconfirmed = setOf(UID, LABEL), different = setOf(MODE, GID))) {
                    verify(final = normal, rules = silent)
                }
                // The values are right here too, but nobody established them.
                refuses(DIRECTORIES, stop(HOME, DirPolicyIssue.OPEN_CONDITION)) { verify(rules = rules(HOME) { it.copy(open = setOf("neutral")) }) }
                refuses(DIRECTORIES, stop(HOME, DirPolicyIssue.SYMBOLIC_LABEL)) { verify(rules = rules(HOME) { it.copy(label = "{LABEL}") }) }
                val moved = base - at(KEYBOARD)
                refuses(DIRECTORIES, stop(KEYBOARD, DirPolicyIssue.NEEDS_DECISION)) { verify(base = moved) }
                refuses("rule outside application directories") { verify(rules = rules + rules.first().copy(path = OVERLAYS)) }
            }
        },
        "exception" to {
            both {
                val special = ImageAttributes("0711", 0, 0, stated.label)
                val exceptions = DirPolicyExceptions.of(planner, listOf(DirPolicyException("g0171", HOME, special, "neutral", digest("neutral"))))
                val changed = final.with(at(HOME)) { special }
                check(verify(final = changed, rules = rules(HOME) { null }, exceptions = exceptions).directories.outcomes
                    .single { it.directory.path == HOME }.let { (it as DirPolicyEntry).reason is DirPolicyReason.Exception })
                refuses(DIRECTORIES, DirBindFinding(at(HOME), different = setOf(MODE, GID))) {
                    verify(rules = rules(HOME) { null }, exceptions = exceptions)
                }
            }
        },
        "type" to {
            both {
                for (node in listOf(file(at(HOME)), link("LumenTvInput"))) {
                    refuses(DIRECTORIES, stop(HOME, DirPolicyIssue.BASE_NOT_DIRECTORY)) { verify(base = base + (at(HOME) to node)) }
                }
                for (kind in Kind.entries - Kind.DIRECTORY) refuses(CENSUS) {
                    verify(evidence = evidence(final).run { copy(nodes = nodes.map { if (it.relativePath == at(HOME)) it.copy(kind = kind) else it }) })
                }
            }
            // The bind refuses these two earlier, because the application file is gone as well.
            sample(TreeBindRoot.BELOW).run {
                val gone = final - at("$HOME/LumenHome.apk") - at(HOME)
                refuses(DIRECTORIES, stop(HOME, DirPolicyIssue.NOT_IN_IMAGE)) { verify(final = gone) }
                refuses(DIRECTORIES, stop(HOME, DirPolicyIssue.NOT_DIRECTORY)) { verify(final = gone + (at(HOME) to link("LumenSetup"))) }
            }
        },
        "inventory" to {
            both {
                val receipt = receipt()
                fun refused(inventory: TreeBindDeclared<BaseInventory>) = refuses(INVENTORY) { verify(receipt = receipt, inventory = inventory) }
                val whole = declared(base)
                verify(receipt = receipt, inventory = whole.copy(body = whole.body.copy(entries = whole.body.entries.reversed())))
                // Without its row the inherited directory would look new. Every other missing row counts the same.
                for (path in base.keys) refused(declared(base - path))
                refused(declared(emptyMap()))
                refused(declared(base.with(at(INPUT)) { stated }))
                refused(declared(base + (at("etc/\uD800") to file("x"))))

                // Another version of the same model, as it is and under the key of this run.
                val foreign = sample(root, lab.layouts.first { it.pair.first == key.model && it.pair.second != key.stock })
                val rows = foreign.base.with(at(INPUT)) { it.copy(mode = "0700") }
                refused(foreign.declared(rows))
                refused(declared(rows))
                val b = key.binding
                val bindings = listOf(b.copy(layoutId = digest("x")), b.copy(baseArtifactSha256 = digest("x")), b.copy(partition = "vendor"))
                for (other in listOf(key.copy(model = "x"), key.copy(stock = "x"), key.copy(sourceId = "x")) + bindings.map { key.copy(binding = it) })
                    refused(whole.copy(key = other))
                for (other in bindings) refused(whole.copy(body = whole.body.copy(binding = other)))
                // Even a reviewed description must not name a path twice.
                val twice = whole.copy(body = whole.body.copy(entries = whole.body.entries + Entry(at(INPUT), folder())))
                refuses(INVENTORY) {
                    verify(receipt = receipt.copy(review = receipt.review.copy(inventorySha256 = TreeBindDigest.inventory(twice))), inventory = twice)
                }
            }
        },
        "receipt" to {
            both {
                val receipt = receipt()
                refuses(NO_TREE) { verify(receipt = receipt.copy(checked = receipt.checked.copy())) }
                // The same assignments of another model do not make its receipt usable.
                val sibling = AppLayout.resolve(planner, "twin000", key.stock)
                check(sibling.entries == layout.entries)
                refuses(PAIR) { verify(receipt = receipt, layout = sibling) }
                // Same pair and same places, another revision of a component.
                val revised = AppLayout.resolve(planner, "g0171", key.stock, revisions = mapOf(layout.declaration.profile.capabilities.component to 2))
                check(revised.entries == layout.entries)
                refuses("foreign directory layout") { verify(receipt = receipt, layout = revised) }
                fun relabelled(key: TreeBindKey) = refuses(PAIR) {
                    verify(receipt = receipt.copy(review = receipt.review.copy(key = key)), inventory = declared(base).copy(key = key))
                }
                relabelled(key.copy(model = "twin000"))
                relabelled(key.copy(stock = "x"))
                relabelled(key.copy(binding = key.binding.copy(baseArtifactSha256 = digest("x"))))
                // A review row that names another source than the inventory it describes.
                refuses(INVENTORY) { verify(receipt = receipt.copy(review = receipt.review.copy(key = key.copy(sourceId = "x")))) }
            }
        },
        "evidence" to {
            both {
                val receipt = receipt()
                val e = evidence(final)
                fun given(evidence: VerifiedInventory) = verify(receipt = receipt, evidence = evidence)
                refuses(CENSUS) { given(e.copy(nodes = e.nodes.filter { it.relativePath != at("etc/keep") })) }
                refuses(CENSUS) { given(e.copy(nodes = e.nodes + VerifiedNode(at("etc/more"), Kind.REGULAR, 0uL))) }
                refuses("duplicate image node") { given(e.copy(nodes = e.nodes + e.nodes.last())) }
                refuses("foreign base evidence") { given(e.copy(binding = e.binding.copy(baseArtifactSha256 = digest("x")))) }
                refuses("foreign directory layout") { given(e.copy(binding = e.binding.copy(layoutId = digest("x")))) }
                val label = stated.label!!.split(':')[2]
                refuses(DIRECTORIES, *fresh.map { stop(it, DirPolicyIssue.TYPE_NOT_ALLOWED) }.toTypedArray()) {
                    given(e.copy(resolvedSelinuxTypes = e.resolvedSelinuxTypes - label))
                }
            }
        },
        "root" to {
            both {
                refuses(SYSTEM_ROOT) { verify(base = base - at("app") - at("priv-app") - at(INPUT)) }
                // One slot is enough to tell, the missing one is then new and shared.
                check(verify(base = base - at("priv-app")).undecided == listOf(at("priv-app"), at(OVERLAYS)))
            }
            val inside = TreeBindRoot.BELOW.prefix
            sample(TreeBindRoot.BELOW).run { refuses(SYSTEM_ROOT) { verify(final = final + ("app" to folder())) } }
            // The bind accepts applications beside the system directory of this base, where Android would not look.
            sample(TreeBindRoot.PARTITION).run {
                val slots = listOf("app", "priv-app")
                val whole = base - slots.toSet() - INPUT + (slots.map { dirPolicyKey(inside, it) } + inside).associateWith { folder() }
                refuses(SYSTEM_ROOT) { verify(base = whole, final = whole + final) }
                refuses(SYSTEM_ROOT) { verify(base = base + whole, final = base + whole + final) }
            }
        },
        // Not decided here and not hidden either.
        "shared" to {
            both {
                val stock = base + (at(OVERLAYS) to folder())
                check(verify(base = stock).undecided.isEmpty())
                check(verify(base = stock, final = final.with(at("app")) { it.copy(mode = "0777") }).undecided == listOf(at("app")))
            }
        },
        "pairs" to {
            for (layout in lab.layouts) for (root in roots) sample(root, layout).run {
                confirmed(verify())
                val last = directories.last { it.place == DirPolicyPlace.OWN }.path
                refuses(DIRECTORIES, DirBindFinding(at(last), different = setOf(MODE))) { verify(final = final.with(at(last)) { it.copy(mode = "0700") }) }
            }
        },
    )
}

/** Decide the attributes of new application directories or stop, see [PolicyCases], and confirm every one of the audited tree against its base. */
fun main(args: Array<String>) {
    require(args.size == 3) { "expected registry, scratch parent and selection" }
    val lab = BindLab(Path.of(args[0]), Path.of(args[1]))
    val cases = together(PolicyCases(lab).all, BindCases(lab).all)
    val passed = lab.run(cases, args[2])
    GateReceipt.asked()?.write(cases.keys, passed)
}
