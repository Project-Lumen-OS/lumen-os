// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.concurrent.thread
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.createDirectory
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

/** One call of a program that the test stands in for, with the class path that a program of Java is given. */
class Call(val program: String, val args: List<String>, val classPath: String = "") {
    override fun toString() = (listOf(program) + args).joinToString(" ")
}

/** What such a program answers. A [file] is copied to its output: a long one, one with zero bytes, or a pipe that stays open. */
class Answer(val exit: Int = 0, val out: String = "", val err: String = "", val file: Path? = null)

/** It does its work and says nothing. */
val done = Answer()
fun say(text: String) = Answer(out = text + "\n")
fun refuse(exit: Int = 1, said: String = "") = Answer(exit, err = if (said.isEmpty()) "" else said + "\n")

/** How a script ended, with everything that it said. */
class Ended(val exit: Int, val said: String) {
    val lines: List<String> get() = said.lines().filter { it.isNotEmpty() }
}

/**
 * A made-up projector for one script: a [root] with files, the [properties], a stand-in for each program that this computer does not have or must not run, and a
 * [clock] that only goes when something sleeps. The stand-ins are functions of the test ([program]). What the test names no stand-in for is the program of this
 * computer, as sed, awk and stat.
 *
 * [run] waits for the end of the script, and a sleep in it takes no time. A script that goes on for ever is [start]ed: it stands still in its first sleep
 * until the test lets time go by with [pass].
 */
class Projector(shell: String = "sh") : AutoCloseable {
    private val top: Path = Files.createTempDirectory("projector.").toRealPath()
    val root: Path = top.resolve("root").createDirectory()

    /** Where the test may put what is not on the projector. */
    val beside: Path = top.resolve("beside").createDirectory()
    private val programs = top.resolve("bin").createDirectory()
    val shell: String = found(shell)

    val properties = ConcurrentHashMap<String, String>()
    private val made = ConcurrentLinkedQueue<Call>()
    private val answers = ConcurrentHashMap<String, (List<String>) -> Answer>()

    /** Asked before each of these programs does its work, with the number of the call, from 1. */
    @Volatile var before: (Int, Call) -> Unit = { _, _ -> }

    private val lock = ReentrantLock()
    private val moved = lock.newCondition()
    /** Seconds since 1970 on the projector. */
    var clock = 1_765_600_000.0
        private set
    private class Sleeper(val until: Double)
    private val sleepers = mutableListOf<Sleeper>()
    private val events = mutableListOf<Pair<Double, () -> Unit>>()
    private var held = false
    internal val door = ServerSocket(0, 256, InetAddress.getLoopbackAddress())
    private val started = ConcurrentLinkedQueue<Running>()

    init {
        check(!Faults.seen) { "the fault is found, nothing more to ask" }
        thread(isDaemon = true) { runCatching { while (true) door.accept().let { thread(isDaemon = true) { it.use(::answer) } } } }
        program("getprop") { (name) -> say(properties[name].orEmpty()) }
        program("setprop") { (name, value) -> properties[name] = value; done }
        program("sleep") { (seconds) -> sleep(seconds.toDouble()); done }
        program("date") { args -> say(date(args.lastOrNull { it.startsWith("+") }.orEmpty())) }
        for (quiet in listOf("log", "sync", "chown", "chcon", "restorecon")) program(quiet) { done }
        // The time limit of a script is for hardware that hangs. A program of this computer only takes longer when the computer is busy, and a stand-in that hangs answers with 124.
        standIn("timeout").let { it.writeText("#!/bin/sh\nshift\nexec \"$@\"\n"); it.toFile().setExecutable(true) }
    }

    // ---- its files

    /** The file [path] of the projector, `/proc/version`. */
    fun file(path: String): Path = root.resolve(path.removePrefix("/"))
    fun write(path: String, text: String): Path = file(path).createParentDirectories().also { it.writeText(text) }
    fun write(path: String, bytes: ByteArray): Path = file(path).createParentDirectories().also { it.writeBytes(bytes) }
    fun folder(path: String): Path = file(path).createDirectories()
    fun has(path: String): Boolean = file(path).exists()
    /** The text of a file, empty if there is none. */
    fun read(path: String): String = file(path).let { if (it.exists()) it.readText() else "" }
    fun lines(path: String): List<String> = read(path).lines().filter { it.isNotEmpty() }

    // ---- its programs

    /** [does] stands in for the program [name], with its arguments. */
    fun program(name: String, does: (List<String>) -> Answer) {
        if (answers.put(name, does) == null) programs.resolve(name).let { it.writeText(STAND_IN.replace("PORT", "${door.localPort}").replace("COPY", "${real("cat")}")); it.toFile().setExecutable(true) }
    }

    /** The file of a stand-in, for a test that makes up the whole PATH. */
    fun standIn(name: String): Path = programs.resolve(name)

    /** What the script has called, in its order, getprop and sleep left out. */
    val calls: List<Call> get() = made.toList()
    fun calls(program: String): List<String> = calls.filter { it.program == program }.map { it.args.joinToString(" ") }
    fun forget() = made.clear()

    private var asked = 0
    private fun answer(line: Socket) {
        val from = DataInputStream(line.getInputStream().buffered())
        fun word(): String = generateSequence { from.read().takeIf { it > 0 } }.map { it.toByte() }.toList().toByteArray().decodeToString()
        val classPath = word()
        val call = Call(word(), List(word().toInt()) { word() }, classPath)
        val number = synchronized(answers) { ++asked }
        val answer = try {
            before(number, call)
            if (call.program !in setOf("getprop", "sleep", "date")) made += call
            // One after the other, as the test wants to see them. A sleep lets the others go on.
            if (call.program == "sleep") answers.getValue("sleep")(call.args) else synchronized(answers) { answers.getValue(call.program)(call.args) }
        } catch (wrong: Exception) {
            Answer(99, err = "the stand-in of $call: $wrong\n")
        }
        val long = answer.file ?: answer.out.takeIf { it.length > LONG || '\u0000' in it }?.let { text -> Files.createTempFile(beside, "said", "").also { it.writeText(text) } }
        val said = listOf("${answer.exit}", if (long == null) answer.out else "", answer.err, long?.toString().orEmpty())
        runCatching {
            line.getOutputStream().write(said.joinToString("") { it + "\u0000" }.toByteArray())
            // The stand-in ends first, and then this end drops the line. Closed in the usual way, each call stays in the connection table of the computer for two minutes, and some
            // hundred thousand calls fill it, so that nothing else on it gets a connection.
            while (from.read() >= 0) {}
            line.setSoLinger(true, 0)
        }
    }

    // ---- its time

    /** What happens on the projector in [seconds], while the script sleeps. */
    fun later(seconds: Double, does: () -> Unit) = lock.withLock { events += clock + seconds to does }

    private fun go(to: Double) {
        clock = to
        events.filter { it.first <= to }.also { events -= it.toSet() }.forEach { it.second() }
    }

    private fun sleep(seconds: Double) = lock.withLock {
        if (!held) return@withLock go(clock + seconds)
        val sleeper = Sleeper(clock + seconds)
        sleepers += sleeper
        moved.signalAll()
        while (clock < sleeper.until) moved.await()
        sleepers -= sleeper
    }

    /** [seconds] go by for a script that was [start]ed. It has done everything of this time when this returns, and sleeps again or has ended. */
    fun pass(seconds: Double) = lock.withLock {
        val to = clock + seconds
        while (true) {
            val next = sleepers.map { it.until }.filter { it > clock }.minOrNull()?.takeIf { it <= to } ?: break
            go(next)
            moved.signalAll()
            rest()
        }
        go(to)
    }

    /** Until every script sleeps or has ended. */
    private fun rest() = until("the script sleeps") { sleepers.count { it.until > clock } >= started.count { it.goesOn } && sleepers.none { it.until <= clock } }

    /** Waits in real time, which only ends a hang. */
    fun until(what: String, holds: () -> Boolean) = lock.withLock {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(HANG)
        while (!holds()) {
            check(System.nanoTime() < end) { "after $HANG s it is not true that $what. " + started.joinToString { it.said } }
            moved.await(2, TimeUnit.MILLISECONDS)
        }
    }

    private fun date(form: String): String = when (form) {
        "+%s" -> "${clock.toLong()}"
        else -> Instant.ofEpochSecond(clock.toLong()).atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern(FIELDS.entries.fold(form.removePrefix("+")) { all, (sign, field) -> all.replace(sign, field) }))
    }

    // ---- the script

    /** Runs [script] to its end. */
    fun run(script: Path, vararg args: String, with: Map<String, String> = emptyMap()): Ended {
        val running = Running(script, args.toList(), with)
        check(running.process.waitFor(HANG, TimeUnit.SECONDS)) { "$script has not ended after $HANG s: ${running.said}" }
        return Ended(running.process.exitValue(), running.said)
    }

    /** Starts [script], and returns when it sleeps for the first time, or for one that waits for something else, when it is [ready]. */
    fun start(script: Path, vararg args: String, with: Map<String, String> = emptyMap(), ready: (() -> Boolean)? = null): Running {
        lock.withLock { held = true }
        return Running(script, args.toList(), with).also { started += it; if (ready == null) rest() else until("$script is ready", ready) }
    }

    /** A script that goes on. */
    inner class Running internal constructor(script: Path, args: List<String>, with: Map<String, String>) {
        private val out = Files.createTempFile(beside, "out", "")
        internal val process: Process = ProcessBuilder(listOf("setsid", "${real(shell)}", "$script") + args).redirectErrorStream(true).redirectOutput(out.toFile()).redirectInput(java.io.File("/dev/null"))
            .apply { environment().run { clear(); put("PATH", "$programs:$HOST"); put("LANG", "C.UTF-8"); put("HOME", "$beside"); put("TMPDIR", "$beside"); put("OF_A_TEST", "$top"); putAll(with) } }.start()
        val pid: Long get() = process.pid()
        val goesOn: Boolean get() = process.isAlive
        val said: String get() = out.readText()

        /** The signal [name], TERM or KILL, and its end. A script that sleeps on a projector hears it at once, so here time goes by for it. */
        fun signal(name: String) {
            ProcessBuilder("kill", "-$name", "$pid").start().waitFor()
            if (name != "KILL" && sleepers.isNotEmpty()) pass(100.0)
            ended()
            // its sleep goes on without it, and nobody waits for that one any more
            lock.withLock { if (started.none { it.goesOn }) sleepers.clear() }
        }

        fun ended(): Int {
            check(process.waitFor(HANG, TimeUnit.SECONDS)) { "it has not ended after $HANG s: $said" }
            return process.exitValue()
        }

        /** With everything that it has started, also what goes on without it: they are one group. */
        internal fun kill() {
            ProcessBuilder("kill", "-KILL", "--", "-$pid").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
            process.destroyForcibly().waitFor()
        }
    }

    @OptIn(ExperimentalPathApi::class)
    override fun close() {
        started.forEach { it.kill() }
        door.close()
        // a program that was just stopped can still write for a moment
        for (again in 1..20) if (runCatching { top.deleteRecursively() }.isSuccess) return else Thread.sleep(50)
    }

    companion object {
        /** A shell as on the projector, mksh, if this computer has one. Else [other]. */
        fun found(other: String): String = if (program("mksh") != null) "mksh" else other

        /** A test that wants these programs of this computer does not run without them. Where every test has to run (-PtestsComplete=true) that is an error. */
        fun needs(vararg names: String) = names.filter { program(it) == null }.let { missing ->
            check(missing.isEmpty() || !java.lang.Boolean.getBoolean("lumen.complete")) { "this computer has no $missing" }
            org.junit.jupiter.api.Assumptions.assumeTrue(missing.isEmpty(), "this computer has no $missing")
        }

        /** A program of this computer, whatever stands in for it. */
        fun real(name: String): Path = checkNotNull(program(name)) { "this computer has no $name" }
        private fun program(name: String): Path? = HOST.split(':').map { Path.of(it, name) }.firstOrNull { Files.isExecutable(it) }

        private val HOST = System.getenv("PATH") ?: "/usr/bin:/bin"
        private const val HANG = 120L
        private const val LONG = 4096
        private val FIELDS = mapOf("%Y" to "yyyy", "%m" to "MM", "%d" to "dd", "%H" to "HH", "%M" to "mm", "%S" to "ss", "%z" to "xx")

        /**
         * Tells the test who is called with what, says what the test answers and ends as it wants. Commands of bash alone: a script calls some hundred of them.
         * When the test is gone, killed before it could end its scripts, no sleep of a script that goes on for ever takes any time any more: it would spin, and write until the disk is full. So its next
         * call ends it with all that it has started, its group. A stand-in that a test calls by itself is in the group of the test and ends nothing.
         */
        private val STAND_IN = """
            |#!/bin/bash
            |exec 3<>/dev/tcp/127.0.0.1/PORT || { [ -z "${'$'}OF_A_TEST" ] || kill -KILL 0; exit 98; }
            |printf '%s\0' "${'$'}CLASSPATH" "${'$'}{0##*/}" ${'$'}# "${'$'}@" >&3
            |IFS= read -r -d '' code <&3; IFS= read -r -d '' out <&3; IFS= read -r -d '' err <&3; IFS= read -r -d '' file <&3
            |printf %s "${'$'}err" >&2
            |printf %s "${'$'}out"
            |[ -z "${'$'}file" ] || { exec 3>&-; exec COPY "${'$'}file"; }
            |exit "${'$'}{code:-97}"
            |""".trimMargin()
    }
}
