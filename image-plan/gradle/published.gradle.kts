import org.lumen.gradle.suite.WorkerExec

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What a finished image has lost against the last published image of its model. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
// The lists name the files of a base, so they lie outside of the repository. PublishedList.kt describes their form.
val publishedRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val publishedRoot: Directory = layout.buildDirectory.dir("published").get()

/** What a person has said with -P[name]=... It is asked when the task runs. A class and no function of the script: an action that calls one keeps the whole script. */
class PublishedWord(private val name: String, private val word: String?, private val checkout: File) {
    val given get() = !word.isNullOrBlank()
    fun text(): String = requireNotNull(word?.takeIf { given }) { "BLOCKED: $name required" }
    fun model(): String = text().also { require(it.matches(Regex("[a-z0-9]+"))) { "BLOCKED: $name is no id of a model" } }

    /** An existing file outside of the repository, without a link in its path. */
    fun file(): File = File(text()).also { file ->
        require(file.isAbsolute && file.canonicalFile == file && file.isFile) { "BLOCKED: $name is missing or linked" }
        require(!file.startsWith(checkout)) { "BLOCKED: $name lies in the repository" }
    }
}
fun publishedWord(name: String) = PublishedWord(name, providers.gradleProperty(name).orNull, projectDir.canonicalFile.parentFile)

tasks.register<WorkerExec>("publishedList") {
    group = "lumen"
    description = "Write the list of the published image -PpublishedImage=<file> of the model -PpublishedModel=<id> to build/published/<id>.tsv: names, sizes, digests and property lines. EROFS with LZ4 or ext4. No content is kept."
    doNotTrackState("the published images that it reads lie outside of the checkout")
    classpath = publishedRuntime
    mainClass.set("org.lumen.imageplan.published.PublishedReadKt")
    maxHeapSize = "1g"
    val (model, image) = publishedWord("publishedModel") to publishedWord("publishedImage")
    val root = publishedRoot
    doFirst {
        val (list, scratch) = root.file("${model.model()}.tsv").asFile to temporaryDir.resolve("packages")
        clear(list, scratch)
        list.parentFile.mkdirs()
        args(image.file(), scratch, list)
    }
}

// Not a step of an image: a checking build needs no published one.
tasks.register<WorkerExec>("publishedReport") {
    group = "lumen"
    description = "Compare the image that build/images has for -PpublishedModel=<id> with -PpublishedList=<id>.tsv, the list of its last published image. Names every file, entry of a " +
        "package and property that is gone, and leaves build/published/<id>/report.tsv. Without a row in published/changes.tsv for each of them, or in a second table of this form in -PpublishedDecisions=<file>, no version of a release passes."
    mustRunAfter(project.extra["imageMade"] as List<*>)
    doNotTrackState("the published images that it reads lie outside of the checkout")
    classpath = publishedRuntime
    mainClass.set("org.lumen.imageplan.published.PublishedReportKt")
    maxHeapSize = "1g"
    val (word, list, decisions) = listOf("publishedModel", "publishedList", "publishedDecisions").map { publishedWord(it) }
    val (root, images) = publishedRoot to layout.buildDirectory.dir("images").get()
    val module = projectDir
    doFirst {
        val model = word.model()
        val (result, scratch) = root.dir(model).asFile to temporaryDir.resolve("packages")
        clear(result, scratch) // before any refusal: the report about an earlier image must not outlive it
        val image = images.dir(model).asFile
        require(image.resolve("system.img").isFile) { "BLOCKED: there is no image of $model in $image" }
        result.parentFile.mkdirs()
        args(listOf(module, model, image, list.file(), scratch, result) + if (decisions.given) listOf(decisions.file()) else emptyList())
    }
}

