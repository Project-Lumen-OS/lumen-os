// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/generate: the programs that make committed files of tables, org.lumen.generate.<subject>.
//   ./gradlew guardGenerated     every one of these files is what its program makes now (a part of ./gradlew guards)
//   ./gradlew generateRemotes    write those of one subject, a task for each subject below
//   ./gradlew :generate:check    the tests of the programs
import org.lumen.gradle.ToolTask

plugins {
    id("lumen.kotlin")
}

// The menu of a model has one reader, and it lies with the program that makes the packages.
tasks.compileKotlin { source(listOf("Json", "ProjectorMenu").map { rootDir.resolve("image-plan/src/main/kotlin/org/lumen/imageplan/$it.kt") }) }

fun ToolTask.generates(vararg said: String) {
    root = rootDir
    program.from(sourceSets.main.get().runtimeClasspath)
    step = "org.lumen.generate.Generate"
    words = said.toList()
}

val compare = tasks.register<ToolTask>("guardGenerated") {
    group = "verification"
    description = "Every committed file that a program of this project makes is what the program makes now."
    generates("check")
    passed = layout.buildDirectory.file("generated.passed")
}

/** A subject of Generate.kt. [files] are its tables and what it makes of them. */
fun subject(task: String, name: String, what: String, vararg files: String) {
    tasks.register<ToolTask>(task) {
        group = "generate"
        description = "Write $what."
        generates("write", name)
    }
    compare.configure { reads.from(fileTree(rootDir) { include(*files) }) }
}

subject("generateHalCodes", "halCodes", "the classes with the codes of the vendor HALs, and the tables of the firmwares that number the same calls in another way",
    "devices/*/hal/*", "vendors/xgimi/hal/**", "vendors/xgimi/hal-tables/**", "vendors/xgimi/apps/eyeguard/src/**/HalCodes.java", "devices/_menu/*.json", "vendors/**/*.menu.json")
subject("generateKeyboard", "keyboard", "the Cyrillic and Arabic pages of Lumen Keyboard", "apps/keyboard/res/xml/lumen_*.xml")
subject("generateRemotes", "remotes", "the catalog of the remotes and the table of their keys in lumen-remote",
    "vendors/xgimi/remotes/*.tsv", "apps/core/lumen-remote/src/org/lumen/remote/RemoteCatalog.java", "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyTable.java")
