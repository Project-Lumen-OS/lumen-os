import java.nio.file.Files
import org.lumen.gradle.apps.AndroidPlatform
import org.lumen.gradle.apps.AppCode
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.apps.AppPackage
import org.lumen.gradle.apps.AppResources
import org.lumen.gradle.apps.AppRules
import org.lumen.gradle.apps.ImagePackages
import org.lumen.gradle.apps.PackageTable
import org.lumen.gradle.apps.packagesOf
import org.lumen.gradle.erofs.compiled.PackageCompile
import org.lumen.gradle.erofs.localimage.CheckoutCommit
import org.lumen.gradle.erofs.localimage.ImageNotes
import org.lumen.gradle.erofs.localimage.ImageSelection
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.localimage.SystemImage
import org.lumen.gradle.erofs.localimage.fetchedInputs
import org.lumen.gradle.suite.WorkerExec
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.models.Models

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// From the checkout to system images: `image -Pmodel=g0111` makes one, `images -Pmodels=... | -Pfamily=... | -Pbrand=... | -Pall` many of them in one build. README.md has the
// properties and what each table is for. The work that images have in common is done once: the inputs of inputs.lock, the packages, the certificates, the code for the base of the Play 6 and the
// tree of each base. Then every image is one task, SystemImage.kt, one image after the other, because each of them needs a lot of room, or -PimagesTogether=3 of them at a time.
// packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
//
// An action here (doFirst, doLast, onlyIf and what is given to them) takes its values out of local ones and asks no function of the script or the project: with one of those it would keep the
// whole script, which no configuration cache can write down.
val imageRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val imageRoot: Directory = layout.buildDirectory.dir("images").get()
val imageCheckout: File = projectDir.parentFile
fun imageWord(name: String): String? = providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
fun imageFlag(name: String): Boolean = providers.gradleProperty(name).orNull.let { it != null && it != "false" }
/** In MiB, only for a project whose files are small. Otherwise the disk itself is asked. */
val imageFree: Long? = if (extra.has("imageFreeMib")) extra["imageFreeMib"] as Long else null
fun imageTable(name: String): String = providers.fileContents(layout.projectDirectory.file(name)).asText.orNull ?: throw GradleException("BLOCKED: image-plan/$name is missing")
/** The models of the checkout. Each file that is read for them is an input of the configuration. */
val imageCatalog = Models(imageCheckout.resolve("devices").list().orEmpty().toList(), { name -> providers.fileContents(layout.projectDirectory.file("../$name")).asText.orNull })
/** A directory that a property names, outside of the checkout or not. */
fun imagePlace(name: String): File? = imageWord(name)?.let { File(it).absoluteFile.canonicalFile }?.also { require(it.isDirectory) { "BLOCKED: -P$name=$it is no directory" } }

/** What this build is asked for. Nothing of it is looked at before a task or a property of the images is named, and a wrong word stops only those tasks. */
class ImageRequest {
    val selection = ImageSelection(imageCatalog)
    val version = imageWord("imageVersion") ?: AnswerRow.LOCAL
    /** How many images are made at a time. Each one needs IMAGE_DISK_MIB of disk, 3 GB of memory and five processors. */
    val together: Int = imageWord("imagesTogether").let { word -> if (word == null) 1 else word.toIntOrNull()?.takeIf { it in 1..9 } ?: throw GradleException("BLOCKED: -PimagesTogether is a number from 1 to 9") }
    /**
     * Where the images are made and left, build/images without it. An image writes about seven times its own size on its way, and a computer with some free memory does that in a tmpfs in half the
     * time. The trees of the bases and the packages stay in build/images.
     */
    val place: File? = imageWord("imagesIn")?.let { word -> File(word).also { require(it.isAbsolute && it.canonicalFile == it && it.isDirectory) { "BLOCKED: -PimagesIn=$word is no directory with its full path" } } }
    /** What Git says about the checkout. */
    private val head = providers.of(CheckoutCommit::class.java) { parameters.checkout.set(imageCheckout) }.orNull?.split(' ')
    /** The commit of the checkout, null if a file is changed or nobody knows it. */
    val commit = head?.takeIf { it.last() == CheckoutCommit.CLEAN }?.first()
    /** The minute that an image shows as its build. It follows from the commit and never from the clock, so the same commit gives the same image, that of a release too. */
    val build: String = imageWord("buildId") ?: head?.get(1) ?: throw GradleException("BLOCKED: -PbuildId=yyyyMMddHHmm required, because Git says no commit of this checkout")
    val own: File? = imagePlace("base")
    /** What came back from the signing computer for the order of signOrder. Without it the image is an unsigned one. */
    val signed: File? = imagePlace("signedFiles")
    val models: List<String> = imageWord("model")?.let { listOf(selection.one(it)) }
        ?: selection.many(imageWord("models"), imageWord("family"), imageWord("brand"), imageFlag("all"))
    private fun column(text: String, key: String, name: String): String? = text.lines().map { it.split('\t') }.let { rows -> rows.firstOrNull { name in it }?.indexOf(name)?.let { at -> rows.firstOrNull { it.first() == key }?.getOrNull(at) } }
    fun base(model: String): String = LocalImage.baseOf(imageCatalog[model])
    /** The SHA-256 of the image of a base, and that of the published one, which is read. */
    private fun sha256(base: String): String = if (own == null) column(imageTable("layer/bases.tsv"), base, "image") ?: throw GradleException("BLOCKED: layer/bases.tsv has no $base")
        else own.resolve("base.tsv").takeIf { it.isFile }?.readText()?.let { column(it, base, "image") } ?: throw GradleException("BLOCKED: $own is no base in the place of $base, baseRecords makes its base.tsv")
    private fun published(base: String): String = column(imageTable("layer/bases.tsv"), base, "published").takeIf { own == null && it != "-" } ?: sha256(base)
    val images: List<LocalImage> = models.map { LocalImage.of(imageCatalog[it], version, build, sha256(base(it)), published(base(it)), signed != null) }
}
val imageNamed = listOf("model", "models", "family", "brand", "all").any { providers.gradleProperty(it).isPresent }
extra["imageNamed"] = imageNamed
val imageAsked: Result<ImageRequest>? = if (imageNamed) runCatching { ImageRequest() } else null
val imagesTogether: Int = imageAsked?.getOrNull()?.together ?: 1
/** The place of the images and of what lies between the steps of one. */
val imageShop: Directory = imageAsked?.getOrNull()?.place?.let { layout.projectDirectory.dir(it.path) } ?: imageRoot
val imageWrong: String? get() = if (imageAsked == null) "BLOCKED: say which image: -Pmodel=g0111, or for images -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall" else imageAsked.exceptionOrNull()?.message

// Files that Git cannot hold. The root project fetches them, see inputs.lock.
/** The names of the inputs that the images of [models] need: their bases, and what the rows of their recipes name. The plans in layer/plans have every row of a model. */
fun imageInputs(models: Collection<String>, own: Boolean): List<String> = models.flatMap { model ->
    val plan = imageTable("layer/plans/$model.tsv")
    val base = LocalImage.baseOf(imageCatalog[model])
    val compiled = Regex("(?<=[\\t,])made/$base/").containsMatchIn(plan)
    check(!own || !compiled) { "BLOCKED: $model cannot stand on a base of your own, its layer has code that is compiled for the boot classes of the recorded one (image-plan/SELFBUILD.md)" }
    Regex("(?<=[\\t,])inputs/([a-z0-9-]+)").findAll(plan).map { it.groupValues[1] } + (if (own) emptyList() else listOf("base-$base", "base-$base-files")) + if (compiled) listOf("compiler-$base") else emptyList()
}.distinct().sorted()
val imageModels: List<String> by lazy { imageAsked?.getOrThrow()?.models ?: ImageSelection(imageCatalog).every() }
/** Every model that is meant, with commas, for the tasks that look at many of them without an image: matrixStage, reviewDraft and signOrder. */
extra["imageModels"] = provider { imageAsked?.getOrThrow()?.models?.joinToString(",") ?: "all" }
extra["imageInputs"] = provider { (imageInputs(imageModels, imageAsked?.getOrNull()?.own != null) + if (imageWord("lumenApps") == null) listOf("framework-headers") else emptyList()).distinct() }
/** What fetchImageInputs leaves, see fetchedInputs. */
val imageFetched: RegularFile = rootProject.layout.projectDirectory.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle") + "/inputs/fetchImageInputs.tsv")
val imageModelFiles: File = rootProject.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle") + "/model-files")
/** The finished packages: a directory with apps.tsv that somebody names, or those that this build makes for the models that are asked for. */
val imageApps: File = imagePlace("lumenApps") ?: imageRoot.dir("apps").asFile
val imageNotes: Provider<ImageNotes> = gradle.sharedServices.registerIfAbsent("imageNotes", ImageNotes::class.java) {}
if (imageWord("lumenApps") == null) {
    val table = layout.buildDirectory.file("app-sources/reports/packages.tsv")
    val appPackages = PackageTable(imageTable("apps/packages.tsv"), imageCatalog).rows
    val collect = tasks.register<ImagePackages>("imagePackages") {
        description = "Put the packages that the asked images have into one directory."
        // The apps of the Store are in no image, and one of them needs the NDK. The guard of the finished packages comes first.
        dependsOn("assembleApps", "dexRules", appPackages.filter { it.inImages }.map { "package${it.key}" })
        models.set(provider { imageModels.toSet() })
        sources.set(table)
        facts.set(layout.buildDirectory.dir("apps/facts"))
        packages.set(layout.buildDirectory.dir("apps/packages"))
        destination.set(imageApps)
    }
    // Which package a model gets is said by the recipes, and assembleApps reads them while the build runs. So every package is in the plan of this build, and the ones that no asked
    // image has are left out when their turn comes, unless somebody asks for all of them in the same build.
    if (imageNamed) gradle.taskGraph.whenReady {
        if (!hasTask(collect.get()) || listOf("apps", "app").any { name -> name in tasks.names && hasTask(tasks.getByName(name)) }) return@whenReady
        // Only plain values, because these tasks are written into the configuration cache before that table is there.
        val (file, models) = table.get().asFile to imageModels.toSet()
        val packagesByCode = appPackages.groupBy({ it.code }) { it.key }
        tasks.named<AppRules>("dexRules") { this.models.set(models) }
        fun Task.onlyFor(keys: List<String>) = onlyIf("no image that is asked for has it") { packagesOf(file.readText(), models).any { it in keys } }
        tasks.withType<AppPackage>().configureEach { onlyFor(listOf(name.removePrefix("package"))) }
        tasks.withType<AppCode>().configureEach { onlyFor(packagesByCode.getValue(name.removePrefix("code"))) }
        tasks.withType<AppResources>().configureEach { onlyFor(packagesByCode.getValue(name.removePrefix("resources"))) }
    }
}

/** One file for every process of this build: what is asked for and where everything lies that is not in the checkout. PackOrder reads it. */
val imageOrderFile: File = imageRoot.file("order.tsv").asFile
val imageOrder = tasks.register("imageOrder") {
    description = "Write down the version, the build id and the places of the inputs, the packages and the certificates for every process of the images."
    dependsOn(rootProject.tasks.named("fetchImageInputs"), "modelFiles")
    if (imageWord("lumenApps") == null) dependsOn("imagePackages")
    // The sign-in helper, as long as a row of an asked model names it.
    dependsOn(provider { if (imageModels.any { "\tmade/gmsprops/" in imageTable("layer/plans/$it.tsv") }) listOf("gmsProps") else emptyList() })
    outputs.file(imageOrderFile)
    doNotTrackState("it writes down the commit, the minute and the places on this computer")
    val asked = provider {
        val request = imageAsked?.getOrThrow()
        listOf("version" to (request?.version ?: AnswerRow.LOCAL), "build-id" to (request?.build ?: imageWord("buildId") ?: "200001010000"), "commit" to (request?.commit ?: "-"), "packages" to "$imageApps",
            "trees" to "${imageRoot.dir("bases")}", "own" to "${request?.own ?: "-"}",
            "signed" to "${request?.signed ?: "-"}", "made" to "$imageModelFiles", "made" to "${imageRoot.dir("made")}")
    }
    val (order, packages, fetched) = listOf(imageOrderFile, imageApps, imageFetched.asFile)
    doLast {
        check(packages.resolve(AppIndex.INDEX).isFile) { "BLOCKED: there is no ${AppIndex.INDEX} in $packages. ./gradlew apps makes it with the packages in build/apps/packages" }
        val rows = asked.get() + fetchedInputs(fetched).toSortedMap().map { "input.${it.key}" to it.value }
        order.writeText(rows.joinToString("") { (key, value) -> "$key\t$value\n" })
    }
}

/** Whether the layer of [model] has compiled code beside its packages: its plan names the files that imageCode makes. */
fun imageCompiles(model: String): Boolean = "\tmade/arm32-legacy/" in imageTable("layer/plans/$model.tsv")
/** The one asked model with such code. A second one would write its files over those of the first. */
val imageCompiled: String? by lazy { imageModels.filter { model -> imageCompiles(model) }.also { check(it.size < 2) { "BLOCKED: ${it.joinToString(" and ")} have compiled code, and imageCode makes that of one model" } }.singleOrNull() }

// A slow device with little memory has compiled code beside some packages, as the Play 6 has. It is made from the packages of this build with the compiler and the
// boot classes of its base, and kept for the same packages.
val imageJobs: RegularFile = imageRoot.file("made/jobs.tsv")
val imageCodeJobs = tasks.register<WorkerExec>("imageCodeJobs") {
    description = "List the packages that the layer of the asked model has compiled code for."
    dependsOn(imageOrder)
    outputs.file(imageJobs)
    doNotTrackState("it reads the order of this build")
    classpath = imageRuntime
    mainClass.set("org.lumen.imageplan.packinputs.PackCompileJobsKt")
    maxHeapSize = "512m"
    val model = provider { imageCompiled }
    onlyIf("no asked image has compiled code") { model.isPresent }
    val (module, order, table) = listOf(projectDir, imageOrderFile, imageJobs.asFile)
    doFirst {
        Files.deleteIfExists(table.toPath())
        args(module, order, model.get(), table)
    }
}
val imageCode = tasks.register<PackageCompile>("imageCode") {
    description = "Compile these packages twice with the compiler that belongs to their base."
    dependsOn(imageCodeJobs)
    val model = provider { imageCompiled }
    onlyIf("no asked image has compiled code") { model.isPresent }
    jobs.set(imageJobs)
    // Read when this task has its turn. Before that the table is not there or is the one of another build.
    kit.fileProvider(providers.fileContents(imageFetched).asText.map { table -> File(checkNotNull(fetchedInputs(table)["compiler-arm32-legacy"]) { "BLOCKED: the input compiler-arm32-legacy of inputs.lock" }) })
    destination.set(imageRoot.dir("made/arm32-legacy"))
}

/** The trees of the bases, each read once for all of its images. The stage compares every node and every byte of it with the records, so a tree that is there is good enough. */
val imageTrees: Map<String, TaskProvider<out Task>> = imageAsked?.getOrNull()?.let { request -> request.images.groupBy { if (request.own == null) request.base(it.model) else "own" }.mapValues { (name, images) ->
    tasks.register<WorkerExec>("imageBase-$name") {
        description = "Read the system image of the base $name into a tree and a census, without a mount."
        dependsOn(imageOrder)
        val tree = imageRoot.dir("bases/$name").asFile
        val census = tree.resolve("census.tsv")
        inputs.property("image", images.first().baseFile)
        // Only the census is an output for Gradle. A snapshot of the tree would follow its links, and those of a system lead to any place of the host.
        outputs.file(census)
        outputs.upToDateWhen { tree.resolve("tree").isDirectory }
        outputs.doNotCacheIf("a tree of some gigabytes is read again as fast") { true }
        classpath = imageRuntime
        mainClass.set("org.lumen.imageplan.ext4reader.BaseTreeKt")
        maxHeapSize = "256m"
        val (own, sha256) = request.own?.resolve("system.img") to images.first().baseFile
        val fetched = imageFetched.asFile
        doFirst {
            clear(tree, tree.parentFile.listFiles { file -> file.name.startsWith(".${tree.name}.basetree-") }.orEmpty())
            tree.parentFile.mkdirs()
            args(own ?: fetchedInputs(fetched).getValue("base-$name"), sha256, tree)
        }
    }
} }.orEmpty()

extra["imageTrees"] = imageTrees.values.toList()

/** The scripts and the task types behind an image. Together with the planner they decide how it is made. */
val imagePrograms: FileCollection = files("gradle/images.gradle.kts", buildscript.configurations.getByName("classpath"))

fun systemImage(made: LocalImage, request: ImageRequest, before: TaskProvider<out Task>?): TaskProvider<out Task> = tasks.register<SystemImage>("image-${made.model}") {
    description = "The system image of ${made.model} with everything that was asked of it."
    dependsOn(imageOrder, imageRuntime, imageTrees.getValue(if (request.own == null) request.base(made.model) else "own"))
    if (imageCompiles(made.model)) dependsOn(imageCode)
    before?.let { mustRunAfter(it) }
    image = made
    module = projectDir
    order = imageOrderFile
    packages = imageApps
    planner.from(imageRuntime)
    programs.from(imagePrograms)
    own = request.own
    signed = request.signed
    commit = request.commit
    place = imageShop.dir(made.model)
    work = imageShop.dir("work/${made.model}")
    apart = imageShop != imageRoot
    free = imageFree
    keepWork = imageFlag("keepWork")
    among = imagesTogether > 1
}

/** Each image by its model. They stand in as many rows as there are places, and an image waits for the end of the one before it in its row, also if that one failed. */
val imageMadeOf: Map<String, TaskProvider<out Task>> = imageAsked?.getOrNull()?.let { request ->
    val ends = arrayOfNulls<TaskProvider<out Task>>(imagesTogether)
    request.images.withIndex().associate { (i, image) -> image.model to systemImage(image, request, ends[i % imagesTogether]).also { ends[i % imagesTogether] = it } }
}.orEmpty()
val imageMade: List<TaskProvider<out Task>> = imageMadeOf.values.toList()

extra["imageMade"] = imageMade
extra["imageMadeOf"] = imageMadeOf
extra["imageShop"] = imageShop.asFile

// Says what came of every image, also if some of them failed or were never reached.
val imagesReport = tasks.register("imagesReport") {
    description = "Say which images are made and which are not."
    mustRunAfter(imageMade)
    val all = imageAsked?.getOrNull()?.models.orEmpty()
    val notes = imageNotes
    usesService(notes)
    doLast {
        val lines = all.map { model -> notes.get().of(model).run { model to (outcome ?: if (began > 0) "not finished" else "not reached") } }
        val lacks = lines.filter { (model, _) -> notes.get().of(model).outcome == null }
        if (all.size > 1 || lacks.isNotEmpty()) logger.lifecycle("IMAGES ${all.size - lacks.size} of ${all.size}\n" + lines.joinToString("\n") { (model, what) -> "  $model $what" } +
            if (lacks.isEmpty()) "" else "\n  missing: ${lacks.joinToString(" ") { it.first }}. With --continue a build goes on with the other images")
    }
}
imageOrder.configure { finalizedBy(imagesReport) }

// A wrong word is said before anything is fetched or compiled.
val imageRefused = tasks.register("imageRefused") {
    description = "Refuse a request for images that nobody understands."
    val wrong = imageWrong ?: "BLOCKED: image makes one image and needs -Pmodel. ./gradlew images takes the same words for several"
    doLast { throw GradleException(wrong) }
}
tasks.register("image") {
    group = "lumen"
    description = "Make the system image of -Pmodel=g0111 in build/images/<model>, one for every stock of the model. The packages and inputs that it needs are made and fetched first. " +
        "It is unsigned, unless -PsignedFiles=<directory> names what came back for the order of signOrder."
    dependsOn(if (imageWrong != null || imageWord("model") == null) listOf(imageRefused) else imageMade)
}
tasks.register("images") {
    group = "lumen"
    description = "Make the images of -Pmodels=g0111,g0063, -Pfamily=x50 (a recipe, line or family of the registry), -Pbrand=xgimi or -Pall. --continue goes on after a failure."
    dependsOn(if (imageWrong != null) listOf(imageRefused) else imageMade)
}
