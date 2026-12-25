// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.SortedMap
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.imageplan.imagepolicy.PolicyFile
import org.lumen.imageplan.imagepolicy.PolicyScope
import org.lumen.imageplan.imagepolicy.PolicyTree
import org.lumen.imageplan.imagepolicy.PropertyFile
import org.lumen.imageplan.systemlayer.LayerIssue.*

/** The functions that compute a content. The build uses the [Real] ones, a test its own neutral ones. */
internal interface LayerTools {
    fun buildProps(system: ByteArray, product: ByteArray, inputs: LayerPropInputs): Pair<ByteArray, ByteArray>
    fun firstStart(product: ByteArray, settings: ByteArray): ByteArray
    fun powerKeys(layouts: Map<String, ByteArray>): Map<String, ByteArray>
    fun debloat(list: ByteArray, paths: Set<String>): Set<String>
    fun privileged(frameworkRes: Path): Set<String>
    fun privAppDenied(lists: Map<String, ByteArray>): Map<String, Set<String>>
    fun privAppList(apps: Map<String, Path>, privileged: Set<String>, denied: Map<String, Set<String>>): ByteArray
    fun privAppMissing(apps: Map<String, Path>, lists: Map<String, ByteArray>, privileged: Set<String>): List<String>
    fun editor(word: String): LayerEditor = LayerEditors[word]!!
    /** What a finished package says about itself. Null if it says nothing, and only a neutral one does not. */
    fun identity(apk: Path): PackageIdentity? = null
    /** What no image may be, out of the tables of the checkout. A neutral one has no such tables. */
    fun policy(files: LayerFiles): ImagePolicy = ImagePolicy.NONE

    object Real : LayerTools {
        override fun identity(apk: Path) = LayerManifest.identity(apk)
        override fun policy(files: LayerFiles) = ImagePolicy.load { files.read(LayerInput(it)) }
        override fun buildProps(system: ByteArray, product: ByteArray, inputs: LayerPropInputs) = LayerEditProps.build(system, product, inputs)
        override fun firstStart(product: ByteArray, settings: ByteArray) = LayerEditProps.firstStart(product, settings)
        override fun powerKeys(layouts: Map<String, ByteArray>) = LayerEditKeys.apply(layouts)
        override fun debloat(list: ByteArray, paths: Set<String>) = LayerEdits.debloat(list, paths)
        override fun privileged(frameworkRes: Path) = LayerEditApps.privileged(frameworkRes)
        override fun privAppDenied(lists: Map<String, ByteArray>) = LayerEditApps.denied(lists)
        override fun privAppList(apps: Map<String, Path>, privileged: Set<String>, denied: Map<String, Set<String>>) = LayerEditApps.list(apps, privileged, denied)
        override fun privAppMissing(apps: Map<String, Path>, lists: Map<String, ByteArray>, privileged: Set<String>) = LayerEditApps.missing(apps, lists, privileged)
    }
}

/**
 * The base that a layer changes. [prefix] is the system directory in the partition. [capable] are the files with a capability,
 * [apps] the package files by their place, which no row may touch. [tree] has the files of the base. Each one is compared with
 * its node before it is used, so the directory needs no trust of its own.
 */
internal class LayerBase(val prefix: String, val nodes: Map<String, Node>, val capable: Set<String>, val apps: Map<String, Path>, val tree: Path)

/** Files and links together, then directories. */
internal data class LayerCount(val files: Int, val directories: Int)

/**
 * What a layer makes of one base: every path that is different afterwards, with null for one that goes. [contents] has the content
 * of every file in [after] whose content the base does not have there. [unchanged] counts the rows that place what is there already.
 */
internal class LayerChange(val after: SortedMap<String, Node?>, val contents: Map<String, LayerContent>, val types: Set<String>, val unchanged: Int, before: Map<String, Node>) {
    val added = count(after.filterKeys { it !in before }.values)
    val removed = count(after.filterValues { it == null }.keys.map(before::getValue))
    val edited = count(after.filter { it.value != null && it.key in before }.values)

    /** The digest of the changed paths, sorted, one in each line. The review names it. */
    val pathsSha256 = paths(after.keys)

    private fun count(nodes: Collection<Node?>) = nodes.count { it?.payload == Payload.Directory }.let { LayerCount(nodes.size - it, it) }

    companion object {
        private fun paths(names: Collection<String>) = digest(names.joinToString("") { "$it\n" })
        /** The digest of no path at all. */
        val NONE = paths(emptyList())
    }
}

/**
 * Works out the change of one base in the order of the plan, in memory. Nothing is written and no row is left out: one that does
 * not fit the tree as the rows before it left it is a refusal. The packages are placed by the application plan, so a row may
 * not touch one of them or a directory above it.
 */
internal class LayerWork(private val plan: LayerPlan, private val inputs: LayerInputs, private val values: LayerValues, private val base: LayerBase, private val tools: LayerTools, private val policy: ImagePolicy) {
    private val now = base.nodes.toSortedMap()
    private val made = mutableMapOf<String, LayerContent>()
    private val gone = mutableSetOf<String>()
    private val types = base.nodes.values.map { LayerPlan.type(it.attributes) }.toSet() + plan.types
    private val above = base.apps.keys.flatMap { path -> generateSequence(path) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }.toSet() + ""
    private val words = LayerWords(plan.model, values)
    private val scope = PolicyScope(plan.recipe, plan.flags)

    /** The contents that somebody wanted to look into as a package, by their digest, each in a file of its own. They go when the rows are done. */
    private val written = mutableMapOf<String, Path>()

    /** The questions that the tree has answered since its last change. The same one has the same answer, so nobody works it out again. */
    private val answered = mutableSetOf<List<Any?>>()

    fun run(): LayerChange = try { rows() } finally { written.values.forEach { Files.delete(it); Files.delete(it.parent) } }

    private fun rows(): LayerChange {
        val props = plan.rows.filter { it.editor in LayerEditors.props }
        // Whatever writes the property files of a recipe, its name starts so.
        val written = plan.rows.lastOrNull { it.editor?.startsWith("props") == true }
        // No recipe has a row for the policy, so none can lose it.
        val settled = plan.rows.lastOrNull(::settles)
        for (row in plan.rows) {
            if (row.operation.changes) answered.clear() else if (row.operation == LayerOperation.CHECK && !answered.add(listOf(row.editor, row.path, row.inputs, row.value))) continue
            if (row.editor in LayerEditors.props) { if (row === props.first()) properties(props) } else step(row)
            if (row === written) values.sourceCommit?.let { release(row, it) }
            if (row === settled) states(row)
        }
        layerNeed(values.sourceCommit == null || written != null, EDIT, "${plan.recipe}.tsv: no row writes the property files, so nothing can name the commit of a release")
        written?.let(::statistics)
        forbidden()
        val after = (base.nodes.keys + now.keys).filter { base.nodes[it] != now[it] }.associateWith { now[it] }.toSortedMap()
        val contents = after.filter { (path, node) -> node?.payload is Payload.Regular && node.payload != base.nodes[path]?.payload }.mapValues { made.getValue(it.key) }
        val unchanged = plan.rows.count { it.attributes != null && at(it) !in after }
        return LayerChange(after, contents, plan.types, unchanged, base.nodes)
    }

    private fun at(path: String?) = if (path == null || path == ".") base.prefix else if (path.startsWith("/")) path.drop(1) else dirPolicyKey(base.prefix, path)
    private fun at(row: LayerRow) = at(row.path)
    /** The other way round, for a path below the system directory. */
    private fun below(path: String) = if (base.prefix.isEmpty()) path else path.removePrefix("${base.prefix}/")

    private fun step(row: LayerRow) {
        if (!row.operation.changes && row.operation != LayerOperation.CHECK) return condition(row)
        if (row.operation == LayerOperation.REMOVE && row.inputs.isNotEmpty()) return removal(row)
        val path = at(row)
        when (row.operation) {
            LayerOperation.DIRECTORY -> {
                val node = now[path]
                layerNeed(node == null || node.payload == Payload.Directory, NOT_A_DIRECTORY, row.where, path)
                val label = row.attributes!!.label ?: node?.attributes?.label ?: throw LayerRefused(LABEL, "${row.where}: a new directory without a label", path)
                put(row, path, Payload.Directory, typed(row, path, row.attributes.copy(label = label)))
            }
            LayerOperation.FILE -> place(row, path, LayerContent(inputs[row.input]))
            LayerOperation.EMPTY -> place(row, path, LayerContent(ByteArray(0)))
            LayerOperation.LABEL -> there(row, path).let { put(row, path, it.payload, typed(row, path, it.attributes.copy(label = row.value))) }
            LayerOperation.REMOVE -> { there(row, path); remove(row, inside(path)) }
            LayerOperation.APPEND -> rewrite(row, path, LayerContent(content(row, path) + inputs[row.input]))
            else -> edited(row, path)
        }
    }

    /** An editor sees the tree through one door and gives back only what changes. */
    private fun edited(row: LayerRow, path: String) {
        val editor = tools.editor(row.editor!!)
        val tree = object : LayerTree {
            override val prefix = base.prefix
            override val whole: Map<String, Node> get() = now
            private val own by lazy { now.filterKeys { it.isNotEmpty() && (base.prefix.isEmpty() || it.startsWith("${base.prefix}/")) }.mapKeys { if (base.prefix.isEmpty()) it.key else it.key.substring(base.prefix.length + 1) } }
            override fun nodes() = own
            override fun directory(path: String) = layerNeed(there(row, at(path)).payload == Payload.Directory, NOT_A_DIRECTORY, row.where, at(path))
            override fun bytes(path: String) = content(row, at(path))
            override fun file(path: String) = original(row, at(path))
            override fun archive(path: String) = archive(row, at(path))
            override fun baseNode(path: String) = base.nodes[at(path)]
            override fun baseBytes(path: String) = baseNode(path).let { layerNeed(it != null, NODE_MISSING, row.where, at(path)); original(row, at(path)) { input -> input.readNBytes(MAX_EDITED + 1) } }
        }
        if (!editor.placed) there(row, path)
        val apps = base.apps.mapKeys { if (base.prefix.isEmpty()) it.key else it.key.removePrefix("${base.prefix}/") }
        val call = LayerCall(row.path!!, row.inputs.map { inputs[it] }, row.inputs.map { it.name }, row.value?.let(words::fill), tools, apps, tree)
        val results = edit(row) { editor.run(call, words) }
        val inside = if (row.path == ".") "" else "${row.path}/"
        layerNeed(results.keys.all { it == row.path || it.startsWith(inside) } && (!editor.asks || results.isEmpty()) && (!editor.placed || results.keys == setOf(row.path)), EDIT, "${row.where}: ${editor.word} speaks about something else")
        for ((name, result) in results) {
            val target = at(name)
            when (result) {
                LayerMade.Gone -> { there(row, target); remove(row, inside(target)) }
                is LayerMade.File -> when {
                    editor.placed -> place(row, target, result.content)
                    result.attributes == null -> rewrite(row, target, result.content)
                    else -> { file(row, target); made[target] = result.content; put(row, target, Payload.Regular(result.content.size, result.content.sha256), typed(row, target, result.attributes)) }
                }
            }
        }
    }

    /** One call edits both property files. The first two rows name them. */
    private fun properties(rows: List<LayerRow>) {
        val (system, product) = rows
        val (edits, model, vendor, more) = LayerEditors.props
        fun input(kind: String) = rows.filter { it.editor == kind }.map { inputs[it.input] }
        val before = content(system, at(system)) to content(product, at(product))
        val given = LayerPropInputs(input(edits).first(), input(model).singleOrNull() ?: ByteArray(0), input(vendor).single(), input(more),
            LayerEditors.edits.given(words, LayerEditors.named(rows)?.let(words::fill)).names,
            plan.model.mark ?: throw LayerRefused(EDIT, "${system.where}: models.tsv has no mark"), values.version, values.buildId)
        val after = edit(system) { tools.buildProps(before.first, before.second, given) }
        rewrite(system, at(system), LayerContent(after.first))
        rewrite(product, at(product), LayerContent(after.second))
    }

    /** A release names the public [commit] that it is made from, in the one property file that has its build id, before any check of the recipe looks at the tree. */
    private fun release(row: LayerRow, commit: String) {
        val files = properties().filter { path -> edit(row) { LayerEditProps.hasBuildId(path, content(row, path)) } }
        layerNeed(files.size == 1, EDIT, "${row.where}: ${files.size} property files have a build id, and the commit of a release stands behind one")
        files.single().let { path -> rewrite(row, path, LayerContent(edit(row) { LayerEditProps.sourceCommit(path, content(row, path), commit) })) }
    }

    private fun properties() = now.filter { (path, node) -> node.payload is Payload.Regular && PropertyFile.isOne(path) }.keys

    /** Whether a row can change a property file. The one of the Play 6 speaks about the whole tree and changes two of them. */
    private fun settles(row: LayerRow) = row.operation.changes && (row.editor?.startsWith("props") == true || row.path?.let(PropertyFile::isOne) == true)

    /** Behind the last row that changes a property file, and before any check looks at them: what the policy writes stands there, whatever the rows have left. */
    private fun states(row: LayerRow) {
        for ((path, bytes) in policy.write(properties().associate { below(it) to content(row, it) }, scope)) rewrite(row, at(path), LayerContent(bytes))
    }

    /** What the finished tree of every recipe is asked. All that is wrong is said at once. */
    private fun forbidden() {
        val last = plan.rows.last()
        val tree = object : PolicyTree {
            override val nodes = now.mapValues { (_, node) -> (node.payload as? Payload.Regular)?.let { PolicyFile(it.sha256, it.length) } } + base.apps.mapValues { PolicyFile(null, null) }
            override fun bytes(path: String) = content(last, path)
            override fun owner(path: String) = tools.identity(base.apps[path] ?: archive(last, path))?.owner
        }
        val lines = policy.ask(tree, scope).lines(plan.model.id)
        layerNeed(lines.isEmpty(), POLICY, lines.joinToString("\n$POLICY "))
    }

    /**
     * All property files of the final tree together have one line with the apps that ask for statistics, and it is the recorded one.
     * A second line anywhere could turn them on by itself.
     */
    private fun statistics(row: LayerRow) {
        val lines = properties().flatMap { path -> content(row, path).decodeToString().lines().filter { statisticsLine.matches(it) } }
        layerNeed(lines == listOf("$STATISTICS_KEY=${values.statsApps}"), STATISTICS, "${plan.recipe}.tsv: ${lines.size} lines of $STATISTICS_KEY, or another value than ${values.statsApps}")
    }

    /** A question about the tree. Only the finished one has the packages in it. */
    private fun condition(row: LayerRow) {
        val path = at(row)
        val nodes: Map<String, Node?> = when (row.moment) { LayerMoment.NOW -> now; LayerMoment.BASE -> base.nodes; LayerMoment.FINAL -> now + (above - "").filter { it !in now || it in base.apps }.associateWith { null } }
        val value = row.value?.let(words::fill)
        fun holds(ok: Boolean, at: String = path) = layerNeed(ok, CONDITION, "${row.where} ${row.operation.word}", at)
        /** A package or a directory above it has no node here. The audit of the packages compares them. */
        fun payload(): Payload? = if (path !in nodes) throw LayerRefused(if (path in gone) NODE_REMOVED else NODE_MISSING, row.where, path) else nodes[path]?.payload
        fun matching() = if ('*' !in path) listOf(path) else Regex(path.split('*').joinToString("[^/]*") { Regex.escape(it) }).let { shape -> nodes.keys.filter(shape::matches) }
        fun lines(path: String): List<String> {
            val bytes = if (row.moment == LayerMoment.BASE) original(row, path) { it.readNBytes(MAX_EDITED + 1) } else content(row, path)
            return bytes.decodeToString().split('\n')
        }
        when (row.operation) {
            LayerOperation.PRESENT -> payload()
            LayerOperation.ABSENT -> matching().firstOrNull { it in nodes }?.let { throw LayerRefused(ALREADY_THERE, row.where, it) }
            LayerOperation.IS_DIRECTORY -> layerNeed(payload().let { it == null && path !in base.apps || it == Payload.Directory }, NOT_A_DIRECTORY, row.where, path)
            LayerOperation.LINK -> holds((payload() as? Payload.Symlink)?.target == value)
            LayerOperation.SAME -> payload().let { holds(it is Payload.Regular && it.sha256 == digest(inputs[row.input])) }
            LayerOperation.LINE -> { payload(); holds(value in lines(path)) }
            LayerOperation.LINE_START -> { payload(); holds(lines(path).any { it.startsWith(value!!) }) }
            LayerOperation.NO_LINE -> matching().also { holds(it.isNotEmpty()) }.forEach { file -> holds(lines(file).none(Regex(value!!)::containsMatchIn), file) }
            LayerOperation.NO_NAME -> { payload(); val shape = Regex(value!!.split('*').joinToString(".*") { Regex.escape(it) }); nodes.keys.firstOrNull { (it == path || it.startsWith("$path/")) && shape.matches(it.substringAfterLast('/')) }?.let { holds(false, it) } }
            LayerOperation.ONLY -> { payload(); holds(nodes.keys.filter { it.startsWith("$path/") }.map { it.substring(path.length + 1).substringBefore('/') }.toSet() == value!!.split(' ').toSet()) }
            LayerOperation.GONE -> layerRows(row.input.name, inputs[row.input]).forEach { (_, line) ->
                val entry = line.substringBefore('\t').trim().let { if (row.path == null) it else dirPolicyKey(base.prefix, it) }
                val shape = Regex(entry.split('*').joinToString(".*") { Regex.escape(it) })
                nodes.keys.firstOrNull(shape::matches)?.let { holds(false, it) }
            }
            else -> error("no condition")
        }
    }

    private fun removal(row: LayerRow) {
        // A list speaks from the root of the partition, or from the system directory if the row has "." as its path.
        val paths = if (row.path == null || base.prefix.isEmpty()) now.keys - "" else inside(base.prefix).filter { it != base.prefix }.map { it.substring(base.prefix.length + 1) }.toSet()
        val found = edit(row) { tools.debloat(inputs[row.input], paths) }
        val whole = paths.filter { path -> generateSequence(path) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }.any { it in found } }.toSet()
        layerNeed(found.isNotEmpty() && whole == found, REMOVAL, "${row.where}: not whole directories", (whole - found).firstOrNull() ?: (found - whole).firstOrNull())
        remove(row, if (row.path == null) found else found.map { at(it) })
    }

    private fun inside(path: String) = now.keys.filter { it == path || it.startsWith("$path/") }

    private fun remove(row: LayerRow, paths: Collection<String>) {
        for (path in paths) { own(row, path); free(row, path) }
        now -= paths.toSet()
        made -= paths.toSet()
        gone += paths
    }

    private fun place(row: LayerRow, path: String, content: LayerContent) {
        file(row, path)
        made[path] = content
        put(row, path, Payload.Regular(content.size, content.sha256), typed(row, path, row.attributes!!))
    }

    private fun file(row: LayerRow, path: String) = now[path].let { layerNeed(it == null || it.payload is Payload.Regular, NOT_A_FILE, row.where, path) }

    /** A new content in the same node: owner, mode and label stay. */
    private fun rewrite(row: LayerRow, path: String, content: LayerContent) {
        val node = there(row, path)
        layerNeed(node.payload is Payload.Regular, NOT_A_FILE, row.where, path)
        made[path] = content
        put(row, path, Payload.Regular(content.size, content.sha256), node.attributes)
    }

    private fun typed(row: LayerRow, path: String, attributes: ImageAttributes): ImageAttributes =
        attributes.also { layerNeed(LayerPlan.type(it) in types, LABEL, "${row.where}: no label of the base has this type, and the plan does not name it", path) }

    private fun put(row: LayerRow, path: String, payload: Payload, attributes: ImageAttributes) {
        own(row, path)
        val parent = path.substringBeforeLast('/', "")
        val node = now[parent]
        // The directory of a package comes with the package. No row makes it, and a row can place something beside the package.
        layerNeed(node != null || parent in above && parent !in base.apps && parent !in gone, if (parent in gone) PARENT_REMOVED else PARENT_MISSING, row.where, path)
        layerNeed(node == null || node.payload == Payload.Directory, NOT_A_DIRECTORY, "${row.where}: above the path", path)
        val after = Node(payload, attributes)
        if (now[path] != after) free(row, path)
        now[path] = after
        gone -= path
    }

    private fun own(row: LayerRow, path: String) = layerNeed(path !in above, APP_PATH, row.where, path)
    private fun free(row: LayerRow, path: String) = layerNeed(path !in base.capable, CAPABILITY, "${row.where}: nobody decided that a capability may go", path)

    private fun there(row: LayerRow, path: String): Node = now[path] ?: throw LayerRefused(if (path in gone) NODE_REMOVED else NODE_MISSING, row.where, path)

    private fun content(row: LayerRow, path: String): ByteArray {
        val payload = there(row, path).payload
        layerNeed(payload is Payload.Regular, NOT_A_FILE, row.where, path)
        layerNeed((payload as Payload.Regular).length <= MAX_EDITED, BASE_FILE, "${row.where}: too long to be edited", path)
        made[path]?.let { return it.bytes() }
        return original(row, path) { it.readNBytes(MAX_EDITED + 1) }
    }

    /** The file of the base, or what a row has made of it. */
    private fun archive(row: LayerRow, path: String): Path {
        val content = made[path] ?: return original(row, path)
        layerNeed(there(row, path).payload is Payload.Regular, NOT_A_FILE, row.where, path)
        return written.getOrPut(content.sha256) { Files.createTempDirectory("layer-").resolve(path.substringAfterLast('/')).also { file -> Files.newOutputStream(file).use(content::writeTo) } }
    }

    /** A file of the base that no row has changed, after it was compared with its node. */
    private fun original(row: LayerRow, path: String): Path {
        layerNeed(there(row, path) == base.nodes[path], BASE_FILE, "${row.where}: is no longer the one of the base", path)
        original(row, path) { input -> input.transferTo(OutputStream.nullOutputStream()) }
        return base.tree.resolve(path)
    }

    private fun <T> original(row: LayerRow, path: String, read: (InputStream) -> T): T {
        val payload = base.nodes.getValue(path).payload
        val file = base.tree.resolve(path)
        layerNeed(payload is Payload.Regular && Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) == payload.length, BASE_FILE, "${row.where}: not the file of the base", path)
        val sha = MessageDigest.getInstance("SHA-256")
        val answer = DigestInputStream(Files.newInputStream(file, NOFOLLOW_LINKS), sha).use(read)
        layerNeed(HexFormat.of().formatHex(sha.digest()) == (payload as Payload.Regular).sha256, BASE_FILE, "${row.where}: not the content of the base", path)
        return answer
    }

    private inline fun <T> edit(row: LayerRow, block: () -> T): T = try {
        block()
    } catch (refusal: LayerEditRefused) {
        throw LayerRefused(EDIT, "${row.where}: ${refusal.message}", row.path?.let { at(row) }, refusal)
    } catch (refusal: LayerRefused) {
        // An editor does not know its row.
        throw if (refusal.issue == PRIVILEGED || refusal.issue == WORD) LayerRefused(refusal.issue, "${row.where}: ${refusal.where}", null, refusal) else refusal
    }

    private companion object {
        const val MAX_EDITED = 8 shl 20
        const val STATISTICS_KEY = "ro.lumen.stats.apps"
        val statisticsLine = Regex("[ \\t]*${Regex.escape(STATISTICS_KEY)}[ \\t]*=.*")
    }
}
