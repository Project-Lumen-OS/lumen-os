import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.isolated
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Checks around packaging on neutral trees only: no signing, mount or device. Only paxReaderToolCheck, which is no gate, starts the packer.
// Each suite is a function of its declared inputs and is not repeated for the same ones, see SuiteRun. A gate runs in the build that
// asks for it. -P<case property>=id,id narrows it for diagnosis, not for acceptance.
val checkRuntime = files(layout.buildDirectory.file("classes/plan.jar"), layout.buildDirectory.file("classes/check.jar"),
    requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

// A suite about packaging takes the teaching tables, see the README beside them, and a suite about the models the real ones. So a changed row of a real table
// runs the second kind again and leaves the answers of the first as they are, and a model that somebody is adding turns no suite about packaging red.
/** For a suite that goes through the packages of the apps, see teachingModule in the suites. */
val teachingDirectory: File = file("src/test/fixtures/registry")
val teachingRegistry: File = teachingDirectory.resolve("registry.toml")
val teachingTables: FileTree = fileTree(teachingDirectory) { include("**/*.toml", "**/*.tsv") }
extra["teachingDirectory"] = teachingDirectory
extra["teachingRegistry"] = teachingRegistry
extra["teachingTables"] = teachingTables

/** What a suite may read follows from what it is given. The whole module stands for the real tables. A suite that is given neither these nor the others reads none. */
fun SuiteRun.asks(arguments: List<Any>) {
    if (projectDir in arguments) inputs.files("registry.toml", "app-operations.tsv", "revisions.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    if (teachingRegistry in arguments || teachingDirectory in arguments) inputs.files(teachingTables).withPathSensitivity(PathSensitivity.RELATIVE)
    takes(arguments)
}

/** [name] in the book: it starts [entry]. */
fun packagingCheck(name: String, property: String?, entry: String, about: String, arguments: (File, String) -> List<Any>): TaskProvider<SuiteRun> {
    suites.add(name, PACKAGING, "org.lumen.imageplan.$entry")
    return tasks.register<SuiteRun>(name) {
        group = "verification"
        description = about
        dependsOn("compilePlanTests")
        val selection = property?.let { providers.gradleProperty(it).orElse("all") } ?: providers.provider { "all" }
        classpath = checkRuntime
        mainClass.set("org.lumen.imageplan.$entry")
        maxHeapSize = "256m"
        asks(arguments(scratch.get().asFile, selection.get()))
    }
}

packagingCheck("modelTreeTest", "modelTreeCase", "profile.ModelTreeTestKt",
    "Put a model together out of the files of a small tree, refuse one that is not whole, and read the tables that are made of it. No real model.") { _, case -> listOf(case) }
packagingCheck("prepackTreeTest", "prepackTreeCase", "PrepackTreeAuditSuiteKt",
    "Compare a staged tree with its base inventory, approved delta and policy.") { scratch, case -> listOf(scratch, case) }
packagingCheck("bindTest", "bindCase", "bind.BindTestKt",
    "Tie a base, the documents of its build, its reviewed change and the staged tree of one pair together. Its images are neutral text.") { scratch, case -> listOf(teachingRegistry, scratch, case) }
packagingCheck("linkMetaTest", null, "LinkMetaTestKt",
    "Render metadata of symbolic links only from an audited tree.") { _, _ -> emptyList() }
packagingCheck("appRootTest", "appRootCase", "treebind.AppRootTestKt",
    "Place the apps of one layout under the reviewed root. Reads no image.") { scratch, case -> listOf(teachingRegistry, scratch, case) }
val placedLayouts: File = projectDir.resolveSibling("vendors/xgimi/image/keylayout")
val finishedLayouts: File = projectDir.resolveSibling("vendors/xgimi/image/test/keylayout")
packagingCheck("layerEditsTest", "layerEditsCase", "systemlayer.LayerEditsTestKt",
    "Compute the changed files of a system layer from the files of its base. Neutral texts and packages, and the key layouts of the checkout.") { scratch, case ->
    listOf(scratch, case, placedLayouts, finishedLayouts) }.configure { host.from(fileTree(placedLayouts), fileTree(finishedLayouts)) }
packagingCheck("apkdeltaTest", "apkdeltaCase", "apkdelta.ApkDeltaTestKt",
    "Require every staged app to be the output of its producer.") { scratch, case -> listOf(teachingRegistry, scratch, case) }
packagingCheck("producerBindTest", null, "ProducerBindTestKt",
    "Give every pair its own packages, and refuse a foreign record before any app is opened, a package that is not the one of apps.tsv and a damaged tree. Its packages are neutral files.") { scratch, _ -> listOf(teachingDirectory, scratch, "all") }
packagingCheck("appLabelsTest", "appLabelsCase", "AppLabelsTestKt",
    "Declare the label of every app of a pair or refuse the pair, and compare it with an audited neutral tree. No device policy is read.") { scratch, case -> listOf(teachingRegistry, scratch, case) }
packagingCheck("projectionBindTest", "projectionBindCase", "projectionbind.ProjectionBindTestKt",
    "Tie the actual packages of one pair to its staged apps. They are neutral files.") { scratch, case -> listOf(teachingDirectory, scratch, case) }
packagingCheck("stagingModeTest", null, "StagingModeTestKt",
    "Host modes of the projection staging from the first byte, under the inherited umask.") { scratch, _ -> listOf(teachingDirectory, scratch, "all") }
packagingCheck("deviceproofTest", "deviceproofCase", "deviceproof.DeviceProofTestKt",
    "Tell a candidate for the owner's devices from an output of an earlier step. Reads no image.") { scratch, case -> listOf(teachingRegistry, scratch, case) }
packagingCheck("dirBindTest", "dirBindCase", "dirbind49.DirBindTestKt",
    "Decide the attributes of new app directories or stop, and confirm every one of the audited tree against its base. Reads no image.") { scratch, case -> listOf(teachingRegistry, scratch, case) }

// The adapter module and its own checks, still without a native packer.
val adapterRuntime = files(extra["packagingChecks"], extra["packagingClasses"], extra["packagingLibraries"])
/** The same for the adapter. With [apart] it is no gate, for that reason. */
fun adapterCheck(name: String, property: String, entry: String, about: String, apart: Pair<String, String>? = null, arguments: SuiteRun.(File, String) -> List<Any>): TaskProvider<SuiteRun> {
    if (apart == null) suites.add(name, ADAPTER, entry) else suites.apart(name, apart.second, apart.first, entry)
    return tasks.register<SuiteRun>(name) {
        group = "verification"
        description = about
        dependsOn("compilePackagingChecks")
        val selection = providers.gradleProperty(property).orElse("all")
        classpath = adapterRuntime
        mainClass.set(entry)
        maxHeapSize = "256m"
        asks(arguments(scratch.get().asFile, selection.get()))
    }
}

adapterCheck("paxStreamTest", "paxStreamCase", "paxstream.PaxStreamTestKt",
    "Check the PAX archive, its reader and its receipt byte by byte.") { scratch, case -> listOf(scratch, case) }
adapterCheck("paxExportTest", "paxExportCase", "org.lumen.imageplan.paxexport.PaxExportChecksKt",
    "Check the five delivered files. -PpaxExportSmall names an empty 64 KiB file system for the full-disk group.") { scratch, case ->
    val small = isolated("paxExportSmall", without = "its group full, which needs a disk without room")
    asksHost.set(small.isPresent) // that file system is no declared file
    listOf(teachingRegistry, scratch, small.getOrElse("-"), case)
}
adapterCheck("linkReadTest", "linkReadCase", "org.lumen.tracks.linkread.LinkReadChecksKt",
    "Decode link targets, read them from neutral images and match them with an inventory, in memory.") { _, case -> listOf(case) }
adapterCheck("paxReaderFileTest", "paxReaderFileCase", "org.lumen.tracks.paxreader.PaxReaderFileTestKt",
    "Read neutral images from arrays and from sparse files with one parser.") { scratch, case -> listOf(scratch, case) }
// Images of the pinned mkfs.erofs in src/packagingTest/fixtures/erofs-lz4, all of synthetic trees.
val packedFixtures = file("src/packagingTest/fixtures/erofs-lz4")
adapterCheck("paxReaderPackedTest", "paxReaderPackedCase", "org.lumen.tracks.paxreader.PaxReaderPackedTestKt",
    "Read LZ4 images under the profile that allows them, and refuse all damage to them by its cause.") { scratch, case -> listOf(packedFixtures, scratch, case) }
    .configure { inputs.dir(packedFixtures).withPathSensitivity(PathSensitivity.RELATIVE) }
// Its cases are golden, extract and scale.
adapterCheck("paxReaderToolCheck", "paxReaderToolCase", "org.lumen.tracks.paxreader.PaxReaderToolCheckKt",
    "Make the golden images again and compare the reader with fsck.erofs on synthetic trees. Needs the pinned tools.",
    apart = "paxReaderPackedTest" to "It starts the pinned mkfs.erofs and fsck.erofs of this host.") { scratch, case -> listOf(packedFixtures, scratch, case) }
    .configure {
        inputs.dir(packedFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
        asksHost.set(true) // the programs
    }
adapterCheck("packreadTest", "packreadCase", "org.lumen.imageplan.packread.PackReadTestKt",
    "Hand the audited tree over as the reference and compare a complete reading with it. Neutral values and images.") { scratch, case ->
    listOf(teachingRegistry, scratch, case)
}
// The producers of these are the neutral ones of check.jar.
for ((name, entry, about) in listOf(
    // Agreement never lifts the ORIGIN refusal.
    Triple("deviceOrigin", "deviceorigin.DeviceOrigin", "Compare what was known before packing with its result. Neutral images, no candidate."),
    // From lists written by hand, for both places of the system directory.
    Triple("rootArchive", "rootarchive.RootArchive", "Require the exact paths and directory level inside the archive. Neutral producers, no APK."),
    // The same route from published producers to the compared archive for every pair, in one JVM.
    Triple("packRoute", "packchain.PackRoute", "Admit a tree only through every check before the archive. Neutral producers, no APK."),
)) adapterCheck("${name}Test", "${name}Case", "org.lumen.imageplan.${entry}TestKt", about) { scratch, case -> listOf(teachingDirectory, scratch, case) }.configure {
    classpath += files(layout.buildDirectory.file("classes/check.jar"))
    maxHeapSize = "384m"
}
// Base, layer and packages of the stage in images.gradle.kts. Its packages are the neutral ones of check.jar too.
adapterCheck("packInputsTest", "packInputsCase", "org.lumen.imageplan.packinputs.PackInputsTestKt",
    "Refuse incomplete records, a foreign tree and changed packages before a delivery exists. Neutral files, no APK or base.") { scratch, case ->
    listOf(teachingDirectory, file("restored-bases.tsv"), packedFixtures, scratch, case)
}.configure {
    classpath += files(layout.buildDirectory.file("classes/check.jar"))
    inputs.files("restored-bases.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(packedFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
}
// The same desk with real signatures of keys that live as long as the suite.
adapterCheck("signTest", "signCase", "org.lumen.imageplan.packsign.SignTestKt",
    "Order the signatures of a neutral tree, sign it with throwaway keys and refuse everything else that could come back. No package, module or key of an image.") { scratch, case ->
    listOf(teachingDirectory, file("restored-bases.tsv"), file("src/packagingTest/ext4"), scratch, case)
}.configure {
    classpath += files(layout.buildDirectory.file("classes/check.jar"))
    maxHeapSize = "512m"
    inputs.files("restored-bases.tsv").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src/packagingTest/ext4").withPathSensitivity(PathSensitivity.RELATIVE)
}
// A neutral recipe with neutral inputs. The tables in layer/ are asked by matrixCheck.
adapterCheck("layerPlanTest", "layerPlanCase", "org.lumen.imageplan.systemlayer.LayerPlanTestKt",
    "Hold neutral tables of a system layer to their form, to their reviewed plan and to the questions of their recipe, and refuse a change that does not fit its base.") { scratch, case ->
    listOf(teachingRegistry, scratch, case)
}
// The small file systems of ext4ReadTest, each one in a zip.
adapterCheck("layerPayloadTest", "layerPayloadCase", "org.lumen.imageplan.systemlayer.LayerPayloadTestKt",
    "Take a file out of a neutral module and refuse a damaged one.") { scratch, case -> listOf(file("src/packagingTest/ext4"), scratch, case) }
    .configure { inputs.dir("src/packagingTest/ext4").withPathSensitivity(PathSensitivity.RELATIVE) }
// Its modules are the same small file systems.
adapterCheck("layerEditsHbTest", "layerEditsHbCase", "org.lumen.imageplan.systemlayer.LayerEditsHbTestKt",
    "Compute what the layer of the HB family changes or asks beyond the others, by the words of its rows. Neutral files only.") { scratch, case -> listOf(file("src/packagingTest/ext4"), scratch, case) }
    .configure { inputs.dir("src/packagingTest/ext4").withPathSensitivity(PathSensitivity.RELATIVE) }
adapterCheck("layerEditsArmTest", "layerEditsArmCase", "org.lumen.imageplan.systemlayer.LayerEditsArmTestKt",
    "Compute what the 32-bit layers change or ask beyond the others, by the words of their rows. Neutral files only.") { scratch, case -> listOf(scratch, case) }
adapterCheck("layerPlay6Test", "layerPlay6Case", "org.lumen.imageplan.systemlayer.LayerPlay6TestKt",
    "Hold the edits that only the Play 6 recipe has. Neutral texts.") { scratch, case -> listOf(scratch, case) }
// A small delivery for trying paxStreamArchive by hand: A, Changed, Vendor, Stale or Linked.
suites.apart("paxStreamFixture", "It writes a sample and compares nothing.", "paxStreamTest", "paxstream.PaxStreamFixtureKt")
tasks.register<JavaExec>("paxStreamFixture") {
    group = "verification"
    description = "Write a neutral delivery to build/pax-fixture/<paxStreamFixture>. Refuses an existing one."
    dependsOn("compilePackagingChecks")
    val variant = providers.gradleProperty("paxStreamFixture")
    outputs.upToDateWhen { false }
    classpath = adapterRuntime
    mainClass.set("paxstream.PaxStreamFixtureKt")
    maxHeapSize = "256m"
    doFirst {
        val parent = layout.buildDirectory.dir("pax-fixture").get().asFile
        parent.mkdirs()
        args(variant.get(), parent.resolve(variant.get()))
    }
}
