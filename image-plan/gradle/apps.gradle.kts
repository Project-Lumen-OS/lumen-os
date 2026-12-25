// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
import org.lumen.gradle.apps.AndroidPlatform
import org.lumen.gradle.apps.AppCode
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.apps.AppPackage
import org.lumen.gradle.apps.AppRules
import org.lumen.gradle.apps.AssembleApps
import org.lumen.gradle.apps.BaseFixes
import org.lumen.gradle.apps.GmsProps
import org.lumen.gradle.apps.NativeLibraries
import org.lumen.gradle.apps.PackageRow
import org.lumen.gradle.apps.PackageTable
import org.lumen.gradle.apps.ShowPackages
import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.isolated
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The packages of the images, one task for each: `apps` makes all of them, `app -Papp=LumenHome` one. apps/packages.tsv names them. The sources come from
// assembleApps, one directory for each key. Nothing here knows what is in a package: that is said by its sources.
val table = PackageTable(providers.fileContents(layout.projectDirectory.file("apps/packages.tsv")).asText.get(), providers.fileContents(layout.projectDirectory.file("registry.toml")).asText.get())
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
/** The Android SDK for this task, which counts as a reader of that input from now on. */
fun Task.sdkPlace(): File = isolated("androidSdk").orNull?.takeIf(String::isNotBlank)?.let { projectDir.parentFile.resolve(it) } ?: variable("ANDROID_HOME") ?: variable("ANDROID_SDK_ROOT") ?: kept.resolve("android-sdk")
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
    dependsOn("compileImagePlan")
    runtime.from(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))
    tables.from(fileTree("..") {
        for (place in listOf("devices", "vendors")) include("$place/**/*.toml", "$place/**/*.tsv", "$place/**/keylayout/*.kl", "$place/*/certs/platform.x509.pem")
        include("image-plan/layer/plans/*.tsv", "apps/core/lumen-report/image/lumen_report.sh", "apps/core/lumen-signal/image/lumen_hdmirx.sh")
        exclude("**/build/**")
    })
}
val appRules = tasks.register<AppRules>("appRules") {
    group = "verification"
    asks("Ask the assembled sources of all apps for the keys of the remote, what their manifests declare, and every call to a vendor interface that nobody has allowed.")
    keys.set(asked.map { rows -> rows.map { it.key } }.orElse(emptyList()))
    answer.set(out.map { it.file("rules.txt") })
}
suites.add("appRulesTest", PACKAGING, "org.lumen.imageplan.apprules.AppRulesTestKt")
tasks.register<SuiteRun>("appRulesTest") {
    group = "verification"
    description = "Plant one fault after another into the sources of made-up apps and their tables, and require that the rules name it (-PappRulesCase=id,id)."
    dependsOn("compilePlanTests")
    val selection = providers.gradleProperty("appRulesCase").orElse("all")
    classpath = files(layout.buildDirectory.file("classes/plan.jar"), layout.buildDirectory.file("classes/check.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))
    mainClass.set("org.lumen.imageplan.apprules.AppRulesTestKt")
    maxHeapSize = "128m"
    takes(listOf(scratch.get().asFile, selection.get()))
}
val codes = table.rows.groupBy { it.code }.mapValues { (code, rows) ->
    tasks.register<AppCode>("code$code") {
        description = "Compile the classes and the resources of $code."
        dependsOn(appRules)
        // Any of them will do, for each package is held to the sources of its code.
        val first = asked.map { all -> all.firstOrNull { it.code == code } ?: rows.first() }.orElse(rows.first())
        key.set(code)
        tree.set(trees.zip(first) { all, row -> all.dir(row.key) })
        platform.set(androidPlatform.flatMap { it.destination })
        sdk.set(androidPlatform.flatMap { it.sdk })
        destination.set(out.map { it.dir("code/$code") })
    }
}
/** The version of the NDK [name] in android-sdk.lock. */
fun ndkOf(name: String): String = providers.fileContents(layout.projectDirectory.file("../android-sdk.lock")).asText.get().lines().single { it.startsWith("android-ndk-$name-") }.split('\t')[1]
// Two files for each processor, which the rows made/gmsprops/ of the layer put into every image. The build cache keeps them, so of several computers only the first one needs the NDK.
tasks.register<GmsProps>("gmsProps") {
    description = "Compile the Google sign-in helper of the images with the NDK r27c, and compare it with its recorded SHA-256."
    sources.set(layout.projectDirectory.dir("../lineage/gmsprops/src"))
    digests.set(layout.projectDirectory.file("../devices/_image/gmsprops/gmsprops.sha256"))
    val version = ndkOf("r27c")
    revision.set(version)
    ndk.set(named("imageNdk") ?: sdkPlace().resolve("ndk/$version"))
    destination.set(layout.buildDirectory.dir("images/made/gmsprops"))
    mustRunAfter(rootProject.tasks.named { it == "sdk" })
}
// The classes of three packages of the base with the fixes of tools/base_patch, for the rows made/base-fixes/ of the layer. basePackages in images.gradle.kts reads the packages out of a base.
tasks.register<BaseFixes>("baseFixes") {
    group = "lumen"
    description = "Make the classes of the base packages of layer/base-fixes.tsv with the fixes of tools/base_patch, in build/images/made/base-fixes, and hold them to their recorded SHA-256. It needs a base and no key."
    dependsOn("basePackages")
    val tools = layout.projectDirectory.dir("../tools/base_patch")
    packages.set(layout.buildDirectory.dir("images/base-packages"))
    programs.from(fileTree(tools) { include("base_patch.py", "axml.py", "DexSwap.java", "patches.tsv", "tools.tsv", "*/**"); exclude("test/**", "**/__pycache__/**") })
    program.set(tools.file("base_patch.py"))
    headers.set(named("frameworkHeaders") ?: stored("framework-headers.jar"))
    for (name in listOf("smali-dexlib2-3.0.10.jar", "guava-31.1-android.jar")) stored(name).let { libraries.from(it); names.put(name, it.path) }
    sdk.set(sdkPlace())
    lock.set(layout.projectDirectory.file("../android-tools.lock"))
    destination.set(layout.buildDirectory.dir("images/made/base-fixes"))
    mustRunAfter(rootProject.tasks.named { it in setOf("fetchInputs", "sdk") })
}
val AIR_PLAY = "LumenAirPlay"
// The one app with code for the processor. It needs the NDK and four repositories of others. No image has it, so everything else is built without them.
val nativeAirPlay = tasks.register<NativeLibraries>("nativeAirPlay") {
    description = "Compile the receiver of LumenAirPlay with the NDK, out of the submodules in apps/third_party."
    app.set(AIR_PLAY)
    jni.set(layout.projectDirectory.dir("../apps/airplay/jni"))
    submodules.set(layout.projectDirectory.dir("../apps/third_party"))
    parts.set(listOf("UxPlay/lib", "alac/codec", "boringssl/crypto", "boringssl/gen", "boringssl/include", "boringssl/third_party/fiat", "libplist/include", "libplist/libcnary", "libplist/src"))
    val version = ndkOf("r29")
    revision.set(version)
    // The variables come last: they often name an older one, and ./gradlew sdk could not help then. doctor has the same rule.
    val own = sdkPlace().resolve("ndk/$version")
    ndk.set(named("androidNdk") ?: own.takeIf { it.isDirectory } ?: variable("ANDROID_NDK_HOME") ?: variable("ANDROID_NDK_ROOT") ?: own)
    jobs.set(gradle.startParameter.maxWorkerCount)
    destination.set(out.map { it.dir("native/AirPlay") })
}
val made: Map<PackageRow, TaskProvider<AppPackage>> = table.rows.associateWith { row ->
    tasks.register<AppPackage>("package${row.key}") {
        description = "Make the unsigned package ${row.key} of ${row.app}."
        key.set(row.key)
        app.set(row.app)
        tree.set(trees.map { it.dir(row.key) })
        code.set(codes.getValue(row.code).flatMap { it.destination })
        sdk.set(androidPlatform.flatMap { it.sdk })
        if (row.app == AIR_PLAY) libraries.set(nativeAirPlay.flatMap { it.destination })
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
index("storeApps", "Make the apps of the Store that no image has, unsigned, in build/apps/store with the list apps.tsv. That is LumenAirPlay, which needs the NDK and the submodules.", storePackages, ofStore)
tasks.register<ShowPackages>("app") {
    group = "lumen"
    dependsOn(dexRules)
    description = "Make the packages of -Papp=LumenHome, or one of several by its key in apps/packages.tsv, as -Papp=Projector-g0111. A list has commas."
    val rows = asked.orElse(providers.provider { table.asked("") })
    facts.from(rows.map { all -> all.map { row -> made.getValue(row).flatMap { it.facts } } })
    packages.from(rows.map { all -> all.map { row -> made.getValue(row).flatMap { it.apk } } })
}

// A package out of any directory with sources, for a test that has an app of its own (tools/apps/test_package.sh). It lies nowhere where an image looks for one.
val testSources = named("tree")
if (testSources != null) {
    val own = out.map { it.dir("test") }
    val code = tasks.register<AppCode>("codeTree") {
        key.set("tree")
        tree.set(testSources)
        platform.set(androidPlatform.flatMap { it.destination })
        sdk.set(androidPlatform.flatMap { it.sdk })
        destination.set(own.map { it.dir("code") })
    }
    tasks.register<AppPackage>("packageTree") {
        description = "Make an unsigned package of the directory -Ptree=<directory>, as -Pout=<file>."
        key.set("tree")
        app.set("tree")
        tree.set(testSources)
        this.code.set(code.flatMap { it.destination })
        sdk.set(androidPlatform.flatMap { it.sdk })
        apk.set(requireNotNull(named("out")) { "packageTree needs -Pout=<file>" })
        facts.set(own.map { it.file("facts.tsv") })
    }
}
