// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.tracks.pool.Demand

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
            "matrixCheck" -> println("MATRIX CHECK stands in the build and is no job of this one")
            "fetchInputs+apps+gmsProps" -> apps(module)
            "signOrder" -> job("imageStandIn", mapOf("imagePair" to "${options["model"]}-${options["stock"]}", "imageOrder" to "yes"))
            "image" -> { apps(module); job("imageStandIn", mapOf("imagePair" to "${options["model"]}-${options["stock"]}")) }
            else -> job(name, options)
        }
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(1)
    }
}

/** What `apps` would leave, one neutral package. */
private fun apps(module: Path) { LocalRunner.neutralPackage(module.resolve(APPS).resolve("neutral/Neutral.apk"), "neutral") }
