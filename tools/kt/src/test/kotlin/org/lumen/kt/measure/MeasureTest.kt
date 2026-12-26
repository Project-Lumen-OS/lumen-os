// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.measure

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Io
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

/** A made-up projector: what it answers has the form of Android 14, and changes while the tool waits. */
class MeasureTest {
    @TempDir lateinit var folder: Path
    private val said = ByteArrayOutputStream()
    private val told = ByteArrayOutputStream()
    private var waited = 0L
    private val asked = mutableListOf<String>()
    private val answers = mutableMapOf<String, (Long) -> String?>(
        "getprop" to { "[ro.boot.xgimi.modelname]: [G0171]\n[ro.lumen.version]: [1.0.0]\n[ro.boottime.odsign]: [9000000000]\n[ro.boottime.zygote]: [11500000000]\n[sys.system_server.start_count]: [1]\n" },
        "dumpsys -t 15 window" to { "  mCurrentFocus=Window{1a2b u0 org.lumen.home/org.lumen.home.HomeActivity}\n" },
    )

    private fun projector() = Shell { command, _ ->
        assertWithMessage("only a command that reads").that(Adb.allowed(command)).isTrue()
        asked += command
        answers[command]?.invoke(waited)
    }

    private fun out(name: String = "look") = folder.resolve(name).toFile().also { it.mkdirs() }
    private fun run(scenario: String, vararg args: String, into: File = out()): Map<String, Double> =
        Measure(projector(), into, Io(PrintStream(said, true), PrintStream(told, true))) { waited += it }.run(scenario, args.toList())

    private fun answer(command: String, text: String) { answers[command] = { text } }
    private fun answer(command: String, text: (Long) -> String) { answers[command] = text }
    private val log = "logcat -d -b all -v threadtime -v epoch"

    @Test fun theStartIsReadFromItsOwnSteps() {
        answer("bootstat -p", "Boot events:\n------------\nboot_complete\t24\nabsolute_boot_time\t31\n")
        answer(log, """
            --------- beginning of events
             1798285000.500  700   700 I boot_progress_pms_ready: 14200
             1798285003.500  700   700 I boot_progress_ams_ready: 17200
             1798285006.000  700   760 I boot_progress_enable_screen: 19700
             1798285009.250  700   760 I wm_activity_launch_time: [0,123,org.lumen.home/.HomeActivity,900]
             1798285099.250  700   760 I wm_activity_launch_time: [0,123,org.lumen.home/.HomeActivity,90]
        """.trimIndent())
        assertThat(run("start")).containsExactly("start.zygote", 11.5, "start.odsign_to_zygote", 2.5, "start.packages", 14.2, "start.system", 17.2, "start.screen", 19.7,
            "start.completed", 24.0, "start.home", 22.95, "start.system_server", 1.0)
    }

    /** An hour later the log begins behind the start. What is still known is told, and what is not is no zero. */
    @Test fun aForgottenStartIsNoFastOne() {
        answer(log, " 1798289000.500  700   700 I SomeTag: hello\n")
        assertThat(run("start").keys).containsExactly("start.zygote", "start.odsign_to_zygote", "start.system_server")
        assertThat("$told").contains("the log has forgotten the start")
    }

    private fun memory() {
        answer("cat /proc/meminfo", "MemTotal:        2000000 kB\nMemAvailable:     409600 kB\nSwapTotal:       1000000 kB\nSwapFree:         250000 kB\n")
        answer("cat /proc/pressure/memory", "some avg10=0.10 avg60=1.25 avg300=0.00 total=5\nfull avg10=0.00 avg60=0.75 avg300=0.00 total=2\n")
        answer("ps -A -o PID,RSS,NAME", "  PID    RSS NAME\n    1  10240 init\n  900 204800 org.lumen.projector\n  950 102400 com.film.app\n")
        answer("dumpsys -t 15 media_session", "Sessions Stack - have 0 sessions:\n")
        answer("dumpsys -t 100 meminfo", "Applications Memory Usage (in Kilobytes):\n\nTotal PSS by process:\n    153,600K: org.lumen.projector (pid 900 / activities)\n     51,200K: org.lumen.home (pid 910)\n     10,240K: com.film.app (pid 950)\n\nTotal PSS by OOM adjustment:\n    999,999K: Native\n")
        answer("dumpsys -t 30 activity lru", "  Activities:\n  #12: fg     TOP  LCMN 910:org.lumen.home/u0a1 act:activities\n  Other:\n  #3: cch     CEM  ---- 950:com.film.app/u0a7\n  #2: cch+ 5  CEM  ---- 960:com.other.app/u0a8\n")
        answer("dumpsys -t 30 activity processes", "    mOptRecord: isFrozen=true\n    mOptRecord: isFrozen=false\n")
        answer("dumpsys -t 30 activity settings", "  max_cached_processes=32\n  mCustomizedMaxCachedProcesses=10\n  CUR_MAX_CACHED_PROCESSES=10\n")
        answer("date +%FT%T", "2026-12-26T12:00:00\n")
        answer("cat /proc/uptime", "3600.55 7000.00\n")
        fun exit(at: String, name: String, reason: String) = "        ApplicationExitInfo #0:\n          timestamp=$at pid=1 realUid=10070 user=0\n          process=$name reason=$reason status=0\n"
        answer("dumpsys -t 30 activity exit-info", exit("2026-12-26 11:30:00.123", "a.a", "3 (LOW_MEMORY) subreason=0 (UNKNOWN)") + exit("2026-12-26 11:40:00.123", "b.b", "13 (OTHER KILLS BY SYSTEM) subreason=2 (TOO MANY CACHED PROCS)") +
            exit("2026-12-26 11:45:00.123", "c.c", "10 (USER REQUESTED) subreason=0 (UNKNOWN)") + exit("2026-12-26 10:30:00.123", "before.the.start", "3 (LOW_MEMORY) subreason=0 (UNKNOWN)"))
    }

    @Test fun theMemoryAndWhoHoldsIt() {
        memory()
        assertThat(run("memory")).containsExactly("memory.available", 400.0, "memory.swap_used", 75.0, "memory.pressure", 1.25, "memory.processes", 3.0, "memory.lumen", 200.0,
            "memory.app.org.lumen.projector", 150.0, "memory.app.org.lumen.home", 50.0, "memory.app.com.film.app", 10.0, "memory.kept", 2.0, "memory.frozen", 1.0, "memory.kept_most", 10.0, "memory.closed", 2.0)
    }

    /** A projector that closes a list to adb has not none of them. */
    @Test fun whatIsNotAnsweredIsNoZero() {
        memory()
        for (closed in listOf("dumpsys -t 30 activity lru", "dumpsys -t 30 activity processes", "dumpsys -t 30 activity exit-info", "cat /proc/pressure/memory")) answers.remove(closed)
        assertThat(run("memory").keys).containsNoneOf("memory.kept", "memory.frozen", "memory.closed", "memory.pressure")
        assertThat("$told").contains("no answer: dumpsys -t 30 activity lru")
    }

    /** The long question makes a film stutter. */
    @Test fun besideAFilmTheLongQuestionIsNotAsked() {
        memory()
        answer("dumpsys -t 15 media_session", "      state=PlaybackState {state=PLAYING(3), position=1}\n")
        val seen = run("memory")
        assertThat(asked).doesNotContain("dumpsys -t 100 meminfo")
        assertThat(seen["memory.app.org.lumen.projector"]).isEqualTo(200.0)
        assertThat("$told").contains("not to be compared")
    }

    @Test fun whatRunsWhileNobodyTouchesIt() {
        answer("cat /proc/stat") { if (it == 0L) "cpu  100 0 100 800 0 0 0 0 0 0\ncpu0 1 1 1 1 1 1 1 1\nctxt 1000\nprocesses 5000\n" else "cpu  150 0 150 1700 0 0 0 0 0 0\nctxt 61000\nprocesses 5370\n" }
        answer("cat /proc/vmstat") { "nr_free_pages 5\npswpin ${100 + it}\npswpout 7\n" }
        answer("cat /proc/uptime") { "${1000 + it}.00 1.00\n" }
        answer("ps -A -o PID,TIME+,NAME") { if (it == 0L) "  PID   TIME+ NAME\n  700  1:00.00 system_server\n  800  0:10.00 logd\n" else "  PID   TIME+ NAME\n  700  1:06.00 system_server\n  800  0:10.06 logd\n  990  0:03.00 com.new.app\n" }
        assertThat(run("rest", "60")).containsExactly("rest.processor", 10.0, "rest.begun", 370.0, "rest.switches", 1000.0, "rest.swapped_in", 60.0, "rest.app.system_server", 10.0, "rest.app.com.new.app", 5.0)
        assertThat(waited).isEqualTo(60)
    }

    @Test fun theMenuCountsFromTheKey() {
        answer(log, """
             1798285000.000  900   900 I LumenKeys: gear SHORT heard 20 ms after the key
             1798285000.180  900   950 I LumenPanel: drawn 90 ms after it was begun
             1798285010.000  900   950 I LumenPanel: drawn 70 ms after it was begun
             1798285020.000  900   900 I LumenKeys: gear SHORT heard 10 ms after the key
             1798285020.110  900   950 I LumenPanel: drawn 60 ms after it was begun
             1798285040.000  900   900 I LumenKeys: gear LONG heard 10 ms after the key
             1798285060.110  900   950 I LumenPanel: drawn 65 ms after it was begun
        """.trimIndent())
        val seen = run("menu")
        assertThat(seen.keys).containsExactly("menu.opened", "menu.median", "menu.longest")
        assertThat(seen["menu.opened"]).isEqualTo(4.0)
        assertThat(seen.getValue("menu.longest")).isWithin(0.5).of(200.0)       // 180 ms behind a key that was heard after 20
        assertThat(seen.getValue("menu.median")).isWithin(0.5).of(120.0)
        answer(log, "")
        assertThrows<ToolError> { run("menu") }
    }

    @Test fun onlyTheFramesOfTheWalkCount() {
        fun app(drawn: Int, late: Int, took: String) = "** Graphics info for pid 910 [org.lumen.home] **\n\nTotal frames rendered: $drawn\nJanky frames: $late (1.00%)\nJanky frames (legacy): 999 (9.00%)\nHISTOGRAM: $took\nGPU HISTOGRAM: 1ms=5\n"
        answer("dumpsys -t 15 gfxinfo org.lumen.home") { if (it == 0L) app(1000, 100, "5ms=900 40ms=100") else app(1100, 105, "5ms=950 9ms=45 40ms=100 60ms=5") }
        answer("dumpsys -t 30 SurfaceFlinger") { "Total missed frame count: ${7 + it / 10}\n" }
        answer("dumpsys -t 15 SurfaceFlinger --list", "org.lumen.home/org.lumen.home.HomeActivity#12\n")
        assertThat(run("frames")).containsExactly("frames.drawn", 100.0, "frames.late", 5.0, "frames.half", 5.0, "frames.most", 9.0, "frames.worst", 60.0, "frames.missed", 2.0)
        assertThat(waited).isEqualTo(20)
    }

    @Test fun aVideoIsCountedByThePicturesThatWereSeen() {
        val film = "SurfaceView[com.film.app/com.film.app.Player]@0(BLAST)#99"
        answer("dumpsys -t 15 SurfaceFlinger --list", "com.film.app/com.film.app.Player#98\nBackground for $film\nRequestedLayerState{$film parentId=97 z=-2}\nSurfaceView[com.old.app/a]@0(BLAST)#5\n")
        // 24 pictures in a second, and one that stayed three times as long. The answer has the last 48, and one that is not on screen yet.
        fun at(picture: Int) = 5_000_000_000L + (picture + if (picture > 100) 2 else 0) * 41_666_667L
        answer("dumpsys -t 15 SurfaceFlinger --latency '$film'") { now -> "16666667\n0\t0\t0\n" + (0 until 48).joinToString("") { (now.toInt() * 24 + it).let { picture -> "1\t${at(picture)}\t2\n" } } + "1\t${Long.MAX_VALUE}\t2\n" }
        answer("dumpsys -t 15 SurfaceFlinger --latency 'SurfaceView[com.old.app/a]@0(BLAST)#5'", "16666667\n1\t100\t1\n1\t200\t1\n1\t300\t1\n")
        val seen = run("video", "10")
        assertThat(seen.getValue("video.screen")).isWithin(0.1).of(60.0)
        assertThat(seen.getValue("video.rate")).isWithin(0.3).of(23.8)
        assertThat(seen.getValue("video.longest")).isWithin(0.5).of(125.0)
        answer("dumpsys -t 15 SurfaceFlinger --list", "org.lumen.tvinput/org.lumen.tvinput.PassthroughActivity#12\n")
        assertThat(assertThrows<ToolError> { run("video") }).hasMessageThat().contains("Signal info")
    }

    @Test fun twoLooksSayWhatIsWorse() {
        memory()
        run("memory", into = out("before"))
        answer("cat /proc/meminfo", "MemTotal:        2000000 kB\nMemAvailable:     819200 kB\nSwapTotal:       1000000 kB\nSwapFree:         700000 kB\n")
        answer("dumpsys -t 100 meminfo", "Total PSS by process:\n    256,000K: org.lumen.projector (pid 900)\n     52,000K: org.lumen.home (pid 910)\n\n")
        run("memory", into = out("after"))
        fun tool(vararg args: String): Pair<Int, String> { said.reset(); return Measure.main(args.toList(), Io(PrintStream(said, true), PrintStream(told, true))) { projector() } to "$said" }
        val (code, table) = tool("compare", "${out("before")}", "${out("after")}")
        fun row(name: String) = table.lines().single { it.startsWith("$name ") }.split(Regex(" {2,}"))
        assertThat(code).isEqualTo(1)
        assertThat(row("memory.available").subList(1, 5)).containsExactly("400", "800", "MB", "better").inOrder()
        assertThat(row("memory.app.org.lumen.projector").subList(1, 5)).containsExactly("150", "250", "MB", "WORSE").inOrder()
        assertThat(row("memory.app.org.lumen.home")[4]).isEqualTo("same")
        assertThat(row("memory.app.com.film.app")[4]).isEqualTo("only one of them")
        val (alone, one) = tool("show", "${out("before")}")
        assertThat(alone).isEqualTo(1)                          // 400 MB is less than an app may find
        assertThat(one.lines().single { it.startsWith("memory.available ") }).contains("FAULT, at least 500")
        assertThrows<UsageError> { tool("look") }
        assertThrows<ToolError> { tool("show", "${out("nothing")}") }
    }

    /** A second scenario stays beside the first, and the same one again takes its place. */
    @Test fun aFolderHoldsOneLook() {
        memory()
        answer(log, " 1798285000.500  700   700 I LumenPanel: drawn 90 ms after it was begun\n")
        run("memory")
        run("menu")
        answer("dumpsys -t 100 meminfo", "Total PSS by process:\n    1,024K: org.lumen.home (pid 910)\n\n")
        run("memory")
        assertThat(Measure.read(out().resolve("measure.tsv"))).containsAtLeast("menu.opened", 1.0, "memory.lumen", 1.0)
        assertThat(Measure.read(out().resolve("measure.tsv"))).doesNotContainKey("memory.app.org.lumen.projector")
    }

    @Test fun nothingThatChangesAProjectorGoesToIt() {
        for (command in listOf("input keyevent 4", "settings put global a 1", "service call gmpf 1", "dumpsys -t 15 gfxinfo org.lumen.home reset", "am start -W a/.b", "getprop; reboot", "cmd dreams stop-dreaming",
            "dumpsys -t 15 SurfaceFlinger --latency 'a'; reboot '", "dumpsys -t 15 SurfaceFlinger --latency-clear")) assertWithMessage(command).that(Adb.allowed(command)).isFalse()
    }
}
