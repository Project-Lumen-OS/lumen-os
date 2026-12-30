// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/shell-testkit: the one harness for the tests of a script that runs on a projector, and of our C programs (docs/TESTING.md).
//   ./gradlew :shell-testkit:check   its own tests
//   ./gradlew plantedFaults          breaks the scripts and programs on purpose, one fault of faults.txt after the other, and asks whether their tests see it
plugins { id("lumen.kotlin") }

dependencies {
    api(platform(libs.junit.bom))
    api("org.junit.jupiter:junit-jupiter")
    implementation("org.junit.platform:junit-platform-launcher")
}

val asked = configurations.create("asked") {
    isCanBeConsumed = false
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME)) }
}
dependencies {
    for (tests in listOf(":platform-image", ":ota-image", ":xgimi-image", ":lumen-signal-image", ":lumen-report-image", ":lumen-port", ":xgimi-lumen-port", ":lumen-hdr-mt9681", ":gmsprops")) asked(project(tests, "shellTests"))
}

tasks.register<JavaExec>("plantedFaults") {
    group = "verification"
    description = "Whether the tests of the scripts and of the C programs see code that is broken on purpose (faults.txt). -Ponly=WORDS for some of the faults. Takes long."
    classpath = asked
    mainClass = "org.lumen.shell.Faults"
    val table = file("faults.txt")
    val report = layout.buildDirectory.file("faults.txt")
    val folders = asked.incoming.files.elements.map { all -> all.map { it.asFile }.filter { it.isDirectory }.map { it.path } }
    argumentProviders.add { listOf(table.path, report.get().asFile.path) + folders.get() }
    systemProperty("lumen.tree", rootDir.path)
    providers.gradleProperty("only").orNull?.let { systemProperty("only", it) }
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", "${gradle.startParameter.maxWorkerCount}")
}
