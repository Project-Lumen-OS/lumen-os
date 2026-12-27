// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.image

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.appendText
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse

/**
 * A module of the Store brings kernel modules, and Lumen Core asks lumen_kmod.sh for them: who may ask, what is refused before anything is loaded, the load as a whole that
 * leaves nothing behind when one part fails, and the guard that keeps a module out that took the kernel down.
 */
class KernelModulesTest {
    /** What the kernel does with a module: it says [log], now or, for [late], a moment after the load. */
    private class Module(val name: String, val log: String? = null, val late: Boolean = false, val refused: Boolean = false, val parameter: String? = null, val meanwhile: () -> Unit = {}) {
        val bytes = "$name $log $late $refused".toByteArray()
        val sha: String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        override fun toString() = "ko $name $sha"
    }

    @AutoClose private val unit = Projector()
    private val me = Files.getAttribute(unit.root, "unix:uid")
    private val known = mutableMapOf<String, Module>()
    private val busy = mutableSetOf<String>()
    private var later: String? = null

    private val hub = Module("lumen_port")
    private val client = core(Module("lumen_hdr", parameter = "mode"))
    private val newer = core(Module("lumen_hdr", log = "lumen_hdr: v2"))
    private val LOAD = "$hub hub"

    init {
        known[hub.sha] = hub
        unit.write("/system/etc/lumen/lumen_port_k192.ko", hub.bytes)
        unit.write("/system/etc/lumen/kprofiles.tsv", "kernel\tk192\t$K192\nkernel\tk192\t$K192_AGAIN\nkernel\tk167\t$K167\nhub\tk192\t1\tlumen_port_k192.ko\t${hub.sha}\n")
        unit.write("/proc/version", K192 + "\n")
        unit.write("/proc/sys/kernel/modules_disabled", "0\n")
        unit.write("/sys/kernel/lumen_port/install_order", "")
        unit.folder("/sys/fs/pstore")
        packages("org.lumen.projector $me 0 $CORE platform:targetSdkVersion=34 3002,3003 0 34")
        unit.write("$FOLDER/result", "")
        boot(1)
        unit.write("/proc/modules", "mik 4096000 3 - Live 0x0000000000000000 (OE)\n")

        unit.program("dmesg") {
            val now = unit.read(LOG)
            later?.let { unit.file(LOG).appendText(it + "\n") }
            later = null
            Answer(out = now)
        }
        unit.program("insmod") { (file) ->
            val module = known.getValue(Path.of(file).name.removeSuffix(".ko"))
            if (module.late) later = module.log else module.log?.let { unit.file(LOG).appendText(it + "\n") }
            module.meanwhile()
            if (module.refused) return@program refuse()
            unit.file("/proc/modules").appendText(row(module.name))
            module.parameter?.let { unit.write("/sys/module/${module.name}/parameters/$it", "") }
            done
        }
        unit.program("rmmod") { (name) ->
            if (name in busy) return@program refuse()
            unit.write("/proc/modules", unit.lines("/proc/modules").filter { !it.startsWith("$name ") }.joinToString("") { it + "\n" })
            done
        }
    }

    private fun row(name: String) = "$name 16384 0 - Live 0x0000000000000000 (OE)\n"
    private fun packages(vararg rows: String) = unit.write("/data/system/packages.list", (listOf("com.example.evil 10099 0 $EVIL default:targetSdkVersion=34 none 0 1") + rows).joinToString("") { it + "\n" })
    /** Lumen Core has checked [module] and laid it down in its folder. */
    private fun core(module: Module) = module.also { known[it.sha] = it; unit.write("$FOLDER/${it.sha}.ko", it.bytes) }

    /** The projector starts, for the [number]th time. */
    private fun boot(number: Int) {
        unit.write("/proc/sys/kernel/random/boot_id", id(number) + "\n")
        unit.write(LOG, "")
        unit.write("/proc/modules", "")
        unit.file("/dev/lumen_kmod/state").toFile().delete()
    }

    private fun id(boot: Int) = "$boot".repeat(8) + "-1111-1111-1111-111111111111"

    private fun loader() = assertThat(unit.run(Tree.file("platform/image/lumen_kmod.sh"), with = mapOf("LUMEN_KMOD_ROOT" to "${unit.root}")).exit).isEqualTo(0)

    private fun request(folder: String, token: String, vararg lines: Any, core: Int = 100, profile: String = "k192", mode: String = "auto") {
        unit.write("$folder/req", (listOf("req $token", "core $core", "profile $profile", "mode $mode") + lines).joinToString("") { "$it\n" })
    }

    private var asked = 0
    /** Lumen Core asks for [verb] with these lines: the answer without the token. */
    private fun ask(verb: String, vararg lines: Any, core: Int = 100, profile: String = "k192", mode: String = "auto"): String {
        val token = "$verb-t${++asked}"
        request(FOLDER, token, *lines, core = core, profile = profile, mode = mode)
        unit.properties[REQUEST] = token
        unit.forget()
        loader()
        return unit.properties[ANSWER].orEmpty().also { assertThat(it).startsWith("$token ") }.removePrefix("$token ")
    }

    /** The loads and unloads by the names of the modules. */
    private val moved get() = unit.calls.filter { it.program in setOf("insmod", "rmmod") }.map { call -> call.program + " " + call.args[0].substringAfterLast('/').removeSuffix(".ko").let { known[it]?.name ?: it } }
    private val inKernel get() = unit.lines("/proc/modules").map { it.substringBefore(' ') }.filter { it.startsWith("lumen_") }
    private val journal get() = unit.lines("/data/lumen/kmod/journal")
    private val result get() = unit.lines("$FOLDER/result")
    private val staged get() = unit.file("/dev/lumen_kmod").toFile().list()!!.filter { ".ko" in it }

    private fun refusedBeforeAnything(answer: String, why: String) {
        assertThat(answer).isEqualTo("refused $why")
        assertThat(moved).isEmpty()
        assertThat(staged).isEmpty()
    }

    // ---- who may ask

    @Test fun whatIsNoRequestGetsNoAnswer() {
        for (word in listOf("load x", "", "nope-1", "load-" + "0".repeat(50), "LOAD-1")) {
            unit.properties[REQUEST] = word
            loader()
            assertThat(unit.properties[ANSWER]).isNull()
        }
    }

    @Test fun nobodyButLumenCoreIsHeard() {
        val store = "/data/user/0/org.lumen.store"
        packages("org.lumen.projector $me 0 $CORE platform:targetSdkVersion=34", "org.lumen.store $me 0 $store platform:privapp:targetSdkVersion=34 3003 0 34")
        for ((token, app) in mapOf("load-e1" to EVIL, "load-e2" to store)) {
            request("$app/files/lumen_kmod", token, LOAD)
            unit.properties[REQUEST] = token
            loader()
            assertThat(unit.properties[ANSWER]).isEqualTo("$token refused caller")
        }
        request(FOLDER, "load-e3", LOAD)
        unit.properties[REQUEST] = "load-e4"   // the file of Core is for another request
        loader()
        assertThat(unit.properties[ANSWER]).isEqualTo("load-e4 refused caller")
        assertThat(moved).isEmpty()
    }

    @Test fun aRequestThatCoreDoesNotOwnIsNotHeard() {
        packages("org.lumen.projector 4242 0 $CORE platform:targetSdkVersion=34 3003 0 34")
        refusedBeforeAnything(ask("load", LOAD), "caller")
        packages("org.lumen.projector $me 0 $CORE default:targetSdkVersion=34 3003 0 34")
        refusedBeforeAnything(ask("load", LOAD), "caller")
    }

    @Test fun oneOddLineRefusesTheWholeRequest() {
        for (line in listOf("ko lumen_hdr nothex", "insmod /data/x.ko", "param lumen_hdr a b;c")) refusedBeforeAnything(ask("load", LOAD, line), "request")
    }

    // ---- refused before anything is loaded

    @Test fun aKernelThatNobodyKnowsLoadsNothing() {
        unit.write("/proc/version", "Linux version 5.15.192-android14-11-gother-dirty (someone@somewhere) #1 SMP PREEMPT\n")
        refusedBeforeAnything(ask("load", LOAD, client), "no_profile")
    }

    @Test fun aRequestForAnotherKernelIsRefused() {
        unit.write("/proc/version", K167 + "\n")
        refusedBeforeAnything(ask("load", LOAD, client), "profile")
        refusedBeforeAnything(ask("load", LOAD, client, profile = "k167"), "hub")   // its image has no hub for it
    }

    @Test fun aSecondBuildOfTheSameKernelIsKnownByItsOwnRow() {
        unit.write("/proc/version", K192_AGAIN + "\n")
        assertThat(ask("load", LOAD, client)).isEqualTo("ok")
    }

    @Test fun aKernelThatTakesNoModulesAnyMoreIsLeftAlone() {
        unit.write("/proc/sys/kernel/modules_disabled", "1\n")
        refusedBeforeAnything(ask("load", LOAD, client), "modules_disabled")
    }

    @Test fun aFileThatIsNotTheOneThatWasCheckedIsRefused() {
        unit.file("$FOLDER/${client.sha}.ko").appendText("changed")
        refusedBeforeAnything(ask("load", LOAD, client), "sha")
        refusedBeforeAnything(ask("load", "ko lumen_port ${client.sha} hub", client), "hub")
        refusedBeforeAnything(ask("load", LOAD, "ko lumen_x ${"0".repeat(64)}"), "missing")
    }

    @Test fun withoutTheLogOfTheKernelNothingIsLoaded() {
        unit.file(LOG).deleteExisting()
        unit.file(LOG).createSymbolicLinkPointingTo(Path.of("/nonexistent/kmsg"))
        refusedBeforeAnything(ask("load", LOAD, client), "kernel_log")
    }

    // ---- a load, a parameter, an update, the end

    @Test fun theHubGoesFirstThenTheModuleItsOrderAndItsParameter() {
        assertThat(ask("load", LOAD, client, "order lumen_hdr 2", "param lumen_hdr mode 200")).isEqualTo("ok")
        assertThat(moved).containsExactly("insmod lumen_port", "insmod lumen_hdr").inOrder()
        assertThat(inKernel).containsExactly("lumen_port", "lumen_hdr")
        assertThat(unit.read("/sys/kernel/lumen_port/install_order")).isEqualTo("lumen_hdr=2\n")
        assertThat(unit.read(MODE)).isEqualTo("200")
        assertThat(journal.map { it.split(' ') }.filter { it[0] == "pending" || it[0] == "ok" }.map { "${it[0]} ${it[2]}" })
            .containsExactly("pending lumen_port", "ok lumen_port", "pending lumen_hdr", "ok lumen_hdr").inOrder()
        assertThat(result).containsAtLeast("status ok", "profile k192", "loaded lumen_port ${hub.sha}", "loaded lumen_hdr ${client.sha}")
        assertThat(staged).isEmpty()

        assertThat(ask("load", LOAD, client)).isEqualTo("ok")
        assertThat(moved).isEmpty()
    }

    @Test fun onlyAParameterOfAModuleOfOursIsSet() {
        ask("load", LOAD, client)
        assertThat(ask("param", "param lumen_hdr mode 340")).isEqualTo("ok")
        assertThat(unit.read(MODE)).isEqualTo("340")
        assertThat(ask("param", "param lumen_hdr nokey 1")).isEqualTo("failed param")
        val elsewhere = unit.beside.resolve("elsewhere")
        unit.file("/sys/module/lumen_hdr/parameters/link").createSymbolicLinkPointingTo(elsewhere)
        assertThat(ask("param", "param lumen_hdr link 1")).isEqualTo("failed param")
        assertThat(elsewhere.exists()).isFalse()
        unit.write("/sys/module/mik/parameters/mode", "7")
        assertThat(ask("param", "param mik mode 1")).isEqualTo("failed param")
        assertThat(unit.read("/sys/module/mik/parameters/mode")).isEqualTo("7")
    }

    @Test fun anUpdateTakesTheOldOneOutFirst() {
        ask("load", LOAD, client)
        assertThat(ask("load", LOAD, newer)).isEqualTo("ok")
        assertThat(moved).containsExactly("rmmod lumen_hdr", "insmod lumen_hdr").inOrder()
        assertThat(result).contains("loaded lumen_hdr ${newer.sha}")
        assertThat(journal).contains("gone ${id(1)} lumen_hdr ${client.sha}")
    }

    @Test fun theEndTakesOurModulesOutAndNoOtherOne() {
        unit.write("/proc/modules", row("mik"))
        ask("load", LOAD, client)
        busy += "lumen_hdr"
        assertThat(ask("unload", "unload lumen_hdr")).isEqualTo("failed busy")
        assertThat(inKernel).contains("lumen_hdr")
        busy.clear()
        assertThat(ask("unload", "unload lumen_hdr", "unload lumen_port", "unload mik")).isEqualTo("ok")
        assertThat(moved).containsExactly("rmmod lumen_hdr", "rmmod lumen_port").inOrder()
        assertThat(unit.read("/proc/modules")).startsWith("mik ")
        assertThat(result.filter { it.startsWith("loaded") }).isEmpty()
        assertThat(journal).contains("gone ${id(1)} lumen_port ${hub.sha}")
    }

    @Test fun aModuleOfThatNameThatSomebodyElseLoadedIsNotTouched() {
        unit.write("/proc/modules", row("lumen_hdr"))
        assertThat(ask("load", LOAD, client)).isEqualTo("refused taken")
        assertThat(inKernel).containsExactly("lumen_hdr")
    }

    // ---- the kernel does not like it

    /** A module whose load leaves [log] in the log of the kernel: both go again, the newest first. */
    private fun goesAgain(word: String, log: String, late: Boolean = false) {
        val bad = core(Module("lumen_bad", log, late))
        assertThat(ask("load", LOAD, bad, mode = "user")).isEqualTo("failed $word")
        assertThat(moved).containsExactly("insmod lumen_port", "insmod lumen_bad", "rmmod lumen_bad", "rmmod lumen_port").inOrder()
        assertThat(inKernel).isEmpty()
        assertThat(journal).contains("failed ${id(1)} lumen_bad ${bad.sha} $word")
        assertThat(result).contains("failed lumen_bad ${bad.sha} $word")
        everyPendingHasItsEnd()
    }

    private fun everyPendingHasItsEnd() = journal.filter { it.startsWith("pending ") }.map { it.removePrefix("pending ") }.forEach { row -> assertThat(journal.any { it.startsWith("ok $row") || it.startsWith("failed $row") }).isTrue() }

    @Test fun anOopsTakesTheWholeRequestOutAgain() = goesAgain("oops", "Internal error: Oops: 96000005 [#1] PREEMPT SMP")
    @Test fun soDoesABug() = goesAgain("bug", "BUG: scheduling while atomic: insmod/1234")
    @Test fun soDoesAnotherVersionOfASymbol() = goesAgain("disagrees", "lumen_bad: disagrees about version of symbol lumen_port_v1_register")
    @Test fun soDoesACallThatTheKernelDoesNotAllow() = goesAgain("cfi", "CFI failure (target: lumen_bad_tick+0x0/0x40 [lumen_bad])")
    @Test fun soDoesAnOopsAMomentLater() = goesAgain("oops", "Unable to handle kernel paging request; Internal error: Oops: 96000004", late = true)

    @Test fun aModuleThatTheKernelRefusesTakesTheHubWithIt() {
        val bad = core(Module("lumen_vend", "lumen_vend: Unknown symbol KDrv_XC_VR_WriteByte (err -2)", refused = true))
        assertThat(ask("load", LOAD, bad)).isEqualTo("failed unknown_symbol")
        assertThat(moved).containsExactly("insmod lumen_port", "insmod lumen_vend", "rmmod lumen_port").inOrder()
        assertThat(journal).contains("failed ${id(1)} lumen_vend ${bad.sha} unknown_symbol")
        assertThat(inKernel).isEmpty()
        everyPendingHasItsEnd()
    }

    // ---- the kernel went down

    /** A kernel that goes down loses what was only in its memory. Without the line on the disk every start would load the module again. */
    @Test fun theDiskKnowsOfALoadBeforeTheKernelDoes() {
        var disk = emptyList<String>()
        unit.program("sync") { disk = journal; done }
        val kept = mutableListOf<String>()
        val first = core(Module("lumen_one", meanwhile = { kept += disk.last() }))
        val second = core(Module("lumen_two", meanwhile = { kept += disk.last() }))
        assertThat(ask("load", LOAD, first, second)).isEqualTo("ok")
        assertThat(kept).containsExactly("pending ${id(1)} lumen_one ${first.sha}", "pending ${id(1)} lumen_two ${second.sha}").inOrder()
    }

    @Test fun aModuleThatTookTheKernelDownWhileItLoadedIsNotLoadedByItselfAgain() {
        unit.write("/data/lumen/kmod/journal", "boot ${id(1)}\npending ${id(1)} lumen_hdr ${client.sha}\n")
        boot(2)
        refusedBeforeAnything(ask("load", LOAD, client), "blocked")
        assertThat(journal).contains("crashed ${id(1)} lumen_hdr ${client.sha} load")
        assertThat(result).contains("blocked lumen_hdr ${client.sha}")
        assertThat(ask("state")).isEqualTo("ok")
        assertThat(journal.count { it.startsWith("crashed ") }).isEqualTo(1)   // it is looked at once in a start
        assertThat(journal.count { it == "boot ${id(2)}" }).isEqualTo(1)

        assertThat(ask("load", LOAD, newer)).isEqualTo("ok")                       // its update is another module
        assertThat(ask("load", LOAD, client, mode = "user")).isEqualTo("ok")       // and the user may try
        assertThat(result).contains("loaded lumen_hdr ${client.sha}")
    }

    @Test fun afterTwoCrashesAllModulesStayOutUntilLumenCoreIsNewer() {
        unit.write("/data/lumen/kmod/journal", "boot ${id(1)}\npending ${id(1)} lumen_hdr ${client.sha}\n")
        boot(2)
        ask("load", LOAD, newer)
        unit.write("/sys/fs/pstore/console-ramoops-0", """
            [  901.112233] Unable to handle kernel NULL pointer dereference at virtual address 0000000000000008
            [  901.112300] Internal error: Oops: 96000005 [#1] PREEMPT SMP
            [  901.112400] Modules linked in: lumen_hdr(OE) lumen_port(OE) mik(OE)
            [  901.112500] pc : lumen_hdr_tick+0x40/0x120 [lumen_hdr]
            [  901.112600] Kernel panic - not syncing: Oops: Fatal exception
            """.trimIndent() + "\n")
        boot(3)
        assertThat(ask("state")).isEqualTo("ok")
        // the module that the kernel names in its trace, and not the hub that was only there
        assertThat(journal.filter { it.startsWith("crashed ${id(2)}") }).containsExactly("crashed ${id(2)} lumen_hdr ${newer.sha} oops")
        assertThat(journal).contains("disabled 100")
        refusedBeforeAnything(ask("load", LOAD, newer, mode = "user"), "disabled")
        assertThat(result).contains("disabled 1")
        unit.write("/proc/modules", row("lumen_hdr"))
        unit.write("/dev/lumen_kmod/state", "lumen_hdr ${newer.sha}\n")
        assertThat(ask("unload", "unload lumen_hdr")).isEqualTo("ok")               // what is there may go
        assertThat(inKernel).isEmpty()

        boot(4)
        unit.file("/sys/fs/pstore/console-ramoops-0").deleteExisting()
        refusedBeforeAnything(ask("load", LOAD, newer, mode = "user"), "disabled")
        val third = core(Module("lumen_hdr", log = "lumen_hdr: v3"))
        assertThat(ask("load", LOAD, third, core = 101)).isEqualTo("ok")
        assertThat(journal).contains("enabled 101")
        assertThat(result).contains("disabled 0")
        assertThat(ask("load", LOAD, newer, core = 101)).isEqualTo("refused blocked")

        // a long journal is cut, and what the guard has to know stays
        unit.file("/data/lumen/kmod/journal").appendText("gone 0 x ${"0".repeat(64)}\n".repeat(450))
        assertThat(ask("state", core = 101)).isEqualTo("ok")
        assertThat(journal.size).isAtMost(410)
        assertThat(journal).contains("enabled 101")
        assertThat(ask("load", LOAD, newer, core = 101)).isEqualTo("refused blocked")
        assertThat(ask("load", LOAD, client, core = 101)).isEqualTo("refused blocked")
    }

    // ---- the answers

    @Test fun aRequestThatComesWhileOneIsServedIsServedToo() {
        val chain = core(Module("lumen_chain", meanwhile = { request(FOLDER, "unload-zz", "unload lumen_chain"); unit.properties[REQUEST] = "unload-zz" }))
        request(FOLDER, "load-aa", chain)
        unit.properties[REQUEST] = "load-aa"
        loader()
        assertThat(unit.calls("setprop")).containsExactly("$ANSWER load-aa ok", "$ANSWER unload-zz ok").inOrder()
        assertThat(inKernel).isEmpty()

        unit.write("$FOLDER/result", "keep")
        val before = journal
        loader()   // init only looks for a newer request
        assertThat(result).containsExactly("keep")
        assertThat(journal).isEqualTo(before)
    }

    @Test fun theFileForTheAnswerIsMadeByCoreAlone() {
        unit.file("$FOLDER/result").deleteExisting()
        assertThat(ask("state")).isEqualTo("ok")
        assertThat(unit.has("$FOLDER/result")).isFalse()
    }

    // ---- init

    private val rc = Tree.text("platform/image/lumen_kmod.rc")

    /** Core asks once more, `state-b`, just before the call [moment] of the loader that serves its first request, or behind the last one. The answers, and how often it ran. */
    private fun asksAgain(moment: Int, rc: String): Pair<List<String>, Int> = Projector().use { other ->
        val answered = mutableListOf<String>()
        val properties = other.properties
        lateinit var init: Init
        var calls = 0
        fun second() { calls = Int.MIN_VALUE; init.set(REQUEST, "state-b") }
        other.program("setprop") { (name, value) -> init.set(name, value); if (name == ANSWER) answered += value.substringBefore(' '); done }
        other.before = { _, _ -> if (++calls == moment) second() }
        init = Init(listOf(Rc(rc)), properties) {
            other.run(Tree.file("platform/image/lumen_kmod.sh"), with = mapOf("LUMEN_KMOD_ROOT" to "${other.root}"))
            if (calls in 0 until moment) second()   // it has ended, and init has not seen it yet
        }
        init.set("sys.boot_completed", "1")
        init.set(REQUEST, "state-a")
        answered to init.starts.size
    }

    @Test fun noRequestIsLostAtWhateverMomentOfTheLoaderItComes() {
        for (moment in 1..CALLS) asksAgain(moment, rc).let { (answered, runs) ->
            assertThat(answered.last()).isEqualTo("state-b")
            assertThat(answered).containsNoDuplicates()
            assertThat(runs).isAtMost(3)
        }
    }

    /** The first images only started it. The test above sees that. */
    @Test fun withoutTheMarkARequestAtTheEndIsLost() {
        val first = rc.split(Regex("(?m)^(?=on |service )")).filter { !it.startsWith("on property:init.svc.lumen_kmod=stopped") }.joinToString("")
        assertThat((1..CALLS).count { "state-b" !in asksAgain(it, first).first }).isGreaterThan(0)
    }

    @Test fun aLoaderThatCannotRunIsNotStartedWithoutEnd() {
        val init = Init(listOf(Rc(rc)), mutableMapOf("sys.boot_completed" to "1"))
        init.set(REQUEST, "state-a")
        assertThat(init.starts.size).isAtMost(2)
    }

    @Test fun itRunsAsRootBehindTheStartOfAndroidAlone() {
        val init = Init(listOf(Rc(rc)), mutableMapOf())
        init.set(REQUEST, "load-a")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        assertThat(init.starts).isNotEmpty()
        val service = Rc(rc).services.getValue("lumen_kmod")
        assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_kmod.sh")
        assertThat(service.options).containsAtLeast("user root", "seclabel u:r:su:s0", "oneshot", "disabled")
        assertThat(Rc(rc).at("boot")).contains("mkdir /dev/lumen_kmod 0770 root system")
        assertThat(Rc(rc).at("post-fs-data")).contains("mkdir /data/lumen/kmod 0750 root system")
    }

    /** What must never be there leaves no trace in a run, so this one asks the text. */
    @Test fun itWritesNoFileOfTheVendorAndRunsNoneOfItsPrograms() {
        val never = Regex("""/vendor/|mount |(^|[^a-z])dd |service call|/dev/block|setenforce|modules_disabled" *>|echo .*> *"?\${'$'}R/proc""")
        assertThat(Tree.text("platform/image/lumen_kmod.sh").lines().map { it.substringBefore('#') }.filter { never.containsMatchIn(it) }).isEmpty()
    }

    private companion object {
        const val CORE = "/data/user/0/org.lumen.projector"
        const val EVIL = "/data/user/0/com.example.evil"
        const val FOLDER = "$CORE/files/lumen_kmod"
        const val REQUEST = "sys.lumen.kmod.req"
        const val ANSWER = "sys.lumen.kmod.done"
        const val LOG = "/dev/kmsg"
        const val MODE = "/sys/module/lumen_hdr/parameters/mode"
        const val K192 = "Linux version 5.15.192-android14-11-gc245c06d4331-dirty (a@b) #1 SMP PREEMPT Tue Jun 2 10:00:00 CST 2026"
        const val K192_AGAIN = "Linux version 5.15.192-android14-11-gc245c06d4331-dirty (a@b) #1 SMP PREEMPT Fri Jul 3 10:00:00 HKT 2026"
        const val K167 = "Linux version 5.15.167-android14-11-g0123456789ab-dirty (a@b) #1 SMP PREEMPT Tue Jun 2 10:00:00 CST 2026"

        /** The loader calls its stand-ins some times less than this for one `state`. */
        const val CALLS = 6
    }
}
