// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import org.lumen.imageplan.systemlayer.LayerIssue.*
import org.lumen.models.Decision
import org.lumen.models.Model
import org.lumen.models.Models

/**
 * Where the files of a layer lie. A row names a file by its path in the [checkout]. Two first directories are none of the checkout: "made/" is what the build
 * makes before the image, below one of the directories [made], and "inputs/" what Git cannot hold, in [fetched] by its name in inputs.lock. Those two are only
 * there when an image is built. Every file is read once, so whoever asks a text and whoever places it see the same bytes.
 */
internal class LayerFiles(checkout: Path, private val made: List<Path> = emptyList(), private val fetched: Map<String, Path> = emptyMap()) {
    private val checkout: Path = checkout.toRealPath()
    private val contents = ConcurrentHashMap<String, ByteArray>()
    /** The names in inputs.lock. Null in a checkout without one, as in a neutral case. */
    private val locked: Set<String>? by lazy {
        this.checkout.resolve(LOCK).takeIf { Files.isRegularFile(it, NOFOLLOW_LINKS) }?.let { file -> Files.readAllLines(file).filter { it.isNotBlank() && !it.startsWith("#") }.drop(1).map { it.substringBefore('\t') }.toSet() }
    }

    /** Whether a row can name [file]: it is in the checkout, or it has the name of something that is made or fetched. */
    fun knows(file: String): Boolean = LayerPlan.direct(file) && when {
        file.startsWith(MADE) -> madeNames.matches(file.removePrefix(MADE))
        file.startsWith(FETCHED) -> file.removePrefix(FETCHED).let { locked?.contains(it) ?: LayerPlan.name.matches(it) }
        else -> Files.isRegularFile(checkout.resolve(file), NOFOLLOW_LINKS)
    }

    /** What lies in a [folder] of the checkout, in order. A link and a folder in it are no files, and neither is one whose name no row could have. */
    fun names(folder: String): List<String> = checkout.resolve(folder).takeIf { LayerPlan.direct(folder) && Files.isDirectory(it, NOFOLLOW_LINKS) }?.let { place ->
        Files.list(place).use { all -> all.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.map { "${it.fileName}" }.toList() }.filter(LayerPlan.name::matches).sorted()
    }.orEmpty()

    /** The models of the checkout that get an image. */
    fun models(): List<Model> = Models.of(checkout).built.filter { it.release.decision != Decision.HOLD }

    private fun place(file: String): Path? = when {
        file.startsWith(MADE) -> made.map { it.resolve(file.removePrefix(MADE)) }.firstOrNull { Files.exists(it, NOFOLLOW_LINKS) }
        file.startsWith(FETCHED) -> fetched[file.removePrefix(FETCHED)]
        else -> checkout.resolve(file).takeIf { Files.exists(it, NOFOLLOW_LINKS) }
    }

    /** Where a [file] lies that was read. */
    fun path(file: String): Path = checkNotNull(place(file))

    /** Why [input] cannot be read, null if it can. */
    fun lacks(input: LayerInput): String? = try { read(input); null } catch (refused: LayerRefused) { refused.where }

    fun read(input: LayerInput): ByteArray = contents.computeIfAbsent(input.file) { file ->
        val path = place(file) ?: throw LayerRefused(OBJECT_MISSING, "$file: ${if (file.startsWith(MADE)) "no task has made it" else if (file.startsWith(FETCHED)) "not fetched, see inputs.lock" else "not in the checkout"}")
        layerNeed(Files.isRegularFile(path, NOFOLLOW_LINKS), OBJECT_KIND, file)
        if (!file.startsWith(FETCHED)) layerNeed(path.toRealPath().endsWith(file.removePrefix(MADE)), OBJECT_KIND, "$file: a link leads there")
        Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(MAX + 1) }.also { layerNeed(it.size in 1..MAX, OBJECT_KIND, "$file: ${it.size} bytes") }
    }

    companion object {
        const val MADE = "made/"
        const val FETCHED = "inputs/"
        private const val LOCK = "inputs.lock"
        /** No file of a layer is longer. The compiled projector app of the Play 6 has almost nine. */ const val MAX = 16 shl 20
        /** What the build makes: the certificates for the updates of a model and what it can do, the code of a package for the base of the Play 6, and the sign-in helper for both processors. */
        private val madeNames = Regex("devices/[a-z0-9]+/image/(otacerts\\.zip|capabilities_prop\\.txt)|arm32-legacy/[A-Za-z0-9]+\\.(odex|vdex)|gmsprops/(liblumen_gmsprops-(arm|arm64)\\.so|lumen_gmsprops-(arm|arm64))")

        /** The checkout around [layer], the directory with the tables of its module. */
        fun around(layer: Path) = LayerFiles(layer.resolve("../.."))
    }
}
