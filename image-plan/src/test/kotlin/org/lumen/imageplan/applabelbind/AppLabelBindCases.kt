// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.applabelbind

import java.nio.file.Files
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.Placement
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.applabelbind.AppLabelIssue.*
import org.lumen.imageplan.applabelbind.AppLabelVerdict.*
import org.lumen.imageplan.bind.BindLab
import org.lumen.imageplan.bind.BindPair
import org.lumen.imageplan.bind.adding
import org.lumen.imageplan.bind.apps
import org.lumen.imageplan.bind.census
import org.lumen.imageplan.bind.file
import org.lumen.imageplan.bind.folder
import org.lumen.imageplan.bind.pair
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.DirPolicyField.*
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRejected

// Real pairs, app paths and declarations over neutral text files. No APK, image, real base or device policy.
private const val OTHER = "etc/neutral.conf"
private const val DECLARED = "u:object_r:system_file:s0"
private const val NEUTRAL = "u:object_r:neutral_other:s0"

private typealias ModelStock = Pair<String, String>

private fun labelled(label: String): (Placement) -> ImageAttributes = { ImageAttributes("0644", 0, 0, label) }
private fun only(app: String, change: ImageAttributes.() -> ImageAttributes): (Placement) -> ImageAttributes =
    { ImageAttributes("0644", 0, 0, DECLARED).let { sound -> if (it.app == app) sound.change() else sound } }

/** What stands between the audit and the documents today. It looks up the type only. */
private fun writerAccepts(receipt: TreeBindReceipt, types: Set<String>) {
    val tree = checkNotNull(receipt.checked.tree)
    val census = tree.entries.associate { it.path to it.node }.census(tree.binding, types)
    ImageMetadataWriter.renderAudited(census,
        ImageMetadataWriter.Declarations(census.binding, tree.entries.map { ImageMetadataWriter.Declaration(it.path, it.node.attributes) }), tree)
}

/** Declared app attributes against an audited neutral tree. */
private class LabelBindCases(private val lab: BindLab) {
    private val labels = lab.labels
    private val layout = lab.layout
    private val table: String = Files.readString(lab.table)
    /** The pairs whose recipe names neither owner nor label of a package. The table declares both for them. */
    private val open: Set<ModelStock> = lab.layouts.filter { layout -> layout.entries.all { it.attributes == ImageAttributes("0644", null, null, null) } }.map { it.pair }.toSet()
    /** The same table with a dash for each of them, which no pair of a table that is in use has: nobody declares anything about their packages. */
    private val undeclaring: AppLabels by lazy { table(*open.map { it to "-" }.toTypedArray()) }

    /** One changed file of the base and the apps, with whatever [app] puts on them. */
    private fun prepare(layout: AppLayout = this.layout, otherLabel: String = NEUTRAL, partition: String = "system", app: (Placement) -> ImageAttributes): BindPair {
        val folder = folder(ImageAttributes("0755", 0, 0, otherLabel))
        val owner = ImageAttributes("0640", 1000, 1001, otherLabel)
        val before = mapOf("" to folder, "etc" to folder, OTHER to file("before\n", owner))
        return BindPair(lab, layout, before, (before + (OTHER to file("after\n", owner))).adding(apps(layout, attributes = app), folder), partition = partition)
    }

    /** The table with other labels for some pairs. */
    private fun table(vararg changed: Pair<ModelStock, String>): AppLabels = AppLabels.parse(lab.planner.registry, changed.fold(table) { text, (pair, label) ->
        val row = text.lines().single { it.startsWith("${pair.first}\t${pair.second}\t") }
        text.replace("$row\n", "${pair.first}\t${pair.second}\t$label\n")
    })

    private fun refuse(issue: AppLabelIssue, app: String? = null, action: () -> Unit): AppLabelRejected {
        val failure = lab.refusal<AppLabelRejected>(action)
        check(failure.issue == issue && failure.app == app) { "expected $issue $app, got $failure" }
        check('/' !in failure.message.orEmpty()) { "a path in the default text" }
        return failure
    }

    private fun contradicts(receipt: TreeBindReceipt, vararg expected: AppLabelContradiction, labels: AppLabels = this.labels, layout: AppLayout = this.layout) {
        val failure = refuse(CONTRADICTION) { AppLabelBind.bind(labels, layout, receipt) }
        check(failure.contradictions == expected.toList()) { "${failure.contradictions}" }
    }

    val all = linkedMapOf<String, () -> Unit>(
        // Every pair of the registry through the existing chain. The outcome of a pair follows from its declarations alone.
        "registry" to {
            val undeclared = mutableMapOf<Set<DirPolicyField>, Int>()
            val unconfirmed = mutableSetOf<ModelStock>()
            for (layout in lab.layouts) {
                val receipt = prepare(layout, app = labelled(DECLARED)).receipt()
                AppLabelBind.bind(labels, layout, receipt).let { all ->
                    all.requireDeclared()
                    check(all.rows.all { it.undeclared.isEmpty() && it.actual == ImageAttributes("0644", 0, 0, DECLARED) } && all.rows.size == layout.entries.size)
                }
                val result = AppLabelBind.bind(undeclaring, layout, receipt)
                check(result.rows.map { it.app to it.path } == layout.entries.map { it.app to it.path } && result.receipt === receipt)
                check(result.devicePolicy == AppLabelDevicePolicy.NOT_TESTED && "device-policy=NOT_TESTED authorization=NOT_GRANTED" in result.summary())
                check(result.rows.size + result.otherNodes == receipt.checked.nodes)
                for (row in result.rows) undeclared.merge(row.undeclared, 1, Int::plus)
                if (result.verdict == UNCONFIRMED) unconfirmed += layout.pair
                check(runCatching { result.requireDeclared() }.isSuccess == (result.verdict == MATCHES_DECLARATION))
            }
            check(open.isNotEmpty() && unconfirmed == open) { "$unconfirmed" }
            check(undeclared.values.sum() == lab.layouts.sumOf { it.entries.size } && undeclared.keys == setOf(emptySet(), setOf(UID, GID, LABEL))) { "$undeclared" }
        },
        // The gap: the reviewed delta, its audit and the metadata writer all accept these labels for an open row.
        "same-type" to {
            val wrong = listOf("$DECLARED:c512,c768", "u:object_r:system_file:s1", "u:other_r:system_file:s0", "other_u:object_r:system_file:s0")
            for (label in wrong) {
                val app = layout.required.first()
                val receipt = prepare(app = only(app) { copy(label = label) }).receipt()
                writerAccepts(receipt, setOf("system_file", "neutral_other"))
                contradicts(receipt, AppLabelContradiction(app, LABEL, DECLARED, label))
            }
            for (app in layout.required) {
                contradicts(prepare(app = only(app) { copy(label = wrong.first()) }).receipt(), AppLabelContradiction(app, LABEL, DECLARED, wrong.first()))
            }
        },
        "other-type" to {
            val receipt = prepare(app = labelled(NEUTRAL)).receipt()
            writerAccepts(receipt, setOf("neutral_other"))
            contradicts(receipt, *layout.entries.map { AppLabelContradiction(it.app, LABEL, DECLARED, NEUTRAL) }.toTypedArray())
        },
        "foreign-pair" to {
            // Same apps at the same paths, so only the identity of the layout or the declared label separates the two.
            val (one, two) = lab.layouts.filter { it.pair !in open }.groupBy { it.entries.map { e -> e.app to e.path } }.values.first { it.size > 1 }
            val mine = "u:object_r:neutral_one:s0"
            val theirs = "u:object_r:neutral_two:s0"
            val both = table(one.pair to mine, two.pair to theirs)
            val receipt = prepare(one, app = labelled(mine)).receipt()
            check(AppLabelBind.bind(both, one, receipt).verdict == MATCHES_DECLARATION)
            refuse(LAYOUT) { AppLabelBind.bind(both, two, receipt) }
            // A receipt that only claims to be about the other pair.
            val key = receipt.review.key
            val claimed = receipt.copy(review = receipt.review.copy(key = key.copy(model = two.pair.first, stock = two.pair.second)))
            refuse(LAYOUT) { AppLabelBind.bind(both, two, claimed) }
            refuse(PAIR) { AppLabelBind.bind(both, one, claimed) }
            // The tree of this pair with the label that is right for the other one.
            contradicts(prepare(one, app = labelled(theirs)).receipt(), labels = both, layout = one,
                expected = one.entries.map { AppLabelContradiction(it.app, LABEL, mine, theirs) }.toTypedArray())
        },
        // Missing declarations stay missing, whatever the tree says about them.
        "undeclared" to {
            for (layout in lab.layouts.filter { it.pair in open }) for (label in listOf(DECLARED, NEUTRAL)) {
                val receipt = prepare(layout) { ImageAttributes("0644", 0, 2000, label) }.receipt()
                // With the table as it is the declared owner and label count for these rows too, and each one alone.
                contradicts(receipt, layout = layout, expected = layout.entries.flatMap { entry ->
                    listOfNotNull(AppLabelContradiction(entry.app, GID, "0", "2000"), AppLabelContradiction(entry.app, LABEL, DECLARED, label).takeIf { label != DECLARED }) }.toTypedArray())
                val result = AppLabelBind.bind(undeclaring, layout, receipt)
                check(result.verdict == UNCONFIRMED && result.rows.all { it.undeclared == setOf(UID, GID, LABEL) && it.actual.label == label })
                val failure = lab.refusal<IllegalStateException> { result.requireDeclared() }
                check("UNCONFIRMED" in failure.message.orEmpty()) { "$failure" }
            }
            // Declared owner, open label. The owner still counts, the label does not become the usual one.
            val unlabelled = table(layout.pair to "-")
            val result = AppLabelBind.bind(unlabelled, layout, prepare(app = labelled(DECLARED)).receipt())
            check(result.verdict == UNCONFIRMED && result.rows.all { it.undeclared == setOf(LABEL) })
            check("undeclared=LABEL:${layout.entries.size} " in result.summary()) { result.summary() }
            val app = layout.required.last()
            contradicts(prepare(app = only(app) { copy(uid = 1000) }).audited(), AppLabelContradiction(app, UID, "0", "1000"), labels = unlabelled)
        },
        // The bind refuses these first. A receipt of the audit alone must not get past the declaration either.
        "owner-and-mode" to {
            val app = layout.required.first()
            val wrong = listOf<Pair<ImageAttributes.() -> ImageAttributes, AppLabelContradiction>>(
                Pair({ copy(mode = "0600") }, AppLabelContradiction(app, MODE, "0644", "0600")),
                Pair({ copy(uid = 1000) }, AppLabelContradiction(app, UID, "0", "1000")),
                Pair({ copy(gid = 2000) }, AppLabelContradiction(app, GID, "0", "2000")))
            for ((change, contradiction) in wrong) {
                val failure = runCatching { prepare(app = only(app, change)).receipt() }.exceptionOrNull()
                check(failure is TreeBindRejected && failure.issue == TreeBindIssue.CHANGE_ATTRIBUTES) { "$failure" }
                contradicts(prepare(app = only(app, change)).audited(), contradiction)
            }
            contradicts(prepare(app = only(app) { ImageAttributes("0600", 1000, 2000, NEUTRAL) }).audited(),
                *(wrong.map { it.second } + AppLabelContradiction(app, LABEL, DECLARED, NEUTRAL)).toTypedArray())
        },
        "receipt" to {
            val sound = prepare(app = labelled(DECLARED))
            val receipt = sound.receipt()
            refuse(NO_TREE) { AppLabelBind.bind(labels, layout, receipt.copy(checked = receipt.checked.copy())) }
            val key = receipt.review.key
            val elsewhere = receipt.review.copy(key = key.copy(binding = key.binding.copy(baseArtifactSha256 = digest("another base"))))
            refuse(BINDING) { AppLabelBind.bind(labels, layout, receipt.copy(review = elsewhere)) }
            refuse(PARTITION) { AppLabelBind.bind(labels, layout, prepare(partition = "product", app = labelled(DECLARED)).audited()) }
            val (app, path) = layout.entries.last()
            refuse(MISSING_APP, app) { AppLabelBind.bind(labels, layout, sound.altered { this - path }.audited()) }
            refuse(MISSING_APP, app) {
                AppLabelBind.bind(labels, layout, sound.altered { this + (path to Node(Payload.Directory, getValue(path).attributes)) }.audited())
            }
        },
        // Other files and directories have no declaration in this register. They are counted, never confirmed.
        "scope" to {
            val results = listOf(NEUTRAL, "u:object_r:neutral_third:s0").map {
                AppLabelBind.bind(labels, layout, prepare(otherLabel = it, app = labelled(DECLARED)).receipt())
            }
            check(results.all { it.verdict == MATCHES_DECLARATION && it.otherNodes > 3 && "other=${it.otherNodes}:NOT_CHECKED" in it.summary() })
            check(results[0].rows == results[1].rows && results[0].rows.none { it.path == OTHER })
        },
    )
}

internal fun BindLab.labelBindCases() = LabelBindCases(this).all
