// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteExisting
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/**
 * The panel about the signal asks the HDMI receiver (lumen_hdmirx.sh). The receiver answers in the log of the kernel, on one model when somebody reads its node and on another one to the
 * word `help`. Every other word written there would set something in the hardware, so the script writes that one alone, and only when the read gave nothing.
 */
class ReceiverScriptTest {
    private enum class Speaks { AFTER_A_READ, AFTER_HELP, NEVER }

    @AutoClose private val unit = Projector()
    private var speaks = Speaks.AFTER_A_READ
    private var dump = "z9x_hdmirx_ps5_4k60.txt"
    private var read = false
    private var heard: (String) -> String = { it }

    init {
        on("G0082")
        unit.write(NODE, "")
        unit.write("/dev/kmsg", "")
        unit.folder("/dev/lumen_hdmirx")
        uptime("9001.50")
        unit.program("cat") { (file) -> if (file == "${unit.file(NODE)}") Answer().also { read = true } else Answer(file = java.nio.file.Path.of(file)) }
        unit.program("dmesg") {
            val spoken = speaks == Speaks.AFTER_A_READ && read || speaks == Speaks.AFTER_HELP && node == "help"
            Answer(out = "[ 9000.000000] [PQ] PQ_DBG_ERROR old noise\n" + unit.read("/dev/kmsg") + if (spoken) heard(Tree.text("apps/core/lumen-signal/test/fixtures/$dump")) else "")
        }
    }

    private fun on(model: String, models: String = model, has: String? = "yes") {
        unit.properties += mapOf("ro.boot.xgimi.modelname" to model, "ro.lumen.models" to models)
        if (has == null) unit.properties.remove(HAS) else unit.properties[HAS] = has
    }

    private fun uptime(seconds: String) = unit.write("/proc/uptime", "$seconds 100.00\n")
    private val node get() = unit.read(NODE)
    private val info get() = unit.lines(INFO)

    private fun run() = unit.run(Tree.file("apps/core/lumen-signal/image/lumen_hdmirx.sh"), with = mapOf("LUMEN_HDMIRX_ROOT" to "${unit.root}"))

    /** The app asks: the answer without its token. */
    private fun ask(token: String): String? {
        unit.properties[REQUEST] = token
        run()
        return unit.properties[ANSWER]?.also { assertThat(it).startsWith("$token ") }?.removePrefix("$token ")
    }

    private fun nothingAsked() {
        assertThat(read).isFalse()
        assertThat(node).isEmpty()
    }

    @Test fun aReadIsEnoughOnTheZ9xAndNothingIsWritten() {
        assertThat(ask("abc-1")).isEqualTo("ok")
        assertThat(node).isEmpty()
        assertThat(info.take(2)).containsExactly("token abc-1", "trigger read").inOrder()
        assertThat(info).containsAtLeast("Color space RGB444", "Color depth 12bit")
        for (line in listOf("AVI packet Byte 3: 0x61.*", "SPD packet Byte 0: 0x53 *", "SPD packet Byte 24: 0x8 *", "u8FRLRate +4 +is +FRL_8G_4L *")) assertWithMessage(line).that(info.any { it.matches(Regex(line)) }).isTrue()
        onlyWhatThePanelShows()
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file(INFO)))).isEqualTo("rw-r--r--")
    }

    /** No row of the EDID, nothing about HDCP, no other driver and no time. The app reads the same out of it as out of the whole log. */
    private fun onlyWhatThePanelShows() {
        assertThat(info.filter { Regex("^[0-9A-F]{2}: |HDCP|PQ_DBG|avc:|UTPA_INFO|MUTEX_INFO|MI3_ERR|^\\[").containsMatchIn(it) }).isEmpty()
        assertThat("${HdmiRxInfo.parse(unit.read(INFO))}").isEqualTo("${HdmiRxInfo.parse(Tree.text("apps/core/lumen-signal/test/fixtures/$dump"))}")
    }

    @Test fun soItIsOnTheThreeModelsOfTheHb() {
        dump = "hb_hdmirx_yuv420_4k60.txt"
        for (model in listOf("G0130", "G0148", "G0118")) {
            on(model, models = "G0130 G0148 G0118")
            unit.file("/dev/lumen_hdmirx/last").toFile().delete()
            assertThat(ask("hb-${model.lowercase()}")).isEqualTo("ok")
            assertThat(node).isEmpty()
            assertThat(info).containsAtLeast("trigger read", "Color space YUV420", "Color depth not indicated or default as 8bit", "HDE: 1920  VDE: 2160")
            for (line in listOf("u8Colordepth +10-bit", "HDR packet Byte 3: 0xd *", "HDR packet Byte 27: 0x0 *", "u8FRLRate +9 +is +LEGACY_20 *")) assertWithMessage(line).that(info.any { it.matches(Regex(line)) }).isTrue()
            onlyWhatThePanelShows()
        }
    }

    @Test fun aReceiverThatSaysNothingToAReadIsAskedForHelp() {
        speaks = Speaks.AFTER_HELP
        assertThat(ask("def-1")).isEqualTo("ok")
        assertThat(node).isEqualTo("help")   // these four letters, and no end of a line
        assertThat(info).contains("trigger help")
    }

    @Test fun aReceiverThatNeverSpeaksIsNotAskedForMore() {
        speaks = Speaks.NEVER
        assertThat(ask("ghi-1")).isEqualTo("none")
        assertThat(node).isEqualTo("help")
    }

    /** One question can stop the picture for a moment. The fastest pace of the panel is one second. */
    @Test fun twoQuestionsHaveATimeBetweenThem() {
        ask("abc-1")
        val before = info
        read = false
        uptime("9002.00")
        assertThat(ask("abc-2")).isEqualTo("busy")
        nothingAsked()
        assertThat(info).isEqualTo(before)
        uptime("9002.45")
        assertThat(ask("abc-3")).isEqualTo("ok")

        uptime("9009.00")
        read = false
        run()   // this request has its answer, and init only looks for a newer one
        nothingAsked()
    }

    /** Nothing comes on [port] of the receiver, and the app wants it written down. */
    private fun look(second: Int, port: Int = 0, change: (String) -> String): List<String> {
        heard = change
        uptime("$second.00")
        assertThat(ask("hb-$second-look$port")).isEqualTo("ok")
        return unit.lines(PORTS)
    }

    private fun silent(log: String) = log.replace("Input clock stable", "Input clock unstable")
    private fun unplugged(log: String) = silent(log).replace("5V cable detected: 1", "5V cable detected: 0")

    /** What a source without a picture could read, for the problem report. The md5 is that of the vendor's file. */
    @Test fun aSilentPortIsWrittenDownForTheReport() {
        dump = "hb_hdmirx_yuv420_4k60.txt"
        assertThat(look(9010, change = ::silent)).containsExactly(
            "asked at 9010 s of uptime, nothing comes on port 0, hb-9010-look0",
            "port 0: 5 V 1, clock unstable, EDID HDMI 2.0, 256 bytes, md5 4a53662e60c6a7956565d64b0dab5f08",
            "port 1: 5 V 1, clock unstable, EDID HDMI 2.0, 256 bytes, md5 0ef6a0884917e42310c1eb23119a466b",
            "port 2: 5 V 0, clock unstable, no EDID",
            "port 3: 5 V 0, clock unstable, no EDID",
            "bEnableHPDInvert 0", "u8EARCSupportMode 2", "u8EARCTXConnectState ARC_MODE",
        ).inOrder()
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file(PORTS)))).isEqualTo("rw-r--r--")
        assertWithMessage("the panel gets its lines all the same").that(info).containsAtLeast("token hb-9010-look0", "Color space YUV420")
        assertWithMessage("nothing else is left behind").that(unit.file("/dev/lumen_hdmirx").toFile().list()).asList().containsExactly("info.txt", "last", "ports.txt")
    }

    private fun port0(second: Int, change: (String) -> String) = look(second, change = change).last { it.startsWith("port 0") }.substringAfter("unstable, ")

    @Test fun theEdidIsNamedByItsBlocks() {
        dump = "hb_hdmirx_yuv420_4k60.txt"
        assertThat(port0(9010) { silent(it).replace("D8 5D C4", "00 00 00") }).startsWith("EDID HDMI 1.4, 256 bytes, md5 ")
        // the FreeSync files of the G0147: one block by byte 126, two by the block of the HDMI Forum
        assertThat(port0(9020) { silent(it).replace("08: 02 03 55 F2 57 05 84", "08: 02 03 55 F2 E2 78 02") }).startsWith("EDID HDMI 2.0, 384 bytes, md5 ")
        assertWithMessage("no md5 of a part").that(port0(9030) { log -> silent(log).lines().filterNot { "] 0B: " in it }.joinToString("\n") }).isEqualTo("EDID not read whole")
    }

    /** HDMI is opened once more with the cable out, and then the report is sent. */
    @Test fun whatWasSeenWithTheCableInIsNotCovered() {
        dump = "hb_hdmirx_yuv420_4k60.txt"
        val cable = look(9010, change = ::silent)
        val both = look(9020, change = ::unplugged)
        assertThat(both.take(cable.size)).isEqualTo(cable)
        assertThat(both.drop(cable.size).take(2)).containsExactly(
            "asked at 9020 s of uptime, nothing comes on port 0, hb-9020-look0",
            "port 0: 5 V 0, clock unstable, EDID HDMI 2.0, 256 bytes, md5 4a53662e60c6a7956565d64b0dab5f08").inOrder()

        var all = both
        for (i in 3..21) all = look(9000 + 10 * i, change = ::unplugged)
        val asked = all.filter { it.startsWith("asked at ") }
        assertWithMessage("the last 20").that(asked).hasSize(20)
        assertThat(asked.first()).startsWith("asked at 9020 s")
        assertThat(asked.last()).startsWith("asked at 9210 s")
        assertThat(all).hasSize(20 * cable.size)
    }

    /** On the Z9X with a picture two ports that are no input of the projector read 5 V and no clock. The open panel asks every 1 to 5 s. */
    @Test fun thePanelAndCoreWriteNothingDown() {
        assertThat(unit.has(PORTS)).isFalse()
        assertThat(ask("z9x-1")).isEqualTo("ok")
        assertThat(unit.has(PORTS)).isFalse()
        val before = look(9010, port = 2, change = ::silent)
        assertThat(before.first()).isEqualTo("asked at 9010 s of uptime, nothing comes on port 2, hb-9010-look2")
        for (change in listOf<(String) -> String>({ it }, ::silent, ::unplugged)) {
            heard = change
            uptime("${unit.read("/proc/uptime").substringBefore(".").toInt() + 5}.00")
            assertThat(ask("z9x-${unit.read("/proc/uptime").substringBefore(".")}")).isEqualTo("ok")
            assertThat(unit.lines(PORTS)).isEqualTo(before)
        }
    }

    private fun refused(token: String) {
        assertThat(ask(token)).isEqualTo("refused")
        nothingAsked()
    }

    @Test fun aProjectorWithoutThatNodeIsLeftAlone() {
        on("G0058", has = "no")
        refused("jkl-1")
        on("G0058", has = null)
        refused("jkl-2")
        on("G0082", models = "G0130")
        refused("jkl-3")
        on("", models = "")
        refused("jkl-4")
        on("G0082")
        unit.file(NODE).deleteExisting()
        assertThat(ask("mno-1")).isEqualTo("none")
    }

    @Test fun whatIsNoTokenGetsNoAnswer() {
        for (token in listOf("x;reboot", "abcdefghijklmnopqrstuvwxyz")) {
            assertThat(ask(token)).isNull()
            nothingAsked()
        }
    }

    @Test fun initStartsItAsRootBehindTheStartOfAndroidAlone() {
        val rc = Rc(Tree.text("apps/core/lumen-signal/image/lumen_hdmirx.rc"))
        val init = Init(listOf(rc), mutableMapOf())
        init.set(REQUEST, "a")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        assertThat(init.starts).containsExactly("lumen_hdmirx", "lumen_hdmirx")   // and once more behind its end, for a request that came too late
        assertThat(rc.services.getValue("lumen_hdmirx").command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_hdmirx.sh")
        assertThat(rc.services.getValue("lumen_hdmirx").options).containsAtLeast("user root", "oneshot", "disabled")
    }

    private companion object {
        const val REQUEST = "sys.lumen.hdmirx.req"
        const val ANSWER = "sys.lumen.hdmirx.done"
        const val HAS = "ro.lumen.cap.hdmi_receiver"
        const val NODE = "/proc/utopia_mdb/HDMIRX"
        const val INFO = "/dev/lumen_hdmirx/info.txt"
        const val PORTS = "/dev/lumen_hdmirx/ports.txt"
    }
}
