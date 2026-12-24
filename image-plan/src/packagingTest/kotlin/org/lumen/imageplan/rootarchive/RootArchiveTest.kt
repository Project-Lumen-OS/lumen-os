// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.rootarchive

import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.Bench
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.teachingModule
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackRoute
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.tracks.gateproof.GateReceipt
import paxstream.PaxStreamArchive
import paxstream.PaxStreamDocuments
import paxstream.PaxStreamInventory
import paxstream.PaxStreamReader

// Where the files physically are in the archive behind PackRoute. Three different things look like "system":
// the partition, which fs_config and file_contexts put before every path and the archive never contains;
// the app place of AppLayout, "app/X/X.apk", which is relative to the system directory;
// a directory "system/" inside the partition, which an archive has only if its base tree has one.
//
// The lists are written out by hand, from the recipe table and the neutral base of PackChainSample. Never replace them
// with the output of a run, and never derive one from the other. They are spelled as in a tar: "./" is the partition
// root and a directory ends with "/". Neutral producers and a neutral base only: neither list says where the system
// directory of a real base is.
private fun names(text: String): Set<String> = text.trim().split(Regex("\\s+")).also { check(it.distinct() == it) }.toSet()

private val baseAtRoot = names("""
    ./ app/ priv-app/ product/ product/app/ product/overlay/ bin/ bin/neutral-tool
    etc/ etc/empty/ etc/added.conf etc/changed.conf etc/neutral.conf
""")
private val baseInDirectory = names("""
    ./ system/ system/app/ system/priv-app/ system/product/ system/product/app/ system/product/overlay/ system/bin/ system/bin/neutral-tool
    system/etc/ system/etc/empty/ system/etc/added.conf system/etc/changed.conf system/etc/neutral.conf
""")

private class Places(atRoot: String, inDirectory: String) {
    val atRoot = baseAtRoot + names(atRoot)
    val inDirectory = baseInDirectory + names(inDirectory)
}

// 16 apps. The projector is in app/.
private val g0082 = Places("""
    app/LumenProjector/ app/LumenProjector/LumenProjector.apk
    app/LumenTvInput/ app/LumenTvInput/LumenTvInput.apk
    app/LumenUpdater/ app/LumenUpdater/LumenUpdater.apk
    priv-app/LumenDsuInstall/ priv-app/LumenDsuInstall/LumenDsuInstall.apk
    priv-app/LumenFiles/ priv-app/LumenFiles/LumenFiles.apk
    priv-app/LumenHome/ priv-app/LumenHome/LumenHome.apk
    priv-app/LumenMiracast/ priv-app/LumenMiracast/LumenMiracast.apk
    priv-app/LumenSetup/ priv-app/LumenSetup/LumenSetup.apk
    priv-app/LumenStore/ priv-app/LumenStore/LumenStore.apk
    product/app/LeanbackIME/ product/app/LeanbackIME/LeanbackIME.apk
    product/overlay/LumenFrameworkOverlay.apk
    product/overlay/LumenLineagePlatformOverlay.apk
    product/overlay/LumenPackageInstallerOverlay.apk
    product/overlay/LumenSystemUIOverlay.apk
    product/overlay/LumenTvSettingsOverlay.apk
    product/overlay/LumenWifiP2pOverlay.apk
""", """
    system/app/LumenProjector/ system/app/LumenProjector/LumenProjector.apk
    system/app/LumenTvInput/ system/app/LumenTvInput/LumenTvInput.apk
    system/app/LumenUpdater/ system/app/LumenUpdater/LumenUpdater.apk
    system/priv-app/LumenDsuInstall/ system/priv-app/LumenDsuInstall/LumenDsuInstall.apk
    system/priv-app/LumenFiles/ system/priv-app/LumenFiles/LumenFiles.apk
    system/priv-app/LumenHome/ system/priv-app/LumenHome/LumenHome.apk
    system/priv-app/LumenMiracast/ system/priv-app/LumenMiracast/LumenMiracast.apk
    system/priv-app/LumenSetup/ system/priv-app/LumenSetup/LumenSetup.apk
    system/priv-app/LumenStore/ system/priv-app/LumenStore/LumenStore.apk
    system/product/app/LeanbackIME/ system/product/app/LeanbackIME/LeanbackIME.apk
    system/product/overlay/LumenFrameworkOverlay.apk
    system/product/overlay/LumenLineagePlatformOverlay.apk
    system/product/overlay/LumenPackageInstallerOverlay.apk
    system/product/overlay/LumenSystemUIOverlay.apk
    system/product/overlay/LumenTvSettingsOverlay.apk
    system/product/overlay/LumenWifiP2pOverlay.apk
""")

// 15 apps. The projector is in priv-app/.
private val g0171 = Places("""
    app/LumenEyeGuard/ app/LumenEyeGuard/LumenEyeGuard.apk
    app/LumenTvInput/ app/LumenTvInput/LumenTvInput.apk
    app/LumenUpdater/ app/LumenUpdater/LumenUpdater.apk
    priv-app/LumenDsuInstall/ priv-app/LumenDsuInstall/LumenDsuInstall.apk
    priv-app/LumenFiles/ priv-app/LumenFiles/LumenFiles.apk
    priv-app/LumenHome/ priv-app/LumenHome/LumenHome.apk
    priv-app/LumenMiracast/ priv-app/LumenMiracast/LumenMiracast.apk
    priv-app/LumenProjector/ priv-app/LumenProjector/LumenProjector.apk
    priv-app/LumenSetup/ priv-app/LumenSetup/LumenSetup.apk
    priv-app/LumenStore/ priv-app/LumenStore/LumenStore.apk
    product/app/LeanbackIME/ product/app/LeanbackIME/LeanbackIME.apk
    product/overlay/LumenPackageInstallerOverlay.apk
    product/overlay/LumenPowerOverlay.apk
    product/overlay/LumenSystemUIOverlay.apk
    product/overlay/LumenWifiP2pOverlay.apk
""", """
    system/app/LumenEyeGuard/ system/app/LumenEyeGuard/LumenEyeGuard.apk
    system/app/LumenTvInput/ system/app/LumenTvInput/LumenTvInput.apk
    system/app/LumenUpdater/ system/app/LumenUpdater/LumenUpdater.apk
    system/priv-app/LumenDsuInstall/ system/priv-app/LumenDsuInstall/LumenDsuInstall.apk
    system/priv-app/LumenFiles/ system/priv-app/LumenFiles/LumenFiles.apk
    system/priv-app/LumenHome/ system/priv-app/LumenHome/LumenHome.apk
    system/priv-app/LumenMiracast/ system/priv-app/LumenMiracast/LumenMiracast.apk
    system/priv-app/LumenProjector/ system/priv-app/LumenProjector/LumenProjector.apk
    system/priv-app/LumenSetup/ system/priv-app/LumenSetup/LumenSetup.apk
    system/priv-app/LumenStore/ system/priv-app/LumenStore/LumenStore.apk
    system/product/app/LeanbackIME/ system/product/app/LeanbackIME/LeanbackIME.apk
    system/product/overlay/LumenPackageInstallerOverlay.apk
    system/product/overlay/LumenPowerOverlay.apk
    system/product/overlay/LumenSystemUIOverlay.apk
    system/product/overlay/LumenWifiP2pOverlay.apk
""")

private val pairs = linkedMapOf("g0082-v6.15.58" to g0082, "g0082-v6.15.62" to g0082, "g0082-v6.15.19" to g0082, "g0171-v1.2.11" to g0171)
private const val MOVED = "app/LumenTvInput" // in both models

private class WrongPlaces(val missing: Set<String>, val extra: Set<String>) :
    IllegalStateException("archive paths: missing=$missing extra=$extra")

/** One finished archive with the metadata it was made from. */
private class Opened(root: Path) {
    val tar: Path = root.resolve("archive").resolve(PaxStreamArchive.ARCHIVE)
    val entries = PaxStreamReader.read(tar)
    // Read again by commons-compress: the writer and the reader of the chain could share a mistake about names.
    val names = TarArchiveInputStream(Files.newInputStream(tar).buffered()).use { input ->
        generateSequence { input.nextEntry }.map { it.name }.toList()
    }
    val fsConfig: List<String> = Files.readAllLines(root.resolve("documents/fs_config"))
    val contexts: List<String> = Files.readAllLines(root.resolve("documents/file_contexts"))

    /** The complete list of paths, then for each path the metadata row found by partition name plus archive path. */
    fun requirePlaces(expected: Set<String>, partition: String = "system") {
        val read = entries.map { if (it.path.isEmpty()) "./" else if (it.sha256 == null) "${it.path}/" else it.path }
        for (found in listOf(names, read)) {
            if (found.toSet() != expected) throw WrongPlaces(expected - found.toSet(), found.toSet() - expected)
            check(found.size == expected.size) { "a repeated archive path" }
        }
        val owners = fsConfig.associate { it.substringBefore(' ') to it.substringAfter(' ') }
        check(listOf(owners.size, fsConfig.size, contexts.size).all { it == entries.size }) { "metadata of another number of paths" }
        for (entry in entries) {
            // The partition name comes off exactly once: a directory of the same name below it stays.
            val named = if (entry.path.isEmpty()) partition else "$partition/${entry.path}"
            check(owners[named] == "${entry.uid} ${entry.gid} ${entry.mode} capabilities=0x0") { "fs_config: $named" }
            val (_, kind, label) = contexts.single { Regex(it.substringBefore(' ')).matches("/$named") }.split(' ')
            check(kind == (if (entry.sha256 == null) "-d" else "--") && label == entry.label) { "file_contexts: $named" }
        }
    }
}

private class Delivered(val root: Path, val sample: PackChainSample, val entries: List<Entry>)

private fun inDirectory(path: String) = if (path.isEmpty()) "system" else "system/$path"

private class RootLab(module: Path, private val scratch: Path) {
    private val bench = Bench(module, scratch)
    private val tables = PackChainTables(module.resolve("registry.toml"))
    /** The published neutral producers of PackRouteTest. */
    val set: AppProjection by lazy { bench.projection().also { createPrivateDirectory(it.root); it.prepare(); it.verify() } }
    private val delivered = mutableMapOf<Pair<String, TreeBindRoot>, Delivered>()
    val rows = mutableListOf<String>()

    fun fresh(): Path = Files.createTempDirectory(scratch, "root-")

    /** Everything through PackRoute.admit, the documents and the archive. */
    fun deliver(pair: String, system: TreeBindRoot = TreeBindRoot.PARTITION): Delivered = delivered.getOrPut(pair to system) {
        val root = fresh()
        val sample = PackChainSample(tables, pair.substringBefore('-'), pair.substringAfter('-'), projection = set, system = system)
        val receipt = sample.deliver(root)
        archive(root)
        Delivered(root, sample, checkNotNull(receipt.checked.tree).entries)
    }

    /**
     * Only the part below PackRoute: the audited nodes of [from] at other places, with their files, metadata and archive.
     * A directory that is needed above them has the attributes of the partition root.
     */
    fun repack(from: Delivered, partition: String = "system", place: (String) -> String): Path {
        val top = from.entries.single { it.path.isEmpty() }
        val nodes = sortedMapOf<String, Entry>()
        for (entry in from.entries) check(nodes.put(place(entry.path), entry) == null)
        for (path in nodes.keys.toList()) {
            var parent = path
            while (parent.isNotEmpty()) { parent = parent.substringBeforeLast('/', ""); nodes.putIfAbsent(parent, top) }
        }
        val root = fresh()
        for ((path, entry) in nodes) {
            val target = root.resolve("tree").resolve(path)
            if (entry.node.payload == Payload.Directory) Files.createDirectory(target)
            else Files.copy(from.root.resolve("tree").resolve(entry.path), target)
        }
        val evidence = from.sample.evidence
        val binding = evidence.binding.copy(partition = partition)
        val census = VerifiedInventory(binding, nodes.map { (path, entry) -> VerifiedNode(path, kind(entry), 0uL) }, evidence.resolvedSelinuxTypes)
        val declarations = Declarations(binding, nodes.map { (path, entry) -> Declaration(path, entry.node.attributes) })
        val digests = buildMap { for ((path, entry) in nodes) (entry.node.payload as? Payload.Regular)?.let { put(path, it.sha256) } }
        val metadata = ImageMetadataWriter.render(census, declarations)
        val documents = Files.createDirectory(root.resolve("documents"))
        Files.write(documents.resolve("inventory.tsv"), PaxStreamDocuments.encode(PaxStreamInventory(census, digests)))
        Files.write(documents.resolve("declarations.tsv"), PaxStreamDocuments.encode(declarations))
        Files.write(documents.resolve("fs_config"), metadata.fsConfig)
        Files.write(documents.resolve("file_contexts"), metadata.fileContexts)
        archive(root)
        return root
    }

    private fun kind(entry: Entry) = if (entry.node.payload == Payload.Directory) Kind.DIRECTORY else Kind.REGULAR

    fun record(pair: String, source: String, archive: Opened) {
        for ((name, entry) in archive.names.zip(archive.entries)) {
            val named = if (entry.path.isEmpty()) "system" else "system/${entry.path}"
            rows += listOf(pair, source, name, named, entry.label).joinToString("\t")
        }
    }

    fun misplaced(archive: Opened, expected: Set<String>): WrongPlaces {
        val e = runCatching { archive.requirePlaces(expected) }.exceptionOrNull()
        check(e is WrongPlaces) { "a wrong level was accepted: $e" }
        return e
    }
}

private val cases = linkedMapOf<String, RootLab.() -> String>(
    // The positive control: the real route, its documents, its archive.
    "packroute" to {
        for ((pair, places) in pairs) {
            val archive = Opened(deliver(pair).root)
            archive.requirePlaces(places.atRoot)
            check(archive.names.none { it.startsWith("system") })
            record(pair, "PACKROUTE", archive)
        }
        "pairs=${pairs.size} g0082=${g0082.atRoot.size} g0171=${g0171.atRoot.size}"
    },
    // The same base with its system directory inside the partition, through the same route. The reviewed root is all
    // that says so, and the paths are again the ones written out above.
    "directory" to {
        for ((pair, places) in pairs) {
            val archive = Opened(deliver(pair, TreeBindRoot.BELOW).root)
            archive.requirePlaces(places.inDirectory)
            // Moving the finished tree of the first layout gives the very same archive.
            check(Files.mismatch(archive.tar, Opened(repack(deliver(pair), place = ::inDirectory)).tar) == -1L)
            record(pair, "PACKROUTE_BELOW", archive)
        }
        "pairs=${pairs.size} g0082=${g0082.inDirectory.size} g0171=${g0171.inDirectory.size}"
    },
    // The part below the route packs either layout as it is given.
    "directory-lower" to {
        for ((pair, places) in pairs) {
            val from = deliver(pair)
            val above = Opened(from.root)
            // The lower part alone gives the very archive of the route when nothing is moved.
            check(Files.mismatch(above.tar, Opened(repack(from) { it }).tar) == -1L)
            val below = Opened(repack(from, place = ::inDirectory))
            below.requirePlaces(places.inDirectory)
            // Only the place differs: content, owner, mode and label are those of the route.
            val byPath = below.entries.associateBy { it.path }
            for (entry in above.entries) check(byPath.getValue(inDirectory(entry.path)) == entry.copy(path = inDirectory(entry.path)))
            record(pair, "LOWER_PART_ONLY", below)
        }
        "pairs=${pairs.size} g0082=${g0082.inDirectory.size} g0171=${g0171.inDirectory.size}"
    },
    // One level too many or too few, for the whole tree and for a single app.
    "level" to {
        for ((pair, places) in pairs) {
            val from = deliver(pair)
            val root = setOf("./")
            misplaced(Opened(from.root), places.inDirectory).run { check(missing == places.inDirectory - root && extra == places.atRoot - root) }
            misplaced(Opened(repack(from, place = ::inDirectory)), places.atRoot).run { check(missing == places.atRoot - root && extra == places.inDirectory - root) }

            fun moved(path: String) = path == MOVED || path.startsWith("$MOVED/")
            misplaced(Opened(repack(from) { if (moved(it)) inDirectory(it) else it }), places.atRoot).run {
                check(missing == names("app/LumenTvInput/ app/LumenTvInput/LumenTvInput.apk"))
                check(extra == names("system/ system/app/ system/app/LumenTvInput/ system/app/LumenTvInput/LumenTvInput.apk"))
            }
            misplaced(Opened(repack(from) { if (moved(it)) it else inDirectory(it) }), places.inDirectory).run {
                check(missing == names("system/app/LumenTvInput/ system/app/LumenTvInput/LumenTvInput.apk"))
                check(extra == names("app/ app/LumenTvInput/ app/LumenTvInput/LumenTvInput.apk"))
            }
        }
        "refused=${pairs.size * 4}"
    },
    "partition-name" to {
        for ((pair, places) in pairs) {
            val from = deliver(pair)
            val archive = Opened(from.root)
            fun Opened.named() = fsConfig.map { it.substringBefore(' ') }.toSet()
            // The trap: with the partition name left on, fs_config of the first layout reads like the archive of the second.
            check(archive.named() == (places.inDirectory - "./").map { it.removeSuffix("/") }.toSet())
            check("system/app/LumenTvInput" in archive.named() && "system/system" !in archive.named())
            val below = Opened(repack(from, place = ::inDirectory))
            check("system/system/app/LumenTvInput" in below.named() && "system/app/LumenTvInput" !in below.named())
            // Another partition name changes the metadata and not one byte of the archive.
            for ((place, expected) in listOf<Pair<(String) -> String, Set<String>>>({ it: String -> it } to places.atRoot, ::inDirectory to places.inDirectory)) {
                val renamed = Opened(repack(from, "neutral", place))
                renamed.requirePlaces(expected, "neutral")
                check(Files.mismatch(renamed.tar, Opened(repack(from, place = place)).tar) == -1L)
            }
        }
        "pairs=${pairs.size}"
    },
)

/** Arguments: teaching tables, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching rootarchive cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[1]).toRealPath()
    val lab = RootLab(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("ROOTARCHIVE PASS $name ${cases.getValue(name)(lab)}")
        passed += name
    }
    Files.write(scratch.resolve("paths.tsv"), listOf("pair\tsource\tarchive_name\tfs_config_name\tlabel") + lab.rows)
    println("ROOTARCHIVE cases=${names.size} neutral producers and base, no APK or image, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
