import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.lumen.gradle.apps.AndroidPlatform
import org.lumen.gradle.apps.AppCode
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.apps.AppPackage
import org.lumen.gradle.apps.AppRules
import org.lumen.gradle.apps.ImagePackages
import org.lumen.gradle.apps.PackageTable
import org.lumen.gradle.apps.packagesOf
import org.lumen.gradle.erofs.compiled.PackageCompile
import org.lumen.gradle.erofs.localimage.ImagePair
import org.lumen.gradle.erofs.localimage.ImageSelection
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.localimage.imageDigest
import org.lumen.gradle.erofs.localimage.imageHost
import org.lumen.gradle.erofs.localimage.imageNoRoom
import org.lumen.gradle.erofs.localimage.imageNote
import org.lumen.gradle.erofs.localimage.report
import org.lumen.gradle.erofs.localimage.summary
import org.lumen.gradle.erofs.packwire.registerPackWire
import org.lumen.gradle.erofs.paxext4.PaxExt4Pack
import org.lumen.gradle.erofs.paxext4.bindPaxExt4
import org.lumen.gradle.erofs.paxpack.PaxErofsPack
import org.lumen.gradle.erofs.paxpack.bindPaxErofs
import org.lumen.gradle.erofs.paxreceipt.registerPaxReceipt
import org.lumen.gradle.erofs.paxreceipt.requirePaxReceipt
import org.lumen.gradle.suite.WorkerExec
import org.lumen.tracks.imageanswers.AnswerRow
import org.lumen.tracks.imageanswers.ImageAnswer

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// From the checkout to system images: `image -Pmodel=g0111` makes one, `images -Pmodels=... | -Pfamily=... | -Pbrand=... | -Pall` many of them in one build. README.md has the
// properties and what each table is for. The work that images have in common is done once: the inputs of inputs.lock, the packages, the certificates, the code for the ARM32 base and the
// tree of each base. Then every image has its own steps, one image after the other, because each of them needs a lot of room:
//
//     need -> stage -> archive -> verify -> pack -> check -> image
//
// Each step is a process of its own that reads the tables again and takes nothing over from the one before. The image is in its place only after the last check has accepted it.
// packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts, registerPaxStream from pax-stream.gradle.kts.
val imageRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val imageRoot: Directory = layout.buildDirectory.dir("images").get()
val imageCheckout: File = projectDir.parentFile
fun imageWord(name: String): String? = providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
fun imageFlag(name: String): Boolean = providers.gradleProperty(name).orNull.let { it != null && it != "false" }
/** In MiB, only for a project whose files are small. Otherwise the disk itself is asked. */
val imageFree: Long? = if (extra.has("imageFreeMib")) extra["imageFreeMib"] as Long else null
fun imageTable(name: String): String = providers.fileContents(layout.projectDirectory.file(name)).asText.orNull ?: throw GradleException("BLOCKED: image-plan/$name is missing")
/** A directory that a property names, outside of the checkout or not. */
fun imagePlace(name: String): File? = imageWord(name)?.let { File(it).absoluteFile.canonicalFile }?.also { require(it.isDirectory) { "BLOCKED: -P$name=$it is no directory" } }

/** What Git says about the checkout, null without Git, as in an unpacked archive of the sources. */
fun imageGit(vararg words: String): String? = runCatching {
    providers.exec {
        commandLine(listOf("git", "-C", "$imageCheckout") + words)
        environment("TZ", "UTC")
        isIgnoreExitValue = true
    }.run { standardOutput.asText.get().trim().takeIf { result.get().exitValue == 0 } }
}.getOrNull()

/** What this build is asked for. Nothing of it is looked at before a task or a property of the images is named, and a wrong word stops only those tasks. */
class ImageRequest {
    val selection = ImageSelection(imageTable("registry.toml"))
    val version = imageWord("imageVersion") ?: AnswerRow.LOCAL
    /** Null too for sources that were unpacked inside of another repository. Its commit says nothing about them. */
    private val head = imageGit("log", "-1", "--format=%H %cd", "--date=format-local:%Y%m%d%H%M")?.split(' ')?.takeIf { imageGit("rev-parse", "--show-toplevel")?.let { File(it).canonicalFile } == imageCheckout.canonicalFile }
    /** The commit of the checkout, null if a file is changed or nobody knows it. */
    val commit = head?.first()?.takeIf { imageGit("status", "--porcelain")?.isEmpty() == true }
    /** The minute that an image shows as its build. It follows from the commit and never from the clock, so the same commit gives the same image, that of a release too. */
    val build: String = imageWord("buildId") ?: head?.last() ?: throw GradleException("BLOCKED: -PbuildId=yyyyMMddHHmm required, because Git says no commit of this checkout")
    val own: File? = imagePlace("base")
    /** What came back from the signing computer for the order of signOrder. Without it the image is an unsigned one. */
    val signed: File? = imagePlace("signedFiles")

    val pairs: List<ImagePair> = imageWord("model")?.let { listOf(selection.one(it, imageWord("stock"))) }
        ?: selection.many(imageWord("models"), imageWord("family"), imageWord("brand"), imageFlag("all"), imageFlag("allStocks"))
    private fun column(text: String, key: String, name: String): String? = text.lines().map { it.split('\t') }.let { rows -> rows.firstOrNull { name in it }?.indexOf(name)?.let { at -> rows.firstOrNull { it.first() == key }?.getOrNull(at) } }
    fun base(model: String): String = LocalImage.baseOf(imageTable("layer/models.tsv"), model)
    /** The SHA-256 of the image of a base, and that of the published one, which is read. */
    private fun sha256(base: String): String = if (own == null) column(imageTable("layer/bases.tsv"), base, "image") ?: throw GradleException("BLOCKED: layer/bases.tsv has no $base")
        else own.resolve("base.tsv").takeIf { it.isFile }?.readText()?.let { column(it, base, "image") } ?: throw GradleException("BLOCKED: $own is no base in the place of $base, baseRecords makes its base.tsv")
    private fun published(base: String): String = column(imageTable("layer/bases.tsv"), base, "published").takeIf { own == null && it != "-" } ?: sha256(base)
    val images: List<LocalImage> = pairs.map { LocalImage.of(imageTable("layer/models.tsv"), it, selection.container(it.model), version, build, sha256(base(it.model)), published(base(it.model)), signed != null) }
}
val imageNamed = listOf("model", "models", "family", "brand", "all").any { providers.gradleProperty(it).isPresent }
extra["imageNamed"] = imageNamed
val imageAsked: Result<ImageRequest>? = if (imageNamed) runCatching { ImageRequest() } else null
val imageWrong: String? get() = if (imageAsked == null) "BLOCKED: say which image: -Pmodel=g0111, or for images -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall" else imageAsked.exceptionOrNull()?.message

// Files that Git cannot hold. The root project fetches them, see inputs.lock.
/** Whether a row of the layer takes what baseFixes makes of the packages of the base. */
fun imageFixes(model: String): Boolean = ",made/base-fixes/" in imageTable("layer/plans/$model.tsv")
/** The names of the inputs that the images of [models] need: their bases, and what the rows of their recipes name. The plans in layer/plans have every row of a model. */
fun imageInputs(models: Collection<String>, own: Boolean): List<String> = models.flatMap { model ->
    val plan = imageTable("layer/plans/$model.tsv")
    val base = LocalImage.baseOf(imageTable("layer/models.tsv"), model)
    val compiled = Regex("(?<=[\\t,])made/$base/").containsMatchIn(plan)
    check(!own || !compiled) { "BLOCKED: $model cannot stand on a base of your own, its layer has code that is compiled for the boot classes of the recorded one (image-plan/SELFBUILD.md)" }
    Regex("(?<=[\\t,])inputs/([a-z0-9-]+)").findAll(plan).map { it.groupValues[1] } + (if (own) emptyList() else listOf("base-$base", "base-$base-files")) + (if (compiled) listOf("compiler-$base") else emptyList()) +
        if (imageFixes(model)) listOf("framework-headers", "dexlib2", "guava") else emptyList()
}.distinct().sorted()
val imageModels: List<String> by lazy { (imageAsked?.getOrThrow()?.pairs ?: ImageSelection(imageTable("registry.toml")).every()).map { it.model }.distinct() }
/** Every pair that is meant, with commas, for the tasks that look at many of them without an image: matrixStage and reviewDraft. */
extra["imagePairs"] = provider { imageAsked?.getOrThrow()?.pairs?.joinToString(",") ?: "all" }
extra["imageInputs"] = provider { (imageInputs(imageModels, imageAsked?.getOrNull()?.own != null) + if (imageWord("lumenApps") == null) listOf("framework-headers") else emptyList()).distinct() }
val imageFetched: Provider<Map<String, String>> = provider { rootProject.layout.projectDirectory.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle") + "/inputs/fetchImageInputs.tsv").asFile.let { table ->
    check(table.isFile) { "BLOCKED: fetchImageInputs has left no table" }
    table.readLines().drop(1).associate { it.substringBefore('\t') to it.substringAfter('\t') }
} }
val imageCertificates: File = rootProject.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle") + "/otacerts")
/** The finished packages: a directory with apps.tsv that somebody names, or those that this build makes for the models that are asked for. */
val imageApps: File = imagePlace("lumenApps") ?: imageRoot.dir("apps").asFile
if (imageWord("lumenApps") == null) {
    val table = layout.buildDirectory.file("app-sources/reports/packages.tsv")
    val appPackages = PackageTable(imageTable("apps/packages.tsv"), imageTable("registry.toml")).rows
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
    }
}

/** The packages that the rows made/base-fixes/ repair. The recorded bases have the same ones, so that of any asked model will do. baseFixes in apps.gradle.kts makes their classes. */
val imageBasePackages = tasks.register<JavaExec>("basePackages") {
    description = "Read the packages of layer/base-fixes.tsv out of the image of a base, without a mount."
    dependsOn(rootProject.tasks.named("fetchImageInputs"))
    val table = layout.projectDirectory.file("layer/base-fixes.tsv")
    val result = imageRoot.dir("base-packages")
    inputs.file(table).withPathSensitivity(PathSensitivity.NONE)
    inputs.property("base", provider { imageAsked?.getOrNull()?.own?.resolve("base.tsv")?.readText() ?: "recorded" })
    outputs.dir(result)
    classpath = imageRuntime
    mainClass.set("org.lumen.imageplan.systemlayer.LayerBasePackagesKt")
    maxHeapSize = "256m"
    doFirst {
        delete(result)
        val own = imageAsked?.getOrNull()?.own
        args(projectDir, own?.resolve("system.img") ?: imageFetched.get().getValue("base-${LocalImage.baseOf(imageTable("layer/models.tsv"), imageModels.first(::imageFixes))}"), if (own == null) "recorded" else "own", result)
    }
}

/** One file for every process of this build: what is asked for and where everything lies that is not in the checkout. PackOrder reads it. */
val imageOrderFile: File = imageRoot.file("order.tsv").asFile
val imageOrder = tasks.register("imageOrder") {
    description = "Write down the version, the build id and the places of the inputs, the packages and the certificates for every process of the images."
    dependsOn(rootProject.tasks.named("fetchImageInputs"), rootProject.tasks.named("otaCerts"))
    if (imageWord("lumenApps") == null) dependsOn("imagePackages")
    // The sign-in helper, as long as a row of an asked model names it.
    dependsOn(provider { if (imageModels.any { "\tmade/gmsprops/" in imageTable("layer/plans/$it.tsv") }) listOf("gmsProps") else emptyList() })
    dependsOn(provider { if (imageModels.any(::imageFixes)) listOf("baseFixes") else emptyList() })
    outputs.file(imageOrderFile)
    outputs.upToDateWhen { false }
    doLast {
        val request = imageAsked?.getOrThrow()
        check(imageApps.resolve(AppIndex.INDEX).isFile) { "BLOCKED: there is no ${AppIndex.INDEX} in $imageApps. ./gradlew apps makes it with the packages in build/apps/packages" }
        val rows = listOf("version" to (request?.version ?: AnswerRow.LOCAL), "build-id" to (request?.build ?: imageWord("buildId") ?: "200001010000"), "commit" to (request?.commit ?: "-"), "packages" to "$imageApps",
            "trees" to "${imageRoot.dir("bases")}", "own" to "${request?.own ?: "-"}",
            "signed" to "${request?.signed ?: "-"}", "made" to "$imageCertificates", "made" to "${imageRoot.dir("made")}") + imageFetched.get().toSortedMap().map { "input.${it.key}" to it.value }
        imageOrderFile.writeText(rows.joinToString("") { (key, value) -> "$key\t$value\n" })
    }
}

// The Play 6 has compiled code beside six packages, because the device is slow and has little memory. It is made from the packages of this build with the compiler and the
// boot classes of its base, and kept for the same packages.
val imageCodeJobs = tasks.register<JavaExec>("imageCodeJobs") {
    description = "List the packages that the layer of the G0058 has compiled code for."
    dependsOn(imageOrder)
    val table = imageRoot.file("made/jobs.tsv")
    outputs.file(table)
    outputs.upToDateWhen { false }
    classpath = imageRuntime
    mainClass.set("org.lumen.imageplan.packinputs.PackCompileJobsKt")
    maxHeapSize = "512m"
    onlyIf("no image of the G0058 is asked for") { "g0058" in imageModels }
    doFirst {
        delete(table)
        args(projectDir, imageOrderFile, ImageSelection(imageTable("registry.toml")).one("g0058"), table.asFile)
    }
}
val imageCode = tasks.register<PackageCompile>("imageCode") {
    description = "Compile these packages twice with the compiler that belongs to their base."
    onlyIf("no image of the G0058 is asked for") { "g0058" in imageModels }
    jobs.fileProvider(imageCodeJobs.map { it.outputs.files.singleFile })
    kit.fileProvider(imageCodeJobs.map { File(checkNotNull(imageFetched.get()["compiler-arm32"]) { "BLOCKED: the input compiler-arm32 of inputs.lock" }) })
    destination.set(imageRoot.dir("made/arm32"))
}

/** Whether this task ran in this build and came to a good end. An excluded one did not. */
fun Task.ended() = state.executed && state.failure == null && !state.skipped

/** Everything that decides an image beside the files that its stage names: the tables, the programs and the order. */
fun imageGround(image: LocalImage, commit: String?, own: File?, signed: File?): String {
    val tables = files("registry.toml", "revisions.tsv", "app-operations.tsv", "restored-bases.tsv", "published/codes.tsv", fileTree("layer") { include("**/*.tsv") }, fileTree("policy") { include("*.tsv") }, fileTree("bases"), "gradle/images.gradle.kts", "gradle/pax-stream.gradle.kts")
    val programs = files(imageRuntime, buildscript.configurations.getByName("classpath"))
    val rows = tables.files.filter { it.isFile }.sortedBy { it.path }.map { it.relativeTo(projectDir).path to it } + programs.files.sortedBy { it.name }.map { it.name to it }
    // Which packages the model gets. Their bytes are compared one by one.
    val packages = imageApps.resolve(AppIndex.INDEX).readLines().map { it.split('\t') }.filter { image.pair.model in it[5].split(',') }.map { it.take(6).joinToString(" ") }
    val review = imageTable("reviews.tsv").lines().filter { it.startsWith("${image.pair.model}\t${image.pair.stock}\t") }
    // The files themselves are in inputs.tsv. The table says which ones they are, and without it a signed image would pass for the unsigned one of the same inputs.
    val table = signed?.resolve("${image.pair.model}/signed.tsv")?.let { if (it.isFile) imageDigest(it) else "none" }
    return imageDigest((rows.map { (name, file) -> "$name ${imageDigest(file.readBytes())}" } + packages + review + listOf("${image.version} ${image.build} $commit ${own?.resolve("base.tsv")?.readText()} $table")).joinToString("\n").encodeToByteArray())
}

/** One of the processes of an image. */
fun JavaExec.imageProcess(main: String, answers: List<File>, more: () -> List<Any>) {
    outputs.files(answers)
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer belongs to its build") { true }
    classpath = imageRuntime
    mainClass.set("org.lumen.imageplan.packinputs.$main")
    // Records at the limits of PackBase.MAX_NODES and PackTable.MAX_BYTES need more than 512m.
    maxHeapSize = "768m"
    doFirst {
        delete(answers) // before any refusal: the answer about an earlier delivery must not outlive it
        args(more())
    }
}

@Suppress("UNCHECKED_CAST")
val registerPaxStream = extra["registerPaxStream"] as (String, Provider<Directory>, Provider<Long>, Provider<Directory>, String) -> TaskProvider<out Task>
val imageDocuments = listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts", "layout.txt")
/** What came of each image, for the last lines of the build. */
val imageOutcomes = sortedMapOf<String, String>()

/** The trees of the bases, each read once for all of its images. The stage compares every node and every byte of it with the records, so a tree that is there is good enough. */
val imageTrees: Map<String, TaskProvider<out Task>> = imageAsked?.getOrNull()?.let { request -> request.images.groupBy { if (request.own == null) request.base(it.pair.model) else "own" }.mapValues { (name, images) ->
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
        mainClass.set("org.lumen.tracks.ext4reader.BaseTreeKt")
        maxHeapSize = "256m"
        doFirst {
            delete(tree, tree.parentFile.listFiles { file -> file.name.startsWith(".${tree.name}.basetree-") }.orEmpty())
            mkdir(tree.parentFile)
            args(request.own?.resolve("system.img") ?: imageFetched.get().getValue("base-$name"), images.first().baseFile, tree)
        }
    }
} }.orEmpty()

extra["imageTrees"] = imageTrees.values.toList()

/** Registers the steps of one image. [before] is the last step of the image before it. */
fun imageSteps(image: LocalImage, request: ImageRequest, before: TaskProvider<out Task>?): Pair<TaskProvider<out Task>, TaskProvider<out Task>> {
    val pair = "${image.pair}"
    val place = imageRoot.dir(pair)
    val work = imageRoot.dir("work/$pair")
    val finished = place.file("system.img").asFile
    val (summary, inputs) = listOf("summary.tsv", "inputs.tsv").map { place.file(it).asFile }
    val delivery = work.dir("delivery")
    fun document(name: String) = delivery.file("documents/$name")
    /** The digest of the ground of this image, once it is known that it has to be made. */
    var ground: String? = null
    var current = false
    var staged: String? = null
    fun Task.step(about: String) {
        group = null
        description = "$about $pair"
        onlyIf("the image is still the one of these inputs") { !current }
    }

    val need = tasks.register("imageNeed-$pair") {
        description = "See whether the image of $pair is there already, and whether this computer can make it."
        dependsOn(imageOrder, imageRuntime)
        if (Regex("\\tmade/arm32/").containsMatchIn(imageTable("layer/plans/${image.pair.model}.tsv"))) dependsOn(imageCode)
        before?.let { mustRunAfter(it) }
        doLast {
            imageOutcomes[pair] = "not finished"
            val now = imageGround(image, request.commit, request.own, request.signed)
            val rows = if (inputs.isFile && summary.isFile && finished.isFile) inputs.readLines().map { it.split('\t') } else emptyList()
            val other = if (rows.isEmpty()) "it is not there" else if (rows.first() != listOf("ground", now)) "a table, a program, the signed files, the version, the build id or the commit is another one"
                else rows.drop(1).firstOrNull { (file, sha256) -> File(file).let { !it.isFile || imageDigest(it) != sha256 } }?.let { "${it.first()} is another one" }
            current = other == null
            if (current) return@doLast
            logger.lifecycle("IMAGE $pair is made, because $other")
            ground = now
            // No image, delivery or answer of an earlier build is left beside a new one, whatever comes now.
            delete(place, work)
            mkdir(work)
            val host = imageHost(image.container)
            // Another version of a program can make other bytes. A checking build says so and goes on, and no release is made with it.
            val lacks = host.lacks + listOfNotNull(imageNoRoom(imageRoot.asFile.also { it.mkdirs() }, imageFree)) + if (AnswerRow.localVersion(image.version)) emptyList() else host.others
            if (lacks.isEmpty()) for (other in host.others) logger.warn("WARNING $other. The image can have other bytes than with the pinned one")
            check(lacks.isEmpty()) { "BLOCKED: this computer cannot pack the image. ${lacks.joinToString(". ")}. ./gradlew doctor says how to get what is missing" }
        }
    }
    val base = imageTrees.getValue(if (request.own == null) request.base(image.pair.model) else "own")
    val stage = tasks.register<JavaExec>("imageStage-$pair") {
        step("Put the packages and the system layer into the base and audit the tree of")
        dependsOn(need, base)
        // Only the answers and the documents are outputs for Gradle, as for the tree of a base.
        imageProcess("PackStageKt", listOf("stage.tsv", "files.tsv", "differences.tsv").map { delivery.file(it).asFile } + imageDocuments.map { document(it).asFile }) {
            staged = null
            delete(delivery, place) // also if somebody has left out the step before
            listOf(projectDir, imageOrderFile, pair, delivery.asFile)
        }
        doLast { staged = imageDigest(delivery.file("stage.tsv").asFile.readBytes()) }
    }
    val archive = registerPaxStream("imageArchive-$pair", provider { delivery }, provider { image.identity.epochSeconds }, provider { work.dir("archive") }, "512m")
    archive.configure {
        step("Archive the finished tree of")
        dependsOn(stage)
        // A system image has links such as /d or /sdcard. A snapshot would follow them to files of this host, and fail at a closed
        // directory. The archive itself takes every link as a link. So this task keeps no state.
        doNotTrackState("a snapshot of a system tree would follow its links out of the tree")
    }
    // What the delivery is compared with. It follows from the registry and the records and never from the delivery, so it neither needs nor reads anything of it.
    val plan = tasks.register<JavaExec>("imagePlan-$pair") {
        step("Write down what the registry and the records require of the tree of")
        dependsOn(need)
        mustRunAfter(stage)
        val answer = work.file("plan.txt").asFile
        imageProcess("PackSourcesKt", listOf(answer)) { listOf("plan", projectDir, imageOrderFile, pair, answer) }
    }
    val wire = registerPackWire(image.identity, plan, "image-") {
        onlyIf { !current }
        dependsOn(stage)
        preparedTree.set(delivery.dir("tree"))
        fsConfig.set(document("fs_config"))
        fileContexts.set(document("file_contexts"))
        layoutRecord.set(document("layout.txt"))
        profile.set(image.profile)
        mkfsSha256.set(image.makers.first)
        fsckSha256.set(image.makers.second)
    }
    val receipt = registerPaxReceipt(pair, plan, stage, archive, wire.prepare, "image-") {
        onlyIf { !current }
        archiveDirectory.set(work.dir("archive"))
        inventory.set(document("inventory.tsv"))
        declarations.set(document("declarations.tsv"))
        fsConfig.set(document("fs_config"))
        fileContexts.set(document("file_contexts"))
        layoutRecord.set(document("layout.txt"))
        packwireRecord.set(wire.prepare.flatMap { it.record })
        epochSeconds.set(image.identity.epochSeconds)
    }
    val verify = tasks.register<JavaExec>("imageVerify-$pair") {
        step("Audit the tree again and compare every node of its archive with it:")
        dependsOn(stage, archive)
        requirePaxReceipt(receipt)
        val answer = work.file("report.tsv").asFile
        imageProcess("PackSourcesKt", listOf(answer)) { listOf("verify", projectDir, imageOrderFile, pair, delivery.asFile, work.dir("archive").asFile, answer) }
    }
    val packed: TaskProvider<out Task> = if (image.ext4) tasks.register<PaxExt4Pack>("imagePack-$pair") {
        step("Pack the verified archive twice into ext4:")
        bindPaxExt4(wire, receipt, verify)
        hashSeed.set(image.hashSeed)
        reserve.set(image.reserve)
        image.budget?.let { budget.set(it) }
        anyVersion.set(AnswerRow.localVersion(image.version))
        reader.from(imageRuntime)
        destination.set(work.dir("image"))
    } else tasks.register<PaxErofsPack>("imagePack-$pair") {
        step("Pack the verified archive twice into EROFS with lz4hc:")
        bindPaxErofs(wire, receipt, verify)
        image.budget?.let { budget.set(it) }
        anyVersion.set(AnswerRow.localVersion(image.version))
        reader.from(imageRuntime)
        destination.set(work.dir("image"))
    }
    fun ext4() = (packed.get() as PaxExt4Pack).published()
    fun erofs() = (packed.get() as PaxErofsPack).published()
    val answer = work.file("image-report.tsv").asFile
    val check = tasks.register<JavaExec>("imageCheck-$pair") {
        step("Audit the tree once more and compare every inode of the image with it, then its UUID and time:")
        dependsOn(stage, packed)
        // Equal nodes alone are no answer. They stay here until the header is accepted too.
        val (nodes, header) = listOf("image-nodes.tsv", "image-header.tsv").map { work.file(it).asFile }
        imageProcess("PackSourcesKt", listOf(answer)) {
            delete(nodes, header)
            listOf(if (image.ext4) "ext4" else "image", projectDir, imageOrderFile, pair, delivery.asFile) + (if (image.ext4) ext4().run { listOf(this.image, sha256) } else erofs().run { listOf(this.image, sha256) }) + nodes + header
        }
        doLast { answer.writeText(if (image.ext4) image.report(ext4(), nodes.readText(), header.readText()) else image.report(erofs(), nodes.readText(), header.readText())) }
    }
    val made = tasks.register("image-$pair") {
        description = "The system image of $pair with everything that was asked of it."
        dependsOn(need, stage, plan, archive, verify, packed, check)
        doLast {
            if (!current) {
                // A dependency alone is not enough: an excluded task leaves no trace here.
                for (task in listOf(need, stage, plan, archive, verify, packed, check).map { it.get() }) check(task.ended()) { "BLOCKED: ${task.path} did not run in this build" }
                val stageText = delivery.file("stage.tsv").asFile.readBytes()
                val text = if (image.ext4) image.summary(ext4(), staged, stageText, answer.readText()) else image.summary(erofs(), staged, stageText, answer.readText())
                val new = work.dir("ready").asFile.also { mkdir(it) }
                val sha256 = if (image.ext4) ext4().sha256 else erofs().sha256
                Files.move((if (image.ext4) ext4().image else erofs().image).toPath(), new.resolve(finished.name).toPath(), ATOMIC_MOVE)
                new.resolve(summary.name).writeText(text)
                for (name in listOf("stage.tsv", "differences.tsv")) Files.move(delivery.file(name).asFile.toPath(), new.resolve(name).toPath(), ATOMIC_MOVE)
                new.resolve(inputs.name).writeText("ground\t$ground\n" + delivery.file("files.tsv").asFile.readText() + "$finished\t$sha256\n")
                // Last. Until now nobody has seen an image in this place.
                Files.move(new.toPath(), place.asFile.toPath(), ATOMIC_MOVE)
            }
            val said = ImageAnswer.read(summary.readText())
            val (sha256, size) = checkNotNull(said.one(AnswerRow.IMAGE))
            val (review, paths) = checkNotNull(said.one(AnswerRow.REVIEW))
            imageOutcomes[pair] = "$sha256 $finished"
            logger.lifecycle("IMAGE $pair ${if (current) "is unchanged" else "is made"}\n  $finished\n  SHA-256 $sha256, $size bytes, version ${image.version}, build ${image.build}, base ${said.one(AnswerRow.ORIGIN)?.first()} ${image.base}\n" +
                "  ${when (review) { AnswerRow.SAME -> "every path is as it was reviewed, ${if (checkNotNull(said.one(AnswerRow.REVIEW)).last() == "tried") "and somebody has tried this image on a projector" else "for a checking image that nobody has tried on a projector"}"; AnswerRow.NONE -> "nobody has reviewed this pair"; else -> "$paths paths are otherwise than reviewed" }}, see ${place.file("differences.tsv").asFile}\n" +
                (if (image.signed) "  signed: ${said.all(AnswerRow.SIGNED_FILE).size} files, see the rows ${AnswerRow.SIGNED_FILE.word} in $summary. The image itself has no signature\n"
                    else "  unsigned: every package and the image itself. It cannot be installed as it is.\n" + said.all(AnswerRow.UNSIGNED).joinToString("") { "    ${it.single()}\n" }) + "  ${imageNote(image.signed)}")
            if (review == AnswerRow.OTHER) place.file("differences.tsv").asFile.readLines().drop(1).let { all -> logger.lifecycle("  otherwise than reviewed:\n" + all.take(20).joinToString("\n") { "    ${it.substringBefore('\t')}" } + if (all.size > 20) "\n    and ${all.size - 20} more" else "") }
        }
    }
    // The trees and the archives are bigger than the image. They go after every outcome, unless somebody wants to look at them.
    val clean = tasks.register("imageClean-$pair") {
        description = "Take away the trees and archives between the steps of $pair, unless -PkeepWork is given."
        doLast { if (!imageFlag("keepWork")) delete(work) }
    }
    for (task in listOf(need, stage, made)) task.configure { finalizedBy(clean) }
    clean.configure { mustRunAfter(made, check, packed, verify, archive, plan, stage) }
    return made to clean
}

val imageMade: List<TaskProvider<out Task>> = imageAsked?.getOrNull()?.let { request ->
    var before: TaskProvider<out Task>? = null
    request.images.map { image -> imageSteps(image, request, before).let { (made, clean) -> before = clean; made } }
}.orEmpty()

extra["imageMade"] = imageMade

// Says what came of every image, also if some of them failed or were never reached.
val imagesReport = tasks.register("imagesReport") {
    description = "Say which images are made and which are not."
    mustRunAfter(imageMade)
    val all = imageAsked?.getOrNull()?.pairs.orEmpty().map { "$it" }
    doLast {
        val lines = all.map { pair -> pair to (imageOutcomes[pair] ?: "not reached") }
        val lacks = lines.filter { it.second == "not finished" || it.second == "not reached" }
        if (all.size > 1 || lacks.isNotEmpty()) logger.lifecycle("IMAGES ${all.size - lacks.size} of ${all.size}\n" + lines.joinToString("\n") { (pair, what) -> "  $pair $what" } +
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
    description = "Make the system image of -Pmodel=g0111, for its newest stock or -Pstock=v1.3.38, in build/images/<model>-<stock>. The packages and inputs that it needs are made and fetched first. " +
        "It is unsigned, unless -PsignedFiles=<directory> names what came back for the order of signOrder."
    dependsOn(if (imageWrong != null || imageWord("model") == null) listOf(imageRefused) else imageMade)
}
tasks.register("images") {
    group = "lumen"
    description = "Make the images of -Pmodels=g0111,g0063, -Pfamily=x50 (a recipe, line or family of the registry), -Pbrand=xgimi or -Pall, each for its newest stock or with -PallStocks for every one. --continue goes on after a failure."
    dependsOn(if (imageWrong != null) listOf(imageRefused) else imageMade)
}
