import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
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
import org.lumen.gradle.erofs.localimage.fetchedInputs
import org.lumen.gradle.erofs.localimage.imageDigest
import org.lumen.gradle.erofs.localimage.imageGround
import org.lumen.gradle.erofs.localimage.imageHost
import org.lumen.gradle.erofs.localimage.imageNoRoom
import org.lumen.gradle.erofs.localimage.imageNote
import org.lumen.gradle.erofs.localimage.notesImage
import org.lumen.gradle.erofs.packwire.registerPackWire
import org.lumen.gradle.erofs.paxext4.PaxExt4Pack
import org.lumen.gradle.erofs.paxext4.bindPaxExt4
import org.lumen.gradle.erofs.paxpack.PaxErofsPack
import org.lumen.gradle.erofs.paxpack.bindPaxErofs
import org.lumen.gradle.erofs.paxreceipt.registerPaxReceipt
import org.lumen.gradle.erofs.paxreceipt.requirePaxReceipt
import org.lumen.gradle.suite.WorkerExec
import org.lumen.gradle.suite.goesBy
import org.lumen.gradle.suite.witnessed
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.imageanswers.ImageAnswer
import org.lumen.models.Models

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// From the checkout to system images: `image -Pmodel=g0111` makes one, `images -Pmodels=... | -Pfamily=... | -Pbrand=... | -Pall` many of them in one build. README.md has the
// properties and what each table is for. The work that images have in common is done once: the inputs of inputs.lock, the packages, the certificates, the code for the base of the Play 6 and the
// tree of each base. Then every image has its own steps, one image after the other, because each of them needs a lot of room, or -PimagesTogether=3 of them at a time:
//
//     need -> stage -> archive -> verify -> pack -> check -> image
//
// Each step is a process of its own that reads the tables again and takes nothing over from the one before. The image is in its place only after the last check has accepted it.
// packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts, registerPaxStream from pax-stream.gradle.kts.
//
// An action here (doFirst, doLast, onlyIf and what is given to them) takes its values out of local ones and asks no function of the script or the project: with one of those it would keep the
// whole script, which no configuration cache can write down. What several of them need is in ImageNotes.kt. No step asks another task what became of it. Each leaves its own word about that and
// about the files that the next one takes, see BuildWitness.kt, so a step that somebody leaves out with -x is missed by its name, also in a build whose configuration Gradle has kept.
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
/** The place of the images and of what lies between their steps. */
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

/** The programs behind an image, for imageGround. */
val imagePrograms: FileCollection = files("gradle/images.gradle.kts", "gradle/pax-stream.gradle.kts", imageRuntime, buildscript.configurations.getByName("classpath"))

/** One of the processes of an image. */
fun WorkerExec.imageProcess(main: String, answers: List<File>, more: () -> List<Any>) {
    outputs.files(answers)
    doNotTrackState("an answer belongs to its build")
    classpath = imageRuntime
    mainClass.set("org.lumen.imageplan.packinputs.$main")
    // Records at the limits of PackBase.MAX_NODES and PackTable.MAX_BYTES need more than 512m.
    maxHeapSize = "768m"
    doFirst {
        clear(answers) // before any refusal: the answer about an earlier delivery must not outlive it
        args(more())
    }
}

@Suppress("UNCHECKED_CAST")
val registerPaxStream = extra["registerPaxStream"] as (String, Provider<Directory>, Provider<Long>, Provider<Directory>, String, Boolean, Directory?) -> TaskProvider<out Task>
val imageDocuments = listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts", "layout.txt")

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

/** Registers the steps of one image. [before] is the last step of the image that has the same place before it. */
fun imageSteps(image: LocalImage, request: ImageRequest, before: TaskProvider<out Task>?): Pair<TaskProvider<out Task>, TaskProvider<out Task>> {
    val model = image.model
    val place = imageShop.dir(model)
    val work = imageShop.dir("work/$model")
    /** Beside the images, if they have a place of their own: whatever is moved from there to an image has to be on its file system. */
    fun workshop(step: String): Directory? = if (imageShop == imageRoot) null else work.dir("shop-$step")
    val finished = place.file("system.img").asFile
    val (summary, inputs) = listOf("summary.tsv", "inputs.tsv").map { place.file(it).asFile }
    val delivery = work.dir("delivery")
    fun document(name: String) = delivery.file("documents/$name")
    /** What the stage says about its delivery, and the documents that name every node of it. */
    val (stageFile, filesFile, differencesFile) = listOf("stage.tsv", "files.tsv", "differences.tsv").map { delivery.file(it).asFile }
    val stageFiles = listOf(stageFile, filesFile, differencesFile) + imageDocuments.map { document(it).asFile }
    // For the actions, see the head of this file.
    val (notes, shop) = imageNotes to imageShop.asFile
    val (module, order, packages) = listOf(projectDir, imageOrderFile, imageApps)
    fun Task.unlessCurrent() {
        usesService(notes)
        onlyIf("the image is still the one of these inputs") { !notes.get().of(model).current }
    }
    fun Task.step(about: String) {
        group = null
        description = "$about $model"
        unlessCurrent()
    }

    val need = tasks.register("imageNeed-$model") {
        description = "See whether the image of $model is there already, and whether this computer can make it."
        dependsOn(imageOrder, imageRuntime)
        if (imageCompiles(model)) dependsOn(imageCode)
        before?.let { mustRunAfter(it) }
        usesService(notes)
        val (own, signed) = request.own to request.signed
        val commit = request.commit
        val programs = imagePrograms
        val (free, apart) = imageFree to (imageShop != imageRoot)
        doLast {
            val note = notes.get().of(model)
            note.began = System.currentTimeMillis() / 1000
            note.outcome = "not finished"
            val now = imageGround(image, module, programs, packages, commit, own, signed)
            val rows = if (inputs.isFile && summary.isFile && finished.isFile) inputs.readLines().map { it.split('\t') } else emptyList()
            val other = if (rows.isEmpty()) "it is not there" else if (rows.first() != listOf("ground", now)) "a table, a program, the signed files, the version, the build id or the commit is another one"
                else rows.drop(1).firstOrNull { (file, sha256) -> File(file).let { !it.isFile || imageDigest(it) != sha256 } }?.let { "${it.first()} is another one" }
            note.current = other == null
            if (note.current) return@doLast
            logger.lifecycle("IMAGE $model is made, because $other")
            note.ground = now
            // No image, delivery or answer of an earlier build is left beside a new one, whatever comes now.
            notes.get().clear(place, work)
            work.asFile.mkdirs()
            val host = imageHost(image.container)
            // Another version of a program can make other bytes. A checking build says so and goes on, and no release is made with it.
            val lacks = host.lacks + listOfNotNull(imageNoRoom(shop.also { it.mkdirs() }, free, apart)) + if (AnswerRow.localVersion(image.version)) emptyList() else host.others
            if (lacks.isEmpty()) for (other in host.others) logger.warn("WARNING $other. The image can have other bytes than with the pinned one")
            check(lacks.isEmpty()) { "BLOCKED: this computer cannot pack the image. ${lacks.joinToString(". ")}. ./gradlew doctor says how to get what is missing" }
        }
    }
    val base = imageTrees.getValue(if (request.own == null) request.base(model) else "own")
    val stage = tasks.register<WorkerExec>("imageStage-$model") {
        step("Put the packages and the system layer into the base and audit the tree of")
        dependsOn(need, base)
        // Only the answers and the documents are outputs for Gradle, as for the tree of a base.
        imageProcess("PackStageKt", stageFiles) {
            clear(delivery, place) // also if somebody has left out the step before
            listOf(module, order, model, delivery.asFile)
        }
    }
    val archive = registerPaxStream("imageArchive-$model", provider { delivery }, provider { image.identity.epochSeconds }, provider { work.dir("archive") }, "512m", imagesTogether > 1, workshop("archive"))
    archive.configure {
        step("Archive the finished tree of")
        dependsOn(stage)
        // A system image has links such as /d or /sdcard. A snapshot would follow them to files of this host, and fail at a closed
        // directory. The archive itself takes every link as a link. So this task keeps no state.
        doNotTrackState("a snapshot of a system tree would follow its links out of the tree")
    }
    // What the delivery is compared with. It follows from the registry and the records and never from the delivery, so it neither needs nor reads anything of it.
    val planFile = work.file("plan.txt").asFile
    val plan = tasks.register<WorkerExec>("imagePlan-$model") {
        step("Write down what the registry and the records require of the tree of")
        dependsOn(need)
        mustRunAfter(stage)
        imageProcess("PackSourcesKt", listOf(planFile)) { listOf("plan", module, order, model, planFile) }
    }
    val wire = registerPackWire(image.identity, plan, "image-") {
        unlessCurrent()
        dependsOn(stage)
        preparedTree.set(delivery.dir("tree"))
        fsConfig.set(document("fs_config"))
        fileContexts.set(document("file_contexts"))
        layoutRecord.set(document("layout.txt"))
        profile.set(image.profile)
        mkfsSha256.set(image.makers.first)
        fsckSha256.set(image.makers.second)
    }
    val receipt = registerPaxReceipt(model, plan, stage, archive, wire.prepare, "image-") {
        unlessCurrent()
        archiveDirectory.set(work.dir("archive"))
        inventory.set(document("inventory.tsv"))
        declarations.set(document("declarations.tsv"))
        fsConfig.set(document("fs_config"))
        fileContexts.set(document("file_contexts"))
        layoutRecord.set(document("layout.txt"))
        packwireRecord.set(wire.prepare.flatMap { it.record })
        epochSeconds.set(image.identity.epochSeconds)
    }
    val auditFile = work.file("report.tsv").asFile
    val verify = tasks.register<WorkerExec>("imageVerify-$model") {
        step("Audit the tree again and compare every node of its archive with it:")
        dependsOn(stage, archive)
        requirePaxReceipt(receipt)
        imageProcess("PackSourcesKt", listOf(auditFile)) { listOf("verify", module, order, model, delivery.asFile, work.dir("archive").asFile, auditFile) }
    }
    val packed: TaskProvider<out Task> = if (image.ext4) tasks.register<PaxExt4Pack>("imagePack-$model") {
        step("Pack the verified archive twice into ext4:")
        bindPaxExt4(wire, receipt, verify)
        hashSeed.set(image.hashSeed)
        reserve.set(image.reserve)
        image.budget?.let { budget.set(it) }
        anyVersion.set(AnswerRow.localVersion(image.version))
        reader.from(imageRuntime)
        destination.set(work.dir("image"))
        among.set(imagesTogether > 1)
        workshop("pack")?.let { workshop.set(it) }
    } else tasks.register<PaxErofsPack>("imagePack-$model") {
        step("Pack the verified archive twice into EROFS with lz4hc:")
        bindPaxErofs(wire, receipt, verify)
        image.budget?.let { budget.set(it) }
        anyVersion.set(AnswerRow.localVersion(image.version))
        reader.from(imageRuntime)
        destination.set(work.dir("image"))
        among.set(imagesTogether > 1)
        workshop("pack")?.let { workshop.set(it) }
    }
    val answer = work.file("image-report.tsv").asFile
    val check = tasks.register<WorkerExec>("imageCheck-$model") {
        step("Audit the tree once more and compare every inode of the image with it, then its UUID and time:")
        dependsOn(stage, packed)
        // Equal nodes alone are no answer. They stay here until the header is accepted too.
        val (nodes, header) = listOf("image-nodes.tsv", "image-header.tsv").map { work.file(it).asFile }
        imageProcess("PackSourcesKt", listOf(answer)) {
            clear(nodes, header)
            val (file, sha256) = notes.get().of(model).packed()
            listOf(if (image.ext4) "ext4" else "image", module, order, model, delivery.asFile, file, sha256, nodes, header)
        }
        doLast { answer.writeText(notes.get().of(model).report(image, nodes.readText(), header.readText())) }
    }
    packed.configure { notesImage(notes, model) }
    // The last word of each step, behind everything that it does itself, with the files that somebody takes from it. The archive goes by its receipt, which has its SHA-256, a packer knows the one
    // of its image, and the gates between them speak for themselves. The plan also says what it has declared, because it must not see the delivery.
    val left: Map<TaskProvider<out Task>, List<File>> = mapOf(need to emptyList(), stage to stageFiles, plan to listOf(planFile), archive to listOf(work.file("archive/receipt.tsv").asFile),
        verify to listOf(auditFile), packed to emptyList(), check to listOf(answer))
    for ((step, files) in left) step.configure {
        // Each by itself, so that no older image stays in its place when somebody leaves out a step between.
        if (step != need) dependsOn(need)
        witnessed(files, declared = step == plan)
    }
    val steps = left.keys
    val made = tasks.register("image-$model") {
        description = "The system image of $model with everything that was asked of it."
        val every = steps.map { goesBy(it) }
        val (staging, checking) = goesBy(stage) to goesBy(check)
        usesService(notes)
        doLast {
            val note = notes.get().of(model)
            if (!note.current) {
                every.forEach { it.requireRan() }
                val text = note.summary(image, staging.left(stageFile), stageFile.readBytes(), checking.read(answer).decodeToString())
                val new = work.dir("ready").asFile.also { it.mkdirs() }
                val (file, sha256) = note.packed()
                Files.move(file.toPath(), new.resolve(finished.name).toPath(), ATOMIC_MOVE)
                new.resolve(summary.name).writeText(text)
                for (own in listOf(stageFile, differencesFile)) new.resolve(own.name).writeBytes(staging.read(own))
                new.resolve(inputs.name).writeText("ground\t${note.ground}\n" + staging.read(filesFile).decodeToString() + "$finished\t$sha256\n")
                // Last. Until now nobody has seen an image in this place.
                Files.move(new.toPath(), place.asFile.toPath(), ATOMIC_MOVE)
            }
            val said = ImageAnswer.read(summary.readText())
            val (sha256, size) = checkNotNull(said.one(AnswerRow.IMAGE))
            val (review, paths) = checkNotNull(said.one(AnswerRow.REVIEW))
            note.outcome = "$sha256 $finished"
            logger.lifecycle("IMAGE $model ${if (note.current) "is unchanged" else "is made"}\n  $finished\n  SHA-256 $sha256, $size bytes, version ${image.version}, build ${image.build}, base ${said.one(AnswerRow.ORIGIN)?.first()} ${image.base}\n" +
                "  ${when (review) { AnswerRow.SAME -> "every path is as it was reviewed, ${if (checkNotNull(said.one(AnswerRow.REVIEW)).last() == "tried") "and somebody has tried this image on a projector" else "for a checking image that nobody has tried on a projector"}"; AnswerRow.NONE -> "nobody has reviewed this model"; else -> "$paths paths are otherwise than reviewed" }}, see ${place.file("differences.tsv").asFile}\n" +
                (if (image.signed) "  signed: ${said.all(AnswerRow.SIGNED_FILE).size} files, see the rows ${AnswerRow.SIGNED_FILE.word} in $summary. The image itself has no signature\n"
                    else "  unsigned: every package and the image itself. It cannot be installed as it is.\n" + said.all(AnswerRow.UNSIGNED).joinToString("") { "    ${it.single()}\n" }) + "  ${imageNote(image.signed)}")
            if (review == AnswerRow.OTHER) place.file("differences.tsv").asFile.readLines().drop(1).let { all -> logger.lifecycle("  otherwise than reviewed:\n" + all.take(20).joinToString("\n") { "    ${it.substringBefore('\t')}" } + if (all.size > 20) "\n    and ${all.size - 20} more" else "") }
        }
    }
    // The trees and the archives are bigger than the image. They go after every outcome, unless somebody wants to look at them.
    val clean = tasks.register("imageClean-$model") {
        description = "Take away the trees and archives between the steps of $model, unless -PkeepWork is given."
        usesService(notes)
        val keep = imageFlag("keepWork")
        doLast { if (!keep) notes.get().clear(work) }
    }
    for (task in listOf(need, stage, made)) task.configure { finalizedBy(clean) }
    clean.configure { mustRunAfter(made, steps) }
    return made to clean
}

/** Each image by its model. They stand in as many rows as there are places, and an image waits for the end of the one before it in its row, also if that one failed. */
val imageMadeOf: Map<String, TaskProvider<out Task>> = imageAsked?.getOrNull()?.let { request ->
    val ends = arrayOfNulls<TaskProvider<out Task>>(imagesTogether)
    request.images.withIndex().associate { (i, image) -> imageSteps(image, request, ends[i % imagesTogether]).let { (made, clean) -> ends[i % imagesTogether] = clean; image.model to made } }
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
        val lines = all.map { it to (notes.get().of(it).outcome ?: "not reached") }
        val lacks = lines.filter { it.second == "not finished" || it.second == "not reached" }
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
