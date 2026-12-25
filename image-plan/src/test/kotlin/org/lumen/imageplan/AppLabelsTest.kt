// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Path
import org.lumen.imageplan.applabelbind.labelBindCases
import org.lumen.imageplan.bind.BindLab
import org.lumen.imageplan.bind.SYSTEM_FILE
import org.lumen.imageplan.bind.pair
import org.lumen.imageplan.bind.together
import org.lumen.tracks.gateproof.GateReceipt

private const val HOME_POLICY = "etc/sysconfig/z9x.xml"
private const val NO_ROW = "application row without owner or open label"
/** The recipes whose rows name neither owner nor label of a package. */
private val withoutOwner = setOf("hb", "play6")

/** Paths whose planned operation really names {LABEL}, from the operation digest and not from Placement.attributes. */
private fun claimed(planner: Planner, layout: AppLayout): Set<String> {
    val (profile, stock) = layout.declaration
    val placed = planner.plan(profile.id, stock).events.filter { it.enabled && it.action == "place" }
        .associate { it.item to it.output }
    return layout.entries.filter { placed[it.app] == digest("{sys}/${it.path}\t0644\t0\t0\t{LABEL}") }.map { it.path }.toSet()
}

/** The declaration of every build over every pair of the teaching registry. matrixCheck asks it about the real ones. */
private fun BindLab.declarations(): Map<String, () -> Unit> = buildMap {
    /** The number of apps, each of them with the label of the pair. */
    fun bound(layout: AppLayout): Int {
        val before = layout.entries.toList()
        val result = labels.bind(layout)
        val places = layout.entries.map { it.path }.toSet()
        val open = claimed(planner, layout)
        if (layout.declaration.profile.recipe in withoutOwner) check(open.isEmpty() && layout.entries.all { it.attributes == ImageAttributes("0644", null, null, null) })
        else check(open == places)
        check(result.keys == places && places.size == layout.entries.size && HOME_POLICY !in result)
        check(result.values.all { it == SYSTEM_FILE })
        check(labels.attributes(layout) == result.mapValues { ImageAttributes("0644", 0, 0, SYSTEM_FILE) })
        check(layout.entries == before) { "layout changed" }
        return result.size
    }
    for ((recipe, group) in layouts.groupBy { it.declaration.profile.recipe }.toSortedMap()) put("BIND $recipe") {
        println("BIND $recipe pairs=${group.size} applications=${group.sumOf { it.entries.size }} labelled=${group.sumOf(::bound)}")
    }
    put("BIND total") {
        val (none, some) = layouts.partition { it.declaration.profile.recipe in withoutOwner }
        val (completed, labelled) = listOf(none, some).map { group -> group.sumOf(::bound).also { check(it > 0 && it == group.sumOf { layout -> layout.entries.size }) } }
        println("BIND total pairs=${layouts.size} labelled=${labelled + completed}; of them without a word of the recipe pairs=${none.size} applications=$completed")
    }
}

/** What a declaration, or a row of a layout, is refused for. */
private fun BindLab.refusals(): Map<String, () -> Unit> = buildMap {
    fun refused(name: String, reason: String, action: () -> Unit) = check(put(name) { rejects(reason, action); refused++ } == null) { "repeated case $name" }
    /** The declaration without this pair. */
    fun without(pair: Pair<String, String>) = AppLabels { if (it.profile.id to it.stock == pair) null else SYSTEM_FILE }

    // A declared absence is never replaced by the label of another pair.
    refused("label withdrawn from g0082 v6.15.58", "no application label declared") {
        val withdrawn = without(layout.pair)
        check(withdrawn.bind(layouts.first { it.pair.first == layout.pair.first && it != layout }).values.toSet() == setOf(SYSTEM_FILE))
        withdrawn.bind(layout)
    }

    // hb and play6 name no owner and no label. Without a declaration such a row stays open, and the pairs beside it do not answer for it.
    put("pair without a declaration") {
        val unnamed = layouts.filter { it.declaration.profile.recipe in withoutOwner }
        check(unnamed.map { it.pair }.toSet() == setOf("ext4000" to "v1.0.1", "ext4000" to "v1.0.2", "hb000" to "v1.0.1", "hb000" to "v1.0.2"))
        for (target in unnamed) {
            val open = without(target.pair)
            rejects(NO_ROW) { open.bind(target) }
            rejects(NO_ROW) { open.attributes(target) }
            for (beside in unnamed - target) check(open.bind(beside) == labels.bind(beside))
            refused++
        }
    }

    // One foreign row in a real layout refuses all of it. AppLayout itself cannot produce these mixtures.
    val constructor = AppLayout::class.java.declaredConstructors.single { it.parameterCount == 3 }.apply { isAccessible = true }
    fun mixed(attributes: ImageAttributes, real: AppLayout): AppLayout {
        val entries = real.entries.toMutableList()
        entries[1] = entries[1].copy(attributes = attributes)
        return constructor.newInstance(real.declaration, entries, real.identity) as AppLayout
    }
    val unowned = layout("hb000" to "v1.0.1")
    for ((name, sound, foreign) in listOf(
        Triple("row without owner and label", layout, ImageAttributes("0644", null, null, null)),
        Triple("row with a closed label", layout, ImageAttributes("0644", 0, 0, "u:object_r:vendor_file:s0")),
        Triple("row with another uid", layout, ImageAttributes("0644", 1000, 0, "{LABEL}")),
        Triple("row without gid", layout, ImageAttributes("0644", 0, null, "{LABEL}")),
        Triple("row with another mode", layout, ImageAttributes("0600", 0, 0, "{LABEL}")),
        Triple("row with owner among rows without", unowned, ImageAttributes("0644", 0, 0, "{LABEL}")),
        Triple("row with a closed owner among rows without", unowned, ImageAttributes("0644", 0, 0, null)),
    )) refused(name, NO_ROW) {
        check(labels.bind(mixed(sound.entries[1].attributes, sound)) == labels.bind(sound))
        labels.bind(mixed(foreign, sound))
    }
}

/** Declare the label of every app of a pair or refuse the pair, and then hold an audited tree against what was declared. */
fun main(args: Array<String>) {
    require(args.size == 3) { "expected registry, scratch parent and selection" }
    val lab = BindLab(Path.of(args[0]), Path.of(args[1]))
    val cases = together(lab.declarations(), lab.refusals(), lab.labelBindCases())
    val passed = lab.run(cases, args[2])
    GateReceipt.asked()?.write(cases.keys, passed)
}
