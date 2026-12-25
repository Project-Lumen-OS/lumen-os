// What a model is stands in devices/<model>/model.toml and in the files of its families, see docs/ADD_A_MODEL.md. The tables of this module about every model are made of them.
val profileClasses = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<JavaExec>("modelTables") {
    group = "planning"
    description = "Compare every table about the models, those of this module and those of the apps and of the statistics, the lists of codes in the shared scripts and what tools/devices/layered.py reads with the files model.toml, or write the tables with -PmodelTablesWrite=true."
    dependsOn("compileImagePlan")
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelTablesKt")
    maxHeapSize = "128m"
    args(projectDir.parentFile, if (providers.gradleProperty("modelTablesWrite").orNull == "true") "write" else "check")
}

// otacerts.zip of every model in <lumen.out>/otacerts, which the tables of the images call made/.
tasks.register<JavaExec>("otaCerts") {
    group = "planning"
    description = "Make otacerts.zip of every model from the public certificates in the repository."
    dependsOn("compileImagePlan")
    val made = file(rootProject.file(providers.gradleProperty("lumen.out").getOrElse("build/gradle")).resolve("otacerts"))
    inputs.files(fileTree(projectDir.parentFile) { include("devices/*/model.toml", "vendors/**/*.toml", "devices/*/certs/*.x509.pem", "installer/certs/**/*.x509.pem", "keys/public/*.x509.pem") }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(made)
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.OtaCerts")
    maxHeapSize = "128m"
    args(projectDir.parentFile, made)
}
// With the word above the tables are written before anything reads them.
tasks.named { it in setOf("validateRegistryInputs", "reviewedReport", "layerReport", "matrixCheck", "assembleApps") }.configureEach { mustRunAfter("modelTables") }
