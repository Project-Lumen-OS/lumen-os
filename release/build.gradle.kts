// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// release: what follows a signed image, until projectors hear of it (docs/RELEASE.md).
//   ./gradlew tasks --group release      the steps
//   ./gradlew guardNotes                 every change for users has its words in both languages, or a reason why nobody is told (a part of ./gradlew guards)
//   ./gradlew guardSource                nothing in the repository that may not be public, every file under its licence (a part of ./gradlew guards)
//   ./gradlew :release:check             the tests
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.lumen.gradle.ToolTask
import org.lumen.gradle.TreeArg
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

plugins { id("lumen.kotlin") }

// The formats of images and packages, and what no image of a model may be, are those of the build: a finished image is asked by the same rules as the tree that it was made of.
val formats = files(listOf("plan", "packaging-adapter", "ci").map { rootDir.resolve("image-plan/build/classes/$it.jar") })
/** The small signed packages of the tests there. */
val lab = configurations.create("lab") { isCanBeConsumed = false }
dependencies {
    implementation(project(":models"))
    implementation(project(":signer"))
    implementation(libs.gson)
    implementation(files(formats).builtBy(":image-plan:compilePackagingAdapter", ":image-plan:compileLocalCi"))
    lab(project(":image-plan-test", "lab"))
    testImplementation(files(lab))
}
// Here without the names of the tasks that make them: the compiler asks while the build runs, and without a configuration cache, as in the workflows, Gradle would wait there for itself.
tasks.withType<KotlinCompile>().configureEach { friendPaths.from(formats) }
// StoreWalkTest starts the signer itself.
tasks.compileTestKotlin { friendPaths.from(project(":image-plan-test").layout.buildDirectory.dir("classes/kotlin/test"), project(":signer").layout.buildDirectory.file("libs/signer.jar"), project(":signer").layout.buildDirectory.dir("classes/kotlin/main")) }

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
step("prePush", "source.SourceSteps", listOf("push", "pushTo").map { providers.gradleProperty(it).orNull.orEmpty() }.let { (push, to) -> listOf("push", to, push) }, "What .githooks/pre-push asks: everything that the push -Ppush would bring to the remote -PpushTo, and the files of the checkout.") { group = "verification" }
step("notices", "source.SourceSteps", listOf("notices"), "Write THIRD_PARTY_NOTICES.md out of LICENSES/parts.toml and the files that are there.")
step("guardAddOns", "gapps.AddOnSteps", listOf("check"), "The lists of the downloads with the services of Google hold together.") {
    group = "verification"
    reads.from(rootDir.resolve("tools/lumen/nogms_remove.txt"), fileTree("ota/image") { include("gapps_allow*.txt") })
    passed = layout.buildDirectory.file("add-ons.passed")
}
step("addOnList", "gapps.AddOnSteps", listOf("block") + listOf("download", "url").map { providers.gradleProperty(it).orNull.orEmpty() }, "Print what the list of the add-ons says about -Pdownload, a file on this computer that everybody gets from -Purl.")
/** A stage of a release runs the programs of the one commit that the owner has looked at, on the tables of main: -Ptree is the checkout that has them (docs/CI.md). */
fun ToolTask.onTables() { providers.gradleProperty("tree").orNull?.let { root = file(it) } }
/** A step of ReleaseSteps.kt. It gets the properties of [takes] that somebody gives, and says itself what it cannot do without. */
fun release(name: String, takes: String, what: String, more: ToolTask.() -> Unit = {}) =
    step(name, "publish.ReleaseSteps", listOf(name) + takes.split(' ').mapNotNull { property -> providers.gradleProperty(property).orNull?.let { "$property=$it" } }, what, more)

release("releaseCheck", "tags", "Compare tools/release/wave.tsv with the models, and with -Ptags=<file of tag names> with what is out.")
release("releaseNext", "decision models", "Move every row of tools/release/wave.tsv whose version is out on to the version that comes next, which the next press of the button may take. With -Pdecision=press the rows of -Pmodels, or all, are opened again if a person has held them back. The files of these models allow the same version.")
release("releaseAfter", "", "What belongs into this repository behind a wave: the table of the next releases with the versions that the models allow, and what everybody was told goes from changes/ into CHANGELOG-next.md.")
release("releaseRun", "work images models freeGib handover until", "Take the signed images of -Pimages through the steps of a release in -Pwork, as far as each model of -Pmodels gets. Publishes nothing.")
release("releaseStatus", "work models", "Show how far each model of the release in -Pwork is, and what it waits for.")
release("releaseDelta", "work model from handover", "Add an update that holds only what is new since an older build to the finished package of -Pmodel in -Pwork. That build is the one that the channel offers now, or the one whose published image lies in -Pfrom with its signed sums.")
release("releaseGo", "work model tag commit", "Let one model go after its dry run: -Pwork, -Pmodel, -Ptag and -Pcommit as releaseRun names them.")
release("releasePublish", "work models freeGib handover until", "Publish the models in -Pwork that somebody has let go. Needs GH_TOKEN.")
release("releaseAgain", "work model step", "Forget -Pstep of -Pmodel in -Pwork and what came after it, so that releaseRun does it again.")
release("releaseStable", "model imageVersion work handover really", "Make a release that is out the stable of its model: -Pmodel, -PimageVersion, a new -Pwork for its files and -Phandover for its signature. Only shows what it would do, unless -Preally=<tag> names the release.")
release("liveCatalogue", "models work handover really gone", "Make the lists of Lumen OS Live of what is out now, in -Pwork, and ask for their signature in -Phandover. With -Pmodels the rows of all other models stay as they are. It stops if a projector that is still open would leave the lists, unless -Pgone names it. Only with -Preally=true they go up.")
release("trialUpdate", "model image work handover", "Make the update for one of our own projectors out of the signed image -Pimage of a trial of -Pmodel, as the folder lumen-os of a USB stick in the new -Pwork. Nothing of it goes out.")
release("trialLive", "model image work", "The same trial for Lumen OS Live: system_dsu.img and trial.sh in the new -Pwork. The stock stays, and a restart brings it back. Needs no signature.")
release("wayBack", "model imageVersion from work handover", "The same way back from the trial -PimageVersion of -Pmodel to the release that everybody has: its published image, which GitHub gives or -Pfrom has with its signed sums.")
release("releaseWithdraw", "model imageVersion before first really", "Take a bad beta back: -Pmodel, -PimageVersion and -Pbefore=<the live_before of its kit>, or - for one of Lumen OS Live alone. Only shows what it would do, unless -Preally=<tag> names the release.")
release("wavePage", "models really", "Show the page of the wave with the newest releases of -Pmodels: one pre-release for people, with what is new, every version and no file. Writes it only with -Preally=<its tag>, which it says itself.")
release("releasePrune", "texts but archive addresses", "Show which releases GitHub keeps and which go. -Ptexts are trees whose links keep a release, -Pbut the files there that do not count. Deletes what -Parchive=<INDEX.tsv> proves to be saved. -Paddresses=true only asks whether every address in the live files answers.")
release("signedFiles", "model models imageVersion order handover to waiting approval patience", "Lay the order of signOrder for -Pmodel or -Pmodels, -Porder, into -Phandover, and the signed files of each model that is answered into the new folder -Pto, for image -PsignedFiles. The folder -Pwaiting gets a file for each of the others.")
release("releaseOffers", "models sources to report work", "What a user of each model really gets now from GitHub, the update channels, the lists of Lumen OS Live and the site (-Psources=github,ota,live,site). -Pto=<file> gets it as a table, -Preport=<file> as text. Reads only.")
release("releaseOffersCheck", "models sources to report work wait", "The same, and red if an answer is not what the releases and the files of the models say. -Pwait=<minutes> asks again until it is right.")
// Two steps that the workflows start, see image-plan/ci.
release("releaseKnown", "to", "Write the table of every version that is out or was, as GitHub has it, into -Pto.") { group = "image workflow"; onTables() }
release("releaseReport", "kind word models ends to store storeVersion", "Write the report of a run of the button release into -Pto, and the drafts of its announcements in both languages. Sends nothing.") { group = "image workflow" }
release("releaseStage", "stage releases images handover commit report waits approval patience", "Do one stage of a release for the images that the owner has pressed the button for.") {
    group = "image workflow"
    onTables()
    words.add("programs=$rootDir") // what may run there is written in the commit of the programs, and not in that of the tables
}

// What Lumen Store brings beside the images, by the same button with the kind store (docs/CI.md).
release("storeAsk", "lumenModules", "Check the form of a press for Lumen Store before anything is built, and write it as the form of the private repository.") { group = "image workflow" }
release("storePlan", "lumenModules", "Check the form in LUMEN_IMAGE_FORM once more, and write the plan of a press for Lumen Store with the table of the images that are out.") { group = "image workflow" }
release("storeAfter", "", "What belongs into this repository behind a press for Lumen Store: what its packages say to Lumen Core, and the next version of a Lumen Core that is out.") { group = "image workflow" }
/** The models whose Lumen Core this press brings, as the plan names them. Two jobs make it: `core` says what it is, and `store` gives the same to lumen-modules. */
val cores = providers.gradleProperty("cores").orNull.orEmpty().split(',').filter { it.isNotBlank() && it != "none" }
val sdk = AndroidSdk.place(providers.gradleProperty("androidSdk").orNull, System::getenv, InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home")))
val packages = listOf("packages=${rootDir.resolve("image-plan/build/apps/packages")}") + listOfNotNull(providers.gradleProperty("lumenModules").orNull?.let { "lumenModules=$it" })
step("storeCore", "publish.ReleaseSteps", listOf("storeCore") + packages, "Make the Lumen Core of -Pcores for a press for Lumen Store and write its digests down, in a job that runs nothing of lumen-modules.") {
    group = "image workflow"
    dependsOn(cores.map { ":image-plan:packageProjector-$it" })
}
step("storeBuild", "publish.ReleaseSteps", listOf("storeBuild") + packages + listOf("sdk=$sdk", "gradle=${gradle.gradleHomeDir}"),
    "Make everything that a press for Lumen Store brings, unsigned: the modules out of lumen-modules, the Lumen Core of -Pcores, and the next lists. All of it goes into the store of the images by its digests.") {
    group = "image workflow"
    dependsOn(cores.map { ":image-plan:packageProjector-$it" })
}

step("modelsTable", "catalogue.TableStep", providers.gradleProperty("files").orNull.orEmpty().split(',').filter { it.isNotBlank() },
    "Write the table of the projectors in the READMEs and in docs/install, or in -Pfiles=<files>, as the list of Lumen OS Live and the releases are now.")

step("storeImages", "store.StoreImagesStep", listOf(providers.gradleProperty("to").orNull.orEmpty()),
    "Show from which release on each model can take the Lumen Core of this tree through Lumen Store, out of the release tags. With -Pto=<file> also the table for the catalog, which lumen-modules makes.")

tasks.test {
    // For StoreWalkTest, which a person starts.
    for (name in listOf("LUMEN_STORE_WALK", "LUMEN_STORE_TREE")) inputs.property(name, providers.environmentVariable(name).orElse(""))
    jvmArgumentProviders.add(objects.newInstance<TreeArg>().apply {
        key = "lumen.tree"
        tree = rootDir.path
        reads.from(described, fileTree(rootDir) { include("vendors/*/live.conf", "README.md", "README.ru.md", "apps/sdk/testkeys/**", "vendors/*/trial.sh.in", "vendors/xgimi/platforms/mt9681/image/ota_gate.conf", "image-plan/policy/**", "image-plan/ci/private-words.tsv",
            "image-plan/test/fixtures/**/*.img.gz", "release/ota/image/**", "tools/lumen/nogms_remove.txt", "tools/sign/testcerts/**", "apps/store/*.tsv", "apps/store/src/org/lumen/store/Catalog.java", "apps/core/lumen-module-api/src/org/lumen/moduleapi/*.java", "tools/release/store.toml", "apps/LumenProjector/store/changes.toml", "image-plan/test/fixtures/store/**", "image-plan/published/codes.tsv", "image-plan/*.tsv", "image-plan/apps/*.tsv", "vendors/**/LumenProjector.layers", "vendors/*/hal/*/AndroidManifest.xml", "apps/LumenProjector/AndroidManifest.xml", "apps/core/lumen-module-api/published.tsv", "LICENSE", "LICENSES/**", "NOTICE", "TRADEMARKS.md") })
    })
}
