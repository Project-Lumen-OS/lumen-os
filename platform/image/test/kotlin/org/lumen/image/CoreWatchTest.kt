// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.image

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.refuse
import org.lumen.shell.say
import kotlin.io.path.writeText

/** The first starts after an update of Lumen Core from the Store: lumen_core_watch.sh keeps a good Core and takes a bad one away again. */
class CoreWatchTest {
    private class App(var path: String, var code: Int)

    @AutoClose private val unit = Projector()
    private val apps = sortedMapOf(CORE to App(IMAGE, 100), LINE to App(IMAGE, 100),
        // updates of apps that only look like Lumen Core
        "org.lumen.projectorx" to App("/data/app/x/base.apk", 5), "org.lumen.a.b.projector" to App("/data/app/b/base.apk", 5))
    /** The process of Core at each look, the last one stays. */
    private var pids = listOf("4100")
    private var uninstalls = true

    init {
        unit.program("pidof") { pids.first().also { if (pids.size > 1) pids = pids.drop(1) }.let { if (it.isEmpty()) refuse() else say(it) } }
        unit.program("content") { say("") }
        unit.program("pm") { args ->
            when (args[0]) {
                "path" -> apps[args[1]]?.let { say("package:${it.path}") } ?: refuse()
                "list" -> Answer(out = if (args[2] == "-s") apps.keys.joinToString("") { "package:$it\n" } else "package:${args[3]} versionCode:${apps[args[3]]?.code}\npackage:${args[3]}.other versionCode:7\n")
                else -> when {
                    args.size == 1 -> say("Uninstalling updates to EVERY system app")
                    !uninstalls -> say("Couldn't uninstall package: ${args[1]}")
                    else -> say("Success").also { apps.getValue(args[1]).path = IMAGE }
                }
            }
        }
    }

    private fun updated(name: String, code: Int) { apps[name] = App("/data/app/~~x==/$name-y==/base.apk", code) }
    private fun healthy(name: String, code: Int) { unit.properties["sys.lumen.core.health"] = "$name $code" }

    private fun watch() {
        // ten times longer steps with the deadlines of the image: fewer calls
        val script = unit.beside.resolve("watch.sh").also { it.writeText(Tree.text("platform/image/lumen_core_watch.sh").replace("\nSTEP_S=2\n", "\nSTEP_S=20\n")) }
        val began = unit.clock
        assertThat(unit.run(script, with = mapOf("LUMEN_CORE_WATCH_ROOT" to "${unit.root}")).said).isEmpty()
        watched = (unit.clock - began).toInt()
    }

    private var watched = 0
    private val uninstalled get() = unit.calls("pm").filter { it.startsWith("uninstall") }.map { it.removePrefix("uninstall-system-updates").trim() }
    private operator fun get(name: String) = unit.properties["persist.lumen.core.$name"].orEmpty()
    private val state get() = unit.properties["sys.lumen.core.watch"]
    private val log get() = unit.lines("/data/lumen/core/watch.log")

    @Test fun theCoreOfTheImageIsLeftAlone() {
        unit.properties["persist.lumen.core.trial"] = "$CORE 5"
        watch()
        assertThat(uninstalled).isEmpty()
        assertThat(state).isEqualTo("image")
        assertThat(this["trial"]).isEmpty()
        assertThat(watched).isEqualTo(0)
    }

    @Test fun aHealthyUpdateStaysAfterTheWholeWindow() {
        updated(CORE, 120); healthy(CORE, 120)
        watch()
        assertThat(uninstalled).isEmpty()
        assertThat(this["good"]).isEqualTo("$CORE 120")
        assertThat(this["trial"]).isEmpty()
        assertThat(state).isEqualTo("good $CORE 120")
        assertThat(watched).isAtLeast(600)
        assertThat(log.single()).endsWith("good $CORE 120 starts 1")
    }

    @Test fun aSlowStartIsNoFault() {
        updated(CORE, 121)
        unit.later(100.0) { healthy(CORE, 121) }
        watch()
        assertThat(uninstalled).isEmpty()
        assertThat(this["good"]).isEqualTo("$CORE 121")
    }

    @Test fun aCoreThatNeverSaysThatItIsHealthyGoes() {
        updated(CORE, 130)
        unit.later(190.0) { healthy(CORE, 130) }
        watch()
        assertThat(uninstalled).containsExactly(CORE)
        assertThat(this["refused"]).isEqualTo("130")
        assertThat(this["rollback"]).isEqualTo("$CORE 130 no-health")
        assertThat(state).isEqualTo("rolled-back $CORE 130 no-health")
        assertThat(this["good"]).isEmpty()
        assertThat(watched).isIn(180..189)
        assertThat(log.first()).contains("rollback $CORE 130 no-health")
        // without a restart the old process of the update would go on, whose code is gone
        assertThat(unit.properties["sys.powerctl"]).isEqualTo("reboot,lumen-core-rescue")
        assertThat(log.last()).contains("restart after the rollback of $CORE 130")
    }

    /** The boot loader of some projectors switches them off after a reason that it does not know. */
    @Test fun theRestartHasTheWordOfTheBootLoader() {
        unit.properties["ro.lumen.restart_word"] = "shell"
        updated(CORE, 130)
        watch()
        assertThat(unit.properties["sys.powerctl"]).isEqualTo("reboot,shell,lumen-core-rescue")
    }

    @Test fun aVersionThatWasRefusedBeforeGetsNoSecondRestart() {
        updated(CORE, 130)
        unit.properties["persist.lumen.core.refused"] = "12 130"
        watch()
        assertThat(uninstalled).containsExactly(CORE)
        assertThat(unit.properties["sys.powerctl"]).isNull()
        assertThat(unit.calls("content")).containsExactly("query --uri content://org.lumen.core/info")
    }

    @Test fun aNumberThatOnlyLooksLikeItWasNotRefused() {
        updated(CORE, 130)
        unit.properties["persist.lumen.core.refused"] = "1301 13"
        watch()
        assertThat(unit.properties["sys.powerctl"]).isEqualTo("reboot,lumen-core-rescue")
    }

    @Test fun theHealthOfAnotherVersionDoesNotCount() {
        updated(CORE, 131); healthy(CORE, 1310)
        watch()
        assertThat(this["rollback"]).isEqualTo("$CORE 131 no-health")
    }

    @Test fun aCoreThatStartsAgainAndAgainGoes() {
        updated(CORE, 140); healthy(CORE, 140)
        pids = listOf("4100", "4200", "4300", "4400", "4500", "4600")
        watch()
        assertThat(this["rollback"]).isEqualTo("$CORE 140 crash-loop")
        assertThat(uninstalled).containsExactly(CORE)
    }

    @Test fun threeRestartsAreAllowedAndAMomentWithoutAProcessIsNone() {
        updated(CORE, 141); healthy(CORE, 141)
        pids = listOf("4100", "4200", "", "4300", "4400")
        watch()
        assertThat(uninstalled).isEmpty()
        assertThat(this["good"]).isEqualTo("$CORE 141")
    }

    @Test fun theFourthStartOfTheProjectorWithAnUnconfirmedCoreTakesItAwayAtOnce() {
        updated(CORE, 150); healthy(CORE, 150)
        unit.properties["persist.lumen.core.trial"] = "$CORE 150 3"
        watch()
        assertThat(this["rollback"]).isEqualTo("$CORE 150 boot-loop")
        assertThat(watched).isEqualTo(0)
    }

    @Test fun theThirdStartIsStillWatched() {
        updated(CORE, 151); healthy(CORE, 151)
        unit.properties["persist.lumen.core.trial"] = "$CORE 151 2"
        watch()
        assertThat(uninstalled).isEmpty()
        assertThat(this["good"]).isEqualTo("$CORE 151")
        assertThat(watched).isGreaterThan(0)
    }

    @Test fun theStartsOfAnotherVersionDoNotCount() {
        updated(CORE, 152); healthy(CORE, 152)
        unit.properties["persist.lumen.core.trial"] = "$CORE 99 9"
        watch()
        assertThat(uninstalled).isEmpty()
    }

    @Test fun aConfirmedUpdateIsNoTrialAnyMore() {
        updated(CORE, 153); healthy(CORE, 153)
        unit.properties += mapOf("persist.lumen.core.good" to "$CORE 153", "persist.lumen.core.trial" to "$CORE 153 3")
        watch()
        assertThat(uninstalled).isEmpty()
    }

    @Test fun theListOfRefusedVersionsHasTheNewestEightEachOnce() {
        updated(CORE, 170)
        unit.properties["persist.lumen.core.refused"] = "1 2 x3 4 5 6 7 8 9 170"
        watch()
        assertThat(this["refused"]).isEqualTo("2 4 5 6 7 8 9 170")
    }

    @Test fun anUpdateThatAndroidDoesNotTakeAwayIsToldAndStaysRefused() {
        updated(CORE, 180)
        uninstalls = false
        watch()
        assertThat(state).isEqualTo("failed $CORE 180 no-health")
        assertThat(this["refused"]).isEqualTo("180")
        assertThat(log.last()).contains("rollback $CORE 180 failed")
    }

    @Test fun aCoreWithTheNameOfALineIsWatchedToo() {
        updated(LINE, 190)
        watch()
        assertThat(this["rollback"]).isEqualTo("$LINE 190 no-health")
        assertThat(uninstalled).containsExactly(LINE)   // and neither the other Core nor the apps that only look like one
    }

    @Test fun theLogStaysShort() {
        updated(CORE, 200)
        unit.write("/data/lumen/core/watch.log", (0 until 300).joinToString("") { "old $it\n" })
        watch()
        assertThat(log.size).isAtMost(200)
        assertThat(log.takeLast(2).first()).contains("rollback $CORE 200")
    }

    /** Init alone reads the .rc. Without it nobody would take a bad Core away. */
    @Test fun initStartsItAsRootAfterEachStart() {
        val rc = Rc(Tree.text("platform/image/lumen_core_watch.rc"))
        assertThat(rc.actions.single { it.properties == mapOf("sys.boot_completed" to "1") }.commands).containsExactly("start lumen_core_watch")
        assertThat(rc.services.getValue("lumen_core_watch").command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_core_watch.sh")
        assertThat(rc.services.getValue("lumen_core_watch").options).containsAtLeast("user root", "oneshot", "disabled")
        assertThat(rc.at("post-fs-data")).contains("mkdir /data/lumen/core 0750 root system")
    }

    private companion object {
        const val CORE = "org.lumen.projector"
        const val LINE = "org.lumen.line.projector"
        const val IMAGE = "/system/app/Core/Core.apk"
    }
}
