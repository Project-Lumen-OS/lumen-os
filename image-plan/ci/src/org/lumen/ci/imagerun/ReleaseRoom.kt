// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/**
 * The folder LUMEN_RELEASES of the computer that publishes. The images of each press have a folder there, named by their word: `images/<model>` is the copy of the accepted image, `work/<model>` what the
 * class Queue of the project release makes of it, and `GO` in that says that the publication of the version has begun. A wave of all models is the largest thing on that disk, so its room is asked for
 * before anything is made, and what is of no use any more goes before the next images are laid there.
 */
internal object ReleaseRoom {
    /** Which models these images are of and their versions, for releaseStage. */
    const val MODELS = "models.tsv"
    /** The number of the run of the button that was here last. */
    const val PRESS = "press"
    /** One model until it is out: its image, its update package, and its files with the computer with the keys. Measured with all 34 of them on 29 December 2026. */
    private const val EACH_MIB = 2_048L
    /** What the store takes for one image beside that. */
    private const val IMAGE_MIB = 800L
    /** What stays free on that disk, as in [ImageStore]. */
    private const val RESERVE_MIB = 16_384L
    private val KEEP: Duration = Duration.ofDays(30)
    private val WORD = Regex("[0-9]{1,19}\\.[0-9a-f]{40}")

    /** What has to be free for the stages of a release of so many [images], in MiB. */
    fun of(images: Int): Long = images * EACH_MIB

    /** How much lies in that folder, which nobody but its account can see. release.sh writes it into the folder of the questions, [handover]. */
    fun held(handover: Path?): Long = try { handover?.resolve("releases-mib")?.let { Files.readString(it).trim().toLongOrNull() } ?: 0 } catch (_: java.io.IOException) { 0 }

    /** Refuses a release that would find no room after hours of building. [free] is what the disk of the first computer has, with everything that may go there for it. */
    fun demand(images: Int, free: Long) = (of(images) + images * IMAGE_MIB + RESERVE_MIB).let { wanted ->
        need(free >= wanted, "no room for a release of $images images: the first computer needs $wanted MiB of disk for it and has $free, when the images of checks and the work of earlier releases are gone. Free ${wanted - free} MiB there, or press for fewer models")
    }

    /**
     * Makes room beside [own], the folder of this press for its [models]: all of a press goes that nobody has started a stage of for [KEEP], and of one that has [ended] what it has left of the same models.
     * What was let go stays until its time is over: nobody else has these files to finish a publication that broke off, and a withdrawal needs what the channels said before. A press that is still at work
     * keeps everything, whichever of the two has come first.
     */
    fun tidy(own: Path, models: Collection<String>, ended: Set<Long>, now: Instant = Instant.now()): List<String> = Files.list(own.parent).use { it.toList() }.sorted()
        .filter { it != own && WORD.matches("${it.fileName}") && Files.isDirectory(it, NOFOLLOW_LINKS) }.flatMap { old ->
            val name = "${old.fileName}"
            when {
                Files.getLastModifiedTime(old.resolve(MODELS).takeIf(Files::exists) ?: old).toInstant() < now - KEEP -> listOf(name).also { LocalRunner.wipe(old) }
                old.resolve(PRESS).takeIf(Files::isRegularFile)?.let { Files.readString(it).trim().toLongOrNull() } !in ended -> emptyList()
                else -> models.filter { model -> Files.notExists(old.resolve("work/$model/GO")) }.map { model -> listOf("images", "work").map { old.resolve("$it/$model") }.filter(Files::exists) to "$name of $model" }
                    .filter { (places, _) -> places.isNotEmpty() }.map { (places, what) -> places.forEach(LocalRunner::wipe); what }
            }
        }
}
