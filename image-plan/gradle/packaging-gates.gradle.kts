import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The checks of packaging-tasks. That build compiles them and the type SuiteRun too, so it cannot run them as one.
val contractLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
// Without the Gradle API on purpose: the contracts of an image also have to load in the JVM of a separate reader.
val contractClasses = files(listOf("packaging-task-checks", "packaging-tasks").map { "packaging-tasks/build/classes/$it.jar" }, contractLib.resolve("kotlin-stdlib-2.4.10.jar"))

/** -P<name without Test>Case=id,id narrows it for diagnosis. */
fun contractCheck(name: String, entry: String, about: String, classes: FileCollection = contractClasses, arguments: SuiteRun.() -> List<Any>) {
    suites.add(name, ADAPTER, entry)
    tasks.register<SuiteRun>(name) {
        group = "verification"
        description = about
        dependsOn(gradle.includedBuild("packaging-tasks").task(":compilePackagingTaskChecks"))
        classpath = classes
        mainClass.set(entry)
        maxHeapSize = "256m"
        takes(arguments() + providers.gradleProperty("${name.removeSuffix("Test")}Case").getOrElse("all").split(','))
    }
}
contractCheck("suiteBookTest", "org.lumen.gradle.suite.SuiteBookTestKt",
    "Name every check that has no place, every isolated input without a reader and what checkAll leaves out. Values and small files only.") { listOf(scratch) }
contractCheck("paxProfileTest", "org.lumen.gradle.erofs.paxprofile.PaxProfileTestKt",
    "Conclude for every attribute of a PAX input whether its profile is proven to keep it. Values only.") { emptyList() }
// Its refusals are those of Gradle.
contractCheck("appPackageTest", "org.lumen.gradle.apps.AppPackageTestKt",
    "Refuse a package with a foreign, a missing or another file, a signature or a manifest that Android would not take, and sources that would not get into it. Small neutral files only.",
    contractClasses + fileTree(contractLib) { include("gradle-*.jar", "slf4j-api-*.jar") }) { listOf(scratch) }
contractCheck("imageTablesTest", "org.lumen.gradle.erofs.localimage.ImageTablesTestKt",
    "Change a line of each table of the images and see which images are made anew. Copies of the real tables, no image.") {
    inputs.files("registry.toml", "app-operations.tsv", "reviews.tsv", listOf("published", "layer", "policy", "bases").map { fileTree(it) }).withPropertyName("tables").withPathSensitivity(PathSensitivity.RELATIVE)
    listOf(projectDir, scratch)
}
