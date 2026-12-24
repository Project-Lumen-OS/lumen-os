// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.security.MessageDigest
import java.util.HexFormat

internal fun digest(bytes: ByteArray): String = HexFormat.of().formatHex(
    MessageDigest.getInstance("SHA-256").digest(bytes)
)
internal fun digest(text: String): String = digest(text.encodeToByteArray())

// Ownership and label are intended image metadata, never host chown or an inferred label.
internal data class ImageAttributes(val mode: String, val uid: Int?, val gid: Int?, val label: String?)
internal data class Placement(
    val app: String, val path: String, val origin: String, val attributes: ImageAttributes,
    val inputField: String, val comparisons: Int = 0
)

// Only these system-relative forms exist in the reviewed app graph. Match the complete
// digest of the destination fields (including mode), never expand an arbitrary template.
private fun destination(event: Event): Placement {
    val name = event.item
    require(name.matches(Regex("Lumen[A-Za-z0-9]+"))) { "unsafe application name" }
    val candidates = when {
        name == "LumenKeyboard" -> listOf("product/app/LeanbackIME/LeanbackIME.apk")
        name.endsWith("Overlay") -> listOf("product/overlay/$name.apk")
        else -> listOf("app/$name/$name.apk", "priv-app/$name/$name.apk")
    }
    val place = event.action == "place"
    val attr = if (place) ImageAttributes("0644", 0, 0, "{LABEL}") else ImageAttributes("0644", null, null, null)
    val path = requireNotNull(candidates.singleOrNull { relative ->
        val raw = if (place) "{sys}/$relative\t${attr.mode}\t${attr.uid}\t${attr.gid}\t${attr.label}"
            else "${attr.mode}\t{sys}/$relative"
        digest(raw) == event.output
    }) { "unrecognized app destination or attributes" }
    return Placement(name, path, event.origin, attr, event.input)
}

/** Resolve only the pinned app subtree. There is deliberately no command interpreter. */
internal class AppLayout private constructor(
    val declaration: Declaration, val entries: List<Placement>, val identity: String
) {
    val target = declaration.profile.capabilities.abi
    val required = entries.map { it.app }.toSet().let { placed -> declaration.profile.apps.build.filter { it in placed } }

    companion object {
        fun resolve(planner: Planner, model: String, stock: String,
                    store: StoreState = StoreState(null, null, emptySet()),
                    revisions: Map<Component, Int> = emptyMap(), variant: ImageVariant = ImageVariant.PUBLIC): AppLayout {
            val plan = planner.plan(model, stock, store, revisions, variant)
            val row = plan.declaration
            require(row.boundary != Boundary.HOLD && row.profile.routes.image != "none") { "held profile" }
            val p = row.profile
            val c = p.capabilities
            val expected = p.apps.placed(variant)
            val placed = linkedMapOf<String, Placement>()
            val active = plan.events.filter { it.enabled }
            require(expected.isNotEmpty() && active.filter { it.action == "require" }.map { it.item } == expected) {
                "incomplete requirements"
            }
            for (event in active) {
                val name = event.item
                when (event.action) {
                    "select", "target", "component", "review", "store", "require", "include", "inventory" -> Unit
                    "need", "listed" -> require(name in expected) { "missing required app" }
                    "place", "install" -> {
                        require(name in expected && name !in placed) { "placement conflict" }
                        placed[name] = destination(event)
                    }
                    "same" -> {
                        val previous = requireNotNull(placed[name]) { "comparison before placement" }
                        require(event.input == digest("{mn}/system/${previous.path}") && event.output == previous.inputField) {
                            "wrong comparison binding"
                        }
                        placed[name] = previous.copy(comparisons = previous.comparisons + 1)
                    }
                    else -> error("unsupported app event")
                }
            }
            require(placed.keys == expected.toSet() && placed.values.distinctBy { it.path }.size == expected.size) {
                "incomplete or conflicting app layout"
            }
            val inventory = active.last()
            require(inventory.action == "inventory" && inventory.item == c.fs &&
                inventory.input == placed.size.toString() && c.fs in setOf("ext4", "erofs")) { "wrong file system" }
            // Logical work identity, not permission to reuse prior outputs or a Gradle cache hit.
            val identity = digest(buildString {
                appendLine(listOf("app-layout-v1", model, stock, c.abi.system, c.abi.primary, c.fs,
                    p.hardware.platform, p.beta, row.boundary).joinToString("\t"))
                for (e in active) appendLine(listOf(e.action, e.item, e.input, e.output, e.guard, e.origin).joinToString("\t"))
            })
            return AppLayout(row, placed.values.toList(), identity)
        }
    }
}
