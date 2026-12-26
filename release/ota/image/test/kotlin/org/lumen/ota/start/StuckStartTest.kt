// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.setPosixFilePermissions
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test

/** A start that never completes: lumen_escape.sh watches every one and leaves an update to the gate first, and on the Z9X lumen_rescue.sh counts them. */
class StuckStartTest {
    // ---- lumen_escape.sh

    @OnBothWays fun eightStartsOfSystemServerAreEnough(family: Family) = on(family) {
        boot()
        escapeAfter(8)
        assertLastStep(Completed.BEFORE)
        assertThat(logcat).contains("lumen_escape start not completed (system_server starts=8")
        assertWithMessage("a boot logger writes once more").that(sleeps).containsExactly(15)
    }

    @OnBothWays fun aStartThatCompletesIsLeftAlone(family: Family) = on(family) {
        boot()
        complete()
        escapeAfter(9)
        assertNoRestart()
        assertThat(sleeps).isEmpty()
        properties["sys.system_server.start_count"] = "1"
        repeat(10) {
            boot()
            completesAfter(48)
            escape()
            assertNoRestart()
            complete()
        }
        assertNoUpdate()
        assertThat(hal.calls).isEmpty()
    }

    @OnBothWays fun theGateActsFirstOnAnUpdateButNotForEver(family: Family) = on(family) {
        updateToB()
        boot()
        escapeAfter(9)   // the watch of the gate never ran
        assertLastStep(Completed.NEVER)
        assertThat(Regex("the OTA gate acts first").findAll(logcat).count()).isEqualTo(1)
        assertThat(logcat).contains("start not completed (system_server starts=9, 900 s)")
        assertThat(sleeps).hasSize(181)
    }

    @OnBothWays fun aRecordOfTheOtherHalfDoesNotEndTheWait(family: Family) = on(family) {
        updateToB()
        boot()
        state("no_rollback", "_a marked successful")
        completesAfter(850)
        escapeAfter(8)
        assertNoRestart()
    }

    @OnBothWays fun nobodyWaitsForAGateThatCannotAct(family: Family) {
        // marked: the merge runs
        on(family) { updateToB(); hal.change(b = "15/1/1", merge = Merge.MERGING); boot(); escapeAfter(8); assertLastStep(Completed.BEFORE); assertThat(sleeps).containsExactly(15) }
        // no way back
        on(family) { updateToB(); hal.change(a = "14/0/0"); state("attempts", "3 _b"); boot(); escapeAfter(8); assertLastStep(Completed.NEVER); assertThat(sleeps).containsExactly(15) }
        // turned off
        on(family) { updateToB(); properties["ro.lumen.ota.gate"] = "0"; boot(); escapeAfter(8); assertLastStep(Completed.NEVER); assertThat(sleeps).containsExactly(15) }
    }

    @OnBothWays fun theOldSystemAfterAnUpdateThatWasTakenBackIsWatchedToo(family: Family) = on(family) {
        updateToB()
        repeat(4) { boot() }
        assertTakenBack()
        boot()
        assertThat(started to ota).isEqualTo("_a" to "rolledback")
        escapeAfter(8)
        assertLastStep(Completed.BEFORE)
        if (family == Family.Z9X) {
            repeat(2) { boot(); assertNoRestart() }
            boot()
            assertThat(restart).isEqualTo("reboot,fastboot")
        }
    }

    // ---- lumen_rescue.sh

    private val TwoSlots.count get() = unit.read("$RESCUE/count").trimEnd()
    private val TwoSlots.rescueLog get() = unit.read("$RESCUE/log.txt")

    @Test fun theFourthStartInARowGoesIntoFastbootd() = on(Family.Z9X) {
        for (n in 1..3) { boot(); assertNoRestart(); assertThat(count).isEqualTo("$n _a") }
        boot()
        assertThat(restart).isEqualTo("reboot,fastboot")
        assertThat(count).isEqualTo("0 _a")
        assertThat(rescueLog).contains("RESCUE: 3 starts of _a in a row did not complete boot")
        assertThat(logcat).contains("lumen_rescue RESCUE")
        boot()   // somebody left fastbootd
        assertNoRestart()
        assertThat(count).isEqualTo("1 _a")
    }

    @Test fun aCompletedStartBeginsTheCountAnew() = on(Family.Z9X) {
        repeat(2) { boot() }
        complete()
        assertThat(count).isEqualTo("0 _a")
        assertThat(rescueLog).contains("boot completed on _a (start 2)")
        repeat(3) { boot(); assertNoRestart() }
        complete()
        boot()
        assertNoRestart()
    }

    @Test fun eachHalfHasItsOwnTries() = on(Family.Z9X) {
        unit.write("$RESCUE/count", "3 _b\n")
        boot()
        assertNoRestart()
        assertThat(count).isEqualTo("1 _a")
        assertThat(rescueLog).contains("slot _b -> _a: count starts over (was 3)")
    }

    @Test fun theRescueLeavesAnUpdateToTheGateFirst() {
        on(Family.Z9X) {
            updateToB()
            repeat(4) { boot() }
            assertTakenBack()
            assertThat(rescueLog).contains("update slot, lumen_ota.sh rolls back first")
            assertThat(count).isEqualTo("4 _b")
            boot()
            assertThat(count).isEqualTo("1 _a")
        }
        // it ends before the gate runs, every time
        on(Family.Z9X) {
            updateToB()
            for (n in 1..7) {
                hal.change(b = "15/6/0")
                boot(until = "init")
                assertThat(restart).isEqualTo(if (n < 7) "" else "reboot,fastboot")
                assertThat(count).isEqualTo(if (n < 7) "$n _b" else "0 _b")
            }
        }
        // marked, or no gate: no waiting
        on(Family.Z9X) { updateToB(); hal.change(b = "15/1/1", merge = Merge.MERGING); repeat(3) { boot(); assertNoRestart() }; boot(); assertThat(restart).isEqualTo("reboot,fastboot") }
        on(Family.Z9X) { updateToB(); properties["ro.lumen.ota.gate"] = "0"; repeat(3) { boot(); assertNoRestart() }; boot(); assertThat(restart).isEqualTo("reboot,fastboot") }
    }

    @Test fun theRescueCanBeTurnedOff() {
        on(Family.Z9X) {
            properties["ro.lumen.rescue"] = "0"
            repeat(5) { boot(); assertNoRestart() }
            assertThat(count).isEqualTo("5 _a")
            assertThat(rescueLog).contains("rescue is off")
        }
        on(Family.Z9X) { unit.write("$RESCUE/off", ""); repeat(4) { boot(); assertNoRestart() } }
        // turned off in an image before the rename. lumen-compat(3.0)
        on(Family.Z9X) {
            unit.write("/metadata/z9x_rescue/off", "")
            unit.write("/metadata/z9x_rescue/count", "3 _a\n")
            boot()
            assertNoRestart()
            assertThat(count).isEqualTo("4 _a")
            assertThat(unit.has("$RESCUE/off") && !unit.has("/metadata/z9x_rescue")).isTrue()
        }
    }

    @Test fun aCountThatCannotBeKeptRestartsNothing() {
        on(Family.Z9X) {
            assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
            unit.write("$RESCUE/count", "3 _a\n").setPosixFilePermissions(PosixFilePermissions.fromString("r--r--r--"))
            unit.file(RESCUE).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
            boot(until = "init")
            assertNoRestart()
            assertThat(logcat).contains("cannot be reset: no reboot")
            unit.file(RESCUE).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        on(Family.Z9X) { unit.write("$RESCUE/count", "x\u0001y\n"); boot(); assertNoRestart(); assertThat(count).isEqualTo("1 _a") }
        on(Family.Z9X) { complete(); assertThat(count).isEqualTo("0 _a") }
    }

    @Test fun theLogOfTheRescueDoesNotGrow() = on(Family.Z9X) {
        unit.write("$RESCUE/log.txt", "x".repeat(70 * 1024))
        boot()
        assertThat(unit.has("$RESCUE/log.old")).isTrue()
        assertThat(unit.lines("$RESCUE/log.txt")).hasSize(1)
    }

    private companion object { const val RESCUE = "/metadata/lumen_rescue" }
}
