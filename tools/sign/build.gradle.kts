// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/sign: the program of the computer that has the keys (README.md), one jar for a computer with a JDK 21 and nothing else of a build.
//   ./gradlew :signer:check    its tests, with keys that they make. They need zipalign, apksigner and aapt2 of the Android SDK
//   ./gradlew signerArchive -PbaseTools=<out/host/linux-x86 of a base build> -PmoduleKeys=<public AOSP keys of the modules>    what is installed there: build/gradle/signer/signer.tar.gz
import java.util.concurrent.Callable
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.lumen.gradle.ToolTask
import org.lumen.gradle.inputs.AndroidSdk
import org.lumen.gradle.inputs.InputStore

plugins {
    id("lumen.kotlin")
}

// The formats of packages, modules and orders are those of image-plan, so both sides read a file in the same way.
val formats = files(listOf("plan", "packaging-adapter").map { rootDir.resolve("image-plan/build/classes/$it.jar") })
// The tests borrow its small packages, modules and file systems.
val lab = files(listOf("check", "packaging-checks").map { rootDir.resolve("image-plan/build/classes/$it.jar") })
/** The tasks themselves and not their names: whoever asks a finished plan of tasks what a task needs can look up no name any more (ci/local.gradle.kts of image-plan). */
fun made(vararg names: String) = Callable { names.map { project(":image-plan").tasks.getByName(it) } }
dependencies {
    implementation(files(formats).builtBy(made("compilePackagingAdapter")))
    testImplementation(files(lab).builtBy(made("compilePackagingChecks")))
}
// Here without the names of the tasks that make them: the compiler asks while the build runs, and without a configuration cache, as in the workflows, Gradle would wait there for itself.
tasks.withType<KotlinCompile>().configureEach { friendPaths.from(formats) }
tasks.compileTestKotlin { friendPaths.from(lab) }

// What the program knows about the models.
tasks.processResources { from("keys.tsv", rootDir.resolve("image-plan/layer/signing.tsv"), rootDir.resolve("image-plan/registry.toml")) }

tasks.jar {
    archiveFileName = "signer.jar"
    manifest { attributes("Main-Class" to "org.lumen.sign.SignerKt") }
    from(configurations.runtimeClasspath.map { all -> all.map(::zipTree) }) { exclude("META-INF/**", "**/*.kotlin_builtins") }
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

val sdk = AndroidSdk.place(providers.gradleProperty("androidSdk").orNull, System::getenv, InputStore.cache(System.getenv("LUMEN_CACHE"), System.getProperty("user.home")))
tasks.test {
    environment("ANDROID_HOME", sdk.path)
    inputs.files("testcerts", rootDir.resolve("apps/sdk/testkeys"), rootDir.resolve("image-plan/src/packagingTest/ext4")).withPathSensitivity(PathSensitivity.RELATIVE)
    // For RealModuleTest, which a person starts.
    for (name in listOf("LUMEN_APEX_TOOLS", "LUMEN_MODULE")) inputs.property(name, providers.environmentVariable(name).orElse(""))
}

val parts = layout.buildDirectory.dir("parts")
val pack = tasks.register<ToolTask>("signerParts") {
    root = rootDir
    program.from(sourceSets.main.get().runtimeClasspath)
    step = "org.lumen.sign.SignerParts"
    words = listOf("baseTools", "moduleKeys").map { providers.gradleProperty(it).orNull?.let { place -> file(place).path }.orEmpty() } + parts.get().asFile.path
}
tasks.register<Tar>("signerArchive") {
    group = "release"
    description = "Pack the program of the computer that has the keys, with -PbaseTools and -PmoduleKeys, as a person installs it there."
    dependsOn(pack)
    into("lumen-signer")
    from(tasks.jar)
    from("watch") { into("watch"); filePermissions { unix("644") } }
    from(parts) { filePermissions { unix("644") }; filesMatching("apex-tools/bin/*") { permissions { unix("755") } } }
    dirPermissions { unix("755") }
    compression = Compression.GZIP
    archiveFileName = "signer.tar.gz"
    destinationDirectory = layout.buildDirectory
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
