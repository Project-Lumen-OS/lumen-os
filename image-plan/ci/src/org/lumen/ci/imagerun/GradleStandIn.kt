// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.ci.pool.Demand

/** What a host of a case has, whatever the host of the test has. The case room asks a real one too. */
internal val NEUTRAL_HOST = HostNow(Demand(32_000, 400_000), 20_000, 300_000)

/** Only for imageRunTest: takes the command line that step.sh gives to Gradle and runs the named job directly in this checkout, on a host with room. */
fun main(args: Array<String>) {
    val called = args.filter { it.startsWith(":") }.map { it.removePrefix(":").removePrefix("image-plan:") }
    val name = called.joinToString("+")
    val options = args.filter { it.startsWith("-P") }.associate { it.removePrefix("-P").substringBefore('=') to it.substringAfter('=') }
    need(listOf("--no-daemon", "--no-configuration-cache").all(args::contains), "step.sh lost an option of Gradle")
    val module = Path.of("image-plan").toAbsolutePath()
    fun job(name: String, options: Map<String, String>) = ImageJob(module, module.resolve("build/image-run"), options, System.getenv(), ::println) { NEUTRAL_HOST }.run(name)
    try {
        when (name) {
            // The question about the tables stands in the build and is no job of this one.
            "matrixCheck+imagePlan" -> job("imagePlan", options)
            "fetchInputs+apps+gmsProps+imageCommon" -> { apps(module); job("imageCommon", options) }
            "imageNothing+imageCommon" -> called.forEach { job(it, options) }
            // The one step of the project release that a rehearsal does for real. Its answer comes from the neutral signer.
            "release:signedFiles" -> releaseStep("signedFiles", options)
            // These two ask GitHub or read what no rehearsal has.
            "release:releaseOffersCheck" -> Files.writeString(Path.of(options.getValue("report")), "* neutral\n")
            "release:releaseReport" -> Files.writeString(Files.createDirectories(Path.of(options.getValue("to"))).resolve("summary.md"), "neutral report, ${options["ends"]}\n")
            "release:releaseAfter", "release:modelsTable" -> println("RELEASE $name stands in the build")
            "signOrder" -> job("imageStandIn", mapOf("imageModels" to "${options["models"]}", "imageOrder" to "yes"))
            "images+imageResults" -> { apps(module); job("imageStandIn", mapOf("imageModels" to "${options["models"]}")) }
            else -> job(name, options)
        }
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(1)
    }
}

/** As ToolTask of build-logic starts it. This program is compiled without the project release, and imageRunTest gives it its classes. */
private fun releaseStep(name: String, options: Map<String, String>) {
    @Suppress("UNCHECKED_CAST")
    val steps = Class.forName("org.lumen.release.publish.ReleaseSteps").getDeclaredConstructor().newInstance() as java.util.function.BiFunction<java.io.File, List<String>, List<String>>
    val wrong = steps.apply(Path.of("").toAbsolutePath().toFile(), listOf(name) + options.map { "${it.key}=${it.value}" })
    if (wrong.isEmpty()) return
    wrong.forEach(System.err::println)
    exitProcess(1)
}

/** What `apps` would leave, one neutral package. */
private fun apps(module: Path) { LocalRunner.neutralPackage(module.resolve(APPS).resolve("neutral/Neutral.apk"), "neutral") }
