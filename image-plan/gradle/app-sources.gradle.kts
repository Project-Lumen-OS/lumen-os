import org.lumen.gradle.apps.AssembleApps

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The source trees of the apps, out of apps/, vendors/ and devices/ of this checkout. README-apps.md says how an app is put together.
val planner = extra["planner"] as FileCollection

tasks.register<AssembleApps>("assembleApps") {
    group = "lumen"
    description = "Put the source tree of every package together that an image needs, or of -Papp=LumenHome,Projector-g0111,... Leaves one directory for each key of apps/packages.tsv in build/app-sources/trees."
    runtime.from(planner)
    checkout.set(layout.projectDirectory.dir(".."))
    packages.set("image-plan/apps/packages.tsv")
    takes(listOf("apps", "devices", "image-plan/apps/packages.tsv", "keys/public", "vendors"), without = listOf("apps/sdk"))
    registry.set(layout.projectDirectory.file("registry.toml"))
    tables.from("app-operations.tsv", "revisions.tsv")
    names.set(providers.gradleProperty("app").map { it.split(',').map(String::trim).filter(String::isNotEmpty).toSet() }.orElse(emptySet()))
    destination.set(layout.buildDirectory.dir("app-sources/trees"))
    reports.set(layout.buildDirectory.dir("app-sources/reports"))
}

