
buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The records of an Android base from the directory of its finished build. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
val baseRecordsRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])

tasks.register<JavaExec>("baseRecords") {
    group = "lumen base"
    description = "Make what an image needs of a base out of -PbaseBuild=<directory of its finished Android build>, in build/base-records: its records, system.img and installed-files.json. " +
        "-PbaseName is the recorded base in whose place it stands (layer/bases.tsv) and -PbaseSources the text of its source key, without it base-sources.txt of the build. Packs its staged tree again with its own tools. Give the result to an image with -Pbase=<directory>."
    val given = listOf("Name", "Build", "Sources").associateWith { providers.gradleProperty("base$it") }
    val result = layout.buildDirectory.dir("base-records")
    outputs.dir(result)
    doNotTrackState("an answer about a private build, which lies outside of the checkout")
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

