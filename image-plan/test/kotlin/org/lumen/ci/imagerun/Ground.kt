// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.io.TempDir
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.imageplan.Here
import org.lumen.imageplan.Planner

/** What the tests of the image workflow stand on. Each one has its own. */
internal abstract class Ground {
    /** The workflows, the programs behind them and the tables of the real models, see rehearsedCheckout in build.gradle.kts. A run of image.yml copies all of it for each computer. */
    val source: Path = Path.of(System.getProperty("lumen.checkout")).toRealPath()
    @TempDir lateinit var scratch: Path
    /** For what a test writes. */
    val work: Path by lazy { scratch.toRealPath() }
    /** The tasks of this build that a workflow can call. */
    val tasks by lazy { System.getProperty("lumen.tasks").split(',').toSet() }
    val module get() = source.resolve("image-plan")
    val planner get() = Here.planner
    val registry get() = planner.registry
    val teaching get() = Here.teaching
    val starts by lazy { LiveStarts.load(module.resolve("registry.toml"), registry) }
    val workflowText by lazy { Files.readString(source.resolve(JOBS)) }
    val releaseText by lazy { Files.readString(source.resolve(RELEASE)) }
    val stageText by lazy { Files.readString(source.resolve(STAGE)) }
    val formText by lazy { Files.readString(source.resolve(FORM)) }
    val images get() = Workflow(workflowText, Workflow.BOTH)
    val run = Run("9001", 1, 1, REVISION)
    fun place(name: String): Path = Files.createDirectory(work.resolve(name))
    fun form(target: String, kind: String = "check", delivery: String = "as_allowed", version: String = "auto", models: String = "", repeat: String = "") =
        """{"target":"$target","models":"$models","kind":"$kind","delivery":"$delivery","version":"$version","revision":"main","repeat":"$repeat"}"""
    fun read(raw: String) = ImageForm.read(raw, registry)
    /** The planner of a registry with [entries] as `candidates` of [model], and none of any other. The reviewed one has only what the owner allows. */
    fun allowing(model: String, vararg entries: String): Planner {
        val text = Files.readAllLines(module.resolve("registry.toml")).filterNot { it.startsWith("candidates = ") }
            .joinToString("\n") { if (it == "[model_$model]" && entries.isNotEmpty()) "$it\ncandidates = [${entries.joinToString { entry -> "'$entry'" }}]" else it }
        return Planner.parse(text, Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv"))).also { check(it.registry.profiles.getValue(model).candidates.size == entries.size) }
    }
    /** Neutral inputs for every model that is not held, so that only the rules decide. */
    val everything by lazy {
        registry.planned().associate { model ->
            model.id to if (model.capabilities.abi.system == "arm64") "arm64" else if (model.recipe == "play6") "arm32-legacy" else "arm32"
        }
    }
    fun inputs(name: String, models: Map<String, String> = everything, releases: List<String> = emptyList(), disk: Long = 100_000) =
        NeutralInputs(LocalRunner.neutralInputs(place(name), models, releases, disk), emptyMap())
    /** The checkout as the input of real images, on one neutral computer. [by] says which releases the registry allows, and [known] has the releases that went out. */
    fun checkout(by: Planner = planner, recipes: Map<String, Recipe> = recipesOf(module.resolve("layer")), known: List<String> = emptyList()): CheckoutInputs {
        val root = Files.createTempDirectory(work, "checkout-")
        return CheckoutInputs(checkoutEnv(root, known), by.registry, recipes)
    }
    fun checkoutEnv(root: Path, known: List<String>): Map<String, String> {
        val pool = Files.createDirectories(root.resolve("pool"))
        Files.writeString(pool.resolve("r_1.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\nr_1\t${Instant.now().epochSecond}\t1\t16000\t100000\t100000\t-\n")
        val releases = root.resolve("releases.tsv")
        if (Files.notExists(releases)) Files.writeString(releases, (listOf("tag\tmodel\tversion\tstate") + known).joinToString("") { "$it\n" })
        return mapOf("LUMEN_IMAGE_POOL" to "$pool", "LUMEN_KNOWN_RELEASES" to "$releases")
    }
    fun rules(admitted: Set<String> = emptySet()) = Rules(planner, emptyMap(), admitted, starts)
    /** The stocks that the registry has for a model today. A case says what holds for the ones that it is about, and one more changes nothing. */
    fun stocks(model: String) = registry.profiles.getValue(model).versions
    /** The same ones by their row in live-starts.tsv: with one, and without. */
    fun live(model: String) = stocks(model).partition { Way.LIVE in waysOf(planner, starts, registry.model(model), it) }
    fun plan(raw: String, given: NeutralInputs, admitted: Set<String> = emptySet()) = planImages(rules(admitted), read(raw), given, run)
    // The whole graph below. bash and step.sh are the real ones, only Gradle is a small program that calls the same job at once.
    val small by lazy { listOf("g0111", "g0082", "g0155", "g0130").associateWith(everything::getValue) }
    val stub by lazy {
        val home = place("stub-gradle")
        val file = Files.createDirectory(home.resolve("bin")).resolve("gradle")
        Files.writeString(file, "#!/bin/sh\nexec \"\$JAVA_HOME/bin/java\" -Xmx128m -XX:TieredStopAtLevel=1 -cp '${System.getProperty("java.class.path")}' org.lumen.ci.imagerun.GradleStandInKt \"\$@\"\n")
        file.toFile().setExecutable(true)
        home
    }
    /** Three hosts with room. If a job waits for some all the same, the log of the test says so at once and not only after the half hour of image.yml. */
    fun hosts(root: Path, given: Path, from: Path = source, signs: () -> Boolean = { true }, spoil: (String, Path) -> Unit = { _, _ -> }) =
        LocalRunner(from, root, stub, given, 3, say = { if ("IMAGE ROOM waits" in it) println(it) }, signs = signs, spoil = spoil)
    fun graph(name: String, start: LocalStart, given: Path = LocalRunner.neutralInputs(place("$name-inputs"), small), root: Path = place(name), spoil: (String, Path) -> Unit = { _, _ -> }) =
        hosts(root, given, spoil = spoil).start(start, REVISION)
}

internal const val REVISION = LocalRunner.REVISION
internal val sha = { n: Int -> "%064x".format(n) }
internal fun <T> same(seen: T, expected: T) = check(seen == expected) { "seen $seen, expected $expected" }
internal fun refused(reason: String, block: () -> Any?) {
    val error = runCatching(block).exceptionOrNull()
    check(error is ImageRefused && reason in error.message.orEmpty()) { "expected \"$reason\", seen $error" }
}
/** One version as releaseKnown has it. */
internal fun release(tag: String, model: String, state: String = "out") = listOf(tag, model, Regex("[0-9]+\\.[0-9]+\\.[0-9]+.*").find(tag)!!.value, state).joinToString("\t")
internal fun ImagePlan.names() = images.map { it.model }.toSet()
internal fun LocalRunner.Ran.states(vararg states: Pair<String, String>) = results.filterValues { it != "skipped" }.let { seen -> check(seen == states.toMap()) { "seen $seen, expected ${states.toMap()}, ${log.takeLast(12)}" } }
internal fun LocalRunner.Ran.good() = states(*results.keys.map { it to "success" }.toTypedArray())
internal fun LocalRunner.Ran.said(text: String) = check(log.any { text in it }) { "\"$text\" not in ${log.takeLast(12)}" }
