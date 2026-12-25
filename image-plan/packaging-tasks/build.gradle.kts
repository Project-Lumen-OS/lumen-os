import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.JarFile

// Task types for the last steps around one EROFS image: parameters, path separation, metadata and receipts. And the one of a suite.
// Compiled with the pinned distribution, like the planner. Applying them registers nothing by itself.
plugins { base }
group = "org.lumen.gradle"
version = "1"
require(gradle.gradleVersion == "9.8.0" && JavaVersion.current() == JavaVersion.VERSION_21) { "BLOCKED: require Gradle 9.8.0 and JDK 21" }

val lib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val compiler = listOf("kotlin-compiler-embeddable-2.4.10", "kotlin-stdlib-2.4.10", "kotlin-reflect-2.4.10",
    "kotlin-script-runtime-2.4.10", "kotlinx-coroutines-core-jvm-1.10.2", "annotations-24.0.1").map { lib.resolve("$it.jar") }
// The API is spread over many JARs of the distribution, and a missing supertype is a compile error. Take all of them.
val api = files(compiler[1], compiler[5], lib.resolve("slf4j-api-2.0.17.jar")) + fileTree(lib) { include("gradle-*-9.8.0.jar") } +
    files(lib.resolve("javax.inject-1.jar"), listOf("language-java", "workers", "daemon-server-worker").map { lib.resolve("plugins/gradle-$it-9.8.0.jar") }) // for suite/
// Shared with the planner: the rows of the answers about an image and the
// disk that one needs, which ci has from there too, the reader of layer/models.tsv with the words and the rules about an image, and the one of registry.toml. They need nothing beside the Kotlin library and the JDK.
val sources = fileTree("src/main/kotlin") { include("**/*.kt") } + files("../src/main/kotlin/org/lumen/tracks/imageanswers/ImageAnswers.kt",
    "../src/main/kotlin/org/lumen/tracks/imageanswers/ImageNeed.kt") +
    listOf("systemlayer/LayerIssue", "systemlayer/LayerModels", "systemlayer/LayerTerm", "Toml", "PyText").map { "../src/main/kotlin/org/lumen/imageplan/$it.kt" }.let { files(it) }
val archive = layout.buildDirectory.file("classes/packaging-tasks.jar")

fun fileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS), digest).use {
        it.transferTo(OutputStream.nullOutputStream())
    }
    return HexFormat.of().formatHex(digest.digest())
}

// Raw bytes of everything the compiler reads, checked on every invocation and before any reuse, as for plan.jar and ci.jar.
// Gradle trusts size and mtime: a source edited to the same length, with its mtime put back, left the old JAR up to date.
fun rawInputs(): String {
    val src = sources.files.sortedBy { it.path }
    val jars = (compiler + api.files).distinct().sortedBy { it.name } + File(System.getProperty("java.home"), "lib/modules").canonicalFile
    require(src.isNotEmpty() && (src + jars).all { it.canonicalFile == it && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) {
        "BLOCKED: missing or linked packaging task input"
    }
    // No absolute paths: the same inputs have the same key in any directory.
    val rows = src.map { "${fileSha256(it)}  ${it.relativeTo(projectDir).invariantSeparatorsPath}" } +
        jars.map { "${fileSha256(it)}  ${it.name}" }
    return rows.joinToString("\n", "${Runtime.version()}\n")
}
// Read once per build, when Gradle computes the key. The compilation is then held to exactly that value.
val rawKey = objects.property<String>().value(providers.provider { rawInputs() })
rawKey.finalizeValueOnRead()

val compile = tasks.register<JavaExec>("compilePackagingTasks") {
    group = "build"
    description = "Compile the typed packaging tasks against the pinned Gradle API."
    inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(api).withNormalizer(ClasspathNormalizer::class.java)
    inputs.property("rawInputs", rawKey)
    outputs.file(archive)
    classpath = files(compiler)
    mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
    // JAR entries carry the time zone of the compiler process: one zone everywhere, as for plan.jar.
    jvmArgs("-Duser.timezone=UTC")
    maxHeapSize = "512m"
    doFirst {
        val ordered = sources.files.sortedBy { it.path }
        val out = archive.get().asFile
        require(ordered.isNotEmpty() && (ordered + compiler + api.files).all { it.canonicalFile == it && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) {
            "BLOCKED: missing or linked packaging task source"
        }
        require(out.canonicalFile == out && !Files.isSymbolicLink(out.toPath())) { "BLOCKED: packaging task output" }
        args("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Werror", "-module-name", "packaging-tasks",
            "-classpath", api.asPath, "-d", out.absolutePath)
        args(ordered.map { it.absolutePath })
    }
    doLast {
        require(rawInputs() == rawKey.get()) { "BLOCKED: packaging task input changed during compilation" }
        JarFile(archive.get().asFile).use { jar ->
            for (name in listOf("packwire/PackWirePrepare", "paxreceipt/PaxReceiptVerify", "paxhandover/PaxHandoverInputs", "identityread/ErofsIdentitySeen", "paxprofile/PaxErofsProfile", "paxpack/PaxErofsPack", "paxext4/PaxExt4Pack", "localimage/LocalImage", "localimage/ImageTables"))
                require(jar.getEntry("org/lumen/gradle/erofs/$name.class") != null) { "BLOCKED: $name absent" }
        }
    }
}

val packagingTasksElements = configurations.create("packagingTasksElements") {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}
artifacts.add(packagingTasksElements.name, compile.map { archive.get().asFile }) { builtBy(compile) }


// Value checks of the packaging contracts. Not on the classpath of any packaging task.
val checkSources = fileTree("src/test/kotlin") { include("**/*.kt") }
val checkArchive = layout.buildDirectory.file("classes/packaging-task-checks.jar")
val compileChecks = tasks.register<JavaExec>("compilePackagingTaskChecks") {
    group = "verification"
    description = "Compile the checks of the packaging contracts."
    val cp = files(compile.map { archive.get().asFile }, api)
    inputs.files(checkSources).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(cp).withNormalizer(ClasspathNormalizer::class.java)
    // Everything the compiler reads, checked on every invocation and before any reuse. No absolute paths in the key.
    fun rawCheckInputs(): String {
        val jdk = javaLauncher.get().metadata
        val src = checkSources.files.sortedBy { it.path }
        val jars = compiler + cp.files + jdk.installationPath.file("lib/modules").asFile.canonicalFile
        require(src.isNotEmpty() && (src + jars).all { it.canonicalFile == it && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) {
            "BLOCKED: missing or linked packaging check input"
        }
        val rows = src.map { "${fileSha256(it)}  ${it.relativeTo(projectDir).invariantSeparatorsPath}" } +
            jars.map { "${fileSha256(it)}  ${it.name}" }
        return rows.joinToString("\n", "${jdk.javaRuntimeVersion}\n")
    }
    // Read once, when Gradle computes the key. The compilation is then held to exactly that value.
    val key = objects.property<String>().value(providers.provider { rawCheckInputs() })
    key.finalizeValueOnRead()
    inputs.property("rawInputs", key)
    doLast { require(rawCheckInputs() == key.get()) { "BLOCKED: packaging check input changed during compilation" } }
    outputs.file(checkArchive)
    classpath = files(compiler)
    mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
    // JAR entries carry the time zone of the compiler process: one zone everywhere, as for plan.jar.
    jvmArgs("-Duser.timezone=UTC")
    maxHeapSize = "512m"
    doFirst {
        args("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Werror", "-module-name", "packaging-task-checks",
            "-classpath", cp.asPath, "-Xfriend-paths=${archive.get().asFile.absolutePath}", "-d", checkArchive.get().asFile.absolutePath)
        args(checkSources.files.sortedBy { it.path }.map { it.absolutePath })
    }
}
// A JAR edited in place, even with its size and mtime kept, is compiled again and not reused. The seal is written last,
// after every other check of the compilation. compileChecks reads packaging-tasks.jar only after it has passed here.
listOf(compile to archive, compileChecks to checkArchive).forEach { (task, jar) ->
    task.configure {
        val seal = layout.buildDirectory.file("tmp/$name/jar.sha256")
        outputs.file(seal)
        outputs.upToDateWhen {
            val (built, saved) = listOf(jar, seal).map { it.get().asFile }
            // A missing one is seen by Gradle itself, which may then take both from a build cache.
            listOf(built, saved).any { !Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) } || saved.readText() == fileSha256(built)
        }
        // As for KotlinJar: the key has all bytes and no place, and options injected into the compiler are not in it.
        outputs.cacheIf("a function of rawInputs and this script") {
            environment.keys.none { it in setOf("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS") || it.startsWith("LD_") }
        }
        // The same bytes for a third of the processor time: the compiler is done before the second compiler of the JVM pays off.
        // The code cache as large as usual: with one compiler the JVM takes 48 MB, and a large module fills them.
        jvmArgs("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "-XX:ReservedCodeCacheSize=240m")
        doFirst {
            require(listOf(jar, seal).none { Files.isSymbolicLink(it.get().asFile.toPath()) }) { "BLOCKED: linked compiler output" }
        }
        doLast { seal.get().asFile.writeText(fileSha256(jar.get().asFile)) }
    }
}
tasks.register<JavaExec>("paxProfileTest") {
    group = "verification"
    description = "Conclude for every attribute of a PAX input whether its profile is proven to keep it. Values only."
    val selection = providers.gradleProperty("paxProfileCase").orElse("all")
    outputs.upToDateWhen { false }
    // Without the Gradle API on purpose: these contracts also have to load in the JVM of a separate reader.
    classpath = files(compileChecks.map { checkArchive.get().asFile }, compile.map { archive.get().asFile }, compiler[1])
    mainClass.set("org.lumen.gradle.erofs.paxprofile.PaxProfileTestKt")
    maxHeapSize = "128m"
    doFirst {
        delete(temporaryDir) // the getter creates it again
        systemProperty("java.io.tmpdir", temporaryDir)
        args(selection.get().split(','))
    }
}
tasks.register<JavaExec>("suiteBookTest") {
    group = "verification"
    description = "Name every check that has no place, every isolated input without a reader and what checkAll leaves out. Values and small files only."
    val selection = providers.gradleProperty("suiteBookCase").orElse("all")
    outputs.upToDateWhen { false }
    classpath = files(compileChecks.map { checkArchive.get().asFile }, compile.map { archive.get().asFile }, compiler[1])
    mainClass.set("org.lumen.gradle.suite.SuiteBookTestKt")
    maxHeapSize = "128m"
    doFirst {
        delete(temporaryDir) // the getter creates it again
        args(temporaryDir)
        args(selection.get().split(','))
    }
}
tasks.register<JavaExec>("appPackageTest") {
    group = "verification"
    description = "Hold the table of the packages, the sources of one and a finished one to their rules (-PappPackageCase=id,id). Small neutral files only."
    val selection = providers.gradleProperty("appPackageCase").orElse("all")
    outputs.upToDateWhen { false }
    classpath = files(compileChecks.map { checkArchive.get().asFile }, compile.map { archive.get().asFile }, api) // for GradleException
    mainClass.set("org.lumen.gradle.apps.AppPackageTestKt")
    maxHeapSize = "128m"
    doFirst {
        delete(temporaryDir) // the getter creates it again
        args(temporaryDir)
        args(selection.get().split(','))
    }
}
tasks.register<JavaExec>("imageTablesTest") {
    group = "verification"
    description = "Change a line of each table of the images and see which images are made anew (-PimageTablesCase=name,name). Copies of the real tables, no image."
    val selection = providers.gradleProperty("imageTablesCase").orElse("all")
    val module = projectDir.parentFile
    outputs.upToDateWhen { false }
    classpath = files(compileChecks.map { checkArchive.get().asFile }, compile.map { archive.get().asFile }, compiler[1])
    mainClass.set("org.lumen.gradle.erofs.localimage.ImageTablesTestKt")
    maxHeapSize = "256m"
    doFirst {
        delete(temporaryDir) // the getter creates it again
        args(module, temporaryDir)
        args(selection.get().split(','))
    }
}

// These ask their script while they run. With a word about it a build keeps no configuration and goes on, without one it fails.
tasks.withType<JavaExec>().configureEach { if (name != "compilePackagingTasks") notCompatibleWithConfigurationCache("asks its script while it runs") }
