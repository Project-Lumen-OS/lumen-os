// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// release: what follows a signed image, until projectors hear of it (docs/RELEASE.md).
//   ./gradlew tasks --group release      the steps
//   ./gradlew guardNotes                 every change for users has its words in both languages, or a reason why nobody is told (a part of ./gradlew guards)
//   ./gradlew :release:check             the tests
import org.lumen.gradle.ToolTask
import org.lumen.gradle.TreeArg

plugins { id("lumen.kotlin") }

dependencies { implementation(project(":models")) }

/** What the models, the table of the next releases and the words for users are read from. */
val described = fileTree(rootDir) { include("devices/**", "vendors/**/*.toml", "keys/public/**", "tools/release/wave.tsv", "changes/**", "docs/install/**") }

fun step(name: String, words: List<String>, what: String, more: ToolTask.() -> Unit = {}) = tasks.register<ToolTask>(name) {
    group = "release"
    description = what
    root = rootDir
    program.from(sourceSets.main.get().runtimeClasspath)
    step = "org.lumen.release.notes.NoteSteps"
    this.words = listOf(name) + words
    more()
}

step("guardNotes", emptyList(), "Every change for users has its words in both languages, or a reason why nobody is told, and the update screen has room for them.") {
    group = "verification"
    reads.from(described)
    passed = layout.buildDirectory.file("notes.passed")
}
step("releaseNotes", listOfNotNull(providers.gradleProperty("model").orNull), "Show what the next release of -Pmodel tells its users.")
step("foldChanges", emptyList(), "After the releases of a wave: move the files of changes/ into CHANGELOG-next.md.")

tasks.test {
    jvmArgumentProviders.add(objects.newInstance<TreeArg>().apply {
        key = "lumen.tree"
        tree = rootDir.path
        reads.from(described)
    })
}
