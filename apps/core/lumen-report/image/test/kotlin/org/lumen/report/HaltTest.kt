// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * The power goes off, and init cannot unmount /data because somebody still uses it: 12 s in place of 4. `lumen_report.sh halt` says who that is, in the part of the log that outlives
 * the restart, and ends it, as init itself does some seconds later.
 */
class HaltTest {
    @AutoClose private val unit = Projector()
    private val script = Tree.file("apps/core/lumen-report/image/lumen_report.sh")
    private val holders = mutableListOf<Process>()
    private var vold = 0.4   // seconds until init has ended it
    private val from = unit.clock

    init {
        mounts(DATA)
        unit.folder("/sys/block")
        unit.program("pidof") { (name) -> if (name == "vold" && unit.clock - from < vold) say("170") else refuse() }
        unit.program("log") { done }
    }

    private fun mounts(vararg lines: String) = unit.write("/proc/mounts", (listOf("/dev/block/dm-3 / ext4 ro 0 0") + lines).joinToString("") { it + "\n" })

    /** A program that runs, with the number that this computer gave it, so that ending it is real. */
    private fun program(name: String, maps: String = "", vararg links: Pair<String, String>): Process = ProcessBuilder("sleep", "300").start().also { process ->
        holders += process
        process(process.pid(), name, maps, *links)
    }
    private fun process(id: Long, name: String, maps: String = "", vararg links: Pair<String, String>) {
        unit.write("/proc/$id/comm", "$name\n")
        unit.write("/proc/$id/maps", maps)
        unit.folder("/proc/$id/fd")
        for ((link, to) in links.toList() + ("fd/0" to "/dev/null")) Files.createSymbolicLink(unit.file("/proc/$id/$link"), Path.of(to))
    }

    private fun halt(): List<String> = try {
        assertThat(unit.run(script, "halt", with = mapOf("LUMEN_REPORT_ROOT" to "${unit.root}")).exit).isEqualTo(0)
        unit.calls("log").onEach { assertThat(it).startsWith("-p w -t lumen-halt ") }.map { it.removePrefix("-p w -t lumen-halt ") }
    } finally {
        holders.forEach { it.destroyForcibly() }
    }
    private fun ended(process: Process) = process.waitFor(5, TimeUnit.SECONDS)

    @Test fun aUsualPowerOffSaysNothingAndEndsNobody() {
        program("gmpf_main", "", "fd/7" to "/data/xgimidisp.db")
        unit.later(1.9) { mounts() }   // init has unmounted it 1.5 s after vold
        assertThat(halt()).isEmpty()
        assertThat(unit.clock - from).isLessThan(2.5)
        assertThat(unit.calls("ls")).isEmpty()
    }

    @Test fun whoHoldsTheDataIsNamedAndEnded() {
        val open = program("gmpf_main", "", "fd/7" to "/data/vendor/tmp/nuififo", "cwd" to "/")
        val mapped = program("player", "7f00-7f10 r--p 00000000 fe:05 9 /system/lib64/libc.so\n7f20-7f30 r--p 00000000 fe:05 77 /data/app/x/base.apk\n")
        val stands = program("server", "", "cwd" to "/data")
        val other = program("lights", "7f00-7f10 r--p 00000000 fe:05 9 /vendor/lib64/libc.so\n", "fd/3" to "/dev/null", "cwd" to "/")
        unit.before = { _, call -> if (call.program == "log" && call.args.last().startsWith("ended")) mounts() }
        val said = halt()
        assertThat(said.first()).isEqualTo("/data is still in use 24 tenths of a second after vold")
        assertThat(said).containsAtLeast("/data is held by gmpf_main (${open.pid()}): open /data/vendor/tmp/nuififo", "/data is held by player (${mapped.pid()}): mapped /data/app/x/base.apk",
            "/data is held by server (${stands.pid()}): cwd /data", "ended gmpf_main (${open.pid()})", "ended player (${mapped.pid()})", "ended server (${stands.pid()})")
        assertThat(said.last()).isEqualTo("/data is free, 2 tenths of a second after the first look")
        assertThat(said.joinToString()).doesNotContain("lights")
        for (one in listOf(open, mapped, stands)) assertThat(ended(one)).isTrue()
    }

    @Test fun nobodyIsEndedWhileInitStillWaitsForItsServices() {
        vold = 3.2
        program("gmpf_main", "", "fd/7" to "/data/xgimidisp.db")
        unit.later(4.6) { mounts() }
        assertThat(halt()).isEmpty()
    }

    @Test fun whatInitNeedsForThePowerOffIsNamedAndStays() {
        val spared = listOf("apexd", "ueventd", "watchdogd", "snapuserd_64", "fsck.f2fs").map { program(it, "", "fd/5" to "/data/apex/active/one.apex") }
        val said = halt()
        assertThat(said.filter { "is held by" in it }).hasSize(2 * spared.size)   // at the first look and at the second
        assertThat(said.none { it.startsWith("ended") }).isTrue()
    }

    @Test fun aMountALoopDeviceAndTheKernelAreToldApart() {
        mounts(DATA, "tmpfs /data/vendor/tmp tmpfs rw 0 0")
        unit.write("/sys/block/loop7/loop/backing_file", "/data/apex/decompressed/com.android.art@1.apex\n")
        unit.write("/sys/block/loop8/loop/backing_file", "/system/apex/com.android.wifi.apex\n")
        assertThat(halt()).containsAtLeast("/data is held by a mount: tmpfs on /data/vendor/tmp", "/data is held by loop7: /data/apex/decompressed")
        unit.forget()
        mounts(DATA)
        unit.file("/sys/block/loop7/loop/backing_file").toFile().delete()
        assertThat(halt()).contains("/data is held by no program, mount or loop device: the kernel itself keeps it")
    }

    @Test fun noNameOfAFileOfTheUserIsSaid() {
        program("player", "", "fd/4" to "/data/media/0/Movies/Our wedding.mkv")
        program("copier", "", "fd/4" to "/data/local/tmp/Our wedding.mkv")
        program("reader", "", "fd/4" to "/data/data/org.example.app/files/Our wedding.mkv")
        val said = halt()
        assertThat(said.joinToString()).doesNotContain("wedding")
        assertThat(said.count { it.endsWith("open /data/media") }).isAtLeast(1)
    }

    @Test fun initStartsItWhenThePowerGoesOffAndLeavesItToTheEnd() {
        val service = Rc(Tree.text("apps/core/lumen-report/image/lumen_report.rc")).services.getValue("lumen_halt")
        assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_report.sh halt")
        assertThat(service.options).containsAtLeast("shutdown critical", "oneshot", "disabled", "user root", "seclabel u:r:su:s0")
    }

    private companion object {
        const val DATA = "/dev/block/mmcblk0p37 /data f2fs rw,nosuid 0 0"
    }
}
