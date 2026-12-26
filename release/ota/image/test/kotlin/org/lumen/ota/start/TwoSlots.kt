// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo
import kotlin.io.path.writeText
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/** The families whose images have the boot gate, each with its settings in the tree. The Z9X has a boot rescue too. */
enum class Family(private val conf: String) {
    HB("devices/g0130"), Z9X("devices/g0082"), X50("vendors/xgimi/platforms/mt9681"), RS20("vendors/xgimi/lines/rs20");

    val settings: String get() = Tree.text("$conf/image/ota_gate.conf")
    operator fun get(name: String) = settings.lines().single { it.startsWith("$name=") }.substringAfter('=')
    /** The boot HAL is reached by bootctl. */
    val bootctl get() = this["hal"] == "bootctl"
    /** A computer can reach its fastbootd, so that is the last step of a start that never completes. The others are restarted. */
    val fastbootd get() = this["last"] == "fastbootd"
}

/** Whether the half that runs has completed a start before: that is what its mark says. */
enum class Completed { NEVER, BEFORE, UNKNOWN }

/** For the HB and the Z9X, one for each way to the boot HAL. */
@ParameterizedTest @EnumSource(Family::class, names = ["HB", "Z9X"]) annotation class OnBothWays
@ParameterizedTest @EnumSource(Family::class) annotation class OnEveryFamily

/** Runs [case] on a projector of [family], and asks at the end what holds after every case. */
fun on(family: Family, case: TwoSlots.() -> Unit) = TwoSlots(family).use { it.case(); it.nothingIsLeftHalfDone() }

/**
 * A projector with two system halves and the scripts that watch over its start: the boot gate lumen_ota.sh, lumen_escape.sh and on the Z9X lumen_rescue.sh, started by init as
 * their .rc files say. Lumen OS runs in half a, and in half b is what the stock left there. Every run of a script is asked whether it printed something, set a property that is too
 * long or touched a file outside of its own folders, and the count at post-fs-data whether it called the boot HAL.
 */
class TwoSlots(val family: Family) : AutoCloseable {
    val unit = Projector()
    val properties get() = unit.properties
    private val misc: Path = unit.beside.resolve("misc.img")
    val hal = BootHal(misc) { listOf("_a", "_b").indexOf(properties["ro.boot.slot_suffix"]).takeIf { it >= 0 } }
    val processes = mutableSetOf("org.lumen.projector")
    /** The seconds of each sleep of the scripts. */
    val sleeps = mutableListOf<Int>()
    /** Whether update_verifier of Android has run in this start. */
    var verified = false
        private set
    private val changed = ArrayDeque<Pair<String, String>>()
    private val rescue = family == Family.Z9X
    private val services = (listOf("lumen_ota", "lumen_escape", "lumen_update_verifier") + if (rescue) listOf("lumen_rescue") else emptyList()).map { Rc(Tree.text("$IMAGE/$it.rc")) }
    private val init = Init(services, properties, ::serve)

    init {
        properties += mapOf("ro.boot.slot_suffix" to "_a", "ro.lumen.build_id" to BUILD, "init.svc.zygote" to "running", "init.svc.surfaceflinger" to "running",
            "init.svc.${family["lamp"]}" to "running", "sys.system_server.start_count" to "1", "sys.lumen.blobs" to "ok")
        unit.program("setprop") { (name, value) ->
            check(value.toByteArray().size <= 91) { "the value of $name is too long" }
            properties[name] = value
            changed += name to value
            done
        }
        unit.program("pidof") { (name) -> if (name in processes) say("4242") else refuse() }
        unit.program("bootctl", hal::bootctl)
        unit.program("service", hal::service)
        unit.program("update_verifier") { verified = true; done }
        unit.program("blockdev") { refuse() }
        unit.before = { _, call -> if (call.program == "sleep") sleeps += call.args[0].toInt() }
        // The time limit of a busy computer is another one than that of a HAL that hangs.
        unit.standIn("timeout").let { it.writeText("#!/bin/sh\nshift\nexec \"$@\"\n"); it.toFile().setExecutable(true) }
        for (folder in listOf("/metadata/ota", "/metadata/lumen_ota", "/data/system", "/system/bin")) unit.folder(folder)
        unit.write("/proc/uptime", "12.34 5.67\n")
        unit.write(CONF, family.settings)
        Tree.file("$IMAGE/lumen_ota.sh").copyTo(unit.write("$LUMEN/lumen_ota.sh", ""), overwrite = true)
        if (family.bootctl) installBootctl()
        unit.standIn("update_verifier").copyTo(unit.file("/system/bin/update_verifier"))
        for (name in listOf("boot_a", "boot_b", "vbmeta_a", "vbmeta_b", "misc", "super")) unit.write("$BLOCK/$name", name)
        // the halves as a projector of a tester had them
        hal.change(a = "15/2/1", b = "14/3/0")
    }

    fun installBootctl() { unit.standIn("bootctl").copyTo(unit.file("/system/bin/bootctl")) }

    // ---- what the scripts say

    operator fun get(property: String) = properties[property].orEmpty()
    val ota get() = this["sys.lumen.ota"]
    val why get() = this["sys.lumen.ota.why"]
    /** The restart that a script has asked for: `reboot,lumen-ota-rollback`. */
    val restart get() = this["sys.powerctl"]
    val attempt get() = this["sys.lumen.ota.attempt"]
    /** The half of the last start, `_a`, or null if the bootloader found none. */
    var started: String? = null
        private set

    /** A state file of the gate, without its end of line. Null if there is none. */
    fun state(name: String): String? = "$STATE/$name".let { if (unit.has(it)) unit.read(it).trimEnd() else null }
    fun state(name: String, text: String) = unit.write("$STATE/$name", text + "\n")
    val log get() = unit.read("$STATE/log.txt")
    val logcat get() = unit.calls("log").joinToString("\n") { it.removePrefix("-t ") }

    // ---- what happens on the projector

    /** update_engine wrote half b and made it the active one. */
    fun updateToB() {
        unit.write("/metadata/ota/snapshot-boot", "_a")
        hal.change(a = "14/2/1", b = "15/6/0", merge = Merge.SNAPSHOTTED)
    }

    /**
     * One start: the bootloader, then init up to zygote-start or only to the stage [until]. A restart that a script asks for ends it. The watches of init go on for minutes beside
     * the rest, so a case starts them itself.
     */
    fun boot(until: String = "zygote-start") {
        if (!startKernel()) return
        for (stage in listOf("init", "post-fs-data", "zygote-start")) {
            if (restart.isEmpty()) if (stage == "zygote-start") serve(services.firstNotNullOf { it.services["update_verifier"] }) else { init.trigger(stage); react() }
            if (stage == until) return
        }
    }

    /** A start that ends before init has read a file of Lumen OS: the kernel, the first stage, the watchdog of the vendor. */
    fun startKernel(): Boolean {
        properties.keys.removeIf { it.startsWith("sys.lumen.") || it == "sys.boot_completed" || it == "sys.powerctl" }
        changed.clear()
        verified = false
        started = hal.start()?.let { "_" + "ab"[it] }?.also { properties["ro.boot.slot_suffix"] = it }
        return started != null
    }

    /** Android has started. */
    fun complete() { init.set("sys.boot_completed", "1"); react() }

    /** Android starts by itself, [seconds] of the sleeps of a script from now. */
    fun completesAfter(seconds: Int) = unit.later(seconds.toDouble()) { properties["sys.boot_completed"] = "1" }

    /** An app of Lumen OS asks for something: `probe`, `mark`, `finish`, `next`. */
    fun ask(request: String) { init.set("sys.lumen.ota.request", request); react() }

    /** Init sees what the scripts have set, after they have ended. */
    private fun react() { while (changed.isNotEmpty()) changed.removeFirst().let { (name, value) -> if (properties[name] == value) init.set(name, value) } }

    private fun serve(service: Rc.Service) {
        val (script, word) = checkNotNull(Regex("/system/bin/sh $LUMEN/(\\S+) ?(\\S*)").matchEntire(service.command)) { service.command }.destructured
        if (restart.isNotEmpty() || script == "lumen_escape.sh" || word == "watch" || word == "info") return
        val asked = hal.calls.size
        run(script, word)
        if (word == "count") assertWithMessage("calls of the boot HAL while init waits").that(hal.calls.drop(asked)).isEmpty()
    }

    fun gate(word: String) = run("lumen_ota.sh", word)
    fun escape() = run("lumen_escape.sh")
    /** The escape of a start in which system_server has begun [starts] times. */
    fun escapeAfter(starts: Int) { properties["sys.system_server.start_count"] = "$starts"; escape() }

    private fun run(script: String, vararg words: String) {
        val before = others()
        val said = unit.run(Tree.file("$IMAGE/$script"), *words.filter { it.isNotEmpty() }.toTypedArray(), with = mapOf("LUMEN_OTA_ROOT" to "${unit.root}", "Z9X_ROOT" to "${unit.root}")).said
        assertWithMessage("what $script ${words.joinToString(" ")} prints").that(said).isEmpty()
        assertWithMessage("the files that belong to others after $script ${words.joinToString(" ")}").that(others()).isEqualTo(before)
    }

    /** Every file but those of the scripts and of /data/system, with its bytes. */
    private fun others(): Map<String, Int> = Files.walk(unit.root).use { all ->
        all.filter { it.isRegularFile(NOFOLLOW_LINKS) }.toList().associateBy { "/" + it.relativeTo(unit.root) }.filterKeys { path -> OWN.none { path.startsWith(it) } }.mapValues { it.value.readBytes().contentHashCode() }
    }

    // ---- what a case expects

    fun assertNoRestart() = assertThat(restart).isEmpty()

    /** The update is taken back: half a is the active one again, and the projector starts it. */
    fun assertTakenBack() {
        assertThat(restart).isEqualTo("reboot,lumen-ota-rollback")
        assertThat(ota).isEqualTo("rollback")
        assertThat(hal.calls).contains("set-active-boot-slot 0")
    }

    /** The update cannot be taken back, for this reason. The update slot goes on, and lumen_escape.sh hears that the gate has given up. */
    fun assertNoWayBack(reason: String) {
        assertNoRestart()
        assertThat(ota).isEqualTo("pending")
        assertThat(why).isEqualTo("no rollback: $reason")
        assertThat(state("no_rollback")).startsWith("_b ")
    }

    /** The last step of the family for a start that never completes and has no way back. [times]: the restarts of this half in a row. */
    fun assertLastStep(completed: Completed, times: Int = 1) {
        if (family.fastbootd) {
            assertThat(restart).isEqualTo("reboot,fastboot")
            return
        }
        assertThat(restart).isEqualTo(if (completed == Completed.NEVER) "reboot,lumen-ota-stuck" else "")
        assertThat(state("restarts")).isEqualTo(if (completed == Completed.NEVER) "$times $started" else null)
        if (completed != Completed.NEVER) assertThat(log).contains("it stays as it is")
    }

    /** Neither property nor file remembers an update. */
    fun assertNoUpdate() {
        assertThat(ota).isEqualTo("none")
        for (name in listOf("attempts", "rolledback", "no_rollback")) assertWithMessage(name).that(state(name)).isNull()
    }

    /** Holds after every case: a state file is written whole, and only Lumen OS Live asks to be written again. */
    var asksToBeWrittenAgain = false
    internal fun nothingIsLeftHalfDone() {
        val files = Files.walk(unit.root).use { all -> all.map { "/" + it.relativeTo(unit.root) }.toList() }
        assertThat(files.filter { it.endsWith(".tmp") }).isEmpty()
        assertThat(unit.has(NEXT)).isEqualTo(asksToBeWrittenAgain)
    }

    override fun close() = unit.close()

    companion object {
        const val IMAGE = "release/ota/image"
        const val LUMEN = "/system/etc/lumen"
        const val CONF = "$LUMEN/ota_gate.conf"
        const val BLOCK = "/dev/block/by-name"
        const val STATE = "/metadata/lumen_ota"
        const val NEXT = "/metadata/lumen_live_next"
        const val BUILD = "lumen-hb-1.0.8-202611040000"
        private val OWN = listOf("$STATE/", "/metadata/lumen_ota_v1/", "/metadata/z9x_ota/", "/metadata/lumen_rescue/", "/metadata/z9x_rescue/", NEXT, "/data/system/")
    }
}
