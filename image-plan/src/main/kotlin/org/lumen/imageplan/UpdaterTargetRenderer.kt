// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.util.Locale

/** Makes the class Target of the updater out of the target.spec of an app, see apps/updater/README.md. */
internal object UpdaterTargetRenderer {
    data class SnapshotFact(val wireId: String, val compressed: Boolean)
    private val name = Regex("[a-z][a-z0-9_]*")
    private val text = Regex("[A-Za-z0-9._/:-]+")
    private val bool = Regex("true|false")
    private val wire = Regex("[A-Za-z0-9._-]{1,30}")
    private val spaces = Regex(" +")
    private val enumFields = setOf("versions", "channels", "dir", "install", "checks")
    private val booleanFields = setOf("dsu_handover", "hide_without_device")

    fun render(spec: String, snapshots: List<SnapshotFact>): String {
        val template = TargetTemplate
        val docs = mutableListOf<String>()
        val outputCalls = mutableListOf<String>()
        val pendingNotes = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var channel: String? = null
        fun download(file: String) = if (channel == null) {
            template.downloadDefaultPrefix + file + template.downloadDefaultSuffix
        } else {
            template.downloadChannelPrefix + file + template.downloadChannelSuffix
        }
        spec.lineSequence().forEachIndexed { index, line ->
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val field = line.substringBefore(" ")
            val rest = line.substringAfter(" ", "")
            require(!line.any { it.code < 32 }) { "Invalid Target specification line ${index + 1}" }
            when (field) {
                "doc" -> { require(outputCalls.isEmpty()); docs += rest; return@forEachIndexed }
                "note" -> { require(rest.isNotEmpty()); pendingNotes += rest; return@forEachIndexed }
            }
            require(seen.add(field)) { "Duplicate Target specification field" }
            val args = rest.trim().takeIf(String::isNotEmpty)?.split(spaces).orEmpty()
            fun one(pattern: Regex): String {
                require(args.size == 1 && pattern.matches(args.single())) { "Invalid Target specification argument" }
                return args.single()
            }
            if (field == "channel_tag") {
                require(outputCalls.isEmpty() && pendingNotes.isEmpty())
                channel = one(text)
                return@forEachIndexed
            }
            val fmt = requireNotNull(template.calls[field]) { "Unsupported Target field" }
            val substitution = when {
                field in enumFields -> listOf(one(name).uppercase(Locale.ROOT))
                field in booleanFields -> listOf(one(bool))
                field == "default_manifest" -> listOf(download(one(text)))
                field == "beta" -> {
                    require(args.size == 2 && args.all(text::matches))
                    listOf(args[0], download(args[1]))
                }
                field == "compressed_snapshots" -> {
                    require(one(text) == "ota.conf")
                    val wires = snapshots.filter(SnapshotFact::compressed).map(SnapshotFact::wireId)
                    require(snapshots.isNotEmpty() && snapshots.all { wire.matches(it.wireId) }) { "Missing/invalid snapshot authority" }
                    require(snapshots.map(SnapshotFact::wireId).distinct().size == snapshots.size) { "Duplicate snapshot identity" }
                    require(wires.isNotEmpty()) { "Empty compressed snapshot set" }
                    listOf(wires.sorted().joinToString(", ") { "\"$it\"" })
                }
                else -> listOf(one(text))
            }
            pendingNotes.forEach { outputCalls += template.notePrefix + it }
            pendingNotes.clear()
            outputCalls += template.callPrefix + String.format(Locale.ROOT, fmt, *substitution.toTypedArray())
        }
        require(pendingNotes.isEmpty() && docs.isNotEmpty() && outputCalls.isNotEmpty())
        return buildString {
            append(template.head)
            docs.forEach { doc ->
                require("*/" !in doc)
                if (doc.isEmpty()) append(template.docBlank)
                else append(template.docPrefix).append(doc.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append(template.docSuffix)
            }
            append(template.classHead)
            channel?.let { append(template.channelPrefix).append(it).append(template.channelSuffix) }
            append(template.buildHead)
            outputCalls.forEach { append(it).append(10.toChar()) }
            append(template.buildTail)
        }
    }
}
