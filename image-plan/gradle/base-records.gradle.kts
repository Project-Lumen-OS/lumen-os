import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The records of an Android base from the directory of its finished build. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts, packagingChecks too.
val baseRecordsRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val baseRecordsChecks = files(extra["packagingChecks"])

tasks.register<JavaExec>("baseRecords") {
    group = "lumen base"
    description = "Make what an image needs of a base out of -PbaseBuild=<directory of its finished Android build>, in build/base-records: its records, system.img and installed-files.json. " +
        "-PbaseName is the recorded base in whose place it stands (layer/bases.tsv) and -PbaseSources the text of its source key, without it base-sources.txt of the build. Packs its staged tree again with its own tools. Give the result to an image with -Pbase=<directory>."
    val given = listOf("Name", "Build", "Sources").associateWith { providers.gradleProperty("base$it") }
    val result = layout.buildDirectory.dir("base-records")
    outputs.dir(result)
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer about a private build belongs to its place") { true }
    classpath = baseRecordsRuntime
    mainClass.set("org.lumen.imageplan.baserecords.BaseRecordsKt")
    maxHeapSize = "512m"
    doFirst {
        val destination = result.get().asFile
        // Before any refusal: the answer about an earlier build must not outlive it.
        delete(destination, destination.parentFile.listFiles { file -> file.name.startsWith(".${destination.name}.baserecords-") }.orEmpty())
        val build = File(requireNotNull(given.getValue("Build").orNull) { "BLOCKED: -PbaseBuild=<directory> required" }).canonicalFile
        val sources = given.getValue("Sources").orNull?.let { File(it).canonicalFile } ?: build.resolve("base-sources.txt")
        require(build.isDirectory && sources.isFile) { "BLOCKED: $build is no directory of a build, or the text of its sources is missing: $sources" }
        args(projectDir.canonicalFile, requireNotNull(given.getValue("Name").orNull) { "BLOCKED: -PbaseName required, a base of layer/bases.tsv" }, build, sources, destination)
    }
}

suites.add("baseRecordsTest", ADAPTER, "org.lumen.imageplan.baserecords.BaseRecordsTestKt")
tasks.register<SuiteRun>("baseRecordsTest") {
    group = "verification"
    description = "Make the records of a synthetic build and refuse every one that is incomplete, of another run or different (-PbaseRecordsCase=id,id). No file of a real build."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("baseRecordsCase").orElse("all")
    inputs.files(fileTree("layer"), fileTree("src/packagingTest/buildout")).withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = baseRecordsChecks + baseRecordsRuntime
    mainClass.set("org.lumen.imageplan.baserecords.BaseRecordsTestKt")
    maxHeapSize = "256m"
    takes(listOf(projectDir, scratch.get().asFile, selection.get()))
}
