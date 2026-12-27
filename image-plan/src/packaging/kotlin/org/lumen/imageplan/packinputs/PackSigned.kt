// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.BufferUnderflowException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.util.zip.DataFormatException
import org.lumen.imageplan.ModelPackages
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.SHA256
import org.lumen.imageplan.digest
import org.lumen.imageplan.inSystem
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packsign.SignFile
import org.lumen.imageplan.packsign.SignKeys
import org.lumen.imageplan.packsign.SignModule
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.packsign.SignProof
import org.lumen.imageplan.packsign.SignRefused
import org.lumen.imageplan.packsign.SignRules
import org.lumen.imageplan.packsign.SignSeen
import org.lumen.imageplan.packsign.SignSeinfo
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.packsign.copy
import org.lumen.imageplan.packsign.windows
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerContent

/** Asks [block] and names the [path] that it was about. Whatever a damaged file does to a reader is a refusal too. */
private fun <T> asked(issue: PackInputsIssue, path: String, block: () -> T): T = try { block() } catch (refused: PackInputsRefused) { throw refused } catch (failure: Exception) {
    when (failure) {
        is SignRefused -> throw PackInputsRefused(issue, "$path: ${failure.why}", path)
        is IllegalArgumentException, is IndexOutOfBoundsException, is BufferUnderflowException, is GeneralSecurityException, is DataFormatException, is NegativeArraySizeException -> throw PackInputsRefused(issue, "$path: damaged, ${failure.message}", path)
        else -> throw failure
    }
}

/**
 * The signature of an image. It is worked out from the finished unsigned tree, after everything else about that tree was asked: which files get another signature follows from the certificate in each
 * of them and from layer/signing.tsv, and from no list of names. [order] is that question, and signOrder writes it for the signing computer. With the files that came back the same order is worked
 * out again, each file is proven to be the unsigned one but for its signature, and only then it takes its place.
 */
internal class PackSigning(private val sources: PackSources, private val unsigned: PackDelivery) {
    private val model = sources.layout.profile.id
    private val rules = asked(SIGNING, model) { SignRules(sources.tables, sources.order.files, model) }
    private val inputs = unsigned.inputs
    private val files = unsigned.files
    private val packed = packedFiles(inputs.final)
    private val seen = packed.map { seen(files, it) }

    val order: SignOrder = run {
        val rows = seen.mapNotNull { seen -> asked(SIGNING, seen.path) { row(seen) } }
        SignOrder(model, listOf("version" to sources.order.version, "buildId" to sources.order.buildId, "commit" to (sources.order.commit ?: SignOrder.NONE), "baseSha256" to sources.records.base.ground.image, "reviewSha256" to digest(PackReviewDraft.delta(inputs))), rules.certificates, rows)
    }

    private fun row(seen: SignSeen): SignOrderRow? {
        val payload = files.node(seen.path)
        fun row(role: String, inner: Map<String, String> = emptyMap()): SignOrderRow {
            demand(seen.path !in inputs.capabilities, CAPABILITY_REPLACED, "${seen.path} has a capability, and a signed file would lose it", seen.path)
            return SignOrderRow(seen.path, seen.kind, role, payload.sha256, payload.length, inner)
        }
        if (seen.kind == SignSeen.APK) return when (val certificate = seen.certificate) {
            null -> if (seen.path in inputs.apps) row(rules.own) else throw SignRefused("it has no signature, and it is no package of Lumen OS")
            else -> rules.role(certificate)?.let { row(it) }
        }
        val inner = seen.inner.mapNotNull { (path, certificate) -> (try { rules.role(certificate ?: throw SignRefused("no signature")) } catch (refused: SignRefused) { throw SignRefused("the package $path in the module: ${refused.why}") })?.let { path to it } }.toMap()
        val role = rules.module(inner.isNotEmpty()) ?: return null
        val keys = rules.keys(seen.path.substringAfterLast('/').substringBeforeLast('.'))
        if (keys == null && seen.kind == SignSeen.CAPEX) throw SignRefused("a packed module with a package that changes. The recipe has to unpack it (edit unpack)")
        return row(role, inner)
    }

    /** Copies every file of the order into [objects], unless it is there from another model. */
    fun copy(objects: Path) {
        for (row in order.rows) objects.resolve(row.sha256).let { to -> if (Files.notExists(to, NOFOLLOW_LINKS)) files.read(row.path) { source -> Files.newOutputStream(to).use { out -> source.windows(0, source.size) { bytes, _ -> out.write(bytes) } } } }
    }

    /** The tree with the files of [returned] in it. */
    fun signed(returned: Path): PackDelivery {
        val set = PackReturned.read(returned, order)
        for ((row, file) in order.rows.zip(set.files)) asked(SIGNED, row.path) {
            files.read(row.path) { unsigned -> PackFiles.open(file.file, file.size, file.sha256, { throw SignRefused("the returned file is not the one of ${PackReturned.NAME}") }) { signed -> prove(row, unsigned, signed) } }
        }

        // The one file that names the platform certificate without a signature. Nothing else of the base changes.
        val seinfo = inSystem(SignSeinfo.PLACE)
        val tables = inputs.final.keys.filter { it.endsWith("_mac_permissions.xml") }
        for (path in tables - seinfo) asked(SIGNING, path) { SignSeinfo.requireOther(text(path), rules) }
        val old = files.node(seinfo).sha256
        val content = asked(SIGNING, seinfo) { LayerContent(SignSeinfo.signed(text(seinfo), rules).encodeToByteArray()) }

        val apps = order.rows.zip(set.files).filter { it.first.path in inputs.apps }.associate { (row, file) -> row.path to file }
        val laid = order.rows.zip(set.files).filter { it.first.path !in inputs.apps }.associate { (row, file) -> row.path to LayerContent { out -> Files.newInputStream(file.file, NOFOLLOW_LINKS).use { it.transferTo(out) } } } + (seinfo to content)
        val before = unsigned.change
        val after = before.after + laid.mapValues { (path, own) -> inputs.final.getValue(path).copy(payload = Payload.Regular(own.size, own.sha256)) }
        val change = LayerChange(after.toSortedMap(), before.contents + laid, before.unchanged, sources.records.nodes.associate { it.path to it.node })
        val packages = ModelPackages(sources.layout, sources.layout.entries.zip(unsigned.packages.apks).map { (entry, apk) -> apps.getValue(inSystem(entry.path)).let { apk.copy(file = it.file, pin = it.sha256, size = it.size) } })

        val files = listOf("${set.table}" to set.sha256) + set.files.map { "${it.file}" to it.sha256 } + rules.files().map { sources.order.files.path(it) }.map { "$it" to digest(it) }
        val paths = order.rows.zip(set.files).map { (row, file) -> Triple(row.path, row.sha256, file.sha256) } + Triple(seinfo, old, content.sha256)
        return PackDelivery(sources.inputs(change, null, packages), change, packages, sources.places, PackSigned(order, set.sha256, paths, files)).also(::requireSigned)
    }

    /** The whole tree once more: what was signed as it lies in it now, and everything that nobody touched as it was seen before. */
    private fun requireSigned(signed: PackDelivery) {
        val changed = order.rows.map { it.path }.toSet()
        demand(packedFiles(signed.inputs.final) == packed && packed.all { it in changed || signed.files.node(it) == files.node(it) }, SIGNED, "another package than the signed ones is not the one that was looked at")
        for (one in seen.filter { it.path !in changed } + changed.map { seen(signed.files, it) }) asked(SIGNED, one.path) { rules.require(one) }
    }

    /** The files that can have a signature. */
    private fun packedFiles(nodes: Map<String, Node>) = nodes.filter { (path, node) -> node.payload is Payload.Regular && SignSeen.kind(path) != null }.keys.sorted()
    /** Whose signature the file at [path] has, read out of the file itself. */
    private fun seen(files: PackFiles, path: String): SignSeen = asked(SIGNING, path) { files.read(path) { SignSeen.of(path, it) } }

    private fun text(path: String) = files.read(path) { it.copy(0, it.size, "a table") }.decodeToString()

    private fun prove(row: SignOrderRow, unsigned: PaxReaderSource, signed: PaxReaderSource) {
        val inner = row.inner.mapValues { order.certificates.getValue(it.value).sha256 }
        val name = row.path.substringAfterLast('/').substringBeforeLast('.')
        when (row.kind) {
            SignSeen.APK -> SignProof.apk(unsigned, signed, order.certificates.getValue(row.role).sha256, home = name == SignProof.HOME)
            SignSeen.CAPEX -> SignProof.capex(unsigned, signed, named(name, SignModule.unpacked(SignZip(unsigned))), inner)
            else -> SignModule(unsigned).let { module -> SignProof.apex(module, SignModule(signed), named(name, module), inner) }
        }
    }

    /** The keys that a module has afterwards: those of its own name, which its manifest has to say too, or the ones that it has already. */
    private fun named(name: String, module: SignModule): SignKeys {
        val keys = rules.keys(name) ?: return SignKeys(SignSeen.certificate(module).sha256, module.key)
        if (SignModule.name(module.manifest) != name) throw SignRefused("the module calls itself ${SignModule.name(module.manifest)}")
        return keys
    }
}

/** What was signed, for the answers about an image: the [order], the digest of the returned [table], every path with its file before and after, and every file behind them. */
internal class PackSigned(val order: SignOrder, val table: String, val paths: List<Triple<String, String, String>>, val files: List<Pair<String, String>>)

/**
 * What came back from the signing computer: SIGNED/<model>/signed.tsv beside SIGNED/objects/<SHA-256 of the signed file>. The table names the order that it answers and has exactly its rows, and no
 * object lies there that no table names.
 *
 *     lumen-signed   1
 *     order   SHA-256 of order.tsv
 *     path   unsigned   signed   size     then one row for each one of the order
 */
private class PackReturned private constructor(val table: Path, val sha256: String, val files: List<One>) {
    class One(val file: Path, val sha256: String, val size: Long)

    companion object {
        const val NAME = "signed.tsv"
        private val head = listOf(listOf("lumen-signed", "1"))
        private val header = listOf("path", "unsigned", "signed", "size")
        private val number = Regex("[1-9][0-9]{0,11}")

        fun read(directory: Path, order: SignOrder): PackReturned {
            val objects = directory.resolve(SignOrder.OBJECTS)
            for (place in listOf(directory, objects)) demand(Files.isDirectory(place, NOFOLLOW_LINKS) && place.toRealPath() == place, SIGNED, "$place is no directory with signed files")
            val table = directory.resolve(order.model).resolve(NAME)
            demand(Files.isRegularFile(table, NOFOLLOW_LINKS) && Files.size(table) < PackTable.MAX_BYTES, SIGNED, "there is no ${order.model}/$NAME in $directory")
            val bytes = Files.readAllBytes(table)
            val text = bytes.decodeToString()
            demand(text.endsWith('\n'), SIGNED, "$NAME has no last line end")
            val lines = text.dropLast(1).split('\n').map { it.split('\t') }
            demand(lines.take(1) == head && lines.getOrNull(1)?.first() == "order" && lines.getOrNull(2) == header, SIGNED, "$NAME of ${order.model} has another head")
            demand(lines[1] == listOf("order", order.sha256), SIGNED, "$NAME of ${order.model} answers another order. This checkout gives the order ${order.sha256}: the same version, commit, packages and tables are needed as for signOrder")
            val rows = lines.drop(3)
            rows.withIndex().firstOrNull { (_, cells) -> cells.size != header.size || !SHA256.matches(cells[1]) || !SHA256.matches(cells[2]) || !number.matches(cells[3]) }?.let { throw PackInputsRefused(SIGNED, "$NAME line ${it.index + 4}") }
            val (wanted, found) = order.rows.map { it.path } to rows.map { it[0] }
            (wanted - found.toSet()).firstOrNull()?.let { throw PackInputsRefused(SIGNED, "$NAME lacks $it", it) }
            (found - wanted.toSet()).firstOrNull()?.let { throw PackInputsRefused(SIGNED, "$NAME has $it, which nobody ordered", it) }
            demand(wanted == found, SIGNED, "$NAME has the rows of the order in another order, or one of them twice")
            for ((row, cells) in order.rows.zip(rows)) demand(cells[1] == row.sha256 && cells[2] != row.sha256, SIGNED, "$NAME says that ${row.path} was made from another file, or that nobody signed it", row.path)
            requireNamed(directory, objects)
            return PackReturned(table, digest(bytes), rows.map { cells -> objects.resolve(cells[2]).let { file ->
                demand(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) == cells[3].toLong(), SIGNED, "${cells[0]}: the object ${cells[2]} is not there, or it has another length", cells[0])
                One(file, cells[2], cells[3].toLong())
            } })
        }

        /** Several models share the objects, so each of them has to stand in the table of one. */
        private fun requireNamed(directory: Path, objects: Path) {
            val tables = Files.list(directory).use { all -> all.map { it.resolve(NAME) }.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.toList() }
            val named = tables.flatMap { table -> Files.readAllLines(table).drop(3).mapNotNull { it.split('\t').getOrNull(2) } }.toSet()
            val lying = Files.list(objects).use { all -> all.map { "${it.fileName}" }.toList() }
            (lying - named).minOrNull()?.let { throw PackInputsRefused(SIGNED, "the object $it stands in no $NAME") }
        }
    }
}
