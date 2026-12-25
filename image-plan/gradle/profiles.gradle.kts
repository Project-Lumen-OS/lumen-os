// What a model is stands in devices/<model>/model.toml and in the files of its families, see devices/README.md. The tables of this module about every model are made of them.
val profileClasses = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<JavaExec>("modelTables") {
    group = "planning"
    description = "Compare every table about the models, those of this module and those of the apps and of the statistics, and what tools/devices/layered.py reads with the files model.toml, or write the tables with -PmodelTablesWrite=true."
    dependsOn("compileImagePlan")
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelTablesKt")
    maxHeapSize = "128m"
    args(projectDir.parentFile, if (providers.gradleProperty("modelTablesWrite").orNull == "true") "write" else "check")
}

// The files of ModelFiles.kt in <lumen.out>/model-files, which the tables of the images call made/.
tasks.register<JavaExec>("modelFiles") {
    group = "planning"
    description = "Make what the image of each model takes of its model.toml: capabilities_prop.txt, and otacerts.zip from the public certificates in the repository."
    dependsOn("compileImagePlan")
    val made = file(rootProject.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle")).resolve("model-files"))
    inputs.files(fileTree(projectDir.parentFile) { include("devices/*/model.toml", "vendors/**/*.toml", "devices/*/certs/*.x509.pem", "installer/certs/**/*.x509.pem", "keys/public/*.x509.pem") }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(made)
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelFiles")
    maxHeapSize = "128m"
    args(projectDir.parentFile, made)
}
// With the word above the tables are written before anything reads them.
tasks.named { it in setOf("validateRegistryInputs", "reviewedReport", "layerReport", "matrixCheck", "assembleApps") }.configureEach { mustRunAfter("modelTables") }

// Which menu rows only some firmwares have is known to the app alone, so the matrix asks its classes. They are plain Java.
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
