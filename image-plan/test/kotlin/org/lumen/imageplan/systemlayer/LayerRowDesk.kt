// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

internal fun String.bytes() = encodeToByteArray()

/** A model of which the tables say nothing but this. */
internal fun neutralModel(flags: Set<String> = emptySet(), words: Map<String, String> = emptyMap()) =
    LayerModel("neutral", "neutral", LayerGround("neutral", "0".repeat(64), "0".repeat(64), "neutral"), flags, words, mark = null, uuid = null, tag = null, epoch = null, budget = null, contexts = true)

/**
 * A neutral tree in memory and whatever else a row of a plan can reach. A case calls an editor by its word, as a build does it, so the function behind it is asked together with
 * the way to it: what the row, the tree, the base and the words of the model hand on.
 */
internal open class LayerRowDesk(scratch: Path) : LayerPackages(scratch) {
    var refused = 0
    /** Every path of the partition: the bytes of a file, a text that begins with -> for a link, null for a directory. */ val files = linkedMapOf<String, ByteArray?>("" to null, "system" to null)
    /** Of the nodes that do not have the plain ones. */ val attributes = mutableMapOf<String, ImageAttributes>()
    /** The packages of the plan by their place, which is below the system directory like the one of a file of the [base]. */ val apps = mutableMapOf<String, Path>()
    val base = mutableMapOf<String, ByteArray>()

    /** An empty tree for the next question of the same case. */
    fun clear() { files.keys.retainAll(setOf("", "system")); attributes.clear(); apps.clear(); base.clear() }

    /** With every directory above it. */
    fun put(path: String, bytes: ByteArray?) {
        path.indices.filter { path[it] == '/' }.forEach { files.putIfAbsent(path.substring(0, it), null) }
        files[path] = bytes
    }
    fun put(path: String, text: String) = put(path, text.bytes())

    fun call(path: String, value: String?, sources: List<Pair<String, ByteArray>> = emptyList()): LayerCall {
        val nodes = files.mapValues { (path, bytes) ->
            val link = bytes?.decodeToString()?.takeIf { it.startsWith("->") }
            Node(if (bytes == null) Payload.Directory else if (link != null) Payload.Symlink(link.drop(2)) else Payload.Regular(bytes.size.toLong(), digest(bytes)), attributes[path] ?: plain)
        }
        val tree = object : LayerTree {
            override val prefix = "system"
            override val whole = nodes
            override fun nodes() = nodes.filterKeys { it.startsWith("system/") }.mapKeys { it.key.removePrefix("system/") }
            override fun directory(path: String) = check(nodes().getValue(path).payload == Payload.Directory)
            override fun bytes(path: String) = files.getValue(if (path.startsWith("/")) path.drop(1) else "system/$path")!!
            override fun file(path: String) = this@LayerRowDesk.file(path.substringAfterLast('/'), bytes(path))
            override fun baseNode(path: String) = base[path]?.let { Node(Payload.Regular(it.size.toLong(), digest(it)), plain) }
            override fun baseBytes(path: String) = base.getValue(path)
        }
        return LayerCall(path, sources.map { it.second }, sources.map { it.first }, value, LayerTools.Real, apps, tree)
    }

    fun run(word: String, path: String, value: String? = null, vararg sources: Pair<String, ByteArray>, model: LayerModel = neutralModel(setOf("pub")), version: String = "1.2.3"): Map<String, LayerMade> {
        val editor = checkNotNull(LayerEditors[word]) { word }
        check(sources.size in editor.sources && (editor.value == null || editor.value == (value != null))) { word }
        return editor.run(call(path, value, sources.toList()), LayerWords(model, LayerValues("neutral", version, "202612170949", "a.b,c.d"))).also { check(!editor.asks || it.isEmpty()) { word } }
    }

    /** What an editor makes of the one file of its row. */
    fun text(word: String, path: String, value: String? = null, vararg sources: Pair<String, ByteArray>, model: LayerModel = neutralModel(setOf("pub"))): String =
        run(word, path, value, *sources, model = model).let { made -> check(made.keys == setOf(path)) { word }; made.text(path) }
    fun Map<String, LayerMade>.text(path: String) = (getValue(path) as LayerMade.File).content.decodeToString()

    /** What a question finds, read out of its refusal. That one counts all of it and names no more than eight. */
    fun problems(question: () -> Any): List<String> {
        val refusal = runCatching(question).exceptionOrNull() ?: return emptyList()
        val (count, named) = (refusal as? LayerEditRefused)?.message?.let(found::matchEntire)?.destructured ?: throw refusal
        return named.split("; ").also { check(it.size == minOf(count.toInt(), 8)) { refusal } }
    }

    /** The refusal and its cause, so that no case passes because of an unrelated check. */
    fun refuse(cause: String, action: () -> Any) {
        val e = runCatching(action).exceptionOrNull()
        check(e is LayerEditRefused && cause in e.message!!) { "expected a refusal about $cause, got $e" }
        refused++
    }

    private companion object {
        val plain = ImageAttributes("0644", 0, 0, "u:object_r:any:s0")
        val found = Regex("([0-9]+) problems, first (.*)", RegexOption.DOT_MATCHES_ALL)
    }
}

/** Runs the cases of [selection], each on a desk of its own, and gives their names for the reviewed list. */
internal fun <D : LayerRowDesk> layerRows(suite: String, cases: Map<String, D.() -> Unit>, scratch: Path, selection: String, desk: (Path) -> D): List<String> {
    val names = if (selection == "all") cases.keys.toList() else selection.split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: unknown case of $suite" }
    val own = Files.createTempDirectory(scratch.toRealPath(), "layer-")
    for (name in names) desk(Files.createDirectory(own.resolve(name))).let { cases.getValue(name)(it); println("$suite CASE $name OK refused=${it.refused}") }
    println("$suite CASES ${names.size}/${cases.size}")
    return names
}
