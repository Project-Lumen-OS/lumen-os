// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.deleteExisting
import kotlin.io.path.readBytes
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeBytes
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.dsuinstall.Written
import org.lumen.ota.start.TwoSlots.Companion.BLOCK
import org.lumen.shell.Tar
import org.lumen.shell.Tree

/**
 * The first start after an installation out of Lumen OS Live: Lumen OS in half b, the stock system still in half a. If it never completes, lumen_ota.sh escape goes back to the stock,
 * whose recovery empties the data first. Whatever leaves a doubt about the stock writes nothing, and the last step of the family is left.
 */
class FirstStartTest {
    private var before = ByteArray(0)
    private val TwoSlots.misc get() = unit.file("$BLOCK/misc")
    private val TwoSlots.writesOfHal get() = hal.calls.filter { it.startsWith("set-") || it.startsWith("mark-") }

    /** The installation has made half b the active one, and it starts. Then [layout] differs from what the installer leaves. */
    private fun firstStart(family: Family, b: String = "15/6/0", layout: TwoSlots.() -> Unit = {}, case: TwoSlots.() -> Unit) = on(family) {
        misc.deleteExisting()
        Files.createSymbolicLink(misc, unit.beside.resolve("misc.img"))
        hal.change(a = "14/2/1", b = b, merge = Merge.NONE)
        vbmeta("a", 0)
        vbmeta("b", 3)
        boot()
        assertThat(started to ota).isEqualTo("_b" to "none")
        layout()
        before = misc.readBytes()
        hal.calls.clear()
        case()
    }

    /** Back to the stock: its recovery is asked to empty the data, and half a is the active one. */
    private fun TwoSlots.assertStockIsNext(halves: String = "a=15/6/1 b=14/5/0 NONE") {
        assertThat(restart).isEqualTo("reboot,recovery")
        val now = misc.readBytes()
        val request = ByteArray(2048).also { all -> "boot-recovery".toByteArray().copyInto(all); "recovery\n--wipe_data\n--reason=lumen-firstboot\n".toByteArray().copyInto(all, 64) }
        assertWithMessage("the request to the recovery").that(now.copyOf(2048)).isEqualTo(request)
        assertWithMessage("misc behind the block of the halves").that(now.drop(2080)).isEqualTo(before.drop(2080))
        assertThat(writesOfHal).containsExactly("set-active-boot-slot 0")
        assertThat(hal.toString()).isEqualTo(halves)
    }

    private fun TwoSlots.assertNothingWritten() {
        assertThat(misc.readBytes()).isEqualTo(before)
        assertThat(writesOfHal).isEmpty()
    }

    /** The first start hangs, and [why] there is no way back. */
    private fun noStock(family: Family, why: String, completed: Completed = Completed.NEVER, layout: TwoSlots.() -> Unit) = firstStart(family, layout = layout) {
        escapeAfter(8)
        assertLastStep(completed)
        assertNothingWritten()
        assertThat(log).contains(why)
    }

    @OnEveryFamily fun aStartThatHangsGoesBackToTheStock(family: Family) = firstStart(family) {
        escape()
        assertStockIsNext()
        assertThat(logcat).contains("start not completed (system_server starts=1, 900 s)")
        assertThat(sleeps).hasSize(181)
        assertThat(state("restarts")).isNull()
        startKernel()
        assertThat(started).isEqualTo("_a")
    }

    @OnEveryFamily fun aSystemServerInALoopGoesBackToTheStock(family: Family) = firstStart(family) {
        escapeAfter(8)
        assertStockIsNext()
        assertThat(sleeps).containsExactly(15)
    }

    @OnEveryFamily fun aStartThatCompletesHoweverLateIsAGoodOne(family: Family) {
        // seven starts of system_server and 890 s
        firstStart(family) { completesAfter(890); escapeAfter(7); assertNoRestart(); assertNothingWritten(); assertThat(hal.calls).isEmpty() }
        // in the last wait
        firstStart(family) { completesAfter(908); escape(); assertNoRestart(); assertNothingWritten(); assertThat(hal.calls).isEmpty(); assertThat(logcat).contains("completed after all") }
        // the projector slept in the middle of it, and the clock of the kernel ran on
        firstStart(family) { unit.write("/proc/uptime", "40000.00 1.00\n"); completesAfter(288); escape(); assertNoRestart(); assertNothingWritten(); assertThat(hal.calls).isEmpty() }
        // while the gate asks the HAL, with and without a way back
        for (flags in listOf(0, 3)) firstStart(family) {
            vbmeta("a", flags)
            properties["sys.boot_completed"] = "1"
            gate("escape")
            assertNoRestart()
            assertNothingWritten()
            assertThat(log).contains("completed its start after all")
            assertThat(state("restarts")).isNull()
        }
    }

    @OnEveryFamily fun aHalfThatCompletedAStartBeforeIsNeverLeft(family: Family) = firstStart(family, b = "15/1/1") {
        escapeAfter(8)
        assertLastStep(Completed.BEFORE)
        assertNothingWritten()
        assertThat(log).contains("slot _b is marked successful: not a first start")
    }

    @OnEveryFamily fun aStockThatMayNotStartIsNoWayBack(family: Family) {
        for (a in listOf("14/2/0", "14/0/1")) noStock(family, "slot _a is not marked successful (or has no tries left)") { hal.change(a = a) }
        noStock(family, "an update is pending") { unit.write("/metadata/ota/snapshot-boot", "_a") }
        noStock(family, "snapshot merge status merging") { hal.change(merge = Merge.MERGING) }
        noStock(family, "current slot 0, slot suffix _b") { hal.mistaken = 0 }
        noStock(family, "the way back to stock is turned off") { properties["ro.lumen.tostock"] = "0" }
        noStock(family, "current slot unknown (boot HAL)", Completed.UNKNOWN) { hal.gone = true }
    }

    @OnEveryFamily fun withoutTheRequestToTheRecoveryNothingIsSwitched(family: Family) {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        noStock(family, "the wipe request could not be written") { unit.beside.resolve("misc.img").setPosixFilePermissions(PosixFilePermissions.fromString("r--r--r--")) }
    }

    @OnEveryFamily fun aSwitchThatIsRefusedIsLeftToTheTriesOfTheBootloader(family: Family) = firstStart(family) {
        hal.faults["set-active-boot-slot"] = Fault.REFUSED
        escapeAfter(8)
        assertStockIsNext(halves = "a=14/2/1 b=15/5/0 NONE")
        assertThat(log).contains("the bootloader's tries end on slot _a")
    }

    @OnEveryFamily fun threeRestartsInARowAreTheLast(family: Family) {
        if (family.fastbootd) return
        firstStart(family, layout = { vbmeta("a", 3) }) {
            for (n in 1..3) {
                if (n > 1) { boot(); assertNoRestart() }
                escapeAfter(8)
                assertLastStep(Completed.NEVER, times = n)
            }
            if (family == Family.Z9X) { boot(); assertWithMessage("its rescue has seen three failed starts").that(restart).isEqualTo("reboot,fastboot") }
            boot()
            escapeAfter(8)
            assertNoRestart()
            assertThat(log).contains("slot _b restarted 3 times and never completed a start")
            assertThat(state("restarts")).isEqualTo("3 _b")
            assertThat(misc.readBytes().copyOf(2048)).isEqualTo(before.copyOf(2048))
            assertThat(writesOfHal).isEmpty()
            // a start that completes ends the row
            boot()
            completesAfter(48)
            escapeAfter(1)
            assertNoRestart()
            assertThat(state("restarts")).isNull()
        }
        // the restarts of the other half do not count
        firstStart(family, layout = { vbmeta("a", 3); state("restarts", "3 _a") }) { escapeAfter(8); assertLastStep(Completed.NEVER) }
    }

    @OnEveryFamily fun aCompletedStartIsGoodAlsoIfItsRecordStays(family: Family) = firstStart(family) {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        state("restarts", "2 _b")
        unit.file(TwoSlots.STATE).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
        properties["sys.boot_completed"] = "1"
        escape()
        assertNoRestart()
        assertNothingWritten()
        assertThat(sleeps).isEmpty()
        unit.file(TwoSlots.STATE).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    /** Whoever wants the stock back takes the USB stick of the maker. */
    @OnEveryFamily fun nobodyCanAskForTheWayBack(family: Family) = firstStart(family, b = "15/1/1") {
        for (word in listOf("auto", "check", "go")) {
            properties["sys.lumen.tostock.request"] = word
            val ended = unit.run(Tree.file("${TwoSlots.IMAGE}/lumen_ota.sh"), "tostock", word, with = mapOf("LUMEN_OTA_ROOT" to "${unit.root}"))
            assertThat(ended.exit to ended.said.startsWith("usage: lumen_ota.sh verifier|")).isEqualTo(2 to true)
        }
        assertNoRestart()
        assertNothingWritten()
        assertThat(hal.calls).isEmpty()
        assertThat(this["sys.lumen.tostock.state"]).isEmpty()
    }

    // ---- since 1.0.10-beta6 the installer turns the verification of half a off too, and leaves a record of the stock in lumen_blobs_b

    /** super with the partition table of half a at 12288 and the first block of its system at sector 128. */
    private fun TwoSlots.superHas(system: String = "stock-system-a-erofs-superblock", table: String = "stock-lp-table-of-slot-a") {
        val all = ByteArray(80 * 1024)
        "0PLA$table".toByteArray().copyInto(all, TABLE)
        system.toByteArray().copyInto(all, SYSTEM)
        unit.write("$BLOCK/super", all)
    }

    private fun TwoSlots.digest(at: Int, size: Int) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(unit.file("$BLOCK/super").readBytes().copyOfRange(at, at + size)))

    private fun TwoSlots.record(half: String = "_a", system: String = "128:" + digest(SYSTEM, 4096)) = blobs("stock_slot=$half\nstock_system=$system\nstock_table=$TABLE:${digest(TABLE, 80)}\n")
    private fun TwoSlots.blobs(record: String) = unit.write("/dev/block/mapper/lumen_blobs_b", "").writeBytes(Tar.of("MANIFEST" to "set=hb-g0130-61624\nvendor/lib/libx.so 00 1\n$record".toByteArray()))

    private fun recorded(change: TwoSlots.() -> Unit): TwoSlots.() -> Unit = { vbmeta("a", 3); superHas(); record(); change() }

    @OnEveryFamily fun theRecordOfTheInstallerProvesTheStock(family: Family) = firstStart(family, layout = recorded {}) {
        escapeAfter(8)
        assertStockIsNext()
    }

    /** What the installer itself leaves on an HB. */
    @Test fun theRecordOfAWholeInstallation(@TempDir dir: Path) {
        Written.installation("hb", dir.toFile())
        val written: TwoSlots.() -> Unit = {
            for ((file, place) in listOf("super.img" to "$BLOCK/super", "vbmeta_a.img" to "$BLOCK/vbmeta_a", "lumen_blobs_b.img" to "/dev/block/mapper/lumen_blobs_b")) unit.write(place, dir.resolve(file).readBytes())
        }
        firstStart(Family.HB, layout = written) {
            gate("info")
            assertThat(this["sys.lumen.vbmeta_other.flags"]).isEqualTo("3")
            escapeAfter(8)
            assertStockIsNext()
        }
        noStock(Family.HB, "the partition table of slot _a changed") { written(); unit.file("$BLOCK/super").let { it.writeBytes(it.readBytes().also { bytes -> bytes[TABLE + 12]++ }) } }
    }

    @OnEveryFamily fun aRecordThatDoesNotFitProvesNothing(family: Family) {
        noStock(family, "no longer the stock system", layout = recorded { superHas(system = "lumen-1.0.11-system") })
        noStock(family, "the partition table of slot _a changed", layout = recorded { superHas(table = "lp-table-of-an-update-to-a") })
        noStock(family, "names slot _b", layout = recorded { record(half = "_b") })
        noStock(family, "vbmeta_a flags 3", layout = recorded { blobs("") })
        noStock(family, "vbmeta_a flags 3, no lumen_blobs_b", layout = { vbmeta("a", 3) })
        noStock(family, "no record of a stock system", layout = recorded { record(system = "12:short") })
        noStock(family, "no super", layout = recorded { unit.file("$BLOCK/super").deleteExisting() })
        noStock(family, "vbmeta_a flags 2", layout = recorded { vbmeta("a", 2) })
    }

    private companion object {
        const val TABLE = 12288
        const val SYSTEM = 128 * 512
    }
}
