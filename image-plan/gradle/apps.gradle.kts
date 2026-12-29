// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
import org.lumen.gradle.apps.AndroidPlatform
import org.lumen.gradle.apps.AppCode
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.apps.AppPackage
import org.lumen.gradle.apps.AppResources
import org.lumen.gradle.apps.AppRules
import org.lumen.gradle.apps.AssembleApps
import org.lumen.gradle.apps.GivenLibrary
import org.lumen.gradle.apps.GmsProps
import org.lumen.gradle.apps.NativeLibraries
import org.lumen.gradle.apps.NdkTask
import org.lumen.gradle.apps.PackageRow
import org.lumen.gradle.apps.PackageTable
import org.lumen.gradle.apps.ShowPackages
import org.lumen.models.Models

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The packages of the images, one task for each: `apps` makes all of them, `app -Papp=LumenHome` one. apps/packages.tsv names them. The sources come from
// assembleApps, one directory for each key. Nothing here knows what is in a package: that is said by its sources.
val table = PackageTable(providers.fileContents(layout.projectDirectory.file("apps/packages.tsv")).asText.get(),
    Models(projectDir.resolveSibling("devices").list().orEmpty().toList(), { name -> providers.fileContents(layout.projectDirectory.file("../$name")).asText.orNull }))
val out = layout.buildDirectory.dir("apps")
val packages = out.map { it.dir("packages") }
val imagePackages = packages
val storePackages = out.map { it.dir("store") }

// What is outside of the checkout is looked up while the build is configured, so no task asks this script while it runs.
fun named(property: String): File? = providers.gradleProperty(property).orNull?.takeIf(String::isNotBlank)?.let { projectDir.parentFile.resolve(it) }
fun variable(name: String): File? = providers.environmentVariable(name).orNull?.takeIf(String::isNotBlank)?.let(::File)
/** Where fetchInputs and sdk put what Git cannot hold. */
val kept: File = variable("LUMEN_CACHE") ?: File(System.getProperty("user.home"), ".cache/lumen")
/** The file [name] of inputs.lock, which fetchInputs has checked and stored under its SHA-256. */
fun stored(name: String): File {
    val lock = providers.fileContents(layout.projectDirectory.file("../inputs.lock")).asText.get()
    val row = lock.lines().map { it.split('\t') }.firstOrNull { it.size > 3 && it[1] == name } ?: error("inputs.lock has no file $name")
    return kept.resolve("inputs/${row[3]}")
}
fun sdkPlace(): File = named("androidSdk") ?: variable("ANDROID_HOME") ?: variable("ANDROID_SDK_ROOT") ?: kept.resolve("android-sdk")
val trees: Provider<Directory> = tasks.named<AssembleApps>("assembleApps").flatMap { it.destination }
/** With -Papp only these are assembled. */
val asked: Provider<List<PackageRow>> = providers.gradleProperty("app").map(table::asked)

val androidPlatform = tasks.register<AndroidPlatform>("androidPlatform") {
    description = "Make what the apps are compiled against, out of the Android SDK and framework-headers.jar."
    sdk.set(sdkPlace())
    lock.set(layout.projectDirectory.file("../android-tools.lock"))
    headers.from(named("frameworkHeaders") ?: stored("framework-headers.jar"))
    hiddenApi.set(layout.projectDirectory.file("apps/hidden-api.txt"))
    destination.set(out.map { it.dir("platform") })
    // The same build may only be bringing what this one reads.
    mustRunAfter(rootProject.tasks.named { it in setOf("fetchInputs", "fetchImageInputs", "sdk") })
}
// What the sources of an app have to keep before a package is made of them. The questions about the calls to the vendor interfaces protect the projectors.
fun AppRules.asks(what: String) {
    description = what
    this.checkout.set(layout.projectDirectory.dir(".."))
    // Both outputs of assembleApps lie in it.
    sources.set(layout.buildDirectory.dir("app-sources"))
    dependsOn("assembleApps")
    runtime.from(project.extra["planner"] as FileCollection)
    tables.from(fileTree("..") {
        for (place in listOf("devices", "vendors")) include("$place/**/*.toml", "$place/**/*.tsv", "$place/**/keylayout/*.kl", "$place/*/certs/platform.x509.pem")
        include("image-plan/layer/plans/*.tsv", "apps/core/lumen-report/image/lumen_scrub.sh")
        exclude("**/build/**")
    })
}
val appRules = tasks.register<AppRules>("appRules") {
    group = "verification"
    asks("Ask the assembled sources of all apps for the keys of the remote, what their manifests declare, and every call to a vendor interface that nobody has allowed.")
    keys.set(asked.map { rows -> rows.map { it.key } }.orElse(emptyList()))
    answer.set(out.map { it.file("rules.txt") })
}

// The libraries of others that a recipe or a module.conf may name. Each comes alone, so what one of them needs while it runs has to be named too.
val appLibraries = configurations.create("appLibraries") { isCanBeConsumed = false; isTransitive = false }
the<VersionCatalogsExtension>().named("libs").findBundle("apps").get().get().forEach { dependencies.add(appLibraries.name, it) }

// Any package of a code will do, for each one is held to the sources of its code.
val treeOfCode = table.rows.groupBy { it.code }.mapValues { (code, rows) ->
    trees.zip(asked.map { all -> all.firstOrNull { it.code == code } ?: rows.first() }.orElse(rows.first())) { all, row -> all.dir(row.key) }
}
val resourceTasks = treeOfCode.mapValues { (code, tree) ->
    tasks.register<AppResources>("resources$code") {
        description = "Compile the resources of $code, and make the classes R that its sources name."
        dependsOn(appRules)
        key.set(code)
        this.tree.set(tree)
        sdk.set(androidPlatform.flatMap { it.sdk })
        compiled.set(out.map { it.dir("resources/$code") })
        generated.set(out.map { it.dir("generated/$code") })
    }
}
val codes = treeOfCode.mapValues { (code, tree) ->
    tasks.register<AppCode>("code$code") {
        description = "Compile the classes of $code."
        dependsOn(appRules)
        key.set(code)
        this.tree.set(tree)
        generated.set(resourceTasks.getValue(code).flatMap { it.generated })
        libraries.from(appLibraries)
        platform.set(androidPlatform.flatMap { it.destination })
        sdk.set(androidPlatform.flatMap { it.sdk })
        destination.set(out.map { it.dir("code/$code") })
    }
}
// What is compiled for the processor, each with its NDK of android-sdk.lock. The build cache keeps what comes out, so of several computers only the first one needs the NDK. That one brings it by itself.
fun NdkTask.takes(name: String, property: String) {
    release.set(name)
    named(property)?.let(ndk::set)
    root.set(projectDir.parentFile)
    sdk.set(sdkPlace())
    cache.set(kept)
    named("lumenInputs")?.let(offer::set)
    offline.set(gradle.startParameter.isOffline)
    licence.set(providers.gradleProperty("acceptAndroidSdkLicence"))
    // The same build may only be bringing it.
    mustRunAfter(rootProject.tasks.named { it == "sdk" })
}
// Two files for each processor, which the rows made/gmsprops/ of the layer put into every image.
tasks.register<GmsProps>("gmsProps") {
    description = "Compile the Google sign-in helper of the images with the NDK r27c, and compare it with its recorded SHA-256."
    sources.set(layout.projectDirectory.dir("../lineage/gmsprops/src"))
    digests.set(layout.projectDirectory.file("../devices/_image/gmsprops/gmsprops.sha256"))
    takes("r27c", "imageNdk")
    destination.set(layout.buildDirectory.dir("images/made/gmsprops"))
}
val AIR_PLAY = "LumenAirPlay"
// An app with code for the processor. No image has it. It is compiled out of four projects of others, which the root project unpacks out of inputs.lock (AirPlaySource).
val nativeAirPlay = tasks.register<NativeLibraries>("nativeAirPlay") {
    description = "Compile the receiver of LumenAirPlay for both processors with the NDK r29, out of the sources of others in inputs.lock."
    app.set(AIR_PLAY)
    jni.set(layout.projectDirectory.dir("../apps/airplay/jni"))
    others.from(rootProject.tasks.named { it.startsWith("airPlaySource-") })
    takes("r29", "androidNdk")
    jobs.set(gradle.startParameter.maxWorkerCount)
    destination.set(out.map { it.dir("native/AirPlay") })
}
val SPEECH = "LumenSpeech"
// The other one. Its makers give its library out compiled, and the root project has unpacked it out of inputs.lock (SpeechLibrary).
val givenSpeech = tasks.register<GivenLibrary>("givenSpeech") {
    description = "Take the recogniser of LumenSpeech for both processors, as the project sherpa-onnx has compiled it, out of inputs.lock."
    app.set(SPEECH)
    library.set("sherpa_onnx_jni")
    given.from(rootProject.tasks.named { it == "speechLibrary" })
    destination.set(out.map { it.dir("native/Speech") })
}
val made: Map<PackageRow, TaskProvider<AppPackage>> = table.rows.associateWith { row ->
    tasks.register<AppPackage>("package${row.key}") {
        description = "Make the unsigned package ${row.key} of ${row.app}."
        key.set(row.key)
        app.set(row.app)
        tree.set(trees.map { it.dir(row.key) })
        code.set(codes.getValue(row.code).flatMap { it.destination })
        resources.set(resourceTasks.getValue(row.code).flatMap { it.compiled })
        sdk.set(androidPlatform.flatMap { it.sdk })
        if (row.app == AIR_PLAY) libraries.set(nativeAirPlay.flatMap { it.destination })
        if (row.app == SPEECH) libraries.set(givenSpeech.flatMap { it.destination })
        if (row.app == AppIndex.HOME) named("tmdbKeyFile")?.let(tmdbKey::set)
        apk.set((if (row.inImages) packages else storePackages).map { it.file("${row.key}.apk") })
        facts.set(out.map { it.file("facts/${row.key}.tsv") })
    }
}
// The same question about the calls, to the finished classes.
val dexRules = tasks.register<AppRules>("dexRules") {
    asks("Ask the finished packages for calls to a vendor interface that nobody has allowed.")
    val rows = asked.orElse(table.rows).map { all -> all.filter { it.inImages } }
    keys.set(rows.map { all -> all.map { it.key } })
    packages.from(rows.map { all -> all.map { row -> made.getValue(row).flatMap { it.apk } } })
    packageDirectory.set(imagePackages)
    // The directory has all of them, so none is written while this task reads there, also when only one app is asked for.
    mustRunAfter(table.rows.filter { it.inImages }.map(made::getValue))
    onlyIf("no package of an image is asked for") { !(it as AppRules).packages.isEmpty }
    sdk.set(androidPlatform.flatMap { it.sdk })
    answer.set(out.map { it.file("dex-rules.txt") })
}
fun index(name: String, what: String, place: Provider<Directory>, rows: List<PackageRow>) = tasks.register<AppIndex>(name) {
    group = "lumen"
    description = what
    facts.from(rows.map { row -> made.getValue(row).flatMap { it.facts } })
    keys.set(rows.map { it.key })
    sources.set(tasks.named<AssembleApps>("assembleApps").flatMap { it.reports }.map { it.file("packages.tsv") })
    directory.set(place)
    // Only so that it is there: its bytes are asked by whoever takes a package.
    dependsOn(rows.map(made::getValue))
    if (rows.any { it.inImages }) dependsOn(dexRules)
}
val (ofImages, ofStore) = table.rows.partition { it.inImages }
index("apps", "Make every package of the images, unsigned, in build/apps/packages with the list apps.tsv. An image takes this directory.", packages, ofImages)
index("storeApps", "Make the apps of the Store that no image has, unsigned, in build/apps/store with the list apps.tsv. They are LumenAirPlay and LumenSpeech.", storePackages, ofStore)
tasks.register<ShowPackages>("app") {
    group = "lumen"
    dependsOn(dexRules)
    description = "Make the packages of -Papp=LumenHome, or one of several by its key in apps/packages.tsv, as -Papp=Projector-g0111. A list has commas."
    val rows = asked.orElse(providers.provider { table.asked("") })
    facts.from(rows.map { all -> all.map { row -> made.getValue(row).flatMap { it.facts } } })
    packages.from(rows.map { all -> all.map { row -> made.getValue(row).flatMap { it.apk } } })
}
