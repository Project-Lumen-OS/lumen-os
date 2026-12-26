// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.getPosixFilePermissions
import org.junit.jupiter.api.Test
import org.lumen.ota.start.TwoSlots.Companion.NEXT
import org.lumen.ota.start.TwoSlots.Companion.STATE
import org.lumen.shell.Tree

/** Lumen OS Live: the halves, misc and /metadata are those of the stock system below it, and the next start is the stock again. */
class LiveTrialTest {
    private fun live(family: Family, case: TwoSlots.() -> Unit) = on(family) {
        properties["ro.gsid.image_running"] = "1"
        unit.file(STATE).toFile().deleteRecursively()
        case()
        assertThat(hal.calls).isEmpty()
        assertWithMessage("a folder in the /metadata of the stock").that(unit.has(STATE)).isFalse()
    }

    @OnBothWays fun theGateIsOff(family: Family) = live(family) {
        unit.write("/metadata/ota/snapshot-boot", "_b")   // an update, if this were an installation
        boot()
        assertThat(verified).isTrue()
        for (word in listOf("decide", "watch", "health", "mark", "info")) gate(word)
        complete()
        assertThat(ota).isEqualTo("none")
        assertNoRestart()
        assertThat(logcat).contains("DSU try: the OTA gate is off for this boot")
        assertThat(hal.toString()).isEqualTo("a=15/2/1 b=14/3/0 NONE")
    }

    @OnEveryFamily fun aStartThatNeverCompletesGoesBackToTheStock(family: Family) {
        for (starts in listOf(8, 1)) live(family) {
            boot()
            escapeAfter(starts)
            assertThat(restart).isEqualTo("reboot")
            assertThat(logcat).contains("lumen_escape DSU try: rebooting into the stock system")
            assertThat(sleeps.last()).isEqualTo(15)
            gate("escape")
            assertThat(restart).isEqualTo("reboot")
        }
    }

    // ---- "Restart and reinstall with VERSION" of the updater: a request for the app of Lumen OS Live in the stock system

    @OnBothWays fun theUpdaterAsksForAnotherVersionAfterTheRestart(family: Family) = live(family) {
        asksToBeWrittenAgain = true
        // an image of three models, in the words of its own build.prop
        properties["ro.lumen.models"] = Tree.text("devices/g0130/image/hb_prop.txt").lines().single { it.startsWith("ro.lumen.models=") }.substringAfter('=')
        boot()
        complete()
        for (version in listOf("1.0.10-beta2", "1.0.11")) {
            properties += mapOf("sys.lumen.ota.next_version" to version, "sys.lumen.ota.next" to "")
            ask("next")
            assertThat(this["sys.lumen.ota.next"]).isEqualTo("ok")
            assertThat(unit.read(NEXT)).isEqualTo("version=$version\nmodels=G0130,G0148,G0118\n")
            assertThat(PosixFilePermissions.toString(unit.file(NEXT).getPosixFilePermissions())).isEqualTo("rw-------")
        }
        assertNoRestart()
        assertThat(logcat).contains("next: Lumen OS Live asks for 1.0.11 (models G0130,G0148,G0118) after the restart")
    }

    @Test fun aRequestThatIsNoVersionOrNamesNoModelIsRefused() = live(Family.HB) {
        properties["ro.lumen.models"] = "G0130"
        boot()
        fun answer(): String { properties["sys.lumen.ota.next"] = ""; ask("next"); assertThat(unit.has(NEXT)).isFalse(); return this["sys.lumen.ota.next"] }
        for (version in listOf("", "1.0", "1.0.10.", ".1.0.10", "x.1.0", "1.0.x", "1..0.10", "1.0.10-Beta2", "1.0.10;reboot", "1.0.10 x", "1.0.10$(id)", "../1.0.10", "1.0.10/x", "-1.0.10", "version=1.0.10",
            "1.0.10-beta2-0123456789012345678901234567890123")) {
            properties["sys.lumen.ota.next_version"] = version
            assertWithMessage(version).that(answer()).startsWith("bad:version")
        }
        properties["sys.lumen.ota.next_version"] = "1.0.10"
        for (models in listOf("", "G0130;reboot", "g0130", "G0130 g0148")) {
            properties["ro.lumen.models"] = models
            assertWithMessage(models).that(answer()).startsWith("bad:models")
        }
        assertNoRestart()
    }

    @OnBothWays fun anInstalledLumenOsIsNotWrittenAgain(family: Family) = on(family) {
        properties += mapOf("ro.lumen.models" to "G0130", "sys.lumen.ota.next_version" to "1.0.10")
        boot()
        complete()
        ask("next")
        assertThat(this["sys.lumen.ota.next"]).isEqualTo("bad:not_live")
        assertThat(hal.calls).isEmpty()
        assertNoRestart()
    }
}
