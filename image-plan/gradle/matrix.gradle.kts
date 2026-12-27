import org.lumen.gradle.suite.WorkerExec

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The images of all models without one of them being made. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
val matrixRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])

/** The words of matrixCheck. The places of this checkout are no part of its key, only what lies there. */
abstract class MatrixWords : CommandLineArgumentProvider {
    @get:Internal abstract val module: DirectoryProperty
    /** Which package each model gets, and its version, out of the recipes and the manifests of the apps. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val packages: RegularFileProperty
    override fun asArguments() = listOf(module, packages).map { "${it.get()}" }
}

// A function of the tables in the repository, so the answer is kept for the same bytes.
tasks.register<JavaExec>("matrixCheck") {
    group = "verification"
    description = "Ask the files and the tables of every model all that can be asked without a base, and name everything that is wrong. New ones come in by themselves."
    dependsOn("compilePackagingAdapter", "assembleApps")
    inputs.files(fileTree("layer"), fileTree("bases"), "apps/places.tsv", "reviews.tsv", "published/codes.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    // The models, and the folders of which a row takes every file, so a new one there is asked too.
    inputs.files(fileTree(projectDir.parentFile) { include("devices/ALIASES.tsv", "devices/*/model.toml", "vendors/**/*.toml", "vendors/**/keylayout/*", "vendors/**/idc/*"); exclude("**/build/**") })
        .withPropertyName("models").withPathSensitivity(PathSensitivity.RELATIVE)
    // What the rows of the recipes name lies in the checkout around this module. The reviewed plans have every path.
    inputs.files(fileTree("layer/plans").files.flatMap { plan -> plan.readLines().flatMap { it.split('\t', ',') } }.distinct().filter { '/' in it && !it.startsWith("/") }.map { projectDir.resolveSibling(it) }.filter { it.isFile }, projectDir.resolveSibling("inputs.lock"))
        .withPropertyName("layerFiles").withPathSensitivity(PathSensitivity.RELATIVE)
    // The public certificates that layer/signing.tsv names.
    inputs.files(fileTree(projectDir.resolveSibling("devices")) { include("*/certs/platform.x509.pem") }, fileTree(projectDir.resolveSibling("keys/public")) { include("*.x509.pem") })
        .withPropertyName("certificates").withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.MatrixCheckKt")
    maxHeapSize = "256m"
    argumentProviders.add(objects.newInstance<MatrixWords>().apply {
        module.set(projectDir)
        packages.set(layout.buildDirectory.file("app-sources/reports/packages.tsv"))
    })
    val answer = layout.buildDirectory.file("matrix-check.txt")
    outputs.file(answer)
    outputs.cacheIf("a function of the declared files") { true }
    doLast { answer.get().asFile.writeText("every table holds\n") }
}

// Not a gate: what the tables in layer/ give for each model, for the person who reviews a change of them. See layer/FORMAT.md.
tasks.register<WorkerExec>("layerReport") {
    group = "lumen"
    description = "Write the resolved plan of every model to build/layer/plans, in the form of the reviewed ones in layer/plans."
    val report = layout.buildDirectory.dir("layer").get().asFile
    outputs.dir(report)
    doNotTrackState("a person asks for it, to look at the tables as they are now and to hear what is wrong with them")
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.systemlayer.LayerReportKt")
    maxHeapSize = "256m"
    args(projectDir, report)
    doFirst { clear(report) }
}

// The models that somebody means with the words of the images, or every one. It always runs: its answer is about files that lie outside of the checkout.
val imageTrees = extra["imageTrees"] as List<*>
val matrixNamed = extra["imageNamed"] as Boolean
val matrixModels = extra["imageModels"] as Provider<*>

/** [result] is made anew. The program gets the checkout, the order of this build, that place, what is in [more] and the models. The action takes nothing out of the script, see images.gradle.kts. */
fun WorkerExec.readsOrder(result: Provider<Directory>, more: Provider<String>? = null) {
    val models = matrixModels
    val (module, order) = projectDir to layout.buildDirectory.file("images/order.tsv").get().asFile
    doFirst {
        clear(result)
        result.get().asFile.parentFile.mkdirs()
        args(listOfNotNull(module, order, result.get().asFile, more?.get(), models.get()))
    }
}

tasks.register<WorkerExec>("matrixStage") {
    group = "lumen"
    description = "Work out the finished tree of every model on its base, or of those of -Pmodel, -Pmodels, -Pfamily and -Pbrand, with the packages and inputs of an image. " +
        "Names everything that is wrong and leaves build/matrix/trees.tsv and problems.tsv. -PmatrixWorkers models at a time. No archive and no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter(imageTrees) // both read the trees of the bases into one place
    val result = layout.buildDirectory.dir("matrix")
    doNotTrackState("the bases and packages that it reads lie outside of the checkout")
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.MatrixStageKt")
    maxHeapSize = "2g"
    readsOrder(result, providers.gradleProperty("matrixWorkers").orElse("4"))
}

// For the person who reviews what an image is. He compares the draft and copies the table. No task reads it.
tasks.register<WorkerExec>("reviewDraft") {
    group = "lumen"
    description = "Write reviews.tsv to build/review-draft as the images of -Pmodel, -Pmodels, -Pfamily, -Pbrand or of all models would have it now, and for each model delta.tsv, " +
        "every path that differs from the base, and differences.tsv, those that are otherwise than reviewed. Changes nothing in the checkout, and makes no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter("matrixStage", imageTrees)
    val result = layout.buildDirectory.dir("review-draft")
    doNotTrackState("the bases and packages that it reads lie outside of the checkout")
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.ReviewDraftKt")
    maxHeapSize = "2g"
    readsOrder(result)
}

// For the signing computer, which has the keys and nothing else of a build. What comes back goes into the images with -PsignedFiles.
tasks.register<WorkerExec>("signOrder") {
    group = "lumen"
    description = "Write down which files of the images of -Pmodel, -Pmodels, -Pfamily, -Pbrand or -Pall get another signature, and lay them beside it: build/sign-order/<model>/order.tsv and " +
        "build/sign-order/objects. With -PimageVersion the finished trees are asked all that a release is asked. Signs nothing, and makes no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter("matrixStage", "reviewDraft", imageTrees)
    val result = layout.buildDirectory.dir("sign-order")
    doNotTrackState("the bases and packages that it reads lie outside of the checkout")
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.SignOrdersKt")
    maxHeapSize = "2g"
    readsOrder(result)
    val named = matrixNamed
    // Added last, so it runs first.
    doFirst { if (!named) throw GradleException("BLOCKED: say for which images: -Pmodel=g0111, -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall") }
}

