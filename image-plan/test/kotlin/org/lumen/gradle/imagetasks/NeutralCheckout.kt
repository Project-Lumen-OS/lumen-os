// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.imagetasks

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppBundle
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppPlaces
import org.lumen.imageplan.AppRow
import org.lumen.imageplan.AppRows
import org.lumen.imageplan.Here
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.describe

internal fun digest(file: Path): String = digest(Files.readAllBytes(file))
internal fun copy(from: Path, to: Path) = Files.walk(from).use { all ->
    all.forEach { path -> to.resolve(from.relativize(path).toString()).let { if (Files.isDirectory(path, NOFOLLOW_LINKS)) Files.createDirectories(it) else Files.copy(path, it) } }
}

/**
 * A small checkout at [root] that builds the images of two real models, one with EROFS and one with ext4. The registry and the scripts are the real ones of
 * [source]. The base, the packages, the recipe and its files are made up here: the base is that of base.tsv, from which its image was made too, and the packages are no APKs.
 * The programs behind the tasks are the compiled ones of this build, [classes] and [libraries], and [types] are the task types with their parser.
 */
internal class NeutralCheckout(private val source: Path, val root: Path, classes: String, libraries: String, types: List<String>) {
    val module: Path = Files.createDirectories(root.resolve("image-plan"))
    val packages: Path = Files.createDirectory(root.resolve("packages"))
    val image: Path = root.resolve("base.img")
    private val list: Path = root.resolve("installed-files.json")
    private val programs = "$classes${java.io.File.pathSeparator}$libraries"
    /** What a model says about its image, beside the recipe that both have. */
    private val facts = mutableMapOf(
        "g0111" to listOf("tag" to "neutral-{v}", "uuid" to "neutral:{tag}:{bid}:{base_sha256}"),
        "g0058" to listOf("labels" to "contexts", "uuid" to UUID, "word.hash_seed" to SEED, "word.reserve" to RESERVE))
    /** The packages that both models take, and those of one alone, by the names of their files. */
    val taken: Map<String, List<String>>
    private val table: AppRows

    init {
        val fixtures = Here.base
        GZIPInputStream(Files.newInputStream(fixtures.resolve("base.img.gz"))).use { Files.copy(it, image) }
        val sums = Files.readAllLines(fixtures.resolve("MANIFEST.txt")).mapNotNull { Regex("([0-9a-f]{64}) {2}(base[.]\\w+)").matchEntire(it)?.destructured }.associate { (sum, name) -> name to sum }
        check(sums == mapOf("base.img" to digest(image), "base.tsv" to digest(fixtures.resolve("base.tsv")))) { "the base differs from its manifest" }

        models()
        Files.readString(source.resolve("image-plan/${AppPlaces.TABLE}")).let { place("image-plan/${AppPlaces.TABLE}", it) }
        copy(source.resolve("image-plan/published"), module.resolve("published"))
        Files.writeString(module.resolve("reviews.tsv"), Files.readAllLines(source.resolve("image-plan/reviews.tsv")).first() + "\n")
        records(fixtures.resolve("base.tsv"))

        val planner = Planner.load(module)
        // Most apps have one package for both models, and each model has its own of the others.
        table = AppRows(MODELS.flatMap { model -> planner.registry.profiles.getValue(model).apps.build.map { app -> Triple(if (app in ALONE) "$app-$model" else app, app, model) } }.groupBy { it.first }
            .map { (key, all) -> AppRow(key, all[0].second, PackageIdentity("org.lumen.neutral.${key.lowercase().replace('-', '.')}", 1, "1.0"), all.map { it.third }.toSet()) })
        val assigned = AppAssignment(planner, table) { model, failure -> throw IllegalStateException(model.id, failure) }
        taken = MODELS.associateWith { assigned.models.getValue(it).producers }
        for (row in table.rows) pack(row.key, "first")
        for (model in MODELS) {
            val apps = AppLayout.resolve(planner, model).required
            // The property that every image has once, with the packages that send statistics.
            val names = apps.zip(taken.getValue(model)).filter { it.first in listOf("LumenProjector", "LumenUpdater") }.map { assigned.identity(it.second).owner }.sorted()
            place("neutral/props-$model.txt", "ro.lumen.stats.apps=${names.joinToString(",")}\n")
        }
        place("neutral/conf.txt", "neutral line of a layer\n")
        place("image-plan/apps/packages.tsv", "key\tapp\tmodel\n") // no task makes a package here
        tables()
        report(programs)
        project(classes, libraries, types)
    }

    /** The keys of the packages that one of [models] gets. */
    fun packagesOf(models: List<String>): List<String> = table.rows.filter { row -> row.models.any { it in models } }.map { it.key }.sorted()

    fun place(name: String, text: String): Path = root.resolve(name).also { Files.createDirectories(it.parent); Files.writeString(it, text) }

    /** The neutral package [name] with this [text] inside, and apps.tsv as `apps` leaves it. */
    fun pack(name: String, text: String) {
        ZipOutputStream(Files.newOutputStream(packages.resolve("$name.apk"))).use { zip ->
            zip.putNextEntry(ZipEntry("neutral.txt").apply { time = 946684800000 })
            zip.write("NEUTRAL FILE OF A TEST, NOT AN APK: $name $text\n".toByteArray())
        }
        val rows = AppRows.text(table.rows).lines().drop(1).filter { it.isNotEmpty() }.associateBy { it.substringBefore('\t') }.filterKeys { Files.exists(packages.resolve("$it.apk")) }
        Files.write(packages.resolve(AppBundle.INDEX), listOf((AppRows.head + AppRows.finished).joinToString("\t")) + rows.map { (key, row) -> packages.resolve("$key.apk").let { "$row\t${Files.size(it)}\t${digest(it)}\t-" } })
        // The same in the places where the tasks of the packages leave it.
        val made = module.resolve("build/apps").also { Files.createDirectories(it.resolve("facts")); Files.createDirectories(it.resolve("packages")) }
        Files.copy(packages.resolve("$name.apk"), made.resolve("packages/$name.apk"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Files.writeString(made.resolve("facts/$name.tsv"), Files.readAllLines(packages.resolve(AppBundle.INDEX)).single { it.startsWith("$name\t") }.split('\t').filterIndexed { index, _ -> index != 5 }.joinToString("\t", postfix = "\n"))
        place("image-plan/build/app-sources/reports/packages.tsv", AppRows.text(table.rows))
    }

    /** The records of the base, as image-plan/bases has them for a real one. */
    private fun records(table: Path) {
        class Row(val path: String, val type: String, val attributes: List<String>, val mask: String, val text: String) { val sha256 get() = digest(text) }
        val rows = Files.readAllLines(table).drop(1).map { it.split('\t') }.map { cells ->
            // A line end is written as awk reads it in MANIFEST.txt.
            Row(cells[0], cells[1], listOf(cells[2], cells[3], cells[4], "u:object_r:${cells[5]}:s0"), cells[6], if (cells[1] == "f") cells[7].replace("\\n", "\n").repeat(cells[8].toInt()) else cells[7])
        }.sortedBy { if (it.path == ".") "" else it.path }
        val (listed, alone) = rows.filter { it.type != "d" }.partition { it.path.startsWith("system/") }
        Files.writeString(list, listed.sortedByDescending { it.text.length }.joinToString(",\n", "[\n", "\n]") { "  {\n    \"SHA256\": \"${it.sha256}\",\n    \"Name\": \"/${it.path}\",\n    \"Size\": ${it.text.length}\n  }" })
        fun write(name: String, header: String, rows: List<List<String>>) = place("image-plan/bases/$BASE/$name", (listOf(header.split(' ')) + rows).joinToString("") { it.joinToString("\t", postfix = "\n") })
        val sources = listOf(listOf("neutral/base", digest("neutral base").take(40)))
        write("sources.tsv", "name revision", sources)
        val inventory = write("inventory.tsv", "path type mode uid gid label capability size sha256 target", rows.map { row ->
            listOf(row.path, row.type) + row.attributes + row.mask + when (row.type) { "f" -> listOf("${row.text.length}", row.sha256, "-"); "l" -> listOf("-", "-", row.text); else -> listOf("-", "-", "-") }
        })
        write("capabilities.tsv", "path permitted source", rows.filter { it.mask != "0x0" }.map { listOf(it.path, it.mask, "neutral") })
        write("origin.tsv", "name sha256 proves", listOf(listOf("BUILD_STAGE", "-", "-")) + (alone.filter { it.type == "f" }.map { listOf("file/${it.path}", it.sha256, "a neutral text") } +
            listOf(listOf("build-list", digest(list), "a neutral list, not of a build"), listOf("inventory", digest(inventory), "neutral"), listOf("sources", digest(sources.single().joinToString("\t", postfix = "\n")), "neutral"))).sortedBy { it.first() })
    }

    /** Another value of one fact of [model], with the plans that follow from it. Those of the other models stay as they are. */
    fun fact(model: String, key: String, value: String) {
        facts[model] = facts.getValue(model).map { if (it.first == key) key to value else it }.also { check(it != facts[model]) }
        models()
        val (plans, report) = module.resolve("layer/plans") to root.resolve("report")
        val before = MODELS.map { it.substringBefore('-') }.filter { it != model }.associateWith { Files.readString(plans.resolve("$it.tsv")) }
        for (old in listOf(plans, report)) Files.walk(old).use { all -> all.toList().asReversed().forEach(Files::delete) }
        report(programs)
        check(before.all { (other, text) -> Files.readString(plans.resolve("$other.tsv")) == text }) { "the plan of another model has changed" }
    }

    /** The two models with the facts of this checkout about their images. */
    private fun models() = facts.forEach { (model, own) -> describe(source, root, model, listOf("recipe" to "neutral", "base" to BASE, "epoch" to "{bidepoch}", "budget" to BUDGET) + own) }

    /** The layer: two files, a directory and the properties. The labels of the model with ext4 come from the file contexts of the base, so it asks those too: it is the one that nothing is installed on out of Lumen Live. */
    private fun tables() {
        fun table(name: String, vararg lines: String) = place("image-plan/layer/$name", lines.joinToString("\n", postfix = "\n") { it.replace('|', '\t') })
        val attributes = "0644|0|0|$SYSTEM"
        table("bases.tsv", "layer-bases|2", "base|image|source|product|published|abi|uffd", "$BASE|${digest(image)}|${digest("neutral-source")}|neutral|-|arm64|yes")
        table("recipes/neutral.tsv", "layer-recipe|2", "when|operation|by|path|source|value|mode|uid|gid|label", "*|file|-|build.prop|neutral/props-{codename}.txt|-|$attributes", "*|file|-|etc/neutral.conf|neutral/conf.txt|-|$attributes",
            "*|directory|-|etc/neutral|-|-|0755|0|0|$SYSTEM", "*|file|-|etc/neutral/more.conf|neutral/conf.txt|-|$attributes", "!install|check|contexts|.|-|etc/selinux/neutral_contexts|-|-|-|-")
        table("questions.tsv", "layer-questions|2", "question|recipe|when|times", "contexts|neutral|!install|1")
        table("left.tsv", "layer-left|2", "recipe|when|state|what", "neutral|*|key|Nothing here is signed.")
        // The packages are none and the property files are nearly empty, so of the policy only its form is left, with one rule.
        table("../policy/rules.tsv", "image-policy|1", "rule|kind|subject|want|write|why", "neutral|no-name|*.neutral|-|-|nothing has this name")
        table("../policy/exceptions.tsv", "image-policy-exceptions|1", "rule|scope|path|match|want|reason")
    }

    /** Lets the program of layerReport write the plans, which nobody reviews here. */
    private fun report(classPath: String) {
        val report = root.resolve("report")
        val process = ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classPath, "org.lumen.imageplan.systemlayer.LayerReportKt", "$module", "$report").redirectErrorStream(true).start()
        val said = process.inputStream.readBytes().decodeToString()
        check(process.waitFor() == 0) { said }
        Files.move(report.resolve("plans"), module.resolve("layer/plans"))
    }

    private fun project(classes: String, libraries: String, types: List<String>) {
        place("settings.gradle.kts", "rootProject.name = \"neutral\"\ninclude(\":image-plan\")\nincludeBuild(\"packaging-tasks\")\n")
        // The task types that this build has compiled, under the coordinates that the scripts ask for.
        place("packaging-tasks/settings.gradle.kts", "rootProject.name = \"packaging-tasks\"\n")
        place("packaging-tasks/build.gradle.kts", "group = \"org.lumen.gradle\"\nconfigurations.create(\"default\")\n" + types.joinToString("") { "artifacts.add(\"default\", file(\"$it\"))\n" })
        // In the place of the task that fetches the files of inputs.lock.
        place("build.gradle.kts", """
            tasks.register("fetchImageInputs") {
                val table = layout.buildDirectory.file("gradle/inputs/fetchImageInputs.tsv").get().asFile
                val rows = mapOf("base-$BASE" to "$image", "base-$BASE-files" to "$list") - providers.gradleProperty("neutralLacks").getOrElse("")
                doLast { table.parentFile.mkdirs(); table.writeText("name\tpath\n" + rows.map { "${'$'}{it.key}\t${'$'}{it.value}\n" }.joinToString("")) }
            }
        """.trimIndent() + "\n")
        place("image-plan/build.gradle.kts", """
            buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }
            extra["packagingClasses"] = files("$classes".split(File.pathSeparator))
            extra["packagingLibraries"] = files("$libraries".split(File.pathSeparator))
            for (name in listOf("assembleApps", "modelFiles")) tasks.register(name) // the packages are there already, and no image here has a file of its model
            tasks.register<org.lumen.gradle.apps.AppRules>("dexRules") { enabled = false } // and have no classes
            extra["imageFreeMib"] = providers.gradleProperty("neutralFreeMib").getOrElse("20000").toLong()
            for (name in listOf("pax-stream", "images")) apply(from = "${source.resolve("image-plan/gradle")}/${'$'}name.gradle.kts")

            // What goes wrong in a build, by the name that its case gives. It keeps nothing of this script, as every action here.
            class Flip(private val made: File) : Action<Task> {
                override fun execute(task: Task) = made.listFiles()!!.single { it.name.startsWith("image.") }.let { file -> java.io.RandomAccessFile(file, "rw").use { val at = it.length() / 2; it.seek(at); val old = it.read(); it.seek(at); it.write(old xor 1) } }
            }
            class Rewrite(private val made: File) : Action<Task> {
                override fun execute(task: Task) { val old = made.readText(); made.writeText(old.replace(Regex("listed-files\t[0-9]+"), "listed-files\t99999").also { check(it != old) }) }
            }
            val model = providers.gradleProperty("neutralModel").getOrElse("${MODELS[0]}")
            val made = layout.buildDirectory.dir("images/work/${'$'}model").get().asFile
            when (val wrong = providers.gradleProperty("neutralWrong").orNull) {
                null -> Unit
                "image-before-check" -> tasks.named("imagePack-${'$'}model") { doLast(Flip(made.resolve("image"))) }
                "image-after-check" -> tasks.named("imageCheck-${'$'}model") { doLast(Flip(made.resolve("image"))) }
                "time-limit" -> tasks.named("imageCheck-${'$'}model") { timeout.set(java.time.Duration.ofMillis(1)) }
                "stage-text" -> tasks.named("imageStage-${'$'}model") { doLast(Rewrite(made.resolve("delivery/stage.tsv"))) }
                else -> error("unknown ${'$'}wrong")
            }
        """.trimIndent() + "\n")
    }

    companion object {
        /** A model with EROFS and the one with ext4. */
        val MODELS = listOf("g0111", "g0058")
        const val BASE = "neutral"
        const val UUID = "2c1d0e9f-8a7b-4c6d-9e5f-4a3b2c1d0e9f"
        const val SEED = "7a6b5c4d-3e2f-4d1c-8b9a-0f1e2d3c4b5a"
        /** Apps of which each of the two models has its own package. */
        private val ALONE = setOf("LumenProjector", "LumenUpdater", "LumenFrameworkOverlay")
        /** Neither of the two is what a packer takes for a model that has none of its own. */
        const val RESERVE = "33554432"
        const val BUDGET = "2600000000"
        private const val SYSTEM = "u:object_r:system_file:s0"
    }
}
