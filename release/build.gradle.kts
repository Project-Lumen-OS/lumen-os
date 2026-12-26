// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// release: what follows a signed image, until projectors hear of it (docs/RELEASE.md).
//   ./gradlew tasks --group release      the steps
//   ./gradlew guardNotes                 every change for users has its words in both languages, or a reason why nobody is told (a part of ./gradlew guards)
//   ./gradlew guardSource                nothing in the repository that may not be public, every file under its licence (a part of ./gradlew guards)
//   ./gradlew :release:check             the tests
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.lumen.gradle.ToolTask
import org.lumen.gradle.TreeArg

plugins { id("lumen.kotlin") }

// The formats of images and packages, and what no image of a model may be, are those of the build: a finished image is asked by the same rules as the tree that it was made of.
val formats = files(listOf("plan", "packaging-adapter", "ci").map { rootDir.resolve("image-plan/build/classes/$it.jar") }).builtBy(":image-plan:compilePackagingAdapter", ":image-plan:compileLocalCi")
/** The small signed packages of the tests there. */
val lab = files(rootDir.resolve("image-plan/build/classes/packaging-checks.jar")).builtBy(":image-plan:compilePackagingChecks")
dependencies {
    implementation(project(":models"))
    implementation(project(":signer"))
    implementation(formats)
    testImplementation(lab)
}
tasks.withType<KotlinCompile>().configureEach { friendPaths.from(formats, lab) }

/** What the models, the table of the next releases and the words for users are read from. */
val described = fileTree(rootDir) { include("devices/**", "vendors/**/*.toml", "keys/public/**", "tools/release/wave.tsv", "changes/**", "docs/install/**") }

fun step(name: String, type: String, words: List<String>, what: String, more: ToolTask.() -> Unit = {}) = tasks.register<ToolTask>(name) {
    group = "release"
    description = what
    root = rootDir
    program.from(sourceSets.main.get().runtimeClasspath)
    step = "org.lumen.release.$type"
    this.words = words
    more()
}

step("guardNotes", "notes.NoteSteps", listOf("guardNotes"), "Every change for users has its words in both languages, or a reason why nobody is told, and the update screen has room for them.") {
    group = "verification"
    reads.from(described)
    passed = layout.buildDirectory.file("notes.passed")
}
step("releaseNotes", "notes.NoteSteps", listOf("releaseNotes") + listOfNotNull(providers.gradleProperty("model").orNull), "Show what the next release of -Pmodel tells its users.")
step("foldChanges", "notes.NoteSteps", listOf("foldChanges"), "After the releases of a wave: move the files of changes/ into CHANGELOG-next.md.")
step("checkImage", "ota.ImageStep", listOf("model", "image").map { providers.gradleProperty(it).orNull.orEmpty() }, "Ask the signed image -Pimage of -Pmodel, with its receipt beside it, whether it may go out. Every step of a release asks the same.")
step("guardSource", "source.SourceSteps", listOf("checkout"), "Nothing lies in the repository that may not be public: no key, no program, no file of a manufacturer, nothing about a person. Every file has its licence.") { group = "verification" }
step("prePush", "source.SourceSteps", listOf("push", providers.gradleProperty("push").orNull.orEmpty()), "What .githooks/pre-push asks: everything that the push -Ppush would bring to GitHub, and the files of the checkout.") { group = "verification" }
step("notices", "source.SourceSteps", listOf("notices"), "Write THIRD_PARTY_NOTICES.md out of LICENSES/parts.toml and the files that are there.")
step("guardAddOns", "gapps.AddOnSteps", listOf("check"), "The lists of the downloads with the services of Google hold together.") {
    group = "verification"
    reads.from(rootDir.resolve("tools/lumen/nogms_remove.txt"), fileTree("ota/image") { include("gapps_allow*.txt") })
    passed = layout.buildDirectory.file("add-ons.passed")
}
step("addOnList", "gapps.AddOnSteps", listOf("block") + listOf("download", "url").map { providers.gradleProperty(it).orNull.orEmpty() }, "Print what the list of the add-ons says about -Pdownload, a file on this computer that everybody gets from -Purl.")
step("modelsTable", "catalogue.TableStep", providers.gradleProperty("files").orNull.orEmpty().split(',').filter { it.isNotBlank() },
    "Write the table of the projectors in the READMEs and in docs/install, or in -Pfiles=<files>, as the list of Lumen OS Live and the releases are now.")

tasks.test {
    jvmArgumentProviders.add(objects.newInstance<TreeArg>().apply {
        key = "lumen.tree"
        tree = rootDir.path
        reads.from(described, fileTree(rootDir) { include("vendors/*/live.conf", "README.md", "README.ru.md", "apps/sdk/testkeys/**", "vendors/*/trial.sh.in", "vendors/xgimi/platforms/mt9681/image/ota_gate.conf", "image-plan/policy/**", "image-plan/ci/private-words.tsv",
            "image-plan/src/packagingTest/**/*.img.gz", "release/ota/image/**", "tools/lumen/nogms_remove.txt", "tools/sign/testcerts/**", "LICENSE", "LICENSES/**", "NOTICE", "TRADEMARKS.md") })
    })
}
