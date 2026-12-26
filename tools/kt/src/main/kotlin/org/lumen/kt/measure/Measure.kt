// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.measure

import java.io.File
import java.time.LocalDateTime
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

/**
 * kt measure: how fast a projector starts, what it needs at rest and how smooth it is, over adb and only by reading (docs/PERFORMANCE.md).
 *
 *   kt measure SERIAL OUT start               the start of now, some minutes after it: later the log has forgotten it
 *   kt measure SERIAL OUT memory              free memory, the processes and what each needs
 *   kt measure SERIAL OUT rest [SECONDS]      60 s without a key: the processor, what begins, what comes back out of the compressed memory
 *   kt measure SERIAL OUT menu                after somebody has opened the menu a few times: how long each time took
 *   kt measure SERIAL OUT frames [APP] [SECONDS]   20 s in which somebody walks through APP, or what is in front
 *   kt measure SERIAL OUT video [SECONDS]     10 s of a video that plays in an app: its pictures and the rate of the screen
 *   kt measure show OUT                       the table of one look
 *   kt measure compare BEFORE AFTER           two looks beside each other
 *
 * OUT is a folder. Each scenario adds its values to OUT/measure.tsv, and what the projector answered to OUT/raw. Exit 0 = nothing to look at, 1 = a value behind its limit or worse
 * than before, 2 = a usage error.
 */
class Measure(private val shell: Shell, private val out: File, private val io: Io, private val pause: (Long) -> Unit = { Thread.sleep(it * 1000) }) {
    private val facts = sortedMapOf<String, Double>()

    private fun ask(name: String, command: String, seconds: Long = 40): String {
        val said = shell.ask(command, seconds)
        if (said == null) io.err.println("  no answer: $command") else out.resolve("raw").also { it.mkdirs() }.resolve("$name.txt").writeText(said)
        return said.orEmpty()
    }

    private fun put(fact: String, value: Double?) { if (value != null) facts[fact] = value }

    /** What [count] finds in [said]. Without an answer there is no number, and not none of them. */
    private fun counted(fact: String, said: String, count: (String) -> Int) = put(fact, said.takeIf { it.isNotBlank() }?.let(count)?.toDouble())

    /** Runs one scenario and puts its values into the place of those of an earlier run. */
    fun run(scenario: String, args: List<String>): Map<String, Double> {
        val properties = Reading.properties(ask("$scenario-properties", "getprop"))
        val front = Reading.front(ask("$scenario-window", "dumpsys -t 15 window"))
        when (scenario) {
            "start" -> start(properties)
            "memory" -> memory()
            "rest" -> rest(args.getOrNull(0)?.toLongOrNull() ?: 60)
            "menu" -> menu()
            "frames" -> frames(args.firstOrNull { it.toLongOrNull() == null } ?: front?.substringBefore('/') ?: throw ToolError("nobody says which app is in front: name it"), args.firstNotNullOfOrNull { it.toLongOrNull() } ?: 20)
            "video" -> video(args.getOrNull(0)?.toLongOrNull() ?: 10)
            else -> throw UsageError(USAGE, "unknown scenario $scenario")
        }
        if (facts.isEmpty()) throw ToolError("nothing of the scenario $scenario could be read")
        val file = out.resolve(FILE)
        val others = read(file).filterKeys { it.substringBefore('.') != scenario }
        file.writeText((others + facts).toSortedMap().entries.joinToString("") { "${it.key}\t${it.value}\n" })
        out.resolve("about.txt").appendText("$scenario\t${properties["ro.boot.xgimi.modelname"] ?: properties["ro.product.device"]}\t${properties["ro.lumen.version"]}\t${LocalDateTime.now().withNano(0)}\t$front\n")
        return facts
    }

    private fun start(properties: Map<String, String>) {
        val log = Reading.log(ask("start-log", LOG, 120))
        Reading.start(log, properties, Reading.numbers(ask("start-bootstat", "bootstat -p"))).forEach { (fact, value) -> put(fact, value) }
        if ("start.screen" !in facts) io.err.println("  the log has forgotten the start: measure it in the first minutes after one")
    }

    private fun memory() {
        val info = Reading.numbers(ask("memory-info", "cat /proc/meminfo"))
        put("memory.available", info["MemAvailable"]?.div(1024))
        info["SwapTotal"]?.takeIf { it > 0 }?.let { total -> put("memory.swap_used", info["SwapFree"]?.let { (total - it) / total * 100 }) }
        put("memory.pressure", Regex("""(?m)^some .*avg60=([\d.]+)""").find(ask("memory-pressure", "cat /proc/pressure/memory"))?.groupValues?.get(1)?.toDouble())
        val processes = ask("memory-processes", "ps -A -o PID,RSS,NAME")
        put("memory.processes", (processes.lines().count { it.isNotBlank() } - 1).takeIf { it > 0 }?.toDouble())
        // Each process with its share of the common pages. That takes Android some seconds, so it is left out beside a film, where the plain size of the processes has to do.
        val plays = ask("memory-media", "dumpsys -t 15 media_session").contains(Regex("""state=(PLAYING|3)[,( ]"""))
        val apps = (if (plays) emptyMap() else Reading.pss(ask("memory-apps", "dumpsys -t 100 meminfo", 120))).ifEmpty { io.err.println("  sizes with the common pages of all processes, not to be compared with others"); Reading.rss(processes) }
        val own = apps.filterKeys { it.startsWith("org.lumen.") }
        put("memory.lumen", own.values.sum().takeIf { own.isNotEmpty() })
        for ((name, size) in own + apps.entries.sortedByDescending { it.value }.take(LARGEST).associate { it.key to it.value }) put("memory.app.$name", size)
        counted("memory.kept", ask("memory-order", "dumpsys -t 30 activity lru")) { said -> said.lines().count { Regex("""^\s*#\d+: cch""").containsMatchIn(it) } }
        counted("memory.frozen", ask("memory-state", "dumpsys -t 30 activity processes")) { Regex("isFrozen=true").findAll(it).count() }
        put("memory.kept_most", Regex("""(?i)\b(?:cur_)?max_cached_processes=(\d+)""").findAll(ask("memory-settings", "dumpsys -t 30 activity settings")).lastOrNull()?.groupValues?.get(1)?.toDouble())
        val now = ask("memory-now", "date +%FT%T").trim()
        val up = ask("memory-uptime", "cat /proc/uptime").substringBefore(' ').toDoubleOrNull()
        if (up != null && now.isNotEmpty()) counted("memory.closed", ask("memory-exits", "dumpsys -t 30 activity exit-info")) { Reading.closed(it, LocalDateTime.parse(now).minusSeconds(up.toLong())) }
    }

    private class Moment(val counters: Reading.Counters?, val vm: Map<String, Double>, val times: Map<Pair<String, String>, Double>, val up: Double?)

    private fun moment(name: String) = Moment(Reading.counters(ask("rest-counters-$name", "cat /proc/stat")), Reading.numbers(ask("rest-memory-$name", "cat /proc/vmstat")),
        Reading.times(ask("rest-processes-$name", "ps -A -o PID,TIME+,NAME")), ask("rest-uptime-$name", "cat /proc/uptime").substringBefore(' ').toDoubleOrNull())

    private fun rest(seconds: Long) {
        io.out.println("Nobody touches the projector for $seconds s.")
        val before = moment("before")
        pause(seconds)
        val after = moment("after")
        val took = (after.up ?: return) - (before.up ?: return)
        val (a, b) = (before.counters ?: return) to (after.counters ?: return)
        if (b.all > a.all) put("rest.processor", 100 - (b.idle - a.idle) / (b.all - a.all) * 100)
        put("rest.begun", (b.begun - a.begun) / took * 60)
        put("rest.switches", (b.switches - a.switches) / took)
        before.vm["pswpin"]?.let { first -> put("rest.swapped_in", after.vm["pswpin"]?.let { (it - first) / took * 60 }) }
        // A process of these seconds has all of its time in them.
        after.times.map { (process, time) -> process.second to time - (before.times[process] ?: 0.0) }.groupBy({ it.first }, { it.second / took * 100 }).mapValues { it.value.sum() }
            .filterValues { it >= LEAST }.entries.sortedByDescending { it.value }.take(LARGEST).forEach { put("rest.app.${it.key}", it.value) }
    }

    private fun menu() {
        val times = Reading.menu(Reading.log(ask("menu-log", LOG, 120))).sorted()
        if (times.isEmpty()) throw ToolError("the log has no menu that opened: open it a few times with the key, then measure at once")
        put("menu.opened", times.size.toDouble())
        put("menu.median", times[times.size / 2])
        put("menu.longest", times.last())
    }

    private fun missed(name: String) = Regex("""Total missed frame count: (\d+)""").find(ask("frames-composer-$name", "dumpsys -t 30 SurfaceFlinger"))?.groupValues?.get(1)?.toDouble()

    private fun frames(app: String, seconds: Long) {
        val before = Reading.frames(ask("frames-before", "dumpsys -t 15 gfxinfo $app"))
        val lost = missed("before")
        io.out.println("Walk through $app now, for $seconds s.")
        pause(seconds)
        val drawn = Reading.between(before, Reading.frames(ask("frames-after", "dumpsys -t 15 gfxinfo $app")) ?: throw ToolError("$app says nothing about its frames. Does it run?"))
        val now = missed("after")
        if (ask("frames-copy", "dumpsys -t 15 SurfaceFlinger --list").contains("scrcpy")) io.err.println("  somebody copies the screen (scrcpy), which makes every frame slower")
        put("frames.drawn", drawn.drawn.toDouble())
        if (drawn.drawn > 0) put("frames.late", drawn.late * 100.0 / drawn.drawn)
        for ((name, part) in listOf("half" to 0.5, "most" to 0.9, "worst" to 0.99)) put("frames.$name", Reading.percentile(drawn.took, part))
        if (lost != null && now != null) put("frames.missed", now - lost)
    }

    private fun video(seconds: Long) {
        val layers = Reading.surfaces(ask("video-layers", "dumpsys -t 15 SurfaceFlinger --list"))
        if (layers.isEmpty()) throw ToolError("no app shows a video. An HDMI input goes past Android: its signal and the rate of the panel are in the menu, Signal info")
        // The composer remembers the last 128 pictures of each layer, two seconds at 60 in a second, so it is asked every second.
        val seen = layers.map { sortedSetOf<Double>() }
        var period: Double? = null
        repeat(seconds.toInt()) {
            for ((at, layer) in layers.withIndex()) Reading.shown(ask("video-$at", "dumpsys -t 15 SurfaceFlinger --latency '$layer'"))?.let { period = it.period; seen[at] += it.at }
            pause(1)
        }
        // The one that plays has the newest picture.
        val times = seen.filter { it.size > 2 }.maxByOrNull { it.last() } ?: throw ToolError("no video has shown a picture")
        val shown = Reading.Shown(checkNotNull(period), times.toList())
        put("video.screen", 1 / shown.period)
        put("video.rate", shown.rate)
        put("video.longest", shown.longest?.times(1000))
    }

    companion object {
        const val USAGE = "usage: kt measure SERIAL OUT (start | memory | rest [SECONDS] | menu | frames [APP] [SECONDS] | video [SECONDS]) | kt measure show OUT | kt measure compare BEFORE AFTER"
        private const val FILE = "measure.tsv"
        private const val LOG = "logcat -d -b all -v threadtime -v epoch"
        /** How many processes are named one by one, and from which part of one processor on. */
        private const val LARGEST = 12
        private const val LEAST = 0.2

        fun read(file: File): Map<String, Double> = if (!file.isFile) emptyMap() else file.readLines().associate { line -> line.split('\t').let { it[0] to it[1].toDouble() } }

        private fun look(folder: String) = read(File(folder, FILE)).ifEmpty { throw ToolError("no $FILE in $folder") }

        fun main(args: List<String>, io: Io, shell: (String) -> Shell = { serial -> Adb(serial).also(Adb::requireThere) }): Int {
            fun said(table: Pair<String, Boolean>) = io.out.print(table.first).let { if (table.second) 1 else 0 }
            return when {
                args.firstOrNull() == "show" && args.size == 2 -> said(Report.one(look(args[1])))
                args.firstOrNull() == "compare" && args.size == 3 -> said(Report.two(look(args[1]), look(args[2])))
                args.size in 3..5 && args[0] !in setOf("show", "compare") -> said(Report.one(Measure(shell(args[0]), File(args[1]).also { it.mkdirs() }, io).run(args[2], args.drop(3))))
                else -> throw UsageError(USAGE, "need a projector, a folder and a scenario")
            }
        }
    }
}
