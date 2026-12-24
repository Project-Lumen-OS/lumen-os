// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import org.lumen.imageplan.Target
import org.lumen.tracks.imageanswers.IMAGE_DISK_MIB
import org.lumen.tracks.pool.Demand
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState

/** What one image needs beside the sources: the disk that its first step asks for, and the heap of the packer. */
internal val IMAGE_DEMAND = Demand(memoryMib = 3072, diskMib = IMAGE_DISK_MIB)

/** What the job needs that makes the packages of all images: Gradle with its compilers, the inputs of inputs.lock and what it leaves. */
internal val SHARED_DEMAND = Demand(memoryMib = 3072, diskMib = 6144)

/**
 * What is known about one pair before its image is made: the name of its base, and what the image will say about itself. A value that follows from its recipe
 * is [LATER] here, and the image says it.
 */
internal data class PairFacts(val base: String, val baseSha256: String, val epoch: String, val uuid: String, val build: String)

/** One known release. [version] is the full name of a beta, its number alone in an older list, or the three numbers of a Stable. [code] is what an installed Updater compares. */
internal data class KnownRelease(val tag: String, val pair: ModelStock, val kind: Kind, val version: String, val code: Int?, val state: PublicationState)

/**
 * The inputs of a rehearsal: neutral files in the place of everything that a checkout makes, so the whole workflow runs in seconds and without an image. pairs.tsv,
 * pool.tsv, releases.tsv, packages, bases/NAME with system.img and installed-files.json, and layer with one file for each SHA-256. The file [MARK] says what they
 * are. They are refused in GitHub Actions, and a real image is only made from a checkout, see [CheckoutInputs].
 */
internal class NeutralInputs(val root: Path, env: Map<String, String>) : ImageInputs(env) {
    override val rehearsal = true
    private val versions = mutableMapOf<String, String>()

    init {
        need(root.isAbsolute && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, "the inputs of the rehearsal are missing or linked")
        need(Files.exists(root.resolve(MARK), NOFOLLOW_LINKS), "LUMEN_IMAGE_INPUTS names no inputs of a rehearsal. A real image is made from the checkout alone")
        need("GITHUB_ACTIONS" !in env, "inputs of a rehearsal in GitHub Actions")
    }

    override val pairs: Map<String, PairFacts> by lazy {
        val rows = listed(root.resolve("pairs.tsv"), "pair", "base", "base-sha256", "epoch", "uuid", "build", "version")
        rows.associate { row ->
            val facts = PairFacts(row.getValue("base"), row.getValue("base-sha256"), row.getValue("epoch"), row.getValue("uuid"), row.getValue("build"))
            need(row.getValue("pair").matches(PAIR) && facts.base.matches(NAME) && facts.baseSha256.matches(SHA) && facts.epoch.matches(EPOCH) && (facts.uuid == "-" || facts.uuid.matches(UUID)) &&
                facts.build.matches(TAG) && row.getValue("version").matches(TAG), "pairs.tsv has a damaged row")
            versions[row.getValue("pair")] = row.getValue("version")
            row.getValue("pair") to facts
        }.also { need(it.size == rows.size, "pairs.tsv names a pair twice") }
    }

    override val releasesFile: Path get() = root.resolve("releases.tsv")
    override val poolFile: Path get() = root.resolve("pool.tsv")

    override fun version(pair: String): String = (pairs[pair] ?: refuse("no neutral inputs of this pair")).let { versions.getValue(pair) }

    fun base(name: String): Path = root.resolve("bases").resolve(name).resolve("system.img")
    fun buildList(name: String): Path = root.resolve("bases").resolve(name).resolve("installed-files.json")
    val packages: Path get() = root.resolve("packages")
    val layer: Path get() = root.resolve("layer")

    companion object {
        const val MARK = "REHEARSAL"
        val RUNNER = Regex("r_[0-9]{1,12}")
        private val NAME = Regex("[a-z0-9]{1,20}")
        val TAG = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,60}")
        private val EPOCH = Regex("-|[1-9][0-9]{0,10}")
        val UUID = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        fun of(env: Map<String, String>) = NeutralInputs(Path.of(env.getValue("LUMEN_IMAGE_INPUTS")), env)
    }
}

/** Native directories of a package, or null for one without native code, which every target can take. */
internal fun nativeAbis(apk: Path): Set<String>? = try {
    ZipFile(apk.toFile()).use { zip -> zip.entries().asSequence().mapNotNull { Regex("lib/([^/]+)/.+").matchEntire(it.name)?.groupValues?.get(1) }.toSet() }.ifEmpty { null }
} catch (_: java.util.zip.ZipException) { refuse("a package is not an archive: ${apk.fileName}") }

/** The files of the bundle that a system of [target] can take, by the rule of the planner. */
internal fun packagesOf(bundle: Path, target: Target): Map<String, Path> = filesOf(bundle)
    .filter { (name, file) -> !name.endsWith(".apk") || runCatching { target.requireApplication(nativeAbis(file)) }.onFailure { if (it is ImageRefused) throw it }.isSuccess }
    .also { need(it.isNotEmpty(), "no package for ${target.system} on this runner") }
