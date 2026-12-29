// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteExisting
import kotlin.io.path.setPosixFilePermissions
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.lumen.ota.start.TwoSlots.Companion.BLOCK
import org.lumen.ota.start.TwoSlots.Companion.BUILD
import org.lumen.ota.start.TwoSlots.Companion.STATE
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/** The first starts of an update in the other half: a good one is marked and stays, a bad one is taken back, and what the gate does not know never restarts the projector. */
class UpdateGateTest {
    // ---- a start without an update

    @OnBothWays fun aNormalStartAsksTheBootHalNothing(family: Family) = on(family) {
        repeat(3) {
            boot()
            assertThat(this["sys.lumen.slot"]).isEqualTo("_a")
            assertThat(verified).isTrue()
            complete()
            for (word in listOf("health", "watch", "info", "verifier")) gate(word)
            assertNoUpdate()
            assertNoRestart()
        }
        assertThat(hal.calls).isEmpty()
        assertThat(this["sys.lumen.ota.hal"]).isEmpty()
        assertThat(hal.toString()).isEqualTo("a=15/2/1 b=14/3/0 NONE")
    }

    @OnBothWays fun theUpdaterHearsWhetherEachHalfIsVerified(family: Family) = on(family) {
        vbmeta("b", 3)
        gate("info")
        assertThat(this["sys.lumen.vbmeta_other.flags"]).isEqualTo("3")
        assertThat(this["sys.lumen.vbmeta_cur.flags"]).isEqualTo("none")
        assertThat(hal.calls).isEmpty()
    }

    @OnBothWays fun theGateCanBeTurnedOff(family: Family) = on(family) {
        updateToB()
        properties["ro.lumen.ota.gate"] = "0"
        boot()
        assertNoUpdate()
        assertThat(verified).isTrue()
        ask("probe")
        assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:gate off")
        assertThat(hal.calls).isEmpty()
    }

    @OnBothWays fun anAppMayAskForTheStateOfTheHalves(family: Family) = on(family) {
        boot()
        complete()
        repeat(2) {
            ask("probe")
            assertThat(listOf("hal", "marked", "merge", "active").map { this["sys.lumen.ota.$it"] }).containsExactly("ok", "1", "none", "_a").inOrder()
        }
        assertNoUpdate()
        assertNoRestart()
        assertThat(hal.calls).containsNoneOf("mark-boot-successful", "set-active-boot-slot 0", "set-active-boot-slot 1")
        assertThat(hal.toString()).isEqualTo("a=15/2/1 b=14/3/0 NONE")
    }

    // ---- a good update

    @OnBothWays fun androidMarksTheUpdateAndMergesIt(family: Family) = on(family) {
        updateToB()
        boot()
        assertThat(started).isEqualTo("_b")
        assertThat(ota to attempt).isEqualTo("pending" to "1")
        assertThat(state("attempts")).isEqualTo("1 _b")
        assertThat(listOf("hal", "marked", "merge").map { this["sys.lumen.ota.$it"] }).containsExactly("ok", "0", "snapshotted").inOrder()
        assertWithMessage("update_verifier would mark the half").that(verified).isFalse()
        hal.change(b = "15/1/1", merge = Merge.MERGING)   // vold, when Android has started
        complete()
        assertThat(ota).isEqualTo("merging")
        assertNoRestart()
        assertThat(state("attempts")).isNull()
        assertThat(state("no_rollback")).startsWith("_b ")
        assertThat(hal.calls).containsNoneOf("mark-boot-successful", "set-active-boot-slot 0")
        assertThat(log).contains("health checks passed")
        assertThat(sleeps).containsExactly(90)
    }

    @OnBothWays fun aHealthyUpdateIsMarkedByTheGate(family: Family) = on(family) {
        updateToB()
        boot()
        complete()
        assertThat(ota to why).isEqualTo("marked" to "")
        assertNoRestart()
        assertThat(hal.toString()).isEqualTo("a=14/2/1 b=15/1/1 SNAPSHOTTED")
        assertThat(state("attempts")).isNull()
    }

    @OnBothWays fun theUserKeepsTheUpdateAtOnce(family: Family) = on(family) {
        updateToB()
        boot()
        ask("mark")
        assertThat(ota).isEqualTo("marked")
        assertThat(hal.calls).contains("mark-boot-successful")
        assertThat(sleeps).isEmpty()
    }

    @OnBothWays fun aRestartDuringTheMergeIsNoAttempt(family: Family) = on(family) {
        updateToB()
        hal.change(b = "15/1/1", merge = Merge.MERGING)
        boot()
        assertThat(ota to attempt).isEqualTo("merging" to "")
        assertThat(state("attempts")).isNull()
        assertThat(state("no_rollback")).startsWith("_b ")
        assertThat(verified).isTrue()
        assertNoRestart()
    }

    @OnBothWays fun aMarkedHalfIsNeverTakenBackWhateverTheCountSays(family: Family) = on(family) {
        updateToB()
        for ((merge, word) in listOf(Merge.MERGING to "merging", Merge.NONE to "marked")) {
            hal.change(b = "15/1/1", merge = merge)
            state("attempts", "7 _b")
            properties["ro.lumen.ota.test_fail"] = "1"
            boot()
            assertThat(ota).isEqualTo(word)
            assertNoRestart()
            assertThat(state("attempts")).isNull()
        }
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun theVerifierWaitsForTheAnswerOfTheHal(family: Family) = on(family) {
        // init may come to zygote-start before the gate has asked the HAL
        updateToB()
        hal.change(b = "15/1/1", merge = Merge.MERGING)
        startKernel()
        gate("count")
        gate("verifier")
        assertThat(verified).isFalse()
        gate("decide")
        assertThat(ota).isEqualTo("merging")
        assertNoRestart()
    }

    // ---- a bad update

    @OnBothWays fun anUpdateThatIsNotHealthyIsTakenBack(family: Family) = on(family) {
        updateToB()
        boot()
        properties["sys.system_server.start_count"] = "3"
        complete()
        assertTakenBack()
        assertThat(hal.calls).contains("get-active-boot-slot")
        assertThat(hal.toString()).isEqualTo("a=15/6/1 b=14/5/0 SNAPSHOTTED")
        assertThat(state("rolledback")).endsWith(" _b health: system_server restarted (3)")
        boot()
        assertThat(started to ota).isEqualTo("_a" to "rolledback")
        assertThat(listOf("rolledback", "attempts").map(::state)).containsExactly(null, null)
    }

    @OnBothWays fun theServiceOfTheLampHasToRun(family: Family) = on(family) {
        updateToB()
        boot()
        properties["init.svc.${family["lamp"]}"] = "restarting"
        complete()
        assertTakenBack()
        assertThat(state("rolledback")).endsWith(" _b health: ${family["lamp"]} (lamp/fans) not running")
    }

    @OnBothWays fun aMarkedUpdateThatIsNotHealthyIsOnlyReported(family: Family) = on(family) {
        updateToB()
        boot()
        hal.change(b = "15/1/1", merge = Merge.NONE)
        properties["init.svc.${family["lamp"]}"] = "stopped"
        complete()
        assertThat(ota to why).isEqualTo("unhealthy" to "${family["lamp"]} (lamp/fans) not running")
        assertNoRestart()
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun whatIsNotVitalIsOnlyWrittenDown(family: Family) = on(family) {
        updateToB()
        boot()
        processes.clear()
        properties["sys.lumen.blobs"] = "none"
        complete()
        assertThat(ota).isEqualTo("marked")
        assertThat(log).contains("soft: org.lumen.projector not running")
        assertThat(log).contains("soft: sys.lumen.blobs=none")
    }

    @OnBothWays fun theFourthAttemptIsTakenBackAndTheOldSystemGoesOn(family: Family) = on(family) {
        updateToB()
        for (n in 1..3) { boot(); assertNoRestart(); assertThat(attempt).isEqualTo("$n") }
        boot()
        assertTakenBack()
        assertThat(hal.calls).contains("is-slot-bootable 0")
        assertThat(hal.toString()).isEqualTo("a=15/6/1 b=14/2/0 SNAPSHOTTED")
        assertThat(state("rolledback")).matches("\\d{8}-\\d{6} _b boot attempts")
        boot()
        assertThat(started to ota).isEqualTo("_a" to "rolledback")
        assertNoRestart()
        assertThat(log).contains("booted _a after a failed update of _b: boot attempts")
        complete()
        gate("info")
        assertThat(ota).isEqualTo("rolledback")
        assertThat(hal.calls.count { it.startsWith("set-") || it.startsWith("mark-") }).isEqualTo(1)
        boot()   // the mark of the update still names half a, and that is no update of it
        assertNoUpdate()
        assertNoRestart()
    }

    @OnBothWays fun theDrillTakesAGoodUpdateBack(family: Family) = on(family) {
        updateToB()
        properties["ro.lumen.ota.test_fail"] = "1"
        boot()
        assertTakenBack()
        assertThat(attempt).isEqualTo("1")
    }

    @OnBothWays fun aStartThatDoesNotCompleteInTimeIsTakenBack(family: Family) = on(family) {
        updateToB()
        boot()
        gate("watch")
        assertTakenBack()
        assertThat(sleeps.sum()).isEqualTo(480)
    }

    @OnBothWays fun theWatchEndsWithTheStart(family: Family) = on(family) {
        updateToB()
        boot()
        properties["sys.boot_completed"] = "1"
        gate("watch")
        assertNoRestart()
        assertThat(ota).isEqualTo("pending")
    }

    @OnBothWays fun aSystemServerThatStartsFourTimesIsTakenBackAtOnce(family: Family) = on(family) {
        updateToB()
        boot()
        properties["sys.system_server.start_count"] = "3"
        completesAfter(50)
        gate("watch")
        assertNoRestart()
        assertThat(ota).isEqualTo("pending")

        boot()
        sleeps.clear()
        properties["sys.system_server.start_count"] = "4"
        gate("watch")
        assertTakenBack()
        assertThat(sleeps).isEmpty()
        assertThat(state("rolledback")).endsWith(" _b system_server restarted (4 starts)")
        boot()
        assertThat(started to ota).isEqualTo("_a" to "rolledback")
    }

    /** With a broken services.jar it dies before it counts anything, but zygote ends with it, and init gives the next one another pid. */
    @OnBothWays fun aSystemServerThatNeverRunsIsTakenBackAtOnce(family: Family) = on(family) {
        updateToB()
        boot()
        properties -= "sys.system_server.start_count"
        for (n in 0..60) unit.later(5.0 * n) { properties["init.svc_debug_pid.zygote"] = "${300 + n}" }
        gate("watch")
        assertTakenBack()
        assertThat(sleeps.sum()).isAtMost(40)
        assertThat(state("rolledback")).endsWith(" _b zygote restarted (4 starts)")
    }

    @OnBothWays fun aZygoteThatStaysIsOneStart(family: Family) = on(family) {
        updateToB()
        boot()
        properties["init.svc_debug_pid.zygote"] = "300"
        completesAfter(400)
        gate("watch")
        assertNoRestart()
    }

    @OnBothWays fun theBootloaderTakesAHalfThatNeverComesToInitBack(family: Family) = on(family) {
        updateToB()
        repeat(2) { boot(); assertNoRestart() }
        repeat(4) { startKernel(); assertThat(started).isEqualTo("_b") }
        boot()
        assertThat(started to ota).isEqualTo("_a" to "rolledback")
        assertThat(log).contains("bootloader fallback after 2 attempt(s)")
        assertThat(hal.toString()).isEqualTo("a=14/2/1 b=15/0/0 SNAPSHOTTED")
    }

    // ---- no way back

    @OnBothWays fun aSystemServerInALoopWithoutAWayBackIsRestartedAfterTheTimeLimit(family: Family) = on(family) {
        updateToB()
        hal.change(a = "14/0/0")
        boot()
        properties["sys.system_server.start_count"] = "5"
        gate("watch")
        assertThat(restart).isEqualTo("reboot,lumen-ota-stuck")
        assertThat(state("no_rollback")).startsWith("_b ")
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun theOldHalfMustBeAbleToStart(family: Family) = on(family) {
        updateToB()
        hal.change(a = "14/0/0")
        state("attempts", "3 _b")
        boot()
        assertNoWayBack("slot _a is not bootable")
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun aCancelledUpdateHasNoWayBack(family: Family) = on(family) {
        updateToB()
        hal.change(merge = Merge.CANCELLED)   // its system was written again in fastbootd, over what half a shares with it
        state("attempts", "3 _b")
        boot()
        assertNoWayBack("the update was cancelled (system written again)")
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun theRecordOfAnEarlierUpdateDoesNotHoldForThisOne(family: Family) = on(family) {
        updateToB()
        state("no_rollback", "_b setActiveBootSlot(0) failed")
        boot()
        assertThat(state("no_rollback")).isNull()
        repeat(2) { boot(); assertNoRestart() }
        boot()
        assertTakenBack()
        assertThat(attempt).isEqualTo("4")
    }

    @OnBothWays fun aWayBackThatDidNotTakeEffectIsNotTriedAgain(family: Family) = on(family) {
        updateToB()
        state("attempts", "4 _b")
        state("rolledback", "20261009-101010 _b boot attempts")
        boot()
        assertNoRestart()
        assertThat(ota to attempt).isEqualTo("pending" to "5")
        assertThat(state("no_rollback")).isEqualTo("_b rollback to _a did not take effect")
        assertThat(state("rolledback")).isNull()
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    // ---- its state files

    @OnBothWays fun recordsOfThisHalfSayNothingWithoutAnUpdate(family: Family) = on(family) {
        for ((name, text) in listOf("rolledback" to "20261008-215339 _a mark failed", "attempts" to "1", "attempts" to "2")) {
            state(name, text)
            boot()
            assertNoUpdate()
        }
        assertThat(log).contains("nothing was rolled back")
        assertThat(hal.calls).isEmpty()
    }

    @OnBothWays fun whatIsNoNumberCountsAsNothing(family: Family) = on(family) {
        updateToB()
        for (text in listOf("x\u0001y _b", "08 _b")) {
            state("attempts", text)
            boot()
            assertThat(attempt to state("attempts")).isEqualTo("1" to "1 _b")
            assertNoRestart()
        }
        unit.file(STATE).toFile().deleteRecursively()
        boot()
        assertThat(ota to state("attempts")).isEqualTo("pending" to "1 _b")
    }

    @OnBothWays fun aLossOfPowerLeavesTheOldStateFile(family: Family) = on(family) {
        updateToB()
        state("attempts", "2 _b")
        for ((name, text) in listOf("attempts.4242.tmp" to "", "no_rollback.4242.tmp" to "_b x", "attempts.tmp" to "")) unit.write("$STATE/$name", text)
        boot()
        assertThat(attempt to state("attempts")).isEqualTo("3" to "3 _b")
        assertThat(state("no_rollback")).isNull()
        assertThat(unit.has("$STATE/no_rollback.4242.tmp")).isFalse()
    }

    @OnBothWays fun aFolderThatCannotBeWrittenStopsNoStart(family: Family) = on(family) {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        updateToB()
        unit.file(STATE).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
        boot()
        assertThat(ota to attempt).isEqualTo("pending" to "1")
        assertNoRestart()
        assertThat(logcat).contains("cannot be written")
        unit.file(STATE).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    @OnBothWays fun theLogDoesNotGrow(family: Family) = on(family) {
        unit.write("$STATE/log.txt", "x".repeat(70 * 1024))
        unit.write("/data/system/lumen_pkgcache.build_id", BUILD + "\n")
        updateToB()
        startKernel()
        gate("count")
        assertThat(unit.has("$STATE/log.old")).isTrue()
        assertThat(log.lines().filter { it.isNotEmpty() }).hasSize(1)
    }

    /** The first gate of the Z9X had a folder of its own, and an older image in the other half reads it after a failed update. lumen-compat(3.0) */
    @Test fun theOlderImageLearnsThatTheUpdateWasTakenBack() {
        for (folder in listOf("lumen_ota_v1", "z9x_ota")) on(Family.Z9X) {
            fun old(name: String) = unit.read("/metadata/$folder/$name").trimEnd()
            unit.folder("/metadata/$folder")
            // left by an update before this one: the older image has cleaned its own folder alone
            state("attempts", "4 _b")
            state("rolledback", "20261224-101010 _b boot attempts")
            updateToB()
            for (n in 1..3) { boot(); assertNoRestart(); assertThat(attempt).isEqualTo("$n") }
            assertThat(old("attempts")).isEqualTo("3 _b")
            boot()
            assertTakenBack()
            assertThat(old("rolledback")).endsWith(" _b boot attempts")
        }
    }

    @Test fun theFolderOfTheOlderImageGoesWithTheMerge() {
        for (folder in listOf("lumen_ota_v1", "z9x_ota")) on(Family.Z9X) {
            unit.folder("/metadata/$folder")
            updateToB()
            boot()
            hal.change(b = "15/1/1", merge = Merge.MERGING)
            complete()
            assertThat(unit.read("/metadata/$folder/no_rollback").trimEnd()).isEqualTo("_b marked successful")
            assertThat(unit.has("/metadata/$folder/attempts")).isFalse()
            unit.file("/metadata/ota/snapshot-boot").deleteExisting()
            hal.change(merge = Merge.NONE)
            boot()
            assertNoUpdate()
            assertThat(unit.has("/metadata/$folder")).isFalse()
        }
    }

    // ---- the parse cache of the package manager

    @OnBothWays fun theParsedPackagesOfAnotherBuildAreSetAside(family: Family) = on(family) {
        val build = { unit.read("$SYSTEM/lumen_pkgcache.build_id").trimEnd() }
        unit.write("$SYSTEM/package_cache/x/f", "")
        boot()
        assertThat(unit.has("$SYSTEM/package_cache")).isFalse()
        assertWithMessage("init waits for the count, so it only renames").that(unit.has("$SYSTEM/package_cache.lumen_old/x/f")).isTrue()
        assertThat(build()).isEqualTo(BUILD)
        gate("info")
        assertThat(unit.has("$SYSTEM/package_cache.lumen_old")).isFalse()
        unit.folder("$SYSTEM/package_cache")
        boot()
        gate("info")
        assertWithMessage("the cache of the same build").that(unit.has("$SYSTEM/package_cache")).isTrue()
        properties["ro.lumen.build_id"] = "lumen-hb-1.0.9-202611050000"
        boot()
        assertThat(unit.has("$SYSTEM/package_cache")).isFalse()
        assertThat(build()).isEqualTo("lumen-hb-1.0.9-202611050000")
        properties["ro.lumen.build_id"] = ""
        unit.folder("$SYSTEM/package_cache")
        boot()
        assertWithMessage("the cache of a build without a name").that(unit.has("$SYSTEM/package_cache")).isTrue()
    }

    @OnBothWays fun aCacheThatWasNotDeletedToItsEndIsNoObstacle(family: Family) = on(family) {
        unit.folder("$SYSTEM/package_cache.lumen_old/y")
        unit.folder("$SYSTEM/package_cache/x")
        boot()
        assertThat(unit.has("$SYSTEM/package_cache")).isFalse()
        assertThat(unit.has("$SYSTEM/package_cache.lumen_old/package_cache/x")).isTrue()
        gate("info")
        assertThat(unit.has("$SYSTEM/package_cache.lumen_old")).isFalse()

        // the rename is refused: a delete in its place, and the one that was set aside is left to info
        unit.folder("$SYSTEM/package_cache.lumen_old/package_cache/z")
        unit.write("$SYSTEM/package_cache/x/f", "")
        properties["ro.lumen.build_id"] = "another"
        boot()
        assertThat(unit.has("$SYSTEM/package_cache")).isFalse()
        assertThat(unit.has("$SYSTEM/package_cache.lumen_old/package_cache/z")).isTrue()
        assertThat(unit.read("$SYSTEM/lumen_pkgcache.build_id")).isEqualTo("another\n")
    }

    @OnBothWays fun aCacheThatStaysIsTriedAgainAtTheNextStart(family: Family) = on(family) {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        unit.folder("$SYSTEM/package_cache/x")
        unit.file(SYSTEM).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
        boot()
        assertNoUpdate()
        assertNoRestart()
        assertThat(unit.has("$SYSTEM/lumen_pkgcache.build_id")).isFalse()
        unit.file(SYSTEM).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    // ---- init

    @Test fun everyServiceRunsOnceAsRootWhenItIsAskedFor() {
        for (file in listOf("lumen_ota", "lumen_escape", "lumen_rescue")) Rc(Tree.text("${TwoSlots.IMAGE}/$file.rc")).services.values.forEach {
            assertWithMessage(it.name).that(it.options).containsAtLeast("user root", "seclabel u:r:su:s0", "oneshot", "disabled")
        }
        val gate = Rc(Tree.text("${TwoSlots.IMAGE}/lumen_ota.rc"))
        assertThat(gate.at("boot")).contains("start lumen_ota_info")
        assertThat(gate.actions.single { it.properties == mapOf("sys.lumen.ota" to "pending") }.commands).containsExactly("start lumen_ota_decide", "start lumen_ota_watch")
    }

    /** The shell of the projector writes such a text into a file of TMPDIR, and none can be written before /data is there. */
    @Test fun noTextStandsInTheScriptsOfTheFirstSeconds() {
        for (script in TwoSlots.GATE + listOf("lumen_escape", "lumen_rescue"))
            assertWithMessage(script).that(Tree.text("${TwoSlots.IMAGE}/$script.sh").lines().filter { !it.startsWith("#") && Regex("<<-?\\s*['\"]?[A-Za-z_]").containsMatchIn(it) }).isEmpty()
    }

    private companion object { const val SYSTEM = "/data/system" }
}

/** The vbmeta of a half with these flags in its header: 0 for a system that is verified, as that of the stock, 3 for one that is not. */
internal fun TwoSlots.vbmeta(half: String, flags: Int) {
    unit.write("$BLOCK/vbmeta_$half", "AVB0".toByteArray() + ByteArray(119) + byteArrayOf(flags.toByte()) + ByteArray(128))
}
