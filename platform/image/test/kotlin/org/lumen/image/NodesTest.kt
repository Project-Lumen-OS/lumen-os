// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.moveTo
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * A new Lumen Core writes a value into a node of the kernel or a property of Lumen OS through lumen_nodes.sh. Three walls stand before it: the request is that of Lumen
 * Core, the package of Core names the node, and the fence of the image, which no Core can move, lets it through. One line that fails a wall stops the whole request.
 */
class NodesTest {
    @AutoClose private val unit = Projector()
    private val me = Files.getAttribute(unit.root, "unix:uid") as Int
    private val outside = unit.beside.resolve("secret")
    private var installed = "org.lumen.projector"
    private val fails = mutableSetOf<String>()
    private val script = Tree.file("platform/image/lumen_nodes.sh")
    private val rooted = mapOf("LUMEN_NODES_ROOT" to "${unit.root}", "LC_ALL" to "C")

    init {
        for (node in listOf(LEVEL, "/sys/class/lumen_test/a/value", "/sys/class/lumen_test/a/b/value", "/sys/class/lumen_test/rofile", "/proc/sys/vm/swappiness", CORE_PATTERN, READ_AHEAD, DLP)) unit.write(node, "old")
        outside.writeText("old")
        unit.file("/sys/class/lumen_test/link").createSymbolicLinkPointingTo(unit.file(READ_AHEAD))
        unit.file("/sys/class/lumen_test/away").createSymbolicLinkPointingTo(outside)
        caller("org.lumen.projector $me 0 $CORE platform:privapp:targetSdkVersion=34 3003")
        names("# kind<TAB>pattern", "node\t/sys/class/lumen_test/*/value", "node\t$LEVEL", "node\t/proc/sys/vm/swappiness", "node\t$READ_AHEAD", "node\t$DLP", "node\t$CORE_PATTERN",
            "node\t/sys/class/lumen_test/link", "node\t/sys/class/lumen_test/away", "node\t/sys/class/lumen_test/rofile", "node\t/sys/class/lumen_test/none/value", "node\t/sys/class/lumen_test/bad[x]",
            "prop\tpersist.lumen.feature.*", "prop\tsys.lumen.fan.speed", "prop\tpersist.lumen.core.refused", "prop\tsys.lumen.core.health", "prop\tpersist.sys.lumen", "prop\tro.lumen.version", "prop\tvendor.lumen.wb",
            "prop\tpersist.lumen.Feature")
        unit.program("pm") { args -> if (args == listOf("path", installed)) say("package:$APK") else done }
        unit.program("setprop") { (name, value) -> if (name in fails) refuse() else done.also { unit.properties[name] = value } }
    }

    private fun caller(row: String) = unit.write("/data/system/packages.list", "$row\n")

    /** What the installed Lumen Core names in its package. */
    private fun names(vararg rows: String, file: String = "assets/lumen_core/root_nodes.tsv") {
        ZipOutputStream(unit.file(APK).createParentDirectories().outputStream()).use { it.putNextEntry(ZipEntry(file)); it.write(rows.joinToString("") { row -> "$row\n" }.toByteArray()) }
    }

    private fun run() = unit.run(script, with = rooted)

    /** Lumen Core asks for these lines: the answer. */
    private fun ask(vararg lines: String, token: String = "r1"): String? {
        unit.write("$CORE/files/lumen_nodes/req", (listOf("req $token") + lines).joinToString("") { "$it\n" })
        unit.properties[REQUEST] = token
        run()
        return unit.properties[ANSWER]
    }

    private val journal get() = unit.lines("/data/lumen/nodes.log")

    @Test fun whatIsNoTokenIsNoRequest() {
        for (word in listOf("", "bad token!", "t" + "0".repeat(40))) {
            unit.properties[REQUEST] = word
            run()
            assertThat(unit.properties[ANSWER]).isNull()
        }
        unit.properties[REQUEST] = "0".repeat(40)
        run()
        assertThat(unit.properties[ANSWER]).isEqualTo("0".repeat(40) + " refused caller")
    }

    @Test fun aGoodRequestIsDoneLineByLine() {
        assertThat(ask("write /sys/class/lumen_test/a/value 42", "write $LEVEL high mode", "write /proc/sys/vm/swappiness 10", "prop persist.lumen.feature.x on", "prop sys.lumen.fan.speed 3", "prop vendor.lumen.wb 1 2 3"))
            .isEqualTo("r1 ok")
        assertThat(unit.read("/sys/class/lumen_test/a/value")).isEqualTo("42")
        assertThat(unit.read(LEVEL)).isEqualTo("high mode")
        assertThat(unit.read("/proc/sys/vm/swappiness")).isEqualTo("10")
        assertThat(unit.calls("setprop")).containsExactly("persist.lumen.feature.x on", "sys.lumen.fan.speed 3", "vendor.lumen.wb 1 2 3", "$ANSWER r1 ok").inOrder()
        assertThat(journal.map { it.substringAfter(' ') }).containsAtLeast("r1 write /sys/class/lumen_test/a/value", "r1 prop persist.lumen.feature.x").inOrder()
        assertThat(unit.file("/dev/lumen_nodes").toFile().list()).isEmpty()
    }

    // ---- the first wall: who asks

    @Test fun lumenCoreIsHeardUnderEachOfItsNames() {
        for (row in listOf("org.lumen.projector $me 0 $CORE platform:privapp:targetSdkVersion=34", "org.lumen.line.projector $me 0 $CORE platform:targetSdkVersion=34", "org.lumen.projector $me 0 $CORE platform")) {
            caller(row)
            installed = row.substringBefore(' ')
            unit.write(LEVEL, "old")
            unit.properties.remove(ANSWER)
            assertWithMessage(row).that(ask("write $LEVEL new")).isEqualTo("r1 ok")
            assertThat(unit.read(LEVEL)).isEqualTo("new")
        }
    }

    @Test fun nobodyElseIsHeard() {
        for (row in listOf("org.lumen.projector ${me + 1} 0 $CORE platform:privapp", "org.lumen.projector $me 0 $CORE default:targetSdkVersion=34", "org.lumen.projectorx $me 0 $CORE platform:privapp",
            "org.lumen.a.b.projector $me 0 $CORE platform:privapp", "org.lumen.store $me 0 $CORE platform:privapp", "org.lumen.projector x$me 0 $CORE platform:privapp", "org.lumen.projector $me 0 $CORE")) {
            caller(row)
            installed = row.substringBefore(' ')
            unit.properties.remove(ANSWER)
            assertWithMessage(row).that(ask("write $LEVEL new")).isEqualTo("r1 refused caller")
            assertThat(unit.read(LEVEL)).isEqualTo("old")
        }
    }

    @Test fun aRequestUnderAnotherTokenOrBehindALinkIsNotHeard() {
        ask("write $LEVEL new", token = "a b")   // no request: it only lays the file down
        val request = unit.file("$CORE/files/lumen_nodes/req")
        request.writeText("req c2\nwrite $LEVEL new\n")
        unit.properties[REQUEST] = "c3"
        run()
        assertThat(unit.properties[ANSWER]).isEqualTo("c3 refused caller")
        val real = request.moveTo(unit.beside.resolve("req"))
        request.createSymbolicLinkPointingTo(real)
        unit.properties[REQUEST] = "c2"
        run()
        assertThat(unit.properties[ANSWER]).isEqualTo("c2 refused caller")
        assertThat(unit.read(LEVEL)).isEqualTo("old")
    }

    // ---- the second wall: what the package of Core names

    @Test fun withoutTheListOfCoreNothingIsDone() {
        installed = "other.package"
        assertThat(ask("write $LEVEL new", token = "d1")).isEqualTo("d1 refused list")
        installed = "org.lumen.projector"
        names("x", file = "x")
        assertThat(ask("write $LEVEL new", token = "d2")).isEqualTo("d2 refused list")
    }

    @Test fun aStarStandsForOneWordAndNothingBesideANameIsMeant() {
        for (line in listOf("write /sys/class/lumen_test/a/b/value new", "write /sys/class/lumen_test/levels new", "write /sys/class/lumen_test/badx new",
            "prop persist.lumen.feature.x.y on", "prop persist.lumen.featurex on")) {
            unit.properties.remove(ANSWER)
            assertWithMessage(line).that(ask(line)).isEqualTo("r1 refused undeclared")
        }
    }

    @Test fun theListIsThatOfThePackageThatIsInstalledNow() {
        names("prop\tpersist.lumen.feature.*", "node\t$LEVEL")
        assertThat(ask("write /sys/class/lumen_test/rofile new", token = "d1")).isEqualTo("d1 refused undeclared")
        assertThat(ask("write $LEVEL new", "prop persist.lumen.feature.x on", token = "d2")).isEqualTo("d2 ok")
        names("node $LEVEL")   // a row has a tab
        assertThat(ask("write $LEVEL new", token = "d3")).isEqualTo("d3 refused undeclared")
    }

    // ---- the third wall: the fence of the image, also for what Core names

    @Test fun whatCoreNamesBehindTheFenceIsRefused() {
        for (line in listOf("write $READ_AHEAD 4096", "write $DLP 1", "write $CORE_PATTERN x", "write /sys/class/lumen_test/link 4096", "write /sys/class/lumen_test/away x", "write /data/lumen/x 1",
            "write /sys/class/lumen_test/../lumen_test/level new", "prop persist.lumen.core.refused 5", "prop sys.lumen.core.health x", "prop persist.sys.lumen x", "prop ro.lumen.version 1",
            "prop persist.lumen.Feature x", "prop persist.lumen.feature. x")) {
            unit.properties.remove(ANSWER)
            assertWithMessage(line).that(ask("write $LEVEL new", line)).isEqualTo("r1 refused fence")
        }
        for (node in listOf(LEVEL, DLP, READ_AHEAD, CORE_PATTERN)) assertWithMessage(node).that(unit.read(node)).isEqualTo("old")
        assertThat(outside.readText()).isEqualTo("old")
        assertThat(unit.properties["persist.lumen.core.refused"]).isNull()
    }

    private fun behindTheFence(nodes: List<String>): List<String> {
        val fence = script.readText().lines().dropWhile { it != "fenced_node() {" }.let { it.take(it.indexOf("}") + 1) }
        val asks = unit.beside.resolve("fence.sh").also { it.writeText(fence.joinToString("\n") + "\nfor n in \"\$@\"; do fenced_node \"\$n\" || echo \"\$n\"; done\n") }
        return unit.run(asks, *nodes.toTypedArray()).lines
    }

    @Test fun theFenceStandsBeforeEachPlaceThatCanHurt() {
        val hurt = listOf("/sys/firmware/x", "/sys/kernel/debug/x", "/sys/bus/i2c/devices/1-001b/x", "/sys/class/spi_master/x", "/sys/power/state", "/sys/bus/platform/drivers/x/bind", "/sys/bus/platform/drivers/x/unbind",
            "/sys/devices/x/uevent", "/sys/devices/x/driver_override", "/proc/sys/kernel/modules_disabled", "/proc/sys/kernel/sysrq", "/proc/sys/kernel/panic", "/proc/sys/kernel/modprobe", "/sys/devices/factory/x",
            "/sys/devices/calibration/x", "/sys/devices/x/efuse", "/sys/devices/x/otp", "/sys/class/mmc_host/x", "/sys/devices/x/flash_mode", "/proc/sys/kernel/usermodehelper/bset", "/sys/devices/x/reboot_mode")
        assertThat(behindTheFence(hurt)).containsExactlyElementsIn(hurt)
        assertThat(behindTheFence(listOf(LEVEL, "/proc/sys/vm/swappiness", "/sys/devices/platform/fan/speed"))).isEmpty()
    }

    /** The list of the Lumen Core of this tree has only rows that the helper takes. */
    @Test fun theListOfLumenCoreStaysWithinTheFence() {
        val rows = Tree.text("apps/core/lumen-core/assets/lumen_core/root_nodes.tsv").lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
        for (row in rows) {
            assertThat(row).hasSize(2)
            assertThat(row[1]).matches("[A-Za-z0-9_./*:-]+")
            assertThat(row[0]).isIn(listOf("node", "prop"))
            if (row[0] == "prop") assertThat(row[1]).matches("(persist|sys|vendor)\\.lumen\\.(?!core\\.).+")
        }
        assertThat(behindTheFence(rows.filter { it[0] == "node" }.map { it[1] })).isEmpty()
        assertThat(script.readText()).contains("\nASSET=assets/lumen_core/root_nodes.tsv\n")
    }

    // ---- values and lines

    @Test fun aValueIsShortAndCanBePrinted() {
        val node = "write /sys/class/lumen_test/a/value"
        val answers = mapOf("$node 1\t2" to "refused value", "$node 1\u001b2" to "refused value", "$node 1\u00e9" to "refused value", node to "refused line", "chmod /sys/class/lumen_test/a/value 777" to "refused verb",
            "$node ${"0".repeat(256)}" to "ok", "$node ${"0".repeat(257)}" to "refused value", "prop persist.lumen.feature.x ${"0".repeat(91)}" to "ok", "prop persist.lumen.feature.x ${"0".repeat(92)}" to "refused value",
            "write /sys/class/lumen_test/none/value 1" to "refused missing")
        for ((line, answer) in answers) {
            unit.properties.remove(ANSWER)
            assertWithMessage(line).that(ask("write $LEVEL new", line)).isEqualTo("r1 $answer")
        }
    }

    @Test fun aNodeThatCannotBeWrittenIsMissing() {
        val node = unit.file("/sys/class/lumen_test/rofile").toFile()
        node.setReadOnly()
        // root writes it anyway
        assertThat(ask("write /sys/class/lumen_test/rofile 1")).isEqualTo(if (me == 0) "r1 ok" else "r1 refused missing")
    }

    @Test fun aRequestHasAtMost32Lines() {
        val lines = (0..31).map { "write $LEVEL $it" }.toTypedArray()
        assertThat(ask(*lines, token = "l1")).isEqualTo("l1 ok")
        assertThat(unit.read(LEVEL)).isEqualTo("31")
        unit.write(LEVEL, "old")
        assertThat(ask(*lines, "write $LEVEL 32", token = "l2")).isEqualTo("l2 refused size")
        assertThat(unit.read(LEVEL)).isEqualTo("old")
    }

    @Test fun aLastLineThatIsRefusedStopsTheOnesBeforeIt() {
        assertThat(ask("write $LEVEL new", "prop persist.lumen.feature.x on", "write /sys/class/lumen_test/a/b/value x")).isEqualTo("r1 refused undeclared")
        assertThat(unit.read(LEVEL)).isEqualTo("old")
        assertThat(unit.properties["persist.lumen.feature.x"]).isNull()
        assertThat(journal.last()).endsWith("r1 refused undeclared line 4")
    }

    @Test fun aLineThatFailsIsNamed() {
        fails += "sys.lumen.fan.speed"
        assertThat(ask("write $LEVEL new", "prop sys.lumen.fan.speed 3", "prop persist.lumen.feature.x on")).isEqualTo("r1 failed 3")
        assertThat(unit.read(LEVEL)).isEqualTo("new")
        assertThat(unit.properties["persist.lumen.feature.x"]).isNull()
    }

    // ---- the answers and the journal

    @Test fun aRequestThatComesWhileOneIsServedIsServedToo() {
        unit.program("setprop") { (name, value) ->
            unit.properties[name] = value
            if (value == "q1 ok") { unit.write("$CORE/files/lumen_nodes/req", "req q2\nwrite $LEVEL two\n"); unit.properties[REQUEST] = "q2" }
            done
        }
        assertThat(ask("write $LEVEL one", token = "q1")).isEqualTo("q2 ok")
        assertThat(unit.read(LEVEL)).isEqualTo("two")
        assertThat(unit.calls("setprop")).containsExactly("$ANSWER q1 ok", "$ANSWER q2 ok").inOrder()
    }

    @Test fun aRequestThatHasItsAnswerIsNotServedAgain() {
        ask("write $LEVEL new")
        unit.write(LEVEL, "old")
        run()   // init only looks for a newer one
        assertThat(unit.read(LEVEL)).isEqualTo("old")
    }

    @Test fun theJournalKeepsItsLast200Lines() {
        unit.write("/data/lumen/nodes.log", (0 until 250).joinToString("") { "0 old line $it\n" })
        ask("write $LEVEL new")
        assertThat(journal).hasSize(200)
        assertThat(journal.last()).endsWith("r1 write $LEVEL")
        assertThat(journal).doesNotContain("0 old line 49")
    }

    @Test fun initStartsItAsRootBehindTheStartOfAndroidAlone() {
        val rc = Rc(Tree.text("platform/image/lumen_nodes.rc"))
        val init = Init(listOf(rc), mutableMapOf())
        init.set(REQUEST, "a")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        assertThat(init.starts).containsExactly("lumen_nodes", "lumen_nodes")   // and once more behind its end, for a request that came too late
        val service = rc.services.getValue("lumen_nodes")
        assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_nodes.sh")
        assertThat(service.options).containsAtLeast("user root", "seclabel u:r:su:s0", "oneshot", "disabled")
        assertThat(rc.at("boot")).contains("mkdir /dev/lumen_nodes 0700 root root")
    }

    private companion object {
        const val CORE = "/data/user/0/org.lumen.projector"
        const val APK = "/data/app/~~a1/org.lumen.projector-b2/base.apk"
        const val REQUEST = "sys.lumen.nodes.req"
        const val ANSWER = "sys.lumen.nodes.done"
        const val LEVEL = "/sys/class/lumen_test/level"
        const val READ_AHEAD = "/sys/block/mmcblk0/queue/read_ahead_kb"
        const val DLP = "/sys/devices/platform/vendor_dlpc/ctl/mode"
        const val CORE_PATTERN = "/proc/sys/kernel/core_pattern"
    }
}
