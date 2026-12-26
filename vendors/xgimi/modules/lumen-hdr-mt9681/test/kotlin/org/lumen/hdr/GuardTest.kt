// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdr

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.appendText
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Projector
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * Lumen HDR on an image whose Lumen Core loads no modules: the guard (lumen_hdr_guard.sh) looks once a second at what the app wants. It loads the kernel module only on the kernel and
 * the drivers on which it was proven, and puts the picture of the stock back when the app or its data are gone.
 */
class GuardTest {
    @AutoClose private val unit = Projector()
    private lateinit var guard: Projector.Running
    private var kernelRefuses = false
    /** The module does not take this parameter, or does not let itself be unloaded. */
    private var fixed = ""
    private var stays = false
    /** Whether the curve was still on when the module had to go. */
    private var onAtTheEnd = ""

    init {
        for (folder in listOf(FILES, "/sys/fs/cgroup")) unit.folder(folder)
        unit.write("/dev/kmsg", "")
        unit.write("/proc/sys/kernel/modules_disabled", "0\n")
        unit.write(HIDDEN, "2\n")
        // the third name only begins like the first one
        unit.write("/proc/kallsyms", "ffffffd926f00000 T some_fn\t[mik]\nffffffd926fd97c4 t _enTmoCustomizeType\t[kdrv_xc]\nffffffd926fd9038 d _VR_client\t[kdrv_xc]\nffffffd926fd0000 t _enTmoCustomizeType_x\t[kdrv_xc]\n")
        for (driver in DRIVERS) unit.write("/vendor/lib/modules/$driver.ko", "stock $driver\n")
        unit.write(MODULE, "the bytes of the module\n")
        unit.write("$FILES/state", "")
        unit.program("uname") { say(KERNEL) }
        unit.program("insmod") { args ->
            if (kernelRefuses) return@program refuse()
            for (word in args.filter { '=' in it }) unit.write("$PARAMETERS/${word.substringBefore('=')}", word.substringAfter('=') + "\n")
            if (fixed.isNotEmpty()) unit.file("$PARAMETERS/$fixed").deleteExisting().also { unit.folder("$PARAMETERS/$fixed") }   // nobody writes into a folder
            unit.write("/sys/kernel/lumen_hdr/stats", "mode 0x00 tmo_bit 0\nenable 0 mode 3 handle 0x36000000 hdr_type 1 hdr10_type 1 dirty 0 paused 0\nluma bits 0 min 0 max 0 avg 0 cust_mode 1 pq_active 1\nmeta mode 1 nits 0\n")
            done
        }
        unit.program("rmmod") {
            onAtTheEnd = parameter("enable")
            if (stays) return@program refuse()
            for (place in listOf("/sys/module/lumen_hdr", "/sys/kernel/lumen_hdr")) unit.file(place).toFile().deleteRecursively()
            done
        }
    }

    private fun sha(path: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(unit.read(path).toByteArray()))

    /** The app starts the guard with what it was proven on: the module and drivers of now. Then [change] is another one. */
    private fun starts(change: () -> Unit = {}) {
        val proven = arrayOf("${unit.file(FILES)}", "${unit.file(APP)}", sha(MODULE), KERNEL, DRIVERS.joinToString(",") { sha("/vendor/lib/modules/$it.ko") })
        change()
        guard = unit.start(Tree.file("vendors/xgimi/modules/lumen-hdr-mt9681/assets/lumen_hdr/lumen_hdr_guard.sh"), *proven, with = mapOf("LHG_ROOT" to "${unit.root}"))
    }

    private var asked = 0
    /** The app wants this, and the guard has looked. */
    private fun wants(what: String) {
        unit.write("$FILES/want", "$what t${++asked}\n")
        unit.pass(2.0)
    }

    private val state get() = unit.lines("$FILES/state").associate { it.substringBefore('=') to it.substringAfter('=') }
    private fun parameter(name: String) = unit.read("$PARAMETERS/$name").trim()
    private val loads get() = unit.calls("insmod")
    private val loaded get() = unit.has(PARAMETERS)

    @Test fun theAppTurnsItOnChangesTheLevelAndTurnsItOff() {
        starts()
        assertThat(unit.read("/dev/lhdr/guard.pid")).isEqualTo("${guard.pid}\n")
        assertThat(unit.read("/sys/fs/cgroup/cgroup.procs")).isEqualTo("${guard.pid}\n")   // or init would end it with adbd
        assertThat(state).containsAtLeast("guard", "1", "loaded", "0")
        assertThat(loads).isEmpty()

        wants("200")
        assertThat(state).containsAtLeast("token", "t1", "loaded", "1", "enable", "1", "panel", "2000", "hdr", "1", "pq", "1", "err", "")
        assertThat(loads.single()).startsWith("${unit.file(MODULE)} enable=0 mode=3 hdr10_type=1 ")
        assertThat(loads.single()).endsWith(" tmo_type_addr=0xffffffd926fd97c4 vr_client_addr=0xffffffd926fd9038 meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85")
        assertThat(unit.read(HIDDEN)).isEqualTo("2\n")

        wants("340")
        assertThat(state).containsAtLeast("token", "t2", "panel", "3405")
        assertThat(parameter("target_dnits")).isEqualTo("3405")
        assertThat(loads).hasSize(1)
        unit.pass(5.0)   // a request is done once, and not at each look
        assertThat(unit.lines("/dev/kmsg").filter { "on, panel" in it }).hasSize(2)

        wants("off")
        assertThat(state).containsAtLeast("token", "t3", "loaded", "0")
        assertThat(loaded).isFalse()
        assertWithMessage("the curve goes before the module").that(onAtTheEnd).isEqualTo("0")
        wants("200")
        assertThat(state).containsAtLeast("token", "t4", "enable", "1")
        assertThat(loads).hasSize(2)
        wants("bogus")   // what nobody knows is off
        assertThat(state).containsAtLeast("want", "off", "loaded", "0")
        assertThat(loads).hasSize(2)
    }

    @Test fun withoutTheAppOrItsDataThePictureOfTheStockComesBack() {
        starts()
        wants("200")
        unit.file("$FILES/want").deleteExisting()
        unit.pass(2.0)
        assertThat(state["loaded"]).isEqualTo("0")
        assertThat(unit.calls("rmmod")).hasSize(1)
        wants("340")
        assertThat(loaded).isTrue()
        unit.file(APP).toFile().deleteRecursively()
        unit.pass(3.0)
        assertThat(unit.lines("/dev/kmsg").last()).endsWith("app removed")
        assertThat(guard.ended()).isEqualTo(0)
        assertThat(loaded).isFalse()
        assertThat(unit.has("/dev/lhdr")).isFalse()
    }

    private fun refuses(why: String, change: () -> Unit) {
        starts(change)
        wants("200")
        assertThat(state).containsAtLeast("err", why, "loaded", "0")
        assertWithMessage(why).that(loads).isEmpty()
        assertThat(unit.read(HIDDEN)).isEqualTo("2\n")
    }

    @Test fun anotherDriverOfTheDisplay() = refuses("other_driver") { unit.write("/vendor/lib/modules/kdrv_xc.ko", "another build\n") }
    @Test fun anotherKernel() = refuses("other_kernel") { unit.program("uname") { say("5.15.192-other") } }
    @Test fun aModuleThatSomebodyChanged() = refuses("module_changed") { unit.file(MODULE).appendText("changed\n") }
    @Test fun aKernelThatDoesNotNameItsAddresses() = refuses("no_kallsyms") { unit.write("/proc/kallsyms", unit.lines("/proc/kallsyms").filter { "kdrv_xc" !in it }.joinToString("") { it + "\n" }) }
    @Test fun aKernelThatHidesItsAddresses() = refuses("no_kallsyms") { unit.write("/proc/kallsyms", unit.read("/proc/kallsyms").replace(Regex("(?m)^[0-9a-f]{16}"), "0".repeat(16))) }
    @Test fun aKernelThatTakesNoModulesAnyMore() = refuses("modules_disabled") { unit.write("/proc/sys/kernel/modules_disabled", "1\n") }

    @Test fun aKernelThatRefusesTheModule() {
        kernelRefuses = true
        starts()
        wants("200")
        assertThat(state).containsAtLeast("err", "load_refused", "loaded", "0")
    }

    /** Half of its parameters would be a picture that nobody has seen. */
    @Test fun aModuleThatDoesNotTakeAParameterIsTakenAway() {
        fixed = "target_dnits"
        starts()
        wants("200")
        assertThat(state).containsAtLeast("err", "parameters_refused", "loaded", "0")
        assertThat(loaded).isFalse()
    }

    @Test fun aModuleThatDoesNotLeaveIsSwitchedOffAndTold() {
        starts()
        wants("200")
        stays = true
        wants("off")
        assertThat(state).containsAtLeast("err", "unload_refused", "loaded", "1", "enable", "0")
    }

    @Test fun aGuardThatIsReplacedLeavesThePictureAsItIs() {
        starts()
        wants("200")
        guard.signal("TERM")
        assertThat(parameter("enable")).isEqualTo("1")
        assertThat(unit.has("/dev/lhdr/guard.pid")).isFalse()
        assertThat(unit.calls("rmmod")).isEmpty()
    }

    @Test fun theAnswerGoesOnlyIntoTheFileOfTheApp() {
        starts()
        wants("200")
        unit.file("$FILES/state").deleteExisting()
        wants("off")
        assertThat(unit.has("$FILES/state")).isFalse()
        assertThat(loaded).isFalse()   // it obeys all the same
        val elsewhere = unit.beside.resolve("elsewhere").apply { writeText("of somebody else") }
        unit.file("$FILES/state").createSymbolicLinkPointingTo(elsewhere)
        wants("200")
        assertThat(elsewhere.readText()).isEqualTo("of somebody else")
    }

    private companion object {
        const val APP = "/data/user/0/org.lumen.module.hdr"
        const val FILES = "$APP/files"
        const val MODULE = "/dev/lhdr/lumen_hdr.ko"
        const val PARAMETERS = "/sys/module/lumen_hdr/parameters"
        const val HIDDEN = "/proc/sys/kernel/kptr_restrict"
        const val KERNEL = "5.15.192-android14-11-gc245c06d4331-dirty"
        val DRIVERS = listOf("kdrv_xc", "utpa2k", "mik")
    }
}
