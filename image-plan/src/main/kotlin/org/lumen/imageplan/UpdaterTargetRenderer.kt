// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.security.MessageDigest
import java.util.HexFormat
import java.util.Locale

/** Pure renderer for the three pinned F2 Target specifications. No product I/O. */
internal object UpdaterTargetRenderer {
    data class SnapshotFact(val wireId: String, val compressed: Boolean)
    private const val common = "070c1d7a0b5515fd71aa2447cf24f9a53420f44e473bbce455b1e0da00430423"
    private val byRecipe = mapOf(
        "012f1d3547e4f174e7954d9809d8208acf21bfb7e86939573b802346ba1c69d5" to "521639901cee15e74d75f733d4f6507e70d44b1badbd79161b790f168aa7710b",
        "23988bea4e0f1e1ea055d0609bc212b5c6a81a190c8d7867bf114a41661351fb" to common,
        "41e11f06cbf5f0c896758da289736e2c0ed12a56462a6a4e31168a8a3d54c1cd" to common,
        "80f238c0416428923468d251dc0d2bebdb31da1b349a61b87d7a34451947d59c" to common,
        "a124ce1541aafb3fe34d720bd149cd884c83ce932e634dd2393fdaa98db67c32" to common,
        "df4df6db4ac45f85592eac1019c5e58c0464ad14980985ddd8dbad769bddb642" to "145a7292a421bcd5458712b76384d482125d7e0bf719e7f219fa0f10b310ef65",
    )
    private val name = Regex("[a-z][a-z0-9_]*")
    private val text = Regex("[A-Za-z0-9._/:-]+")
    private val bool = Regex("true|false")
    private val wire = Regex("[A-Za-z0-9._-]{1,30}")
    private val spaces = Regex(" +")
    private val enumFields = setOf("versions", "channels", "dir", "install", "checks")
    private val booleanFields = setOf("dsu_handover", "hide_without_device")

    fun render(id: String, spec: ByteArray, snapshots: List<SnapshotFact>): ByteArray {
        val expected = requireNotNull(byRecipe[id]) { "Unknown Updater F2 recipe" }
        val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(spec))
        require(digest == expected) { "Wrong Target specification for recipe" }
        return renderAdmitted(spec.toString(Charsets.UTF_8), snapshots).toByteArray(Charsets.UTF_8)
    }

    internal fun renderAdmitted(spec: String, snapshots: List<SnapshotFact>): String {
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
                field == "checks_from" -> {
                    require(args.size == 2 && text.matches(args[0]) && name.matches(args[1]))
                    listOf(args[0], args[1].uppercase(Locale.ROOT))
                }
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
