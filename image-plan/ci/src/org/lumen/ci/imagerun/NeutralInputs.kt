// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import org.lumen.ci.pool.Demand
import org.lumen.imageplan.Target
import org.lumen.imageplan.imageanswers.IMAGE_DISK_MIB

/** What one image needs beside the sources: the disk that its first step asks for, and the heap of the packer. */
internal val IMAGE_DEMAND = Demand(memoryMib = 3072, diskMib = IMAGE_DISK_MIB)

/**
 * What [count] images need that one job makes at the same time. The first one asks for the room of [IMAGE_DEMAND], and so does each later one when it begins. Three of them with the trees of two bases have
 * filled 15.5 GB at most, so 8 GB more for each further one leave that room free at any moment.
 */
internal fun imagesDemand(count: Int): Demand = (2..count).fold(IMAGE_DEMAND) { all, _ -> all + Demand(memoryMib = 3072, diskMib = 8192) }

/** What the job needs that makes the packages of all images: Gradle with its compilers, the inputs of inputs.lock and what it leaves. */
internal val SHARED_DEMAND = Demand(memoryMib = 3072, diskMib = 6144)

/**
 * What is known about one model before its image is made: the name of its base, and what the image will say about itself. A value that follows from its recipe
 * is [LATER] here, and the image says it.
 */
internal data class ModelFacts(val base: String, val baseSha256: String, val epoch: String, val uuid: String, val build: String)

/**
 * The inputs of a rehearsal: neutral files in the place of everything that a checkout makes, so the whole workflow runs in seconds and without an image. models.tsv,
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

    override val models: Map<String, ModelFacts> by lazy {
        val rows = listed(root.resolve("models.tsv"), "model", "base", "base-sha256", "epoch", "uuid", "build", "version")
        rows.associate { row ->
            val facts = ModelFacts(row.getValue("base"), row.getValue("base-sha256"), row.getValue("epoch"), row.getValue("uuid"), row.getValue("build"))
            need(row.getValue("model").matches(MODEL) && facts.base.matches(BASE) && facts.baseSha256.matches(SHA) && facts.epoch.matches(EPOCH) && (facts.uuid == "-" || facts.uuid.matches(UUID)) &&
                facts.build.matches(TAG) && row.getValue("version").matches(TAG), "models.tsv has a damaged row")
            versions[row.getValue("model")] = row.getValue("version")
            row.getValue("model") to facts
        }.also { need(it.size == rows.size, "models.tsv names a model twice") }
    }

    override val releasesFile: Path get() = root.resolve("releases.tsv")
    override val poolFile: Path get() = root.resolve("pool.tsv")

    override fun version(model: String): String = (models[model] ?: refuse("no neutral inputs of this model")).let { versions.getValue(model) }

    fun base(name: String): Path = root.resolve("bases").resolve(name).resolve("system.img")
    fun buildList(name: String): Path = root.resolve("bases").resolve(name).resolve("installed-files.json")
    val packages: Path get() = root.resolve("packages")
    val layer: Path get() = root.resolve("layer")

    companion object {
        const val MARK = "REHEARSAL"
        val RUNNER = Regex("r_[0-9]{1,12}")
        /** The name of a base in layer/bases.tsv. */
        val BASE = Regex("[a-z0-9-]{1,20}")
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
