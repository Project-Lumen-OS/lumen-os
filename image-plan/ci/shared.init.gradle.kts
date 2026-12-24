import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.build.event.BuildEventsListenerRegistry
import org.gradle.caching.BuildCacheEntryReader
import org.gradle.caching.BuildCacheEntryWriter
import org.gradle.caching.BuildCacheKey
import org.gradle.caching.BuildCacheService
import org.gradle.caching.BuildCacheServiceFactory
import org.gradle.caching.configuration.AbstractBuildCache
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import org.gradle.tooling.events.task.TaskFinishEvent
import org.gradle.tooling.events.task.TaskSuccessResult

// For the workflows alone, step.sh gives it to every call: where the results of tasks are kept, and how many of them were made anew. See CACHE.md.
//
// LUMEN_BUILD_CACHE is the directory of one computer. LUMEN_SHARED_CACHE is one directory for several of them, which may lie on a network file system: a file is
// written beside its place and moved there in one step, it begins with the SHA-256 of the rest, and there is no lock that such a file system would have to know.
// Whoever may write into it decides what the others build. So only trusted builds of main get it at all, and only a step with LUMEN_SHARED_CACHE_PUSH=yes writes.
abstract class SharedCache : AbstractBuildCache() { var place: String = "" }

class SharedCacheFactory : BuildCacheServiceFactory<SharedCache> {
    override fun createBuildCacheService(configuration: SharedCache, describer: BuildCacheServiceFactory.Describer): BuildCacheService {
        describer.type("shared directory").config("place", configuration.place)
        return SharedDirectory(Path.of(configuration.place))
    }
}

class SharedDirectory(private val root: Path) : BuildCacheService {
    private val limit = 256 * 1024 * 1024
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun file(key: BuildCacheKey) = key.hashCode.also { require(it.matches(Regex("[0-9a-f]{32,64}"))) }.let { root.resolve(it.take(2)).resolve(it) }

    override fun load(key: BuildCacheKey, reader: BuildCacheEntryReader): Boolean {
        val file = file(key)
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) !in 33L..limit + 32L) return false
        val bytes = Files.readAllBytes(file)
        // A file that was damaged on its way is no entry. The task runs, and nobody trusts the rest of it.
        if (!bytes.copyOf(32).contentEquals(digest(bytes.copyOfRange(32, bytes.size)))) return false
        runCatching { Files.setLastModifiedTime(file, FileTime.from(Instant.now())) } // the guard of the runners takes away what nobody has read for long
        reader.readFrom(ByteArrayInputStream(bytes, 32, bytes.size - 32))
        return true
    }

    override fun store(key: BuildCacheKey, writer: BuildCacheEntryWriter) {
        val file = file(key)
        if (writer.size !in 1L..limit.toLong() || Files.exists(file, NOFOLLOW_LINKS)) return
        val bytes = writer.inputStream.use { it.readNBytes(limit) }
        Files.createDirectories(file.parent)
        val draft = Files.createTempFile(file.parent, ".draft-", "")
        try {
            Files.newOutputStream(draft).use { it.write(digest(bytes)); it.write(bytes) }
            // The others read it under accounts of their own.
            Files.setPosixFilePermissions(file.parent, PosixFilePermissions.fromString("rwxr-xr-x"))
            Files.setPosixFilePermissions(draft, PosixFilePermissions.fromString("rw-r--r--"))
            Files.move(draft, file, ATOMIC_MOVE)
        } finally { Files.deleteIfExists(draft) }
    }

    override fun close() = Unit
}

/** One line for each call: tasks made, taken from a cache, up to date. A task without any action counts nowhere. */
abstract class TaskCounter : BuildService<TaskCounter.Place>, OperationCompletionListener, AutoCloseable {
    interface Place : BuildServiceParameters { val file: Property<String> }
    private val made = AtomicInteger()
    private val cached = AtomicInteger()
    private val current = AtomicInteger()

    override fun onFinish(event: FinishEvent) {
        val result = (event as? TaskFinishEvent)?.result as? TaskSuccessResult ?: return
        (if (result.isFromCache) cached else if (result.isUpToDate) current else made).incrementAndGet()
    }
    override fun close() { Files.writeString(Path.of(parameters.file.get()), "$made\t$cached\t$current\n", CREATE, APPEND) }
}

abstract class CountTasks @Inject constructor(private val events: BuildEventsListenerRegistry) : Plugin<Project> {
    override fun apply(target: Project) {
        val counter = target.gradle.sharedServices.registerIfAbsent("workflowTaskCounter", TaskCounter::class.java) { parameters.file.set(System.getenv("LUMEN_TASK_COUNTS")) }
        events.onTaskCompletion(counter)
    }
}

if (gradle.parent == null) {
    fun given(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    gradle.settingsEvaluated {
        buildCache {
            given("LUMEN_BUILD_CACHE")?.let { place -> local { directory = File(place) } }
            given("LUMEN_SHARED_CACHE")?.let { place ->
                registerBuildCacheService(SharedCache::class.java, SharedCacheFactory::class.java)
                remote(SharedCache::class.java) { this.place = place; isPush = given("LUMEN_SHARED_CACHE_PUSH") == "yes" }
            }
        }
    }
    if (given("LUMEN_TASK_COUNTS") != null) gradle.rootProject { apply<CountTasks>() }
}
