// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.tracks.form.FlatJson

/** Models of both ABIs with one and with several stocks, for a rehearsal that is given no inputs. */
internal val NEUTRAL_PAIRS = mapOf("g0111-v1.3.38" to "arm64", "g0082-v6.15.58" to "arm64", "g0082-v6.15.62" to "arm64", "g0082-v6.15.19" to "arm64", "g0155-v1.1.78" to "arm32", "g0171-v1.2.11" to "arm32",
    "g0130-v6.16.24" to "arm32", "g0058-v1.7.116" to "arm32-legacy", "kd11cn-1.1.52.6" to "arm64")

/**
 * CHECKOUT PLACE GRADLE FORM REAL RELEASE REVISION: one start of image.yml on this machine, with a Gradle process for every step. With RELEASE = yes every
 * stage of a release of its images follows, but for its programs. With REAL = yes the tasks of the checkout make everything, else the inputs are neutral. A real beta ends
 * where it needs its signature.
 */
fun main(args: Array<String>) {
    val (source, place, gradle, form) = args
    val (real, release, revision) = args.drop(4)
    val root = Path.of(place)
    try {
        need("GITHUB_ACTIONS" !in System.getenv(), "a rehearsal is for a machine of ours, not for GitHub Actions")
        need(release != "yes" || real != "yes", "the stages of a release are rehearsed with neutral files alone: with real images their programs would publish")
        need(root.isAbsolute && Files.notExists(root) && Files.isDirectory(root.parent) && root.parent.toRealPath() == root.parent, "the rehearsal needs a new place")
        Files.createDirectory(root)
        val inputs = if (real == "yes") null else LocalRunner.neutralInputs(Files.createDirectory(root.resolve("inputs")), NEUTRAL_PAIRS)
        // One Gradle home for all hosts, as the hosts of one computer have. What the computer gives beside it goes on to the jobs.
        val shared = mapOf("LUMEN_GRADLE_USER_HOME" to "${Files.createDirectory(root.resolve("gradle-home"))}", "LUMEN_OFFLINE" to "yes") +
            System.getenv().filterKeys { it in setOf("LUMEN_GRADLE_USER_HOME", "LUMEN_BUILD_CACHE", "LUMEN_SHARED_CACHE", "LUMEN_OFFLINE", "LUMEN_WORKERS", "LUMEN_IMAGE_POOL", "LUMEN_CACHE", "ANDROID_HOME") }
        val fields = FlatJson(form).parse().mapValues { "${it.value}" }
        val local = LocalRunner(Path.of(source).toRealPath(), root, Path.of(gradle), inputs, 1, shared, ::println)
        val runs = mutableListOf(local.start(LocalStart(fields, 1), revision))
        if (release == "yes") runs += local.start(LocalRelease(1), revision)
        println("IMAGE REHEARSAL ${runs.flatMap { ran -> ran.results.map { "${it.key}=${it.value}" } }.joinToString(" ")} neutral=${real != "yes"} sent=nothing")
        if (runs.any { ran -> ran.results.values.any { it == "failure" } }) exitProcess(1)
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(2)
    }
}
