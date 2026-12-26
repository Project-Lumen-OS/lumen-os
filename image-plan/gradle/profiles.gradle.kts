import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What a model is stands in devices/<model>/model.toml and in the files of its families, see devices/README.md. The tables of this module about every model are made of them.
val profileClasses = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<JavaExec>("modelTables") {
    group = "planning"
    description = "Ask whether the descriptions of the models hold together, and compare every table about them, those of this module, those of the apps and the published one, with the files model.toml, or write the tables with -PmodelTablesWrite=true."
    dependsOn("compileImagePlan")
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelTablesKt")
    maxHeapSize = "128m"
    args(projectDir.parentFile, if (providers.gradleProperty("modelTablesWrite").orNull == "true") "write" else "check")
}

tasks.register<JavaExec>("modelGaps") {
    group = "lumen"
    description = "Say what a model without an image still lacks before its first one, or those of -Pmodel: which words of its family nobody has read on that projector, and which files, keys and decisions are not there."
    dependsOn("compileImagePlan")
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelGapsKt")
    maxHeapSize = "128m"
    args(projectDir.parentFile, providers.gradleProperty("model").getOrElse(""))
}

// The files of ModelFiles.kt in <lumen.out>/model-files, which the tables of the images call made/.
tasks.register<JavaExec>("modelFiles") {
    group = "planning"
    description = "Make what the image of each model takes of its model.toml: capabilities_prop.txt, and otacerts.zip from the public certificates in the repository."
    dependsOn("compileImagePlan")
    val made = file(rootProject.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle")).resolve("model-files"))
    inputs.files(fileTree(projectDir.parentFile) { include("devices/*/model.toml", "vendors/**/*.toml", "devices/*/certs/*.x509.pem", "keys/public/*.x509.pem") }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(made)
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelFiles")
    maxHeapSize = "128m"
    args(projectDir.parentFile, made)
}
// With the word above the tables are written before anything reads them.
tasks.named { it in setOf("validateRegistryInputs", "reviewedReport", "layerReport", "matrixCheck", "assembleApps") }.configureEach { mustRunAfter("modelTables") }

// Which menu rows only some firmwares have, and which hash they answer, is known to the app alone, so the matrix and the rules ask its classes. They are plain Java.
val firmwareRows = tasks.register<JavaCompile>("firmwareRows") {
    val classes = listOf("GmpfFirmware", "GmpfHash", "GmpfModel", "GmpfModels", "HashRule")
    source = fileTree(projectDir.resolveSibling("vendors/xgimi/modules/lumen-hal/src")) { include(classes.map { "org/lumen/hal/$it.java" }) }
    classpath = files()
    options.release.set(17)
    destinationDirectory.set(layout.buildDirectory.dir("classes/firmware-rows"))
}
tasks.register<JavaExec>("featureMatrix") {
    group = "lumen"
    description = "Write what each projector has, function by function, and why one lacks something, to build/reports/matrix/features.md and features.tsv. Nobody keeps this table: it is read out of the files of the models."
    dependsOn("compileImagePlan")
    classpath = files(profileClasses, firmwareRows)
    mainClass.set("org.lumen.imageplan.profile.FeatureMatrixKt")
    maxHeapSize = "256m"
    args(projectDir.parentFile, layout.buildDirectory.dir("reports/matrix").get().asFile)
}
// What has to hold for every model, whichever recipe and menu it has. See ModelRules.kt.
tasks.register<JavaExec>("modelRules") {
    group = "verification"
    description = "Ask the plan, the init services, the key layouts and the menu of every model what no table and no finished image can show: a file that a plan forgets, a service without its place " +
        "in the memory order, a power button that sleeps again, a row of the menu that the stock of the model does not have."
    dependsOn("compileImagePlan")
    classpath = files(profileClasses, firmwareRows)
    mainClass.set("org.lumen.imageplan.modelrules.ModelRulesKt")
    maxHeapSize = "256m"
    args(projectDir.parentFile)
}
suites.add("modelRulesTest", PACKAGING, "org.lumen.imageplan.modelrules.ModelRulesTestKt")
tasks.register<SuiteRun>("modelRulesTest") {
    group = "verification"
    description = "Plant one fault after another into the files of made-up models, and require that the rules name it (-PmodelRulesCase=id,id)."
    dependsOn("compilePlanTests")
    val selection = providers.gradleProperty("modelRulesCase").orElse("all")
    classpath = files(layout.buildDirectory.file("classes/plan.jar"), layout.buildDirectory.file("classes/check.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))
    mainClass.set("org.lumen.imageplan.modelrules.ModelRulesTestKt")
    maxHeapSize = "128m"
    takes(listOf(selection.get()))
}
