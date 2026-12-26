import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import javax.inject.Inject
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkerExecutor
import org.lumen.gradle.suite.distribution
import org.lumen.gradle.suite.handOver

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

/**
 * Turns the verified census and metadata into image.tar plus receipt.tsv. No native packer is started.
 * The archive code runs in its own JVM: commons-compress never comes from, or leaks into, Gradle classloaders.
 */
@DisableCachingByDefault(because = "A private staging tree must not be copied into a build cache")
abstract class PaxStreamTask : DefaultTask() {
    @get:Inject abstract val processes: ExecOperations
    @get:Inject abstract val storage: FileSystemOperations
    @get:Inject abstract val workers: WorkerExecutor

    /** Compiled ErofsPax, ImageMetadataWriter and paxstream classes. */
    @get:Classpath abstract val classes: ConfigurableFileCollection
    /** Libraries of others, exactly the ones in [libraryPins]. Raw bytes: @Classpath would ignore a repacked JAR. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val libraries: ConfigurableFileCollection
    @get:Input abstract val libraryPins: MapProperty<String, String>

    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val tree: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val inventory: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val declarations: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val fsConfig: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val fileContexts: RegularFileProperty
    @get:Input abstract val epoch: Property<Long>
    @get:Optional @get:Input abstract val expectedSha256: Property<String>
    /** Memory of the archive process. No byte of the archive depends on it. */
    @get:Internal abstract val heap: Property<String>
    /** Where the archive lies until it is whole, on the file system of [destination]. Without it that is the temporary directory of this task. */
    @get:Internal abstract val workshop: DirectoryProperty
    /** Whether other images are made at the same time. Then the work goes into a worker, see handOver. */
    @get:Internal abstract val among: Property<Boolean>

    // Directory snapshots follow links and ignore link counts. ErofsPax packs the link itself and rejects hard links.
    // Without this input a file replaced by a link to equal bytes would still be UP-TO-DATE. It is worked out each time and no provider in a field, whose value would be kept with the configuration.
    @get:Input val treeShape: String get() = tree.orNull?.let { shape(it.asFile.toPath()) } ?: "absent"

    @get:OutputDirectory abstract val destination: DirectoryProperty

    init {
        heap.convention("256m")
        group = "verification"
        description = "Prepare a verified PAX archive of one staged tree and its metadata; no image is built"
    }

    @TaskAction fun prepare() = if (among.getOrElse(false)) workers.handOver(::prepareHere) else prepareHere()

    private fun prepareHere() {
        val jars = libraries.files.associateBy { it.name }
        val pins = libraryPins.get()
        if (jars.keys != pins.keys || jars.size != libraries.files.size || jars.any { (name, jar) ->
                !Files.isRegularFile(jar.toPath(), NOFOLLOW_LINKS) || digest(Files.readAllBytes(jar.toPath())) != pins[name] }) {
            throw GradleException("BLOCKED: archive libraries differ from the pinned Gradle distribution")
        }
        val stage = (workshop.orNull?.asFile?.also { it.mkdirs() } ?: temporaryDir).toPath().toRealPath().resolve("stage")
        storage.delete { delete(stage) }
        Files.createDirectory(stage)
        try {
            processes.javaexec {
                classpath = classes + libraries
                mainClass.set("paxstream.PaxStreamMainKt")
                maxHeapSize = heap.get()
                jvmArgs("-XX:ActiveProcessorCount=2", "-XX:-UsePerfData", "-Duser.timezone=UTC", "-Duser.language=en", "-Duser.country=US")
                environment = mapOf("LC_ALL" to "C.UTF-8")
                args("tree=${tree.get().asFile}", "inventory=${inventory.get().asFile}",
                    "declarations=${declarations.get().asFile}", "fsConfig=${fsConfig.get().asFile}",
                    "fileContexts=${fileContexts.get().asFile}", "epoch=${epoch.get()}",
                    "stage=$stage", "destination=${destination.get().asFile}")
                expectedSha256.orNull?.let { args("expected=$it") }
            }.assertNormalExitValue()
        } finally {
            storage.delete { delete(stage) }
        }
    }

    companion object {
        /** Kinds, hard link counts and link targets: what a directory snapshot of Gradle does not see. */
        fun shape(root: Path): String {
            if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return "absent"
            val rows = Files.walk(root).use { paths -> paths.map { path ->
                val kind = when {
                    Files.isSymbolicLink(path) -> "link ${Files.readSymbolicLink(path)}"
                    Files.isDirectory(path, NOFOLLOW_LINKS) -> "directory"
                    Files.isRegularFile(path, NOFOLLOW_LINKS) -> "file ${Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS)}"
                    else -> "other"
                }
                "${root.relativize(path)}\u0000$kind\u0000"
            }.toList() }
            return digest(rows.sorted().joinToString("").encodeToByteArray())
        }

        private fun digest(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}

// packagingClasses and packagingLibraries come from packaging-adapter.gradle.kts.
// A delivery is a private directory with tree/ and documents/, the five files written by PaxExport.
val paxStreamClasses = project.extra["packagingClasses"] as FileCollection
val paxStreamLibraries = project.extra["packagingLibraries"] as FileCollection

fun PaxStreamTask.takeDelivery(delivery: Provider<Directory>) {
    classes.from(paxStreamClasses)
    libraries.from(paxStreamLibraries)
    libraryPins.set(distribution.pins("kotlin-stdlib", "commons-compress", "commons-io", "commons-lang3"))
    tree.set(delivery.map { it.dir("tree") })
    val documents = delivery.map { it.dir("documents") }
    inventory.set(documents.map { it.file("inventory.tsv") })
    declarations.set(documents.map { it.file("declarations.tsv") })
    fsConfig.set(documents.map { it.file("fs_config") })
    fileContexts.set(documents.map { it.file("file_contexts") })
}

// An audited delivery is named explicitly. Without one there is nothing to archive and no default.
tasks.register<PaxStreamTask>("paxStreamArchive") {
    takeDelivery(layout.dir(providers.gradleProperty("paxStreamDelivery").map { path ->
        File(path).also { require(it.isAbsolute && it.canonicalFile == it) { "BLOCKED: canonical absolute delivery required" } }
    }))
    epoch.set(providers.gradleProperty("paxStreamEpoch").map { it.toLong() })
    expectedSha256.set(providers.gradleProperty("paxStreamExpected"))
    destination.set(layout.buildDirectory.dir("paxstream/archive"))
}

// The task type has no name outside this script. images.gradle.kts registers its archive through this.
extra["registerPaxStream"] = { name: String, delivery: Provider<Directory>, seconds: Provider<Long>, output: Provider<Directory>, memory: String, others: Boolean, place: Directory? ->
    tasks.register<PaxStreamTask>(name) {
        takeDelivery(delivery)
        epoch.set(seconds)
        destination.set(output)
        heap.set(memory)
        among.set(others)
        place?.let { workshop.set(it) }
    }
}
