// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Ended
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done

/**
 * Somebody installs Lumen OS out of Lumen OS Live. lumen_dsu_install.sh starts the installer as root, but only with the plan that he confirmed, holds the projector awake
 * while it writes, and never leaves the locked window of the app waiting for an installer that has died.
 */
class InstallScriptTest {
    @AutoClose private val unit = Projector()
    /** What the installer does; it is a class of the app under app_process. */
    private var installer: () -> Answer = { done }

    init {
        unit.properties += mapOf("ro.gsid.image_running" to "1", "${DSU}request" to "check")
        unit.write(APK, "")
        unit.program("app_process") { installer() }
        unit.file("/system/bin/app_process").createParentDirectories().createSymbolicLinkPointingTo(unit.standIn("app_process"))
        for (file in listOf(HOLD, RELEASE)) unit.write(file, "")
    }

    private fun run(vararg words: String): Ended = unit.run(Tree.file("vendors/xgimi/apps/live-installer/image/lumen_dsu_install.sh"), *words, with = mapOf("LUMEN_DSU_ROOT" to "${unit.root}"))
    private operator fun get(name: String) = unit.properties[DSU + name].orEmpty()
    private operator fun set(name: String, value: String) { unit.properties[DSU + name] = value }
    private val started get() = unit.calls("app_process").map { it.removePrefix("/system/bin org.lumen.dsuinstall.RootMain ") }

    private fun stops(why: String, vararg words: String) {
        val end = run(*words)
        assertThat(started).isEmpty()
        assertThat(end.exit).isEqualTo(1)
        assertThat(this["state"]).isEqualTo("blocked")
        assertThat(this["msg"]).isEqualTo(why)
    }

    @Test fun aCheckStartsTheInstallerOfTheImage() {
        assertThat(run("check").said).isEmpty()
        assertThat(started).containsExactly("check")
        assertThat(unit.calls.single { it.program == "app_process" }.classPath).isEqualTo("${unit.file(APK)}")
        assertThat(this["request"]).isEmpty()
        assertThat(unit.has("/data/lumen_dsu")).isTrue()
    }

    @Test fun itOnlyWorksInLumenOsLive() {
        unit.properties["ro.gsid.image_running"] = "0"
        stops("not running as a DSU try", "check")
        unit.properties += mapOf("ro.gsid.image_running" to "1", "ro.lumen.dsu_install" to "0")
        stops("turned off in this image", "check")
        unit.properties.remove("ro.lumen.dsu_install")
        stops("usage: lumen_dsu_install.sh check|install|dry|reboot", "format")
        unit.file(APK).deleteExisting()
        stops("no installer APK at ${unit.file(APK)}", "check")
    }

    @Test fun nothingIsInstalledWithoutAPlanThatSomebodyConfirmed() {
        for (plan in listOf("", "abc;reboot", "0123abcd")) {
            this["confirm"] = plan
            stops("no confirmed plan", "install")
        }
        this["confirm"] = PLAN
        run("install")
        assertThat(started).containsExactly("install $PLAN")
        assertThat(this["confirm"]).isEmpty()   // it holds once
    }

    @Test fun theConsentToTheFilesOfXgimiGoesWithIt() {
        for (word in listOf("install", "dry")) {
            this["confirm"] = PLAN
            this["fwcopy"] = PLAN
            run(word)
        }
        assertThat(started).containsExactly("install $PLAN $PLAN", "dry $PLAN $PLAN").inOrder()
        unit.forget()
        for (consent in listOf("abc;reboot", "0123abcd", "${PLAN}0")) {
            this["confirm"] = PLAN
            this["fwcopy"] = consent
            stops("a malformed consent", "install")
        }
    }

    @Test fun theProjectorStaysAwakeWhileItWrites() {
        this["confirm"] = PLAN
        this["state"] = "installing"
        var held = "" to ""
        installer = { held = unit.read(HOLD) to unit.read(RELEASE); this["state"] = "done"; done }
        val end = run("install")
        assertThat(held).isEqualTo("lumen_dsu\n" to "")
        assertThat(unit.read(RELEASE)).isEqualTo("lumen_dsu\n")
        assertThat(this["state"]).isEqualTo("done")
        assertThat(end.exit to end.said).isEqualTo(0 to "")
    }

    @Test fun aProjectorWithoutThoseFilesInstallsToo() {
        unit.file("/sys/power").toFile().deleteRecursively()
        this["confirm"] = PLAN
        val end = run("install")
        assertThat(started).hasSize(1)
        assertThat(end.exit to end.said).isEqualTo(0 to "")
    }

    /** The window of the app is locked while the state is `installing`. */
    @Test fun anInstallerThatDiedIsToldToTheUser() {
        for ((word, exit) in listOf("install" to 3, "dry" to 137)) {
            unit.write(RELEASE, "")
            this["confirm"] = PLAN
            this["state"] = "installing"
            installer = { Answer(exit) }
            assertThat(run(word).exit).isEqualTo(exit)
            assertWithMessage(word).that(this["state"]).isEqualTo("failed")
            assertThat(this["msg"]).isEqualTo("the installer stopped (exit $exit)")
            assertThat(unit.read(RELEASE)).isEqualTo("lumen_dsu\n")
        }
    }

    @Test fun whatTheInstallerSaidItselfStays() {
        this["confirm"] = PLAN
        this["state"] = "installing"
        installer = { this["msg"] = "FAILED at lp: x"; this["state"] = "failed_stock_safe"; Answer(1) }
        run("install")
        assertThat(this["state"] to this["msg"]).isEqualTo("failed_stock_safe" to "FAILED at lp: x")
        this["state"] = "checking"
        installer = { this["state"] = "ready"; done }
        assertThat(run("check").exit).isEqualTo(0)
        assertThat(this["state"]).isEqualTo("ready")
    }

    @Test fun aCheckThatDiedEndsTooAndKeepsNobodyAwake() {
        this["state"] = "checking"
        installer = { Answer(2) }
        run("check")
        assertThat(this["state"] to this["msg"]).isEqualTo("blocked" to "the check stopped (exit 2)")
        assertThat(unit.read(HOLD) + unit.read(RELEASE)).isEmpty()
    }

    @Test fun initStartsItInLumenOsLiveAlone() {
        val rc = Rc(Tree.text("vendors/xgimi/apps/live-installer/image/lumen_dsu_install.rc"))
        val asked = rc.actions.filter { "${DSU}request" in it.properties }
        assertThat(asked).hasSize(3)
        for (action in asked) assertThat(action.properties).containsEntry("ro.gsid.image_running", "1")
        assertThat(rc.services).hasSize(3)
        for ((name, service) in rc.services) {
            assertThat(name).startsWith("lumen_dsu_")
            assertThat(service.command).matches("/system/bin/sh /system/etc/lumen/lumen_dsu_install\\.sh [a-z]+")
            assertThat(service.options).containsAtLeast("disabled", "oneshot")
        }
    }

    private companion object {
        const val DSU = "sys.lumen.dsu."
        const val APK = "/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"
        const val HOLD = "/sys/power/wake_lock"
        const val RELEASE = "/sys/power/wake_unlock"
        const val PLAN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    }
}
