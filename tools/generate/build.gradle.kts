// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/generate: the programs that make committed files of tables, org.lumen.generate.<subject>.
//   ./gradlew guardGenerated     every one of these files is what its program makes now (a part of ./gradlew guards)
//   ./gradlew generateRemotes    write those of one subject, a task for each subject below
//   ./gradlew guardTheme         no screen has a colour, a size or a duration of its own (a part of ./gradlew guards)
//   ./gradlew :generate:check    the tests of the programs
import org.lumen.gradle.ToolTask

plugins {
    id("lumen.kotlin")
}

// The classes with the calls to a vendor have one maker, and it lies with the program that makes the packages.
tasks.compileKotlin { source(rootDir.resolve("image-plan/src/main/kotlin/org/lumen/imageplan/appsource/HalClasses.kt")) }
// The app reads the table of HDMI-CEC with the same classes. tokens.json has fractions, which the reader of the menus refuses, and that of the apps does not.
sourceSets.main {
    java {
        srcDirs(listOf("lumen-cec", "lumen-json").map { rootDir.resolve("apps/core/$it/src") })
        include("org/lumen/cec/CecDefaults.java", "org/lumen/cec/CecRow.java", "org/lumen/cec/CecSetting.java", "org/lumen/json/Json.java")
    }
}

dependencies { implementation(project(":models")) }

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

subject("generateCec", "cec", "the HDMI-CEC defaults of the projectors of each maker as resources of Android",
    "vendors/*/cec_defaults.tsv", "vendors/*/stock-settings/cec.tsv", "vendors/*/overlays/framework/res/values/lumen_cec.xml", "devices/ALIASES.tsv", "devices/*/model.toml", "vendors/**/*.toml")
subject("generateHalCodes", "halCodes", "the classes with the calls to the vendor HALs",
    "vendors/**/calls.tsv", "vendors/*/hal-tables/**", "vendors/**/hal/GmpfCall.java", "vendors/**/hal/HalCodes.java", "vendors/**/eyeguard/GmpfCall.java", "vendors/**/GmpfIface.java", "devices/ALIASES.tsv", "devices/*/model.toml", "vendors/**/*.toml")
subject("generateKeyboard", "keyboard", "the Cyrillic and Arabic pages of Lumen Keyboard", "apps/keyboard/res/xml/lumen_*.xml")
subject("generateRemotes", "remotes", "the catalog of the remotes and the table of their keys in lumen-remote",
    "vendors/xgimi/remotes/*.tsv", "apps/core/lumen-remote/src/org/lumen/remote/RemoteCatalog.java", "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyTable.java")
subject("generateTheme", "theme", "the look of tools/theme/tokens.json as Java and as resources", "tools/theme/tokens.json",
    *listOf("Palette", "theme/Theme", "theme/Curves").map { "apps/core/lumen-ui/src/org/lumen/ui/$it.java" }.toTypedArray(), "apps/**/res/values*/*.xml", "apps/core/lumen-menu/res/interpolator/*.xml")

tasks.register<ToolTask>("guardTheme") {
    group = "verification"
    description = "No screen has a colour, a size or a duration of its own: it takes the name of one from the theme."
    root = rootDir
    program.from(sourceSets.main.get().runtimeClasspath)
    step = "org.lumen.generate.theme.RawValues"
    reads.from(rootDir.resolve("tools/theme/tokens.json"), fileTree(rootDir) {
        include("apps/**/*.java", "vendors/**/*.java", "apps/**/res/**/*.xml", "vendors/**/res/**/*.xml")
        exclude("**/build/**", "**/test/**")
    })
    passed = layout.buildDirectory.file("theme.passed")
}
