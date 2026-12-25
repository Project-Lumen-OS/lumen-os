import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Each contract is checked in the build that compiles it.
suites.add("suiteBookTest", ADAPTER, "org.lumen.gradle.suite.SuiteBookTestKt")
tasks.register("suiteBookTest") {
    group = "verification"
    description = "Name every check that has no place, every isolated input without a reader and what checkAll leaves out. Values and small files only."
    dependsOn(gradle.includedBuild("packaging-tasks").task(":suiteBookTest"))
}
suites.add("appPackageTest", ADAPTER, "org.lumen.gradle.apps.AppPackageTestKt")
tasks.register("appPackageTest") {
    group = "verification"
    description = "Refuse a package with a foreign, a missing or another file, a signature or a manifest that Android would not take, and sources that would not get into it. Small neutral files only."
    dependsOn(gradle.includedBuild("packaging-tasks").task(":appPackageTest"))
}
suites.add("paxProfileTest", ADAPTER, "org.lumen.gradle.erofs.paxprofile.PaxProfileTestKt")
tasks.register("paxProfileTest") {
    group = "verification"
    description = "Conclude for every attribute of a PAX input whether its profile is proven to keep it. Values only."
    dependsOn(gradle.includedBuild("packaging-tasks").task(":paxProfileTest"))
}
suites.add("imageTablesTest", ADAPTER, "org.lumen.gradle.erofs.localimage.ImageTablesTestKt")
tasks.register("imageTablesTest") {
    group = "verification"
    description = "Change a line of each table of the images and see which images are made anew. Copies of the real tables, no image."
    dependsOn(gradle.includedBuild("packaging-tasks").task(":imageTablesTest"))
}
