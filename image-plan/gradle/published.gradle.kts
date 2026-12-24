import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What a finished image has lost against the last published image of its model. packagingClasses, packagingLibraries and packagingChecks come from packaging-adapter.gradle.kts.
// The lists name the files of a base, so they lie outside of the repository. PublishedList.kt describes their form.
val publishedRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val publishedChecks = files(extra["packagingChecks"], publishedRuntime, layout.buildDirectory.file("classes/check.jar"))
val publishedRoot = layout.buildDirectory.dir("published")
val publishedSuffix = ".tsv"
val publishedDirectory = extra["teachingDirectory"] as File
val publishedTables = extra["teachingTables"] as FileTree

fun publishedProperty(name: String): String = requireNotNull(providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }) { "BLOCKED: $name required" }

/** An existing file outside of the repository, without a link in its path. */
fun publishedInput(name: String): File = File(publishedProperty(name)).also { file ->
    require(file.isAbsolute && file.canonicalFile == file && file.isFile) { "BLOCKED: $name is missing or linked" }
    require(!file.startsWith(projectDir.canonicalFile.parentFile)) { "BLOCKED: $name lies in the repository" }
}

tasks.register<JavaExec>("publishedList") {
    group = "lumen"
    description = "Write the list of the published image -PpublishedImage=<file> of the model -PpublishedModel=<id> to build/published/<id>.tsv: names, sizes, digests and property lines. EROFS with LZ4 or ext4. No content is kept."
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("a list names the files of a base") { true }
    classpath = publishedRuntime
    mainClass.set("org.lumen.imageplan.published.PublishedReadKt")
    maxHeapSize = "1g"
    doFirst {
        val model = publishedProperty("publishedModel").also { require(it.matches(Regex("[a-z0-9]+"))) { "BLOCKED: publishedModel is no id of a model" } }
        val list = publishedRoot.get().file(model + publishedSuffix).asFile
        val scratch = temporaryDir.resolve("packages")
        delete(list, scratch)
        mkdir(list.parentFile)
        args(publishedInput("publishedImage"), scratch, list)
    }
}

// Not a step of an image: a checking build needs no published one.
tasks.register<JavaExec>("publishedReport") {
    group = "lumen"
    description = "Compare the image that build/images has for -PpublishedPair=MODEL-STOCK with -PpublishedList=<model>.tsv, the list of the last published image of that model. Names every file, entry of a " +
        "package and property that is gone, and leaves build/published/<pair>/report.tsv. Without a row in published/changes.tsv for each of them, or in a second table of this form in -PpublishedDecisions=<file>, no version of a release passes."
    mustRunAfter(project.extra["imageMade"] as List<*>)
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer belongs to its build") { true }
    classpath = publishedRuntime
    mainClass.set("org.lumen.imageplan.published.PublishedReportKt")
    maxHeapSize = "1g"
    doFirst {
        val pair = publishedProperty("publishedPair").also { require(it.matches(Regex("[a-z0-9]+-v?[0-9.]+"))) { "BLOCKED: publishedPair is no model with its stock" } }
        val result = publishedRoot.get().dir(pair).asFile
        val scratch = temporaryDir.resolve("packages")
        delete(result, scratch) // before any refusal: the report about an earlier image must not outlive it
        val image = layout.buildDirectory.dir("images/$pair").get().asFile
        require(image.resolve("system.img").isFile) { "BLOCKED: there is no image of $pair in $image" }
        mkdir(result.parentFile)
        args(listOf(projectDir, pair, image, publishedInput("publishedList"), scratch, result) + listOfNotNull(providers.gradleProperty("publishedDecisions").orNull?.let { publishedInput("publishedDecisions") }))
    }
}

suites.add("publishedTest", ADAPTER, "org.lumen.imageplan.published.PublishedTestKt")
tasks.register<SuiteRun>("publishedTest") {
    group = "verification"
    description = "Lose files, entries, properties, versions and repairs in neutral lists, packages and a neutral delivery, and require that the report names each of them (-PpublishedCase=id,id). No published image, no APK."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("publishedCase").orElse("all")
    val images = file("src/packagingTest/fixtures/erofs-lz4")
    inputs.files(publishedTables, "published/changes.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(images).withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = publishedChecks
    mainClass.set("org.lumen.imageplan.published.PublishedTestKt")
    maxHeapSize = "256m"
    takes(listOf(publishedDirectory, file("published/changes.tsv"), images, scratch.get().asFile, selection.get()))
}
