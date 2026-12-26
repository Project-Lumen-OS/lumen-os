// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.io.path.deleteExisting
import org.junit.jupiter.api.Test
import org.lumen.ota.start.TwoSlots.Companion.CONF
import org.lumen.shell.Answer

/** What the boot HAL and the settings of the gate say, and all that they may say wrong: the gate acts on an answer that it knows and on nothing else. */
class GateAnswersTest {
    /** An update at its fourth start, which the gate would take back. */
    private fun atTheLimit(family: Family, case: TwoSlots.() -> Unit) = on(family) { updateToB(); state("attempts", "3 _b"); case() }

    // ---- is the running half marked?

    @OnBothWays fun anAnswerThatNobodyKnowsTakesNothingBack(family: Family) {
        for (fault in listOf(Fault.REFUSED, Fault.ONE_LINE_MORE, Fault.OTHER_WORDS)) atTheLimit(family) {
            hal.faults["is-slot-marked-successful"] = fault
            boot()
            assertNoWayBack("cannot read whether slot _b is marked (boot HAL)")
            assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:marked unknown")
            assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
        }
    }

    @OnBothWays fun aHalThatHangsIsLeftAfterTwoSeconds(family: Family) = atTheLimit(family) {
        hal.hangs = true
        boot()
        assertNoWayBack("cannot read whether slot _b is marked (boot HAL)")
        assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:current slot unknown")
        assertThat(log).contains("failed (rc 124)")
    }

    @OnBothWays fun aHalThatRefusesEverythingTakesNothingBack(family: Family) = atTheLimit(family) {
        hal.broken = true
        boot()
        assertNoWayBack("cannot read whether slot _b is marked (boot HAL)")
    }

    @OnBothWays fun withoutAHalTheLastStepIsLeft(family: Family) = on(family) {
        updateToB()
        hal.gone = true
        for (n in 1..4) { boot(); assertNoRestart(); assertThat(attempt).isEqualTo("$n") }
        assertNoWayBack("cannot read whether slot _b is marked (boot HAL)")
        assertThat(verified).isFalse()
        assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:current slot unknown")
        escapeAfter(8)   // the gate has given up, so nobody waits for it
        assertLastStep(Completed.UNKNOWN)
        if (family == Family.Z9X) {
            boot()
            assertThat(restart).isEqualTo("reboot,fastboot")
            assertThat(unit.read("/metadata/lumen_rescue/count")).isEqualTo("0 _b\n")
        }
    }

    @OnBothWays fun aStartThatHangsWithoutAHalIsRestarted(family: Family) = on(family) {
        updateToB()
        boot()
        hal.gone = true
        gate("watch")
        assertThat(restart).isEqualTo("reboot,lumen-ota-stuck")
        assertThat(state("no_rollback")).startsWith("_b ")
    }

    // ---- was the other half made the active one?

    @OnBothWays fun aSwitchThatIsRefusedOrDoesNotHappenIsNoWayBack(family: Family) {
        for (fault in listOf(Fault.REFUSED, Fault.NOT_DONE)) atTheLimit(family) {
            hal.faults["set-active-boot-slot"] = fault
            boot()
            assertNoWayBack("setActiveBootSlot(0) failed")
            assertThat(hal.calls).containsAtLeast("set-active-boot-slot 0", "get-active-boot-slot").inOrder()
            if (fault == Fault.NOT_DONE) assertThat(log).contains("active slot reads 1 after set")
        }
    }

    @OnBothWays fun aSwitchThatHappenedCountsWhateverTheAnswerWas(family: Family) = atTheLimit(family) {
        hal.faults["set-active-boot-slot"] = Fault.DONE_WITH_OTHER_WORDS
        boot()
        assertTakenBack()
        assertThat(hal.toString()).isEqualTo("a=15/6/1 b=14/5/0 SNAPSHOTTED")
        assertThat(log).contains("reply not understood, but the active slot reads 0")
    }

    // ---- was the mark taken?

    @OnBothWays fun aMarkThatIsRefusedRestartsNothing(family: Family) = on(family) {
        updateToB()
        hal.faults["mark-boot-successful"] = Fault.REFUSED
        boot()
        complete()
        assertNoRestart()
        assertThat(ota to why).isEqualTo("unhealthy" to "healthy, but markBootSuccessful failed (boot HAL)")
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun aMarkCountsOnlyWhenItCanBeReadBack(family: Family) = on(family) {
        updateToB()
        boot()
        hal.faults["is-slot-marked-successful"] = Fault.REFUSED
        complete()
        assertNoRestart()
        assertThat(ota to why).isEqualTo("unhealthy" to "healthy, but markBootSuccessful failed (no read-back) (boot HAL)")
        assertThat(state("attempts") to state("no_rollback")).isEqualTo("1 _b" to null)
        hal.faults.clear()
        boot()   // it had been taken after all
        assertThat(ota).isEqualTo("merging")
        assertThat(state("attempts")).isNull()
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
    }

    @OnBothWays fun aHalfThatNeverKeepsItsMarkIsTakenBackInTheEnd(family: Family) = on(family) {
        updateToB()
        hal.faults["mark-boot-successful"] = Fault.NOT_DONE
        for (n in 1..3) {
            boot()
            complete()
            assertNoRestart()
            assertThat(ota to why).isEqualTo("unhealthy" to "healthy, but markBootSuccessful failed (no read-back) (boot HAL)")
            assertThat(state("attempts") to state("no_rollback")).isEqualTo("$n _b" to null)
        }
        boot()
        assertTakenBack()
        assertThat(hal.toString()).isEqualTo("a=15/6/1 b=14/2/0 SNAPSHOTTED")
    }

    // ---- the words of bootctl, on the HB

    /** Yes is "1" with exit 0 and no is "0" with exit 70. An error has exit 70 too. */
    @Test fun onlyTheWholeAnswerOfBootctlIsYesOrNo() {
        val others = listOf(70 to "", 0 to "", 70 to "1\n", 0 to "0\n", 1 to "1\n", 64 to "0\n", 0 to "yes\n", 0 to "1\n1\n", 0 to " 1\n", 0 to "01\n", 70 to "Error calling isSlotBootable()\n")
        for (verb in listOf("is-slot-marked-successful", "is-slot-bootable")) on(Family.HB) {
            boot()
            complete()
            for ((answer, meaning) in listOf((0 to "1\n") to "1", (70 to "0\n") to "0") + others.map { it to "?" }) {
                hal.said[verb] = Answer(answer.first, answer.second)
                ask("probe")
                val word = if (verb == "is-slot-bootable") "bootable" else "marked"
                assertWithMessage("$verb $answer").that(log.trimEnd().lines().last()).contains("$word a=$meaning b=$meaning")
                assertWithMessage("$verb $answer").that(this["sys.lumen.ota.hal"]).isEqualTo(if (meaning == "?") "bad:$word unknown" else "ok")
            }
            assertNoRestart()
            assertNoUpdate()
        }
    }

    @Test fun anAnswerOfBootctlWithSomethingElseInItIsNone() {
        val merge = "the snapshot merge status is unknown (boot HAL)"
        val bootable = "cannot read whether slot _a is bootable (boot HAL)"
        for ((verb, reason) in listOf("get-snapshot-merge-status" to merge, "is-slot-bootable" to bootable))
            for (fault in listOf(Fault.OTHER_WORDS, Fault.ONE_LINE_MORE, Fault.REFUSED)) atTheLimit(Family.HB) {
                hal.faults[verb] = fault
                boot()
                assertNoWayBack(reason)
                assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
            }
    }

    @Test fun aSwitchThatBootctlTookIsNotDoubtedForItsReadBack() = atTheLimit(Family.HB) {
        hal.faults["get-active-boot-slot"] = Fault.ONE_LINE_MORE
        boot()
        assertTakenBack()
        assertThat(log).contains("accepted, the active slot cannot be read back")
    }

    @Test fun aMarkThatBootctlAnswersWithAWordIsNotTaken() = on(Family.HB) {
        updateToB()
        hal.faults["mark-boot-successful"] = Fault.DONE_WITH_OTHER_WORDS
        boot()
        complete()
        assertNoRestart()
        assertThat(ota to why).isEqualTo("unhealthy" to "healthy, but markBootSuccessful failed (boot HAL)")
    }

    @Test fun theUpdaterHearsWhyTheHalIsOfNoUse() {
        for ((why, wrong) in listOf<Pair<String, TwoSlots.() -> Unit>>(
            "no bootctl" to { unit.file("/system/bin/bootctl").deleteExisting() },
            "current slot 0, slot suffix _b" to { properties["ro.boot.slot_suffix"] = "_b"; hal.mistaken = 0 },
            "merge status unknown" to { hal.faults["get-snapshot-merge-status"] = Fault.ONE_LINE_MORE },
            "current slot unknown" to { hal.spoil() })) on(Family.HB) {
            boot()
            wrong()
            ask("probe")
            assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:$why")
            assertNoRestart()
        }
    }

    // ---- bootctl behind a service that is not there, on the others

    @Test fun bootctlHelpsWhereTheServiceDoesNotAnswer() {
        on(Family.Z9X) {
            installBootctl()
            hal.noService = true
            updateToB()
            boot()
            assertThat(ota).isEqualTo("pending")
            complete()
            assertThat(ota).isEqualTo("marked")
            assertThat(hal.toString()).isEqualTo("a=14/2/1 b=15/1/1 SNAPSHOTTED")
        }
        atTheLimit(Family.Z9X) {
            installBootctl()
            hal.noService = true
            boot()
            assertTakenBack()
            assertThat(hal.toString()).isEqualTo("a=15/6/1 b=14/5/0 SNAPSHOTTED")
        }
    }

    // ---- ota_gate.conf

    @OnBothWays fun withoutItsSettingsTheGateDoesNothing(family: Family) = atTheLimit(family) {
        unit.file(CONF).deleteExisting()
        boot()
        assertNoWayBack("gate conf missing or invalid")
        assertThat(this["sys.lumen.ota.hal"]).isEqualTo("bad:conf")
        gate("watch")
        assertNoRestart()
        complete()
        assertThat(ota to why).isEqualTo("unhealthy" to "gate conf missing or invalid: not checked, not marked")
        assertThat(hal.calls).isEmpty()
        boot()
        escapeAfter(8)
        assertNoRestart()
        assertThat(log).contains("names no last step: slot _b stays as it is")

        // one line is wrong and last= is right: fastbootd needs nothing else, a restart asks first whether the half is marked
        unit.write(CONF, family.settings.replace(Regex("(?m)^deadline=.*"), "deadline=0"))
        boot()
        escapeAfter(8)
        if (family.fastbootd) assertThat(restart).isEqualTo("reboot,fastboot") else assertNoRestart()
        if (!family.fastbootd) assertThat(log).containsMatch("gate conf: line .*: deadline: bad value")
    }

    @OnBothWays fun aLineThatIsNotExactlyRightRefusesThemAll(family: Family) = on(family) {
        val good = family.settings.lines().filter { it.isNotEmpty() && !it.startsWith("#") }.associate { it.substringBefore('=') to it }
        fun probe(lines: Collection<String>, end: String = "\n"): String {
            unit.write(CONF, lines.joinToString("\n") + end)
            properties += mapOf("sys.lumen.ota" to "pending", "sys.lumen.ota.hal" to "")
            gate("decide")
            return this["sys.lumen.ota.hal"]
        }
        updateToB()
        boot()
        val bad = listOf(good - "hal", good - "last") + listOf("last=recovery", "hal=hidl", "deadline=0480", "deadline=99999", "deadline=480\r", "max_attempts=x", "max_attempts=0", "start_count_max=1", "lamp=other_main",
            "ns=ro.other").map { good + (it.substringBefore('=') to it) } + listOf("health=", "health=zygote  surfaceflinger", "health=Zygote").map { good - "lamp" + ("health" to it) }
        for (lines in bad.map { it.values } + listOf(good.values + "hal=${family["hal"]}", good.values + "extra=1", good.values + "max_attempts 3", good.values.map { if (it == good["health_delay"]) " $it" else it }))
            assertWithMessage("$lines").that(probe(lines)).isEqualTo("bad:conf")
        assertThat(state("no_rollback")).isEqualTo("_b gate conf missing or invalid")
        assertThat(probe(listOf("# a comment", "") + good.values)).isEqualTo("ok")
        assertWithMessage("no lamp, and no end of the last line").that(probe((good - "lamp").values, end = "")).isEqualTo("ok")
        assertThat(hal.calls).doesNotContain("set-active-boot-slot 0")
        assertNoRestart()
    }
}
