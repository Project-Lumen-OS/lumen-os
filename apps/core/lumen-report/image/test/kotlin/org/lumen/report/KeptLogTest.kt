// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.copyTo
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.random.Random
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.say

/**
 * A projector froze or lost its power, and the next report has to say what was before: `lumen_logkeep.sh` writes the log of this start and of the five before it, clean, within
 * a part of the free space, and a flood of one part of the vendor pushes nothing out.
 */
class KeptLogTest {
    @AutoClose private val unit = Projector()
    private val script = Tree.file("apps/core/lumen-report/image/lumen_logkeep.sh")
    private var free = 20971520
    /** logcat goes on until somebody closes this pipe, as the log does while a projector runs. */
    private val logcat = pipe("logcat")
    private var kernel = ""
    private lateinit var keeper: Projector.Running
    private lateinit var says: FileOutputStream

    init {
        Tree.file("apps/core/lumen-report/image/lumen_scrub.sh").copyTo(unit.write("/system/etc/lumen/lumen_scrub.sh", ""), overwrite = true)
        for (folder in listOf("/data/misc", "/dev", "/sys/fs/pstore")) unit.folder(folder)
        unit.write("/proc/uptime", "120.50 100.00\n")
        memory(3906000)
        unit.write("/data/system/packages.list", "org.lumen.projector 10070 0 /data/user/0/org.lumen.projector default:privapp none\n")
        unit.properties += mapOf("sys.boot_completed" to "1", "sys.boot.reason" to "reboot,test")
        unit.program("logcat") { args -> if ("-d" in args) say("11-28 13:00:00.000  1000  600  600 I SomeTag: helper line") else Answer(file = logcat) }
        unit.program("dmesg") { Answer(out = kernel) }
        unit.program("dumpsys") { args -> say("dumpsys ${args.joinToString(" ")} ok\n  mPsk password=abcd1234secret") }
        unit.program("ps") { say("600 90000 logd\n1200 310000 org.lumen.projector") }
        unit.program("df") { say("Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/block/dm-9 999999999 0 $free 0% /data") }
    }

    private fun pipe(name: String): Path = unit.beside.resolve(name).also { ProcessBuilder("mkfifo", "$it").start().waitFor() }
    private fun memory(kilobytes: Int) = unit.write("/proc/meminfo", "MemTotal:        $kilobytes kB\n")

    /** The projector starts with this [boot] id, and logcat says these [lines]. The keeper has written them when this returns. */
    private fun starts(boot: String, vararg lines: String, with: Map<String, String> = emptyMap()) {
        unit.write("/proc/sys/kernel/random/boot_id", "$boot\n")
        goesOn(*lines, with = with)
    }

    private fun goesOn(vararg lines: String, with: Map<String, String> = emptyMap()) {
        keeper = unit.start(script, with = mapOf("LUMEN_REPORT_ROOT" to "${unit.root}", "LUMEN_LOGKEEP_SYNC_S" to "1", "LUMEN_LOGKEEP_HOUSE_S" to "1", "LUMEN_LOGKEEP_SNAP_FIRST_S" to "1",
            "LUMEN_LOGKEEP_CHUNK" to "65536", "LUMEN_LOGKEEP_CHUNK_SMALL" to "16384") + with)
        says = FileOutputStream(logcat.toFile())
        if (lines.isNotEmpty()) {
            says.write(lines.joinToString("") { it + "\n" }.toByteArray())
            unit.until("the last line is kept") { open("log")?.readText()?.endsWith(lines.last() + "\n") == true }
        }
    }

    /** logcat ends, as when its service starts again. The keeper goes with it, and init starts it anew. */
    private fun ends() {
        says.close()
        unit.until("the last writer has ended") { writer("log") == null }
        unit.pass(3.0)
        keeper.ended()
    }

    private val folders get() = unit.file(KEPT).toFile().list().orEmpty().filter { it.matches(Regex("b\\d{6}")) }.sorted()
    private fun chunks(start: String, stream: String) = unit.file("$KEPT/$start").toFile().list()!!.filter { it.startsWith("$stream.") }.sorted()
    private fun open(stream: String): Path? = folders.lastOrNull()?.let { start -> chunks(start, stream).lastOrNull()?.let { unit.file("$KEPT/$start/$it") } }
    /** Every line of a stream of one start. */
    private fun text(stream: String, start: String = "b000001"): String = chunks(start, stream).joinToString("") { name ->
        unit.file("$KEPT/$start/$name").let { if (name.endsWith(".gz")) GZIPInputStream(it.inputStream()).reader().readText() else it.readText() }
    }
    private fun lines(stream: String, start: String = "b000001") = text(stream, start).lines().filter { it.isNotEmpty() }
    private fun budget(key: String) = Regex("(?m)^$key=(.*)$").find(unit.read("$KEPT/budget.txt"))!!.groupValues[1].toInt()
    private fun mode(path: String) = PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file(path)))
    private fun writer(stream: String): ProcessHandle? = unit.read("$KEPT/.wpid.$stream").trim().toLongOrNull()?.let { ProcessHandle.of(it).orElse(null) }?.takeIf { it.isAlive }

    /** Ten minutes of a projector: a flood while it starts, the same flood later, a crash, and what is personal in it. */
    private fun day(): Array<String> = buildList {
        fun many(count: Int, form: (Int) -> String) = repeat(count) { add(form(it)) }
        add("--------- beginning of main")
        many(700) { "11-28 10:00:%02d.%03d  1000  500  500 I Motion_det_ctl: frame %d".format(it % 60, it, it) }
        many(60) { "11-28 10:01:%02d.000  1000  600  600 I SomeTag: line %d".format(it, it) }
        // one for each rule of the scrub, behind its first quick look at the line
        listOf("password=hunter2 mail $MAIL", "to bob@" + "mail.ru", "{\"password\": \"hunter3\"}", "password  =  hunter4", "sessionid=sess77", "token url /a;sid=sid55")
            .forEachIndexed { at, text -> add("11-28 10:02:00.${at}00  1010  700  700 I wpa_supplicant: $text") }
        many(1000) { "11-28 10:04:%02d.%03d  1000  500  500 I Motion_det_ctl: frame %d".format(it % 60, it, it) }
        many(700) { "11-28 10:04:%02d.600  1000  900  900 X Bogus: not a level %d".format(it % 60, it) }   // no line of logcat, so it has no tag
        many(700) { "11-28 10:04:%02d.500  1000  800  800 I ActivityManager: am line %d".format(it % 60, it) }
        many(5) { "11-28 10:04:30.000  1000  900  900 E VendorThing: error $it" }
        add("--------- switch to crash")
        many(700) { "11-28 10:04:40.000 u0_a77 1200 1200 E SomeCrash: frame $it" }
        add("--------- switch to main")
        add("11-28 10:05:00.000  1000  600  600 I SomeTag: the last line")
    }.toTypedArray()

    @Test fun aDayIsKeptCleanInChunksAndTheFloodOfOnePartIsCut() {
        kernel = "[    1.000000] init: kernel line 1\n[    3.000000] init: kernel line 3\n[    5.000000] wlan: psk=secretpsk1\n"
        starts("aaaa-1111", *day())
        unit.pass(4.0)
        assertThat(folders).containsExactly("b000001")
        assertThat(unit.read("$KEPT/seq")).isEqualTo("1\n")
        assertThat(unit.lines("$KEPT/b000001/info.txt")).containsAtLeast("boot_id=aaaa-1111", "boot_completed_uptime=120.50")
        assertThat(mode(KEPT) to mode("$KEPT/b000001")).isEqualTo("rwx--x--x" to "rwx------")
        assertThat(unit.calls("logcat")).containsExactly("-b main,system,events,crash,radio -D -v threadtime -v uid")

        val logs = chunks("b000001", "log")
        assertThat(logs.size).isAtLeast(3)
        assertThat(logs.dropLast(1).all { it.endsWith(".txt.gz") } && logs.last().endsWith(".txt")).isTrue()   // whole ones are packed, the open one is not
        assertThat(unit.file("$KEPT/b000001").toFile().list()!!.filter { it.endsWith(".part") }).isEmpty()
        assertThat(unit.calls("sync").any { it.matches(Regex("-d .*/log\\.0000.*")) }).isTrue()

        val log = lines("log")
        fun count(text: String) = log.count { it.contains(Regex(text)) }
        assertThat(count("10:00:.* Motion_det_ctl")).isEqualTo(700)            // the start itself is a flood, and it is kept
        assertThat(count("10:04:.* I Motion_det_ctl")).isEqualTo(600)
        assertThat(log.any { it.endsWith("W lumen-logkeep: Motion_det_ctl: 400 more lines in that minute left out (over 600)") }).isTrue()
        for (never in listOf("ActivityManager: am line", "SomeCrash", "X Bogus: not a level")) assertWithMessage(never).that(count(never)).isEqualTo(700)
        assertThat(log).contains("--------- switch to crash")
        assertThat(log.last()).endsWith("the last line")

        val all = text("log")
        for (value in listOf("hunter", MAIL, "bob@mail", "sess77", "sid55")) assertWithMessage(value).that(all).doesNotContain(value)
        for (text in listOf("password=<secret>", "to <email>\n", "{\"password\": <secret>}", "password  =  <secret>\n", "sessionid=<secret>\n", ";sid=<secret>\n")) assertWithMessage(text).that(all).contains(text)

        val important = lines("imp")
        assertThat(important.count { "am line" in it } to important.count { "SomeCrash" in it }).isEqualTo(700 to 700)
        assertThat(important.any { "E VendorThing" in it } && important.any { "lumen-logkeep: Motion" in it }).isTrue()
        assertThat(important.none { "I Motion_det_ctl" in it || "SomeTag" in it }).isTrue()
        assertThat(text("kernel")).contains("kernel line 3")
        assertThat(text("kernel")).doesNotContain("secretpsk1")
        unit.until("each service is asked once") { " memory =====" in text("snap") && text("snap").endsWith("\n\n") }
        for (service in listOf("hdmi_control", "audio", "power", "input")) assertThat(text("snap")).contains("dumpsys $service =====")
        assertThat(text("snap")).endsWith("memory =====\nMemTotal:        3906000 kB\n1200 310000 org.lumen.projector\n600 90000 logd\n\n")
        assertThat(text("snap")).doesNotContain("abcd1234secret")
    }

    /** The writer knows the head of most lines again without reading it whole. One that differs in a single place is no line of logcat, and nothing is left out of those. */
    @Test fun aLineThatIsAlmostAsLogcatPrintsItIsNotCounted() {
        val whole = "11-28 10:05:01.11%d  1000  500  500 I Flood: line"
        val odd = listOf("11-28 10:05:01.1x%d  1000  500  500 I Flood: line", "11-28 10;05:01.11%d  1000  500  500 I Flood: line", "11-28 10:05:01.11%d  1000  5o0  500 I Flood: line",
            "11-28 10:05:01.11%d  1000  500  500 i Flood: line", "11-28 10:05:01.11%d  1000  500  500 IFlood: line")
        starts("boot", *(1..4).map { "11-28 10:0$it:00.000  1000  500  500 I Other: a minute" }.toTypedArray(), *(0..8).flatMap { n -> (listOf(whole) + odd).map { it.format(n) } }.toTypedArray(),
            "11-28 10:05:02.000  1000  500  500 I Other: the end", with = mapOf("LUMEN_LOGKEEP_TAG_CAP" to "3"))
        val kept = lines("log")
        assertThat(kept.count { it.matches(Regex(".*\\.11\\d  1000  500  500 I Flood: line")) && ";" !in it }).isEqualTo(3)
        for (form in odd) assertWithMessage(form).that(kept).containsAtLeastElementsIn((0..8).map { form.format(it) })
    }

    @Test fun aKeeperThatStartsAgainGoesOnBehindItsLastLine() {
        kernel = "[    1.000000] init: kernel line 1\n[    3.000000] init: kernel line 3\n"
        starts("aaaa-1111", "11-28 10:05:00.000  1000  600  600 I SomeTag: the last line")
        unit.until("the kernel is kept") { "kernel line 3" in text("kernel") }
        ends()
        unit.forget()
        kernel += "[    6.000000] init: kernel line 6\n"   // the kernel tells everything again
        goesOn("11-28 10:06:00.000  1000  600  600 I SomeTag: after the restart")
        assertThat(folders).hasSize(1)
        assertThat(unit.calls("logcat").single()).endsWith(" -T 11-28 10:05:00.000")
        unit.until("the kernel goes on") { "kernel line 6" in text("kernel") }
        assertThat(lines("kernel").count { "kernel line 3" in it }).isEqualTo(1)
        assertThat(lines("log").map { it.substringAfter(": ") }).containsExactly("the last line", "after the restart").inOrder()
    }

    @Test fun theLastSixStartsStayAndEachKnowsHowItEnded() {
        for (start in 1..7) {
            // what the kernel wrote when the second one ended hard, which the third one finds
            if (start == 3) unit.write("/sys/fs/pstore/console-ramoops-0", "[ 9.9] panic: the console of a hard stop, mail $MAIL\n")
            starts("boot-$start", "11-28 11:00:00.000  1000  600  600 I SomeTag: start $start")
            unit.pass(2.0)
            ends()
            unit.file("/sys/fs/pstore/console-ramoops-0").toFile().delete()
        }
        assertThat(folders).containsExactlyElementsIn((2..7).map { "b00000$it" }).inOrder()
        assertThat(unit.read("$KEPT/seq")).isEqualTo("7\n")
        assertThat(unit.read("$KEPT/b000002/pstore/console-ramoops-0.txt")).isEqualTo("[ 9.9] panic: the console of a hard stop, mail <email>\n")
        assertThat(unit.has("$KEPT/b000003/pstore")).isFalse()
        assertThat(unit.lines("$KEPT/b000006/info.txt")).contains("next_boot_reason=reboot,test")
        assertThat(unit.read("$KEPT/b000007/info.txt")).doesNotContain("next_boot_reason")
        assertThat(text("log", "b000005")).contains("start 5")
    }

    // ---- how a start ended

    /** One start: what it finds of the kernel log in [memory], what its own kernel [says], and for how many seconds Android was [silent] before the end. */
    private fun start(number: Int, memory: ByteArray? = null, says: String = "[    9.000000] usb 1-1: new device\n", silent: Int = 0) {
        val console = "/sys/fs/pstore/console-ramoops-0"
        if (memory != null) unit.write(console, memory)
        kernel = says
        starts("boot-$number", "11-28 11:00:00.000  1000  600  600 I SomeTag: start $number")
        unit.until("the kernel is kept") { text("kernel", folders.last()).endsWith(says) }
        unit.pass(2.0)
        ends()
        unit.file(console).toFile().delete()
        open("log")!!.toFile().let { it.setLastModified(it.lastModified() - silent * 1000L) }
    }

    /** What the next start wrote down about start [number]. */
    private fun ended(number: Int) = unit.lines("$KEPT/ends.txt").single { it.startsWith("boot-$number ") }.substringAfter(' ')

    private val whole = "[    0.000000] clk: we have : PM\n".repeat(300)

    /** One start after the other, and what the next one says about the end of each. A log of the kernel in memory outlives every warm start, and nothing outlives the plug. */
    @Test fun eachStartIsKnownToHaveLostItsPowerOrNot() {
        val broken = Random(7).nextBytes(3000) + whole.toByteArray()
        start(1)
        start(2)
        assertThat(ended(1)).isEqualTo("unknown")                       // this projector has not shown yet that it can
        start(3, whole.toByteArray())
        assertThat(ended(2)).isEqualTo("kept")
        start(4, says = "[    9.000000] PM: suspend entry (deep)\n[   12.000000] PM: suspend exit\n")
        assertThat(ended(3)).isEqualTo("power")
        start(5, broken, says = "[    9.000000] PM: suspend exit\n[   12.000000] PM: suspend entry (deep)\n[   12.010000] Filesystems sync: 0.003 seconds\n")
        assertThat(ended(4)).isEqualTo("power")                         // it woke up, and memory without power for a moment is broken
        start(6, silent = 90)
        assertThat(ended(5)).isEqualTo("asleep")
        start(7)
        assertThat(ended(6)).isEqualTo("silent")                        // Android froze, and the plug came later
        assertThat(ended(3)).isEqualTo("power")                         // the older ones are still known
        assertThat(mode("$KEPT/ends.txt")).isEqualTo("rw-r-----")
        assertThat(unit.calls("chown")).contains("0:10070 ${unit.root}$KEPT/ends.txt.new")
        assertThat(unit.lines("$KEPT/b000006/info.txt")).contains("end=silent")
    }

    /** A new installation has seen no log in memory yet. Its first pulled plug was reported as a fault, because nobody asked the kernel whether it keeps one. */
    @Test fun theFirstPlugOfANewInstallationIsKnownToo() {
        unit.write("/proc/consoles", "ramoops-1            -W- (E  p a)\nttyS0                -W- (EC p a)    4:64\n")
        start(1)
        start(2, silent = 90)
        assertThat(ended(1)).isEqualTo("power")
        start(3)
        assertThat(ended(2)).isEqualTo("silent")            // it froze, and then somebody pulled the plug
        start(4, whole.toByteArray())
        assertThat(ended(3)).isEqualTo("kept")              // a freeze or a panic that restarted it by itself
    }

    /** The projector says that its memory keeps the log, and a restart from the menu shows that it does not. Then a missing log is no plug, and a freeze stays a freeze. */
    @Test fun aKernelThatDoesNotKeepItsWordIsNotBelieved() {
        unit.write("/proc/consoles", "pstore-1             -W- (E  p  )\n")
        start(1)
        unit.properties["sys.boot.reason.last"] = "reboot,userrequested"
        start(2)
        unit.properties["sys.boot.reason.last"] = "reboot"
        start(3)
        assertThat(ended(2)).isEqualTo("unknown")
        start(4, whole.toByteArray())
        start(5)
        assertThat(ended(4)).isEqualTo("power")             // it was only that one restart: here is such a log
    }

    /** Without any log in memory, as on the Play 6: what Android and the kernel wrote themselves still tells a sleep and a freeze. */
    @Test fun aSleepAndAFreezeAreSeenWithoutALogInMemory() {
        unit.write("/proc/consoles", "ttyS0                -W- (EC p a)    4:64\n")
        start(1, says = "[   12.000000] PM: suspend entry (deep)\n")
        start(2, silent = 90)
        assertThat(ended(1)).isEqualTo("asleep")
        start(3)
        assertThat(ended(2)).isEqualTo("silent")
        start(4)
        assertThat(ended(3)).isEqualTo("unknown")
    }

    @Test fun aPanicBelongsToOneStart() {
        for (start in 1..4) {
            if (start == 2) unit.write("/sys/fs/pstore/dmesg-ramoops-0", "Panic#1 Part1\n")   // it stays in memory until the plug is pulled
            unit.write("/sys/fs/pstore/console-ramoops-0", "[ $start.0] reboot: Power down\n")
            starts("boot-$start", "11-28 11:00:00.000  1000  600  600 I SomeTag: start $start")
            ends()
        }
        assertThat(unit.has("$KEPT/b000001/pstore/dmesg-ramoops-0.txt")).isTrue()
        for (later in 2..3) assertThat(unit.file("$KEPT/b00000$later/pstore").toFile().list()!!.toList()).containsExactly("console-ramoops-0.txt")
    }

    /** Android writes the stacks of system_server beside those of the app only when the projector is on for ten minutes. */
    @Test fun whenAnAppOfOursHangsSystemServerSaysWhatItDoes() {
        unit.program("pidof") { say("868") }
        unit.program("debuggerd") { say("----- pid 868 at 2026-12-18 16:05:16 -----\nCmd line: system_server\n  at com.android.server.audio.AudioService.isStreamMute\n  ssid=Anna's Home 5G") }
        fun hangs(app: String, number: Int) = "12-18 16:05:16.%03d  1000   868  1000 I am_anr  : [0,7412,$app,952647245,Input dispatching timed out]".format(number)
        starts("boot", hangs("com.example.player", 1))
        assertThat(unit.calls("debuggerd")).isEmpty()
        for (time in 1..5) {
            says.write((hangs("org.lumen.projector", time + 1) + "\n").toByteArray())
            unit.until("the stacks are kept") { chunks("b000001", "anr").size >= minOf(time, 3) && !unit.has("$KEPT/b000001/.anr") }
        }
        unit.pass(2.0)
        assertThat(chunks("b000001", "anr").map { it.substringBeforeLast(".txt") }).containsExactly("anr.000001", "anr.000002", "anr.000003")   // a loop of them is no reason to go on
        assertThat(unit.calls("debuggerd").distinct()).containsExactly("-j 868")
        assertThat(text("anr")).contains("AudioService.isStreamMute")
        assertThat(text("anr")).doesNotContain("Home")
    }

    @Test fun theyTakeAPartOfTheFreeSpace() {
        fun cap(free: Int, live: Boolean = false, memory: Int = 3906000, low: Boolean = false): Int {
            this.free = free
            unit.properties += mapOf("ro.gsid.image_running" to if (live) "1" else "0", "ro.config.low_ram" to "$low")
            memory(memory)
            starts("boot")
            return budget("cap_kib").also { ends() }
        }
        assertThat(cap(20971520)).isIn(2097152..2105000)               // a tenth
        assertThat(cap(104857600)).isEqualTo(5 shl 20)                 // at most 5 GiB
        assertThat(cap(31457280, live = true)).isEqualTo(1 shl 20)     // Lumen OS Live: at most 1 GiB
        assertThat(cap(10485760, live = true)).isIn(524288..530000)    // and a twentieth
        assertThat(cap(104857600, memory = 1900000)).isEqualTo(5 shl 19)
        assertThat(cap(104857600, low = true)).isEqualTo(5 shl 19)
        assertThat(cap(1050000)).isEqualTo(16384)                      // the rest belongs to the user
    }

    @Test fun whatIsTooMuchGoesFromTheMiddleOfTheOldestStarts() {
        free = 1000000
        fun chunk(start: Int, name: String, size: Int) = unit.write("$KEPT/b00000$start/$name.txt.gz", Random(start).nextBytes(size))
        for (start in 1..3) {
            unit.write("$KEPT/b00000$start/info.txt", "start=$start\nboot_id=${if (start == 3) "now" else "old-$start"}\n")
            for (at in 1..10) chunk(start, "log.%06d".format(at), 1 shl 20)
            for (at in 1..2) chunk(start, "imp.%06d".format(at), 1 shl 18)
        }
        unit.write("$KEPT/seq", "3\n")
        starts("now", "11-28 12:00:00.000  1000  600  600 I SomeTag: x")
        unit.pass(2.0)
        assertThat(budget("cap_kib")).isEqualTo(16384)
        assertThat(unit.file(KEPT).toFile().walk().filter { it.isFile }.sumOf { it.length() }).isAtMost(16700L shl 10)
        fun there(start: Int) = (1..10).filter { unit.has("$KEPT/b00000$start/log.%06d.txt.gz".format(it)) }
        assertThat(there(1)).containsExactly(1, 2, 9, 10)          // their middle goes first
        assertThat(there(2)).containsExactly(1, 2, 9, 10)
        assertThat(there(3)).containsAtLeast(1, 2, 8, 9, 10)       // then that of this start, the oldest first
        assertThat(there(3)).doesNotContain(3)
        assertThat(unit.has("$KEPT/b000001/info.txt") && unit.has("$KEPT/b000002/imp.000001.txt.gz")).isTrue()
    }

    /** Each line is in its file as soon as it is said, so a cut of the power loses none of them. */
    @Test fun aHardEndLosesNoLine() {
        starts("cut", *Array(500) { "11-28 13:00:00.%03d  1000  600  600 I SomeTag: cut line %d".format(it, it) })
        writer("log")!!.destroyForcibly()
        keeper.signal("KILL")
        assertThat(lines("log").map { it.substringAfterLast(' ').toInt() }).isEqualTo((0..499).toList())
    }

    @Test fun aReportTakesThemAlongWithoutACopy() {
        starts("boot", "11-28 13:00:00.000  1000  600  600 I SomeTag: x")
        ends()
        val packed = unit.file("$KEPT/b000001/log.000000.txt.gz").also { file -> GZIPOutputStream(file.outputStream()).use { it.write("old\n".toByteArray()) } }
        var given = emptyList<String>()
        var links = 0
        unit.program("setprop") { (name, value) ->
            unit.properties[name] = value
            if (value == "tok-1 ok") {
                given = unit.lines("/dev/lumen_report/persist.txt")
                assertThat(mode("$KEPT/export")).isEqualTo("rwxr-x---")
                assertThat(mode("$KEPT/export/b000001.log.000000.txt.gz")).isEqualTo("rw-r-----")
                links = Files.getAttribute(packed, "unix:nlink") as Int
                unit.properties["sys.lumen.report.ack"] = "tok-1"
            }
            done
        }
        unit.properties["sys.lumen.report.req"] = "tok-1"
        unit.start(Tree.file("apps/core/lumen-report/image/lumen_report.sh"), with = mapOf("LUMEN_REPORT_ROOT" to "${unit.root}")).ended()
        assertThat(unit.properties["sys.lumen.report.done"]).isEqualTo("tok-1 ok")
        assertThat(given).contains("b000001.log.000000.txt.gz ${packed.readBytes().size}")
        assertThat(given.map { it.substringBefore(' ') }).containsAtLeast("b000001.info.txt", "budget.txt")
        assertThat(links).isEqualTo(2)
        assertThat(unit.has("$KEPT/export")).isFalse()
        assertThat(packed.exists()).isTrue()
    }

    @Test fun whoeverTurnsItOffKeepsNothing() {
        unit.properties["persist.lumen.logkeep"] = "off"
        unit.start(script, with = mapOf("LUMEN_REPORT_ROOT" to "${unit.root}"))
        unit.pass(100_000.0)
        assertThat(unit.has(KEPT)).isFalse()
    }

    /** awk of Android grows with every line that it compares, so no writer lives long. The next one goes on from what it hands over. */
    @Test fun manyWritersWriteWhatOneWriterWrites() {
        val kept = listOf("37", "100000").map { lines ->
            kernel = (1..100).joinToString("") { "[  %3d.000000] init: kernel line %d\n".format(it, it) }
            starts("boot", *day(), with = mapOf("LUMEN_LOGKEEP_ROTATE" to lines))
            val handedOver = unit.has("$KEPT/.wstate.log")
            assertThat(handedOver).isEqualTo(lines == "37")
            ends()
            listOf("log", "imp", "kernel").map(::text).also { unit.file(KEPT).toFile().deleteRecursively() }
        }
        assertThat(kept[0]).isEqualTo(kept[1])
        assertThat(kept[0][0].lines().size).isGreaterThan(2000)
        assertThat(kept[0][0]).contains("Motion_det_ctl: 400 more lines")   // a minute is counted over all of its writers
    }

    /** The camera, the network and the sticks go with it, and a report has only the two ends of a long log of the kernel. */
    @Test fun whatTheKernelSaysOfADyingUsbControllerStandsInTheLogToo() {
        kernel = "[ 3553.100000] usb 1-3: USB disconnect, device number 3\n" +
            "[ 3553.942263] xhci-mtk 1c7a0000.xhci: xHCI host controller not responding, assume dead\n" +
            "[ 3553.942300] xhci-mtk 1c7a0000.xhci: HC died; cleaning up\n" +
            "[ 3555.000000] xhci-mtk 1c7a0000.xhci: can't setup: -110\n" + "[ 3556.000000] xhci-mtk 1c7a0000.xhci: trying to reset..\n".repeat(100)
        starts("boot", "11-28 14:00:00.000  1000  600  600 I SomeTag: on")
        unit.until("the kernel's lines are kept") { lines("kernel").size == 104 }
        unit.pass(2.0)
        val head = "-p e -t lumen-kernel"
        assertThat(unit.calls("log").take(4)).containsExactly("$head [ 3553.942263] xhci-mtk 1c7a0000.xhci: xHCI host controller not responding, assume dead",
            "$head [ 3553.942300] xhci-mtk 1c7a0000.xhci: HC died; cleaning up", "$head [ 3555.000000] xhci-mtk 1c7a0000.xhci: can t setup: -110",
            "$head [ 3556.000000] xhci-mtk 1c7a0000.xhci: trying to reset..").inOrder()
        assertThat(unit.calls("log")).hasSize(20)                       // a controller that goes on like that does not flood the log
    }

    // ---- the guard of the memory, with made-up numbers for the real processes

    private fun fat(process: Long, parent: Long, kilobytes: Int) = unit.write("/memory/$process/status", "Name:\tawk\nPPid:\t$parent\nVmRSS:\t   $kilobytes kB\n")
    private val warned get() = unit.calls("log")

    private fun guarded(memory: Int, check: (writer: ProcessHandle, relay: ProcessHandle) -> Unit) {
        memory(memory)
        starts("boot", *Array(50) { "11-28 14:00:00.%03d  1000  600  600 I SomeTag: guard line %d".format(it, it) }, with = mapOf("LUMEN_LOGKEEP_PROC" to "${unit.file("/memory")}"))
        writer("log")!!.let { check(it, it.parent().get()) }
    }

    @Test fun aWriterThatGrowsTooFatIsReplacedBehindItsLastLine() = guarded(3906000) { writer, relay ->
        fat(writer.pid(), relay.pid(), 30000)
        fat(relay.pid(), 1, 2000)
        unit.pass(2.0)
        assertThat(warned).isEmpty()
        assertThat(writer.isAlive).isTrue()

        fat(writer.pid(), relay.pid(), 40000)
        unit.pass(3.0)
        assertThat(warned).containsExactly("-p w -t lumen-logkeep log writer at 40000 kB resident, over 32768 kB: restarted after its last kept line")
        assertThat(writer.isAlive || relay.isAlive).isFalse()
        assertThat(unit.calls("logcat").last()).endsWith(" -T 11-28 14:00:00.049")
        // the first logcat ends at its next line, and the second one goes on
        unit.until("there is a new writer") { says.write("11-28 14:00:01.000  1000  600  600 I SomeTag: more\n".toByteArray()); writer("log").let { it != null && it != writer } }
        assertThat(keeper.goesOn).isTrue()
    }

    @Test fun onAProjectorWithLittleMemoryTheLimitIsHalfAndTheOneThatFeedsItCountsToo() = guarded(1900000) { _, relay ->
        fat(relay.pid(), 1, 20000)
        unit.pass(3.0)
        assertThat(warned.first()).startsWith("-p w -t lumen-logkeep log relay at 20000 kB resident, over 16384 kB")
    }

    @Test fun aProcessOfSomebodyElseIsNeverEnded() = guarded(3906000) { _, _ ->
        val other = ProcessBuilder("sleep", "60").start()
        unit.write("$KEPT/.wpid.log", "${other.pid()}\n")   // the number of a writer that has ended, given to another one
        fat(other.pid(), 1, 99999)
        unit.pass(2.0)
        assertThat(other.isAlive).isTrue()
        assertThat(warned).isEmpty()
        other.destroy()
    }

    @Test fun initKeepsItFromTheFirstMomentBehindEverythingElse() {
        val rc = Rc(Tree.text("apps/core/lumen-report/image/lumen_report.rc"))
        assertThat(rc.at("post-fs-data")).containsExactly("mkdir /data/misc/lumen_logs 0711 root root", "start lumen_logkeep").inOrder()
        val service = rc.services.getValue("lumen_logkeep")
        assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_logkeep.sh")
        assertThat(service.options).containsAtLeast("user root", "seclabel u:r:su:s0")
        assertThat(service.options).doesNotContain("oneshot")   // init starts it again
        assertThat(service.options.filter { it.startsWith("oom_score") }).containsExactly("oom_score_adjust 800")
        assertThat(service.options).containsAtLeast("priority 10", "ioprio be 7")   // a start of the projector has the processor and the disk first
    }

    private companion object {
        const val KEPT = "/data/misc/lumen_logs"
        const val MAIL = "anna.k" + "@" + "example.org"
    }
}
