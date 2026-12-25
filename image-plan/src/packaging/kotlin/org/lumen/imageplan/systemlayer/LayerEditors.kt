// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.OutputStream
import java.nio.file.Path
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.systemlayer.LayerIssue.PRIVILEGED

/**
 * One function that a row can name in the cell "by". The table of all of them is [LayerEditors].
 *
 * [sources] is how many inputs its row names, [value] whether it has a text (null: it may have one), [placed] whether the row gives
 * owner, mode and label of a file that may be new. With [asks] it is a CHECK: it refuses or it says nothing. With [many] a plan can
 * have it more than once.
 */
internal class LayerEditor private constructor(
    val word: String, val sources: IntRange, val value: Boolean?, val placed: Boolean, val asks: Boolean, val many: Boolean,
    /** What the first input gets if it is a text with words. */ val hands: LayerHands?, /** The files that it reads beside the one of the row. */ val files: (LayerRow) -> List<LayerFile>,
    /** What is wrong with the value of a row, known without a tree. */ val wrong: (LayerRow) -> String?,
    private val work: (LayerCall, LayerWords) -> Map<String, LayerMade>,
) {
    /** One without a text. Its function has no way to a word or a flag of the model, so nobody has to ask what it reads. */
    constructor(word: String, sources: IntRange = 0..0, value: Boolean? = false, placed: Boolean = false, asks: Boolean = false, many: Boolean = false,
                files: (LayerRow) -> List<LayerFile> = { emptyList() }, wrong: (LayerRow) -> String? = { null }, run: (LayerCall) -> Map<String, LayerMade>) :
        this(word, sources, value, placed, asks, many, null, files, wrong, { call, _ -> run(call) })

    /** One whose first input is a text with words. Its function gets what [hands] says and cannot ask for more. */
    constructor(word: String, sources: IntRange, value: Boolean? = false, asks: Boolean = false, many: Boolean = false,
                hands: LayerHands, files: (LayerRow) -> List<LayerFile> = { emptyList() }, run: (LayerCall, LayerGiven) -> Map<String, LayerMade>) :
        this(word, sources, value, false, asks, many, hands, files, { null }, { call, words -> run(call, hands.given(words, call.value)) })

    /** Gives what is different afterwards, by its path, which is the one of the row or lies below it. */
    fun run(call: LayerCall, words: LayerWords): Map<String, LayerMade> = work(call, words)
}

/** A file below the system directory that a function reads: the one of the [base], which no row may have changed, or what the rows before left there. */
internal data class LayerFile(val path: String, val base: Boolean = false)

/** The content of a made file. What [write] gives is not kept: it runs once for the digest and again for every file. */
internal class LayerContent(private val write: (OutputStream) -> Unit) {
    val size: Long
    val sha256: String

    init {
        val sha = MessageDigest.getInstance("SHA-256")
        var length = 0L
        write(object : OutputStream() {
            override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)
            override fun write(bytes: ByteArray, from: Int, count: Int) { sha.update(bytes, from, count); length += count }
        })
        size = length
        sha256 = HexFormat.of().formatHex(sha.digest())
    }

    constructor(bytes: ByteArray) : this({ it.write(bytes) })

    /** It has to be the same as the first time, because the base lies in files that are read again. */
    fun writeTo(out: OutputStream) {
        val again = DigestOutputStream(out, MessageDigest.getInstance("SHA-256"))
        write(again)
        layerNeed(HexFormat.of().formatHex(again.messageDigest.digest()) == sha256, LayerIssue.BASE_FILE, "a content is another one than before")
    }

    fun bytes(): ByteArray = java.io.ByteArrayOutputStream().also(::writeTo).toByteArray()
    fun decodeToString() = bytes().decodeToString()
}

/** What becomes of one path. */
internal sealed interface LayerMade {
    /** Without [attributes] the node keeps its own, and the path of the row gets the ones of the row. A new file elsewhere needs them. */
    class File(val content: LayerContent, val attributes: ImageAttributes? = null) : LayerMade { constructor(bytes: ByteArray) : this(LayerContent(bytes)) }
    data object Gone : LayerMade
}

/**
 * What an editor gets beside its words, which only [LayerGiven] has. The tree is the one that the rows before left. Every path is below the system directory,
 * "." is itself. What is not there, or is no file, is refused by the functions here and needs no check of its own.
 */
internal class LayerCall(
    val path: String, val sources: List<ByteArray>, /** Of the inputs, in the same order. */ val names: List<String>, val value: String?,
    val tools: LayerTools, /** The packages of the application plan, by their place. They are not in the tree. */ val apps: Map<String, Path>, private val tree: LayerTree,
) {
    val source get() = sources.single()
    /** Every path of the system directory. */ val paths: Set<String> get() = tree.nodes().keys
    fun node(path: String): Node? = tree.nodes()[path]
    fun bytes(path: String = this.path): ByteArray = tree.bytes(path)
    /** A file that no row has changed, compared with the records. For a package or something else that is too big for [bytes]. */
    fun file(path: String): Path = tree.file(path)
    /** A package or a module as the rows before left it. What a row made lies in a file only as long as the rows work, so no content may be made of it. */
    fun archive(path: String): Path = tree.archive(path)
    /** The files directly in a directory. */
    fun files(directory: String = path): List<String> = tree.directory(directory).let { tree.nodes() }.filter { (path, node) -> node.payload is Payload.Regular && path.startsWith("$directory/") && '/' !in path.substring(directory.length + 1) }.keys.toList()
    /** Every path of the partition with its node, for a question that reaches out of the system directory, which is [prefix]. */
    val whole: Map<String, Node> get() = tree.whole
    val prefix: String get() = tree.prefix
    /** What the base has at a path, whatever the rows did there since. */
    fun baseNode(path: String): Node? = tree.baseNode(path)
    fun baseBytes(path: String): ByteArray = tree.baseBytes(path)

    fun only(bytes: ByteArray): Map<String, LayerMade> = mapOf(path to LayerMade.File(bytes))
}

internal interface LayerTree {
    val prefix: String
    val whole: Map<String, Node>
    fun nodes(): Map<String, Node>
    /** Refuses a path that is no directory. */ fun directory(path: String)
    fun bytes(path: String): ByteArray
    fun file(path: String): Path
    /** The same as [file] in a tree that nothing changes. */ fun archive(path: String): Path = file(path)
    /** Only a tree that was made of a base has these. */
    fun baseNode(path: String): Node? = error("no base")
    fun baseBytes(path: String): ByteArray = error("no base")
}

/** Every editor by its word. The first ones are the five inputs of one call that writes both property files, see LayerWork. */
internal object LayerEditors {
    /** The list and the question together, so nothing comes after it. A recipe that places more lists behind its own has PRIV_LIST there and PRIV_ANSWERS at its end. */
    const val PRIV_APPS = "priv-apps"
    const val PRIV_LIST = "priv-list"
    const val PRIV_ANSWERS = "priv-answers"
    val props = listOf("props-edits", "props-model", "props-vendor", "props-more", "props-word")
    /** What the edits of the property files get: the statistics, the words of the rows props-word and those that the function has from the records. */
    val edits = LayerHands(LayerText.EDITS, setOf(LayerTerm.STATS_APPS), LayerEditProps.recorded, own = LayerHands.pairs(LayerText.EDITS, '\n'))
    /** The rows props-word as one value. */
    fun named(rows: List<LayerRow>): String? = rows.filter { it.editor == props.last() }.joinToString("\n") { it.value!! }.ifEmpty { null }
    private const val FRAMEWORK = "framework/framework-res.apk"
    private val framework = listOf(LayerFile(FRAMEWORK, base = true))
    private val anyList = Regex("((product|system_ext)/)?etc/(sysconfig|permissions)/[^/]+\\.xml")
    private val systemList = Regex("etc/(sysconfig|permissions)/[^/]+\\.xml")

    private val all: Map<String, LayerEditor> = listOf(
        part("props-edits", edits), part("props-model"), part("props-vendor"), part("props-more", edits),
        LayerEditor("props-word", value = true, many = true) { error("done in one call") },
        LayerEditor("first-start", 1..1) { it.only(it.tools.firstStart(it.bytes(), it.source)) },
        LayerEditor("boot-logger") { it.only(it.tools.bootLogger(it.bytes())) },
        LayerEditor("power-keys") { call -> layouts(call, call.tools::powerKeys) },
        LayerEditor("zip-empty") { it.only(LayerEdits.emptyZip(it.bytes())) },
        LayerEditor(PRIV_APPS, placed = true, files = { framework }) { call -> privileged(call).also { answers(call, mapOf(call.path to it)) }.let(call::only) },
        LayerEditor(PRIV_LIST, placed = true, files = { framework }) { call -> call.only(privileged(call)) },
        LayerEditor(PRIV_ANSWERS, asks = true, many = true, files = { framework }) { call -> answers(call, emptyMap()); emptyMap() },
        LayerEditor("props-play6", 3..3, value = true, hands = LayerEditorsPlay6.blockHands, files = { LayerEditorsPlay6.properties.map { LayerFile(it) } }, run = LayerEditorsPlay6::block),
        LayerEditor("props-block", 5..5, value = true, hands = LayerEditorsHb.blockHands, run = LayerEditorsHb::block),
        LayerEditor("model-code", value = true, many = true) { it.only(LayerEditScripts.model(it.bytes(), it.value!!)) },
        LayerEditor("bluetooth", placed = true, files = { listOf(LayerFile(LayerEditorsHb.BLUETOOTH, base = true)) }, run = LayerEditorsHb::bluetooth),
        LayerEditor("module-file", value = true, asks = true, files = { listOf(LayerFile(it.path!!, base = true)) }, run = LayerEditorsHb::module),
        LayerEditor("update-props", 1..1, value = true, asks = true, wrong = { LayerEditUpdate.unknown(it.value!!) }) { call -> LayerEditUpdate.channel(call.source, call.value!!); emptyMap() },
        LayerEditor("certificates", 1..1, asks = true) { call -> LayerEditUpdate.certificates(call.source); emptyMap() },
        LayerEditor("certificates-base", 1..1, asks = true) { call -> LayerEditUpdate.certificates(call.source, call.bytes()); emptyMap() },
        LayerEditor("add-on-list", 1..1, asks = true) { call -> LayerEditAddOnList.shape(call.source); emptyMap() },
        LayerEditor("input-line", 1..1, value = true, asks = true, many = true, run = LayerEditorsHb::line),
        LayerEditor("input-word", 1..1, value = true, asks = true, run = LayerEditorsHb::word),
        LayerEditor("contexts", value = true, asks = true, files = ::listed, run = LayerEditorsHb::contexts),
        LayerEditor("resume-key", value = true, files = { listOf(LayerFile("${it.path}/${LayerEditResume.LAYOUT}")) }, run = LayerEditorsPlay6::resume),
        LayerEditor("keystone", asks = true, files = { listOf(LayerFile(LayerEditMarks.Patch.KEYSTONE.path, base = true)) }) { LayerEditorsPlay6.patched(LayerEditMarks.Patch.KEYSTONE, it) },
        LayerEditor("services", value = true, asks = true, files = { listOf(LayerFile(LayerEditMarks.Patch.SERVICES.path, base = true)) }) { LayerEditorsPlay6.patched(LayerEditMarks.Patch.SERVICES, it) },
        LayerEditor("clear", value = true, run = LayerEditorsPlay6::clear),
        LayerEditor("image-contexts", value = true, asks = true, files = ::listed, run = LayerEditorsHb::contexts),
        LayerEditor(LayerEditorsPlay6.COMPILED, 1..1, value = true, placed = true, many = true, files = ::listed, run = LayerEditorsPlay6::compiled),
        LayerEditor("boot-files", value = true, asks = true, run = LayerEditorsPlay6::bootFiles),
        // New editors go here, one line for each.
        LayerEditor("unpack", value = null, run = LayerEditorsArm::unpack),
        LayerEditor("base-fixes", 3..4, many = true, files = { listOf(LayerFile(it.path!!, base = true)) }, run = LayerEditorsArm::fixes),
        LayerEditor("keep", 1..1, value = null, asks = true, many = true, files = { listOf(LayerFile(it.path!!, base = true)) + listed(it) }, run = LayerEditorsArm::keep),
        LayerEditor("oat-key", value = true, asks = true, files = { listOf(LayerFile(it.path!!, base = true)) }, run = LayerEditorsArm::compiled),
        LayerEditor("prop-lines", 1..1, hands = LayerEditorsArm.lineHands, run = LayerEditorsArm::propLines),
        LayerEditor("menu-keys") { call -> layouts(call, LayerEditMenuKeys::apply) },
        LayerEditor("add-on", 1..1, asks = true, run = LayerEditorsArm::addOn),
        LayerEditor("roles", value = true, asks = true, many = true, run = LayerEditorsArm::roles),
        LayerEditor("first-start-asked", 1..1, asks = true, many = true, run = LayerEditorsArm::start),
        LayerEditor("about-asked", asks = true, many = true, files = { listOf(LayerFile(LayerPlaces.SYSTEM_PROPS), LayerFile(LayerPlaces.PRODUCT_PROPS)) }, run = LayerEditorsArm::about),
        LayerEditor("boot-animation", 1..1, asks = true, run = LayerEditorsArm::animation),
        LayerEditor("public-asked", 2..2, value = true, asks = true, hands = LayerEditorsArm.publicHands, run = LayerEditorsArm::public),
        LayerEditor("model-props", 3..12, asks = true) { call -> LayerModelProps.check(call.names.zip(call.sources).toMap()); emptyMap() },
        LayerEditor("image-asked", 4..12, value = true, asks = true, many = true, hands = LayerEditorsArm.imageHands, run = LayerEditorsArm::image),
        LayerEditor("image-asked-tag", 3..3, value = true, asks = true, hands = LayerEditorsHb.imageHands, run = LayerEditorsArm::image),
        LayerEditor("image-asked-closed", 4..12, value = true, asks = true, many = true, hands = LayerEditorsArm.imageHands, run = LayerEditorsArm::imageClosed),
    ).associateBy { it.word }

    private fun part(word: String) = LayerEditor(word, 1..1) { error("done in one call") }
    private fun part(word: String, hands: LayerHands) = LayerEditor(word, 1..1, many = true, hands = hands) { _, _ -> error("done in one call") }

    /** The files that the value of a row names, with blanks between them. */
    private fun listed(row: LayerRow) = row.value?.split(' ').orEmpty().map { LayerFile(it) }

    /** Every one of them, for a question about all. */
    val every: Collection<LayerEditor> get() = all.values
    operator fun get(word: String): LayerEditor? = all[word]

    /** An editor of key layouts gets all of a directory and gives back the changed ones. */
    fun layouts(call: LayerCall, edit: (Map<String, ByteArray>) -> Map<String, ByteArray>): Map<String, LayerMade> {
        val layouts = call.files().filter { it.endsWith(".kl") }.associate { it.substringAfterLast('/') to call.bytes(it) }
        val changed = edit(layouts.mapValues { it.value.clone() })
        layerDemand(changed.isNotEmpty() && layouts.keys.containsAll(changed.keys)) { "another set of key layouts" }
        return changed.entries.associate { (name, after) -> "${call.path}/$name" to LayerMade.File(after) }
    }

    private fun lists(call: LayerCall, shape: Regex) = call.paths.filter(shape::matches).associateWith { call.bytes(it) }
    private fun permissions(call: LayerCall) = call.tools.privileged(call.file(FRAMEWORK))

    /** The list for the privileged packages of the plan. */
    private fun privileged(call: LayerCall): ByteArray = call.tools.privAppList(call.apps.filterKeys(LayerPlaces.privileged::matches), permissions(call), call.tools.privAppDenied(lists(call, systemList)))

    /** Whether every privileged app of the tree has its answers in the lists there and in [more]. */
    private fun answers(call: LayerCall, more: Map<String, ByteArray>) {
        val apps = call.paths.filter { LayerPlaces.privileged.matches(it) && it !in call.apps }.associateWith { call.archive(it) } + call.apps.filterKeys(LayerPlaces.privileged::matches)
        val missing = call.tools.privAppMissing(apps, lists(call, anyList) + more, permissions(call))
        layerNeed(missing.isEmpty(), PRIVILEGED, "${missing.size} answers missing, first ${missing.firstOrNull()}")
    }
}
