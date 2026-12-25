import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.WorkerExec
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The whole matrix of models and stocks without one image. packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
val matrixRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val matrixChecks = files(extra["packagingChecks"], matrixRuntime, layout.buildDirectory.file("classes/check.jar")) // neutral packages

/** What the rows of the recipes name lies in the checkout around this module. The reviewed plans have every path. */
fun SuiteRun.readsLayerFiles() {
    module.set(layout.dir(provider { projectDir.parentFile }))
    inputs.files(fileTree("layer/plans").files.flatMap { plan -> plan.readLines().flatMap { it.split('\t', ',') } }.distinct().filter { '/' in it && !it.startsWith("/") }.map { projectDir.resolveSibling(it) }.filter { it.isFile }, projectDir.resolveSibling("inputs.lock"))
        .withPropertyName("layerFiles").withPathSensitivity(PathSensitivity.RELATIVE)
    // The public certificates that layer/signing.tsv names.
    inputs.files(fileTree(projectDir.resolveSibling("devices")) { include("*/certs/platform.x509.pem") }, fileTree(projectDir.resolveSibling("keys/public")) { include("*.x509.pem") }, projectDir.resolveSibling("tools/play6/certs/platform.x509.pem"))
        .withPropertyName("certificates").withPathSensitivity(PathSensitivity.RELATIVE)
}

// A function of the tables in the repository, so the answer is kept for the same bytes like the one of a suite.
suites.add("matrixCheck", ADAPTER, "org.lumen.imageplan.matrix.MatrixCheckKt")
tasks.register<SuiteRun>("matrixCheck") {
    group = "verification"
    description = "Ask the tables of every model and stock of the registry all that can be asked without a base, and name everything that is wrong. New ones come in by themselves."
    dependsOn("compilePackagingAdapter")
    inputs.files(fileTree("layer"), fileTree("bases"), "registry.toml", "app-operations.tsv", "revisions.tsv", "restored-bases.tsv", "reviews.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    readsLayerFiles()
    // Which package each model gets, and its version, out of the recipes and the manifests of the apps.
    val packages = layout.buildDirectory.file("app-sources/reports/packages.tsv")
    dependsOn("assembleApps")
    products.from(packages)
    inputs.file("published/codes.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.MatrixCheckKt")
    maxHeapSize = "256m"
    takes(listOf(projectDir, packages.get().asFile, scratch.get().asFile))
}

// Not a gate: what the tables in layer/ give for each model, for the person who reviews a change of them. See layer/FORMAT.md.
tasks.register<JavaExec>("layerReport") {
    group = "lumen"
    description = "Write the resolved plan of every model to build/layer/plans, in the form of the reviewed ones in layer/plans."
    val report = layout.buildDirectory.dir("layer")
    outputs.dir(report)
    outputs.upToDateWhen { false }
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.systemlayer.LayerReportKt")
    maxHeapSize = "256m"
    doFirst {
        delete(report)
        args(projectDir, report.get().asFile)
    }
}

// The pairs that somebody means with the words of the images, or every one. It always runs: its answer is about files that lie outside of the checkout.
val imageTrees = extra["imageTrees"] as List<*>
val matrixNamed = extra["imageNamed"] as Boolean
val matrixPairs: String get() = (extra["imagePairs"] as Provider<*>).get().toString()

tasks.register<WorkerExec>("matrixStage") {
    group = "lumen"
    description = "Work out the finished tree of every pair on its base, or of those of -Pmodel, -Pmodels, -Pfamily, -Pbrand and -PallStocks, with the packages and inputs of an image. " +
        "Names everything that is wrong and leaves build/matrix/trees.tsv and problems.tsv. -PmatrixWorkers pairs at a time. No archive and no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter(imageTrees) // both read the trees of the bases into one place
    val result = layout.buildDirectory.dir("matrix")
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer belongs to its build") { true }
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.MatrixStageKt")
    maxHeapSize = "2g"
    doFirst {
        delete(result)
        mkdir(result.get().asFile.parentFile)
        args(projectDir, layout.buildDirectory.file("images/order.tsv").get().asFile, result.get().asFile, providers.gradleProperty("matrixWorkers").getOrElse("4"), matrixPairs)
    }
}

// For the person who reviews what an image is. He compares the draft and copies the table. No task reads it.
tasks.register<WorkerExec>("reviewDraft") {
    group = "lumen"
    description = "Write reviews.tsv to build/review-draft as the images of -Pmodel, -Pmodels, -Pfamily, -Pbrand, -Pall or of all pairs would have it now, and for each pair delta.tsv, " +
        "every path that differs from the base, and differences.tsv, those that are otherwise than reviewed. Changes nothing in the checkout, and makes no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter("matrixStage", imageTrees)
    val result = layout.buildDirectory.dir("review-draft")
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer belongs to its build") { true }
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.ReviewDraftKt")
    maxHeapSize = "2g"
    doFirst {
        delete(result)
        mkdir(result.get().asFile.parentFile)
        args(projectDir, layout.buildDirectory.file("images/order.tsv").get().asFile, result.get().asFile, matrixPairs)
    }
}

// For the signing computer, which has the keys and nothing else of a build. What comes back goes into the images with -PsignedFiles.
tasks.register<WorkerExec>("signOrder") {
    group = "lumen"
    description = "Write down which files of the images of -Pmodel, -Pmodels, -Pfamily, -Pbrand or -Pall get another signature, and lay them beside it: build/sign-order/<model>/order.tsv and " +
        "build/sign-order/objects. With -PimageVersion the finished trees are asked all that a release is asked. Signs nothing, and makes no image."
    dependsOn("imageOrder", "imageCode")
    mustRunAfter("matrixStage", "reviewDraft", imageTrees)
    val result = layout.buildDirectory.dir("sign-order")
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("an answer belongs to its build") { true }
    classpath = matrixRuntime
    mainClass.set("org.lumen.imageplan.matrix.SignOrdersKt")
    maxHeapSize = "2g"
    doFirst {
        if (!matrixNamed) throw GradleException("BLOCKED: say for which images: -Pmodel=g0111, -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall")
        delete(result)
        mkdir(result.get().asFile.parentFile)
        args(projectDir, layout.buildDirectory.file("images/order.tsv").get().asFile, result.get().asFile, matrixPairs)
    }
}

// The faults that both of them have to name, planted into neutral tables and records.
suites.add("matrixTest", ADAPTER, "org.lumen.imageplan.matrix.MatrixTestKt")
tasks.register<SuiteRun>("matrixTest") {
    group = "verification"
    description = "Plant faults of every kind into neutral tables and records, several at a time, and require that each of them is named (-PmatrixCase=id,id). No base, no APK."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("matrixCase").orElse("all")
    inputs.files("registry.toml", "app-operations.tsv", "revisions.tsv", "restored-bases.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("published/codes.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = matrixChecks
    mainClass.set("org.lumen.imageplan.matrix.MatrixTestKt")
    maxHeapSize = "384m"
    takes(listOf(projectDir, scratch.get().asFile, selection.get()))
}

// The policy of the images, asked of the rows of every recipe. release/ota/test/image_policy_test.py asks the program for the finished image by the same cases.
suites.add("imagePolicyTest", ADAPTER, "org.lumen.imageplan.imagepolicy.ImagePolicyTestKt")
tasks.register<SuiteRun>("imagePolicyTest") {
    group = "verification"
    description = "Hold policy/ to its cases for every kind of image, and to what the recipe of every model makes of an open base (-PimagePolicyCase=id,id). No real base, no APK."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("imagePolicyCase").orElse("all")
    inputs.files(fileTree("layer"), fileTree("policy"), projectDir.resolveSibling("devices/_image/bare_apps.tsv")).withPathSensitivity(PathSensitivity.RELATIVE)
    readsLayerFiles()
    classpath = matrixChecks
    mainClass.set("org.lumen.imageplan.imagepolicy.ImagePolicyTestKt")
    maxHeapSize = "384m"
    takes(listOf(projectDir, scratch.get().asFile, selection.get()))
}

// The same chain on the base of somebody who builds one for himself.
suites.add("selfBuildTest", ADAPTER, "org.lumen.imageplan.selfbuild.SelfBuildTestKt")
tasks.register<SuiteRun>("selfBuildTest") {
    group = "verification"
    description = "Make the tree of an image on a neutral own base, and refuse another product or ABI, a missing record and a release (-PselfBuildCase=id,id). No real base, no APK."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("selfBuildCase").orElse("all")
    inputs.files(fileTree("layer"), "registry.toml", "app-operations.tsv", "revisions.tsv", "restored-bases.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("published/codes.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    readsLayerFiles()
    classpath = matrixChecks
    mainClass.set("org.lumen.imageplan.selfbuild.SelfBuildTestKt")
    maxHeapSize = "384m"
    takes(listOf(projectDir, scratch.get().asFile, selection.get()))
}
