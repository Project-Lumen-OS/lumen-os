
buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What a model does not have is not in its image, and what it has is there. See Isolation.kt.
val planner = extra["planner"] as FileCollection

tasks.register<JavaExec>("isolation") {
    group = "verification"
    description = "Hold what each model needs, by its profile, its menu and the parts of its apps, against what its assembled packages and its plan have, in both directions. " +
        "Prints model, stock versions, base, image and the size of each optional part, and writes them to build/reports/isolation."
    dependsOn("assembleApps")
    classpath = planner
    mainClass.set("org.lumen.imageplan.isolation.IsolationKt")
    maxHeapSize = "512m"
    args(projectDir.parentFile, layout.buildDirectory.dir("app-sources").get().asFile, layout.buildDirectory.dir("reports/isolation").get().asFile)
}

