import org.lumen.gradle.suite.WorkerExec

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The records of an Android base from the directory of its finished build. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
val baseRecordsRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])

tasks.register<WorkerExec>("baseRecords") {
    group = "lumen base"
    description = "Make what an image needs of a base out of -PbaseBuild=<directory of its finished Android build>, in build/base-records: its records, system.img and installed-files.json. " +
        "-PbaseName is the recorded base in whose place it stands (layer/bases.tsv) and -PbaseSources the text of its source key, without it base-sources.txt of the build. Packs its staged tree again with its own tools. Give the result to an image with -Pbase=<directory>."
    val given = listOf("Name", "Build", "Sources").associateWith { providers.gradleProperty("base$it").orNull }
    val (module, destination) = projectDir.canonicalFile to layout.buildDirectory.dir("base-records").get().asFile
    outputs.dir(destination)
    doNotTrackState("an answer about a private build, which lies outside of the checkout")
    classpath = baseRecordsRuntime
    mainClass.set("org.lumen.imageplan.baserecords.BaseRecordsKt")
    maxHeapSize = "512m"
    doFirst {
        // Before any refusal: the answer about an earlier build must not outlive it.
        clear(destination, destination.parentFile.listFiles { file -> file.name.startsWith(".${destination.name}.baserecords-") }.orEmpty())
        val build = File(requireNotNull(given["Build"]) { "BLOCKED: -PbaseBuild=<directory> required" }).canonicalFile
        val sources = given["Sources"]?.let { File(it).canonicalFile } ?: build.resolve("base-sources.txt")
        require(build.isDirectory && sources.isFile) { "BLOCKED: $build is no directory of a build, or the text of its sources is missing: $sources" }
        args(module, requireNotNull(given["Name"]) { "BLOCKED: -PbaseName required, a base of layer/bases.tsv" }, build, sources, destination)
    }
}

