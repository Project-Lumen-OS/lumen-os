// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.measure

import java.time.LocalDateTime

/** One line of `logcat -v threadtime -v epoch`. [at] is in seconds. */
class LogLine(val at: Double, val tag: String, val text: String)

/** What the answers of Android 14 say. A value that is not there is null or missing, never 0. */
object Reading {
    private val log = Regex("""^\s*(\d+\.\d+)\s+(?:[A-Za-z_]\S*\s+)?\d+\s+\d+ [VDIWEF] (.*?)\s*: ?(.*)$""")
    private val property = Regex("""(?m)^\[([^]]+)]: \[(.*?)]$""")

    fun log(text: String): List<LogLine> = text.lineSequence().mapNotNull { log.matchEntire(it)?.run { LogLine(groupValues[1].toDouble(), groupValues[2], groupValues[3]) } }.toList()

    fun properties(text: String): Map<String, String> = property.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

    /** `name value` or `name: value kB` in each line, as /proc/meminfo, /proc/vmstat and bootstat print it. */
    fun numbers(text: String): Map<String, Double> =
        text.lineSequence().mapNotNull { Regex("""^\s*([A-Za-z_.()]+):?\s+(\d+(?:\.\d+)?)(?:\s+kB)?\s*$""").matchEntire(it)?.run { groupValues[1] to groupValues[2].toDouble() } }.toMap()

    /**
     * The start, in seconds since the kernel began. Android writes its steps into the log with that time. Home writes none, so its first frame is counted from the last of these steps by the
     * clock of the log.
     */
    fun start(log: List<LogLine>, properties: Map<String, String>, boot: Map<String, Double>): Map<String, Double> = buildMap {
        fun step(name: String) = log.firstOrNull { it.tag == "boot_progress_$name" }?.let { line -> line.text.trim().toDoubleOrNull()?.let { line.at to it / 1000 } }
        fun began(service: String) = properties["ro.boottime.$service"]?.toDoubleOrNull()?.let { it / 1e9 }
        val zygote = began("zygote")
        zygote?.let { put("start.zygote", it) }
        began("odsign")?.let { odsign -> if (zygote != null && zygote > odsign) put("start.odsign_to_zygote", zygote - odsign) }
        for ((name, fact) in listOf("pms_ready" to "packages", "ams_ready" to "system", "enable_screen" to "screen")) step(name)?.let { put("start.$fact", it.second) }
        boot["boot_complete"]?.let { put("start.completed", it) }
        step("enable_screen")?.let { (at, seconds) ->
            val home = log.firstOrNull { it.at >= at - 60 && (it.tag == "wm_activity_launch_time" && ",org.lumen.home/" in it.text || it.tag == "ActivityTaskManager" && it.text.startsWith("Displayed org.lumen.home/")) }
            home?.let { put("start.home", it.at - at + seconds) }
        }
        properties["sys.system_server.start_count"]?.toDoubleOrNull()?.let { put("start.system_server", it) }
    }

    /** Megabytes of memory by the name of the process, from "Total PSS by process" of `dumpsys meminfo`. */
    fun pss(text: String): Map<String, Double> = buildMap<String, Double> {
        val from = text.indexOf("Total PSS by process:").takeIf { it >= 0 } ?: return@buildMap
        val row = Regex("""^\s*([\d,]+)K: (\S+) \(pid \d+.*$""")
        for (line in text.substring(from).lineSequence().drop(1).takeWhile { it.isNotBlank() }) row.matchEntire(line)?.run { merge(groupValues[2], groupValues[1].replace(",", "").toDouble() / 1024) { a, b -> a + b } }
    }

    /** Megabytes by the name of the process, from `ps -A -o PID,RSS,NAME`. Shared pages count in each of them. */
    fun rss(text: String): Map<String, Double> = buildMap {
        for ((_, size, name) in columns(text)) size.toDoubleOrNull()?.let { merge(name, it / 1024) { a, b -> a + b } }
    }

    /** Seconds of the processor by number and name of the process, from `ps -A -o PID,TIME+,NAME`. */
    fun times(text: String): Map<Pair<String, String>, Double> = columns(text).associate { (pid, time, name) -> (pid to name) to seconds(time) }

    private fun columns(text: String) = text.lineSequence().drop(1).map { it.trim().split(Regex("""\s+"""), 3) }.filter { it.size == 3 && it[0].toIntOrNull() != null }.toList()

    /** 1-02:03:04, 2:03.45 or 3.45 */
    private fun seconds(time: String) = (time.substringBefore('-', "0").toDoubleOrNull() ?: 0.0) * 86400 + time.substringAfter('-').split(':').fold(0.0) { all, part -> all * 60 + (part.toDoubleOrNull() ?: 0.0) }

    /** Of /proc/stat: the time of all processors, that in which they did nothing, both in ticks, and the counters `ctxt` and `processes`. */
    class Counters(val all: Double, val idle: Double, val switches: Double, val begun: Double)

    fun counters(text: String): Counters? {
        val rows = text.lineSequence().map { it.trim().split(Regex("""\s+""")) }.associateBy { it[0] }
        val cpu = rows["cpu"]?.drop(1)?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size >= 5 } ?: return null
        fun one(name: String) = rows[name]?.getOrNull(1)?.toDoubleOrNull()
        return Counters(cpu.take(8).sum(), cpu[3] + cpu[4], one("ctxt") ?: return null, one("processes") ?: return null)
    }

    /** What an app says about its frames since it began: how many, how many came late, and how many took how many milliseconds. */
    class Frames(val drawn: Int, val late: Int, val took: Map<Int, Int>)

    fun frames(text: String): Frames? {
        fun one(name: String) = Regex("(?m)^$name: (\\d+)").find(text)?.groupValues?.get(1)?.toInt()
        val took = Regex("(?m)^HISTOGRAM: (.*)$").find(text)?.groupValues?.get(1) ?: return null
        return Frames(one("Total frames rendered") ?: return null, one("Janky frames") ?: return null, Regex("""(\d+)ms=(\d+)""").findAll(took).associate { it.groupValues[1].toInt() to it.groupValues[2].toInt() })
    }

    /** What was drawn between two answers. An app that began anew in between has only the second one. */
    fun between(before: Frames?, after: Frames): Frames =
        if (before == null || after.drawn < before.drawn) after
        else Frames(after.drawn - before.drawn, after.late - before.late, after.took.mapValues { (ms, count) -> count - (before.took[ms] ?: 0) }.filterValues { it > 0 })

    /** The time that [part] of the frames (0 to 1) did not exceed. */
    fun percentile(took: Map<Int, Int>, part: Double): Double? {
        val wanted = took.values.sum() * part
        var seen = 0
        for ((ms, count) in took.toSortedMap()) { seen += count; if (seen >= wanted) return ms.toDouble() }
        return null
    }

    /** `SurfaceFlinger --latency LAYER`: the period of the screen, then for each frame three times in nanoseconds. The second one is when it was seen. */
    class Shown(val period: Double, val at: List<Double>) {
        private val steps = at.zipWithNext { a, b -> b - a }
        val rate get() = if (steps.isEmpty()) null else steps.size / steps.sum()
        val longest get() = steps.maxOrNull()
    }

    fun shown(text: String): Shown? {
        val rows = text.lineSequence().map { line -> line.trim().split(Regex("""\s+""")).mapNotNull { it.toLongOrNull() } }.toList()
        val period = rows.firstOrNull()?.singleOrNull()?.takeIf { it > 0 } ?: return null
        return Shown(period / 1e9, rows.drop(1).filter { it.size == 3 && it[1] in 1 until Long.MAX_VALUE }.map { it[1] / 1e9 }.sorted())
    }

    /** The windows with a picture of their own, such as a video, by their names in `SurfaceFlinger --list`. */
    fun surfaces(text: String): List<String> = text.lineSequence().map { it.trim().removePrefix("RequestedLayerState{").substringBefore(" parentId=") }
        .filter { it.startsWith("SurfaceView[") && "(BLAST)" in it && "Background" !in it && '\'' !in it && '\\' !in it }.distinct().toList()

    /**
     * How long somebody waited for the menu, in milliseconds, for each time that it opened: from the gear, where the key is in the log, and otherwise from the first line of its code.
     * KeyReceiver and MenuView write the two lines.
     */
    fun menu(log: List<LogLine>): List<Double> {
        val out = mutableListOf<Double>()
        var key: Pair<Double, Double>? = null
        for (line in log) {
            if (line.tag == "LumenKeys") Regex("""gear \w+ heard (\d+) ms after the key""").find(line.text)?.let { key = line.at to it.groupValues[1].toDouble() }
            if (line.tag != "LumenPanel") continue
            val drawn = Regex("""drawn (\d+) ms after it was begun""").find(line.text)?.groupValues?.get(1)?.toDouble() ?: continue
            out += key?.takeIf { line.at - it.first in 0.0..10.0 }?.let { (at, heard) -> (line.at - at) * 1000 + heard } ?: drawn
            key = null
        }
        return out
    }

    /** What is in front, by the window manager. */
    fun front(window: String): String? = Regex("""mCurrentFocus=Window\{\S+ \S+ ([^}\s]+)""").find(window)?.groupValues?.get(1)

    /** The apps that Android has closed after [since], because the memory was short or too many were kept. */
    fun closed(exits: String, since: LocalDateTime): Int = Regex("""timestamp=(\d{4}-\d\d-\d\d) (\d\d:\d\d:\d\d)\S* [^\n]*\n\s*process=\S+ reason=(\d+) \([^)]*\)(?: subreason=\d+ \(([^)]*)\))?""").findAll(exits)
        .count { (_, day, time, reason, more) -> LocalDateTime.parse("${day}T$time") >= since && (reason == "3" || PRESSED.any(more::startsWith)) }

    private operator fun MatchResult.component1() = value
    private operator fun MatchResult.component2() = groupValues[1]
    private operator fun MatchResult.component3() = groupValues[2]
    private operator fun MatchResult.component4() = groupValues[3]
    private operator fun MatchResult.component5() = groupValues[4]

    private val PRESSED = listOf("TOO MANY", "TRIM EMPTY", "LARGE CACHED", "MEMORY PRESSURE")
}
