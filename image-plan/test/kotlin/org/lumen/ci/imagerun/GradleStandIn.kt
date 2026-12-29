// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/** What a host of a case has, whatever the host of the test has. The case room asks a real one too. */
internal val NEUTRAL_HOST = HostNow(Demand(32_000, 400_000), 20_000, 300_000)

/** Only for the tests of the workflow: takes the command line that step.sh gives to Gradle and runs the named job directly in this checkout, on a host with room. */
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
            // It reads the words for users, which this copy of the checkout does not have.
            "release:releaseReport" -> Files.writeString(Files.createDirectories(Path.of(options.getValue("to"))).resolve("summary.md"), "neutral report of ${options["models"]}, ${options["ends"]}\n")
            "signOrder" -> job("imageStandIn", mapOf("imageModels" to "${options["models"]}", "imageOrder" to "yes"))
            "images+imageResults" -> { apps(module); job("imageStandIn", mapOf("imageModels" to "${options["models"]}")) }
            "release:storeAsk" -> neutralAsk(module)
            "release:storePlan" -> neutralPlan(module)
            "fetchInputs+release:storeCore" -> neutralCore(module, options.getValue("cores"))
            "fetchInputs+release:storeBuild" -> neutralStore(module, options.getValue("cores"))
            else -> job(name, options)
        }
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(1)
    }
}

/** As ToolTask of build-logic starts it. This program is compiled without the project release, and the build script gives it its classes. */
private fun releaseStep(name: String, options: Map<String, String>) {
    @Suppress("UNCHECKED_CAST")
    val steps = Class.forName("org.lumen.release.publish.ReleaseSteps").getDeclaredConstructor().newInstance() as java.util.function.BiFunction<java.io.File, List<String>, List<String>>
    val wrong = steps.apply(Path.of("").toAbsolutePath().toFile(), listOf(name) + options.map { "${it.key}=${it.value}" })
    if (wrong.isEmpty()) return
    wrong.forEach(System.err::println)
    exitProcess(1)
}

// The steps of a press for Lumen Store, whose real ones ask GitHub, the server and the repository of the modules. What they hand on has the form of the real ones.
private fun form() = ImageForm.fields(System.getenv("LUMEN_IMAGE_FORM")).mapValues { "${it.value}" }
private fun work(module: Path): Path = Files.createDirectories(module.resolve("build/image-run"))

private fun neutralAsk(module: Path) {
    Files.writeString(work(module).resolve("outputs.txt"), "form=${jsonOf(ImageForm.defaults + form().filterKeys { it in listOf("models", "kind", "store", "version") } + ("revision" to System.getenv("LUMEN_COMMIT")))}\n")
}

private fun neutralPlan(module: Path) {
    val form = form()
    val (words, models) = listOf("store", "models").map { form.getValue(it).split(' ') }
    val images = Files.writeString(Files.createDirectories(work(module).resolve("plan")).resolve(StorePlan.IMAGES), "neutral\n")
    val plan = StorePlan(Run.of(System.getenv()), form.getValue(ImageForm.APPROVAL).toLong(), form.getValue("version"), words, models, listOf("fan" to models), look(images).sha256).table.write(images.resolveSibling("plan.tsv"))
    Files.writeString(work(module).resolve("outputs.txt"), "plan=${look(plan).sha256}\nstore=${models.joinToString(",")}\n")
    println("STORE PLAN ${words.joinToString(" ")} for ${models.joinToString(" ")}")
}

private fun neutralCore(module: Path, cores: String) {
    val file = Files.writeString(work(module).resolve("core"), "neutral Lumen Core\n")
    val table = StoreMade(System.getenv("LUMEN_IMAGE_PLAN"), cores.split(',').associate { "core-host-6-$it.apk" to look(file) }).table.write(work(module).resolve("cores/${StoreMade.CORES}"))
    Files.writeString(work(module).resolve("outputs.txt"), "cores=${look(table).sha256}\n")
    println("STORE CORE of $cores")
}

private fun neutralStore(module: Path, cores: String) {
    val env = System.getenv()
    val plan = StorePlan.read(Path.of(env.getValue("LUMEN_IMAGE_HANDOVER")).resolve("plan/plan.tsv"), env["LUMEN_IMAGE_PLAN"])
    need("GH_TOKEN" !in env && "TOKEN" !in env, "the build of another repository could read a token")
    if (cores != "none") need(look(Path.of(env.getValue("LUMEN_IMAGE_HANDOVER")).resolve("cores/${StoreMade.CORES}")).sha256 == env["LUMEN_STORE_CORES"], "the table of the Lumen Cores is another one")
    val files = Files.createDirectories(work(module).resolve("store"))
    Files.writeString(files.resolve("fan-1.apk"), "neutral package of ${plan.words}\n")
    val accepted = StoreMade.keep(files, env.getValue("LUMEN_IMAGE_PLAN"), ImageStore.of(env)!!).table.write(work(module).resolve("accepted/accepted.tsv"))
    Files.writeString(work(module).resolve("public.md"), "### Lumen images: store made\nThe word of it is `${Approval.word(plan.run.id, accepted)}`.\n")
    println("STORE MADE with the Core of $cores")
}

/** What `apps` would leave, one neutral package. */
private fun apps(module: Path) { LocalRunner.neutralPackage(module.resolve(APPS).resolve("neutral/Neutral.apk"), "neutral") }
