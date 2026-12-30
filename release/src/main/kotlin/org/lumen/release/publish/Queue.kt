// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.lumen.release.NextRelease
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.Waits
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/** The steps of a release in their order. [word] stands in the table of what is done, and a person says it to `releaseAgain` and `-Puntil`. */
enum class Step {
    /** The signed image is linked into the work folder and asked whether it is finished. */
    IMAGE, NOTES,
    /** The update package, up to its two digests. */
    UNSIGNED, DIGESTS,
    /** The package with its signature, and the files of the channels. */
    FINISH, KIT, SUMS, VERIFY,
    /** Everything that the publication asks, without a change. */
    DRY,
    /** The word of a person for exactly this build. */
    GO, RELEASE, CHANNEL, STABLE,
    /** The large files go. The logs, the signed sums and what the channels said before stay. */
    CLEAN;

    val word = name.lowercase()

    companion object {
        fun of(word: String): Step = entries.singleOrNull { it.word == word } ?: throw Refused("there is no step $word: ${entries.joinToString(" ") { it.word }}")

        fun of(facts: ReleaseFacts): List<Step> = entries - when {
            facts is ReleaseFacts.Live -> setOf(UNSIGNED, DIGESTS, FINISH, CHANNEL)
            (facts as ReleaseFacts.Updates).areas -> setOf(UNSIGNED, DIGESTS)
            else -> emptySet()
        } - if (facts.version.mark == null) emptySet() else setOf(STABLE)
    }
}

/** Nothing of a model is on this computer. */
class Absent(message: String) : Waits(message)

/** The programs that make the files of a release and publish them. Each one throws [Refused] or [Waits] with the reason, and says what it does. */
interface Work {
    /** Asks a finished image whether it may be released, and answers with its SHA-256. */
    fun finished(facts: ReleaseFacts, image: Path, say: (String) -> Unit): String
    fun notes(facts: ReleaseFacts, to: Path, say: (String) -> Unit)
    fun unsigned(facts: ReleaseFacts, image: Path, out: Path, say: (String) -> Unit)
    fun finish(facts: ReleaseFacts, image: Path, out: Path, notes: Path, say: (String) -> Unit)
    /** A second package that holds only what differs from an older build, whose published image and signed sums are in [from]. */
    fun delta(facts: ReleaseFacts, image: Path, out: Path, from: Path, say: (String) -> Unit)
    fun kit(facts: ReleaseFacts, image: Path, out: Path, notes: Path, kit: Path, say: (String) -> Unit)
    fun digests(facts: ReleaseFacts, out: Path)
    fun sums(facts: ReleaseFacts, kit: Path)
    fun verify(facts: ReleaseFacts, kit: Path, say: (String) -> Unit)
    fun publication(facts: ReleaseFacts, kit: Path, say: (String) -> Unit): Publication
    /** Asks whether the stable channel of the model is open. */
    fun open(facts: ReleaseFacts, say: (String) -> Unit)
    fun stable(facts: ReleaseFacts, work: Path, say: (String) -> Unit)
    /** Does [step], and all of it once more when a signature that it lacked has come while this waited for it. */
    fun <T> patiently(step: () -> T): T = step()
}

/** What a stage asks of the queue. */
interface Line {
    /** Every one of [models], all of the table without a name, as far as it gets. */
    fun walk(models: List<String>, order: Queue.Order): Map<String, Queue.Stand>
    /** The word that lets one model go, for the image of its dry run alone. A person names the [tag] too, so that he sees which release it is. */
    fun go(model: String, commit: String, tag: String? = null)
}

/**
 * The next releases of all models as one queue on one computer, from the signed images to the publication. Every model goes as far as it gets, and one that stops does not stop the
 * others. Whoever starts it again goes on where it was.
 *
 * Each step leaves one marker, `<work>/<model>/done/<step>`, with the SHA-256 of the image that it was made of. A step without a marker runs again from its beginning, and a marker of
 * another image stops the model. The order of the publication is the order in which somebody gives his word, group by group of the table.
 *
 * Some models are on their way at the same time, one in each of the [lanes], and each has a folder and logs of its own. What they share is in [Turns]: the disk, the computer, the groups and the channels.
 * [usable] says how much of the disk below a folder is free.
 */
class Queue(private val wave: Wave, private val factsOf: (NextRelease) -> ReleaseFacts, private val place: Path, private val work: Work, private val say: (String) -> Unit, private val lanes: Int = LANES,
    private val usable: (Path) -> Long = { Files.getFileStore(it).usableSpace }) : Line {
    /** [images] has what the build left, `<model>/system.img` with its `summary.tsv`. [free] is the room that all lanes together leave on the disk. */
    class Order(val images: Path? = null, val publish: Boolean = false, val until: Step = Step.entries.last(), val free: Long = 0)

    /** Where a model stands: at [step], null behind the last one, and [why] it goes no further. */
    class Stand(val step: Step?, val why: Exception?)

    private fun chosen(models: List<String>): List<NextRelease> {
        val unknown = models.filter { wave[it] == null }
        need(unknown.isEmpty()) { "no row in ${Wave.FILE} for ${unknown.joinToString(" ")}" }
        return wave.rows.filter { models.isEmpty() || it.model in models }.sortedBy { it.group }
    }

    private fun lane(row: NextRelease, order: Order = Order()) = Lane(row, factsOf(row), place, order, work, say)

    override fun walk(models: List<String>, order: Order): Map<String, Stand> = locked {
        val rows = chosen(models)
        val turns = Turns(rows, { usable(place) }, order.free)
        val all = rows.associate { it.model to lane(it, order) }
        Executors.newFixedThreadPool(lanes).use { pool ->
            // In the order of the table, so whoever waits for the groups before its own finds all of them begun.
            val ends = all.mapValues { (_, lane) -> pool.submit(Callable { stand(lane, turns) }) }
            // Whoever stops the build stops all of them.
            try { ends.mapValues { it.value.get() } } catch (stopped: InterruptedException) { pool.shutdownNow(); throw stopped }
        }
    }

    private fun stand(lane: Lane, turns: Turns): Stand {
        val why = try { lane.run(turns); null } catch (stopped: Exception) { if (stopped is InterruptedException) throw stopped; stopped } finally { turns.end(lane.row) }
        return Stand(lane.next, why)
    }

    /** [walk] for a person: who waits for what, and who has stopped. Refuses when somebody has. */
    fun run(models: List<String>, order: Order) {
        val stands = walk(models, order)
        val (waits, stopped) = stands.filterValues { it.why != null }.entries.partition { it.value.why is Waits }
        val (absent, others) = waits.partition { it.value.why is Absent && models.isEmpty() }
        for ((model, stand) in others) say("WAITS    $model at ${stand.step?.word} for ${stand.why!!.message}")
        if (absent.isNotEmpty()) say("ABSENT   no image here of ${absent.joinToString(" ") { it.key }}")
        for ((model, stand) in stopped) say("STOPPED  $model at ${stand.step?.word}: ${stand.why!!.message ?: stand.why}")
        say("${stands.size - waits.size - stopped.size} done, ${waits.size} wait, ${stopped.size} stopped")
        need(stopped.isEmpty()) { "${stopped.joinToString(" ") { it.key }} stopped, the reasons are above" }
    }

    fun status(models: List<String>) = chosen(models).forEach { row ->
        val lane = lane(row)
        say("%-8s %-16s %-5s group %s  %2d of %d  %s".format(row.model, row.next, row.way.name.lowercase(), row.group, lane.steps.count { lane.marker(it) != null }, lane.steps.size, lane.next?.word ?: "finished"))
    }

    override fun go(model: String, commit: String, tag: String?) {
        val row = chosen(listOf(model)).single()
        need(row.decision != null) { "$model is held back with the word open in ${Wave.FILE}" }
        val lane = lane(row)
        need(lane.marker(Step.DRY) != null) { "$model has had no dry run yet" }
        need((tag ?: lane.facts.tag) == lane.facts.tag && commit == lane.commit()) { "this is ${lane.facts.tag} of the commit ${lane.commit()}" }
        lane.letGo()
        say("GO ${lane.word()}")
    }

    /** Adds a delta from the build in [from] to the update package of [model]. It belongs between the package and the kit, which takes both. */
    fun delta(model: String, from: Path) = locked {
        val lane = lane(chosen(listOf(model)).single())
        need(lane.next == Step.KIT && Step.FINISH in lane.steps) { "$model is at ${lane.next?.word ?: "its end"}. A delta is made when the package is finished (-Puntil=${Step.FINISH.word}) and before the kit" }
        lane.delta(from, say)
    }

    /** Forgets a step and what came after it, so that it is done again. */
    fun again(model: String, step: Step) = locked {
        val lane = lane(chosen(listOf(model)).single())
        need(step in lane.steps) { "$model has the steps ${lane.steps.joinToString(" ") { it.word }}" }
        need(lane.marker(Step.RELEASE) == null) { "${lane.facts.tag} is out. Take it back with releaseWithdraw and give the next beta the next number" }
        lane.forget(step).forEach { say("forgot $model ${it.word}") }
    }

    private fun <T> locked(action: () -> T): T = FileChannel.open(Files.createDirectories(place).resolve("lock"), CREATE, WRITE).use { file ->
        val lock = try { file.tryLock() } catch (_: OverlappingFileLockException) { null }
        need(lock != null) { "another queue works in $place" }
        action()
    }

    companion object {
        /**
         * How many models are on their way at a time. What takes long is `finish`, whose programs need one core each and hardly any memory, and the way of the files to GitHub and back. On a computer with 20
         * threads three payloads were read back at once in 32 s, and one alone in 21 s: the disk had no more to give, so a fourth one would win little. The memory is not the limit. An image is read with less
         * than 448 MB, Gradle among them, and the build has 3 GB (gradle.properties) of the 16 that the account may take. On the disk a lane has up to three more files of the size of an image for a while.
         */
        const val LANES = 3
    }
}

/** What the models of one walk share, [rows] in their order. [usable] is what the disk has free, of which [free] stays. */
private class Turns(rows: List<NextRelease>, private val usable: () -> Long, private val free: Long) {
    /** How many of each group are still on their way. */
    private val left = rows.groupingBy { it.group }.eachCount().mapValues { CountDownLatch(it.value) }
    private val computer = ReentrantLock(true)
    private val channels = ReentrantLock(true)
    private val disk = ReentrantLock(true)
    private val less = disk.newCondition()
    private val held = HashMap<String, Long>()

    /**
     * Does the [step] of a model of this [group] when it is its turn.
     *  - Nothing of a group goes out before all models of the groups before it have come as far as they get, whether that was good or not.
     *  - delta_generator takes every core and 1.6 GB of memory. One payload took 30 s, two at once 57 s and three 84 s, so there is nothing to win.
     *  - What installed systems are offered changes for one model after the other.
     */
    fun <T> take(step: Step, group: Int, publish: Boolean, action: () -> T): T {
        if (publish && step in OUT) left.filterKeys { it < group }.values.forEach(CountDownLatch::await)
        return when (step) { Step.UNSIGNED -> computer.alone(action); Step.CHANNEL, Step.STABLE -> channels.alone(action); else -> action() }
    }

    /**
     * Keeps [wanted] bytes of the disk for [model] until it needs them no more ([giveBack]). What it has written meanwhile counts twice, which errs on the safe side. Whoever finds no room only because of the
     * others waits until one of them has given its own back. Alone it goes on, or with [first], before anything of it is written, it says what is missing.
     */
    fun room(model: String, wanted: Long, first: Boolean = false) = disk.alone {
        if (model in held) return@alone
        while (true) {
            val there = usable() - held.values.sum()
            if (there >= wanted + free) break
            if (held.isEmpty() && first) throw Waits("room on the disk: %.1f GiB are free, this step wants %.1f and leaves %.0f".format(gib(there), gib(wanted), gib(free)))
            if (held.isEmpty()) break
            less.await()
        }
        held[model] = wanted
    }

    fun giveBack(model: String) = disk.withLock { if (held.remove(model) != null) less.signalAll() }
    fun end(row: NextRelease) { giveBack(row.model); left.getValue(row.group).countDown() }

    /** A lane that waits here ends when somebody stops the build. */
    private fun <T> ReentrantLock.alone(action: () -> T): T { lockInterruptibly(); return try { action() } finally { unlock() } }

    private companion object {
        val OUT = setOf(Step.RELEASE, Step.CHANNEL, Step.STABLE)
        fun gib(bytes: Long) = bytes / (1L shl 30).toDouble()
    }
}

/** One model of the queue, in its folder `<work>/<model>`. */
private class Lane(val row: NextRelease, val facts: ReleaseFacts, private val place: Path, private val order: Queue.Order, private val work: Work, private val say: (String) -> Unit) {
    private val own = place.resolve(row.model)
    private val out = own.resolve("out")
    private val kit = own.resolve("kit")
    private val notes = own.resolve("notes")
    private val image = own.resolve("image").resolve(if (facts is ReleaseFacts.Live) SYSTEM else facts.image)
    private val given = own.resolve("GO")
    val steps = Step.of(facts)
    val next: Step? get() = steps.firstOrNull { marker(it) == null }

    /** What a step has left about the version and the image that it was done for. */
    class Marker(val version: String, val image: String)

    private fun file(step: Step) = own.resolve("done").resolve(step.word)
    fun marker(step: Step): Marker? = file(step).takeIf { Files.isRegularFile(it) }?.let { file -> Files.readAllLines(file).associate { it.substringBefore(' ') to it.substringAfter(' ') }.let { Marker(it.getValue("version"), it.getValue("image")) } }

    private fun mark(step: Step, sha256: String) {
        val draft = Files.createDirectories(own.resolve("done")).resolve("${step.word}.new")
        Files.writeString(draft, "version ${facts.version}\nimage $sha256\nat ${Instant.now().truncatedTo(ChronoUnit.SECONDS)}\n")
        Files.move(draft, file(step), ATOMIC_MOVE)
    }

    fun delta(from: Path, say: (String) -> Unit) = work.delta(facts, image, out, from, say)

    fun forget(from: Step): List<Step> = steps.dropWhile { it != from }.filter { Files.deleteIfExists(file(it)) }.also { Files.deleteIfExists(given) }

    /** Goes on up to the last step that is asked for. */
    fun run(turns: Turns) {
        val done = steps.mapNotNull(::marker)
        need(done.all { it.version == "${facts.version}" } && done.distinctBy { it.image }.size <= 1) { "its markers are about another version or image: $AGAIN ${Step.IMAGE.word}" }
        var sha256 = done.firstOrNull()?.image
        if (sha256 != null && marker(Step.CLEAN) == null) need(Files.isRegularFile(image) && sha256(image).hex() == sha256) { "$image is no longer the image of the steps before: $AGAIN ${Step.IMAGE.word}" }
        while (true) {
            val step = next?.takeIf { it <= order.until } ?: return
            // It waits for a signature out here, where it holds up nobody else, and what the step asks before a change is asked again behind that.
            sha256 = work.patiently { turns.take(step, row.group, order.publish) {
                val began = Instant.now()
                val seen = logged(step) { say -> act(step, turns, say) } ?: sha256!!
                mark(step, seen)
                say("%s  %-7s %-15s %-8s %4d s".format(LocalTime.now().format(CLOCK), row.model, facts.version, step.word, ChronoUnit.SECONDS.between(began, Instant.now())))
                seen
            } }
        }
    }

    /** What a step says goes into a file of its own, and the reason why it stopped names it. One that only waits says nothing. An error of a program stops this model alone too: another one may be on its way out. */
    private fun <T> logged(step: Step, action: ((String) -> Unit) -> T): T {
        val log = Files.createDirectories(own.resolve("log")).resolve("${step.word}.log")
        Files.deleteIfExists(log)
        fun note(line: String) { Files.writeString(log, "$line\n", CREATE, APPEND) }
        return try { action(::note) } catch (waits: Waits) { throw waits } catch (ended: InterruptedException) { throw ended } catch (stopped: Throwable) {
            note("STOPPED ${if (stopped is Error) stopped.stackTraceToString() else stopped.message ?: stopped}")
            if (stopped is Overtaken) throw stopped
            throw Refused("${stopped.message ?: stopped} ($log)")
        }
    }

    /** Does one step. The first one answers with the SHA-256 of the image, which all others are about. */
    private fun act(step: Step, turns: Turns, say: (String) -> Unit): String? {
        when (step) {
            Step.IMAGE -> return image(turns, say)
            Step.NOTES -> work.notes(facts, notes, say)
            Step.UNSIGNED -> work.unsigned(facts, image, out, say)
            Step.DIGESTS -> work.digests(facts, out)
            Step.FINISH -> {
                // The payload with its signatures, the package, and the image that is made of it again.
                turns.room(row.model, Files.size(image) * 3)
                work.finish(facts, image, out, notes, say)
            }
            Step.KIT -> {
                work.kit(facts, image, out, notes, kit, say)
                // The package has the payload, and it is as large as the image.
                for (name in listOf("payload.bin", "payload.unsigned.bin")) Files.deleteIfExists(out.resolve(name))
                turns.giveBack(row.model)
            }
            Step.SUMS -> work.sums(facts, kit)
            Step.VERIFY -> work.verify(facts, kit, say)
            Step.DRY -> {
                // The version is offered on the beta channel first, so whether it may become the stable is no question for the end.
                if (Step.STABLE in steps) work.open(facts, say)
                work.publication(facts, kit, say).rehearse()
            }
            Step.GO -> demandGo()
            Step.RELEASE, Step.CHANNEL -> {
                // In both the image and the package come back from the public page. A model that waits here for room keeps the others from the channels, and none that has room needs a channel before it has given
                // that back.
                turns.room(row.model, Files.size(image) * 2)
                mayPublish()
                work.publication(facts, kit, say).run { if (step == Step.RELEASE) release() else channel() }
                turns.giveBack(row.model)
            }
            Step.STABLE -> { mayPublish(); work.stable(facts, own.resolve("stable"), say) }
            Step.CLEAN -> clean()
        }
        return null
    }

    private fun image(turns: Turns, say: (String) -> Unit): String {
        val from = (order.images ?: throw Waits("-Pimages, the folder with the signed image")).resolve(row.model)
        if (!Files.isRegularFile(from.resolve(SYSTEM))) throw Absent("its signed image in ${order.images}")
        // The payload twice, the package and the image that is made of it again, or the image with its hash tree.
        turns.room(row.model, Files.size(from.resolve(SYSTEM)) * if (facts is ReleaseFacts.Updates) 5 else 2, first = true)
        image.parent.toFile().deleteRecursively()
        Files.createDirectories(image.parent)
        try { Files.createLink(image, from.resolve(SYSTEM)) } catch (apart: IOException) { throw Refused("the images and the work folder have to be on one file system ($apart)") }
        Files.copy(from.resolve(SUMMARY), image.resolveSibling(SUMMARY))
        return work.finished(facts, image, say)
    }

    fun commit(): String = SourceGate.facts(kit).getValue("source_commit")
    /** What a person lets go: this tag, on this commit, with this image. */
    fun word(): String = "${facts.tag} ${commit()} ${marker(Step.DRY)!!.image}"
    fun letGo() { Files.writeString(given, "${word()}\n") }

    private fun demandGo() {
        if (!Files.isRegularFile(given)) throw Waits("the go: ./gradlew releaseGo -Pwork=$place -Pmodel=${row.model} -Ptag=${facts.tag} -Pcommit=${commit()}")
        need(Files.readString(given).trim() == word()) { "$given is about another build" }
    }

    /** Asked before every change, behind every wait for others: somebody may have taken his word back since. */
    private fun mayPublish() {
        if (!order.publish) throw Waits("releasePublish with GH_TOKEN, the go is there")
        demandGo()
    }

    private fun clean() {
        for (folder in listOf(out, image.parent)) folder.toFile().deleteRecursively()
        Files.walk(kit).use { all -> all.filter { Files.isRegularFile(it) && Files.size(it) >= LARGE }.toList() }.forEach(Files::delete)
    }

    private companion object {
        const val SYSTEM = "system.img"
        const val SUMMARY = "summary.tsv"
        const val AGAIN = "./gradlew releaseAgain with -Pstep="
        const val LARGE = 1L shl 20
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
