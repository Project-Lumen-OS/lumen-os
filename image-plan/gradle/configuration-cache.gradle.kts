import org.lumen.gradle.apps.AndroidPlatform
import org.lumen.gradle.apps.AppCode
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.apps.AppPackage
import org.lumen.gradle.apps.AppResources
import org.lumen.gradle.apps.AppRules
import org.lumen.gradle.apps.AssembleApps
import org.lumen.gradle.apps.GmsProps
import org.lumen.gradle.apps.NativeLibraries
import org.lumen.gradle.apps.ShowPackages
import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteRun

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The root build has the configuration cache on. Suites, compilers, the packages of the apps and the tasks here work with it. Every other one asks its script, the project or another task
// while it runs. It says so, and then Gradle keeps no configuration of that build and goes on. Without the word the build would fail. See CACHE.md.
val works = setOf("planRegistry", "modelTables", "modelFiles", "modelRules", "modelGaps", "isolation", "featureMatrix", "firmwareRows", "ciContracts", "suiteBook", "isolatedReaders", "validateRegistryInputs", "check", "build", "assemble", "clean", "help", "tasks",
    // What stands before the images, and the questions about all of them without one. The steps of an image itself ask other tasks.
    "imagePackages", "imageOrder", "imageCodeJobs", "imageCode", "imagesReport", "imageRefused", "matrixStage", "reviewDraft", "signOrder")
fun Task.packages() = this is AssembleApps || this is AndroidPlatform || this is AppResources || this is AppCode || this is AppPackage || this is AppIndex || this is AppRules || this is GmsProps || this is NativeLibraries || this is ShowPackages
tasks.configureEach { if (this !is SuiteRun && this !is KotlinJar && !packages() && name !in works) notCompatibleWithConfigurationCache("asks its script, the project or another task while it runs") }
