// What a model is stands in devices/<model>/model.toml and in the files of its families, see docs/ADD_A_MODEL.md. The tables of this module about every model are made of them.
val profileClasses = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<JavaExec>("modelTables") {
    group = "planning"
    description = "Compare registry.toml, revisions.tsv, layer/models.tsv, ci/live-starts.tsv, the Projectors of apps/packages.tsv and the lists of codes in the shared scripts with the files model.toml, or write the tables with -PmodelTablesWrite=true."
    dependsOn("compileImagePlan")
    classpath = profileClasses
    mainClass.set("org.lumen.imageplan.profile.ModelTablesKt")
    maxHeapSize = "128m"
    args(projectDir.parentFile, if (providers.gradleProperty("modelTablesWrite").orNull == "true") "write" else "check")
}
// With the word above the tables are written before anything reads them.
tasks.named { it in setOf("validateRegistryInputs", "reviewedReport", "layerReport", "matrixCheck", "assembleApps") }.configureEach { mustRunAfter("modelTables") }
