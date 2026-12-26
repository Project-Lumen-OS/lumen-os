// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeBytes
import kotlin.random.Random
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * `lumen_ota.sh finish`: the partitions that the vendor writes at any time are copied into the updated half right before update_engine switches to it, checked, and copied once more if
 * the vendor wrote in the middle of it. The updater switches only after `ok`.
 */
class LastCopyTest {
    @AutoClose private val unit = Projector()
    /** What the script does to the partitions, in its order. */
    private val steps = mutableListOf<String>()
    private val answers = mutableListOf<String>()
    /** What happens right before the digest with this number is taken, and right after the copy with this number was written. */
    private val beforeDigest = mutableMapOf<Int, () -> Unit>()
    private val afterCopy = mutableMapOf<Int, () -> Unit>()

    init {
        var digests = 0
        var copies = 0
        unit.properties += mapOf("ro.boot.slot_suffix" to "_a", "ro.lumen.ota.last_copy" to "xgimiconfig")
        unit.program("setprop") { (name, value) -> unit.properties[name] = value; if (name == "sys.lumen.ota.finish") answers += value; done }
        unit.program("sync") { steps += "sync"; done }
        unit.program("blockdev") { (what, place) -> if (what == "--flushbufs") done.also { steps += "flush ${Path.of(place).name}" } else refuse() }
        unit.program("sha256sum") { (place) ->
            beforeDigest[++digests]?.invoke()
            steps += "read ${Path.of(place).name}"
            say("${digest(Path.of(place).readBytes())}  $place")
        }
        unit.program("dd") { words ->
            val (from, to) = listOf("if=", "of=").map { key -> Path.of(words.first { it.startsWith(key) }.removePrefix(key)) }
            val written = runCatching { to.writeBytes(from.readBytes()) }
            steps += "copy ${from.name} ${to.name}"
            if (written.isFailure) refuse() else done.also { afterCopy[++copies]?.invoke() }
        }
        for (half in listOf("a", "b")) unit.write("$BLOCK/xgimiconfig_$half", Random.nextBytes(SIZE))
        unit.folder("/metadata/lumen_ota")
        TwoSlots.layGate(unit)
    }

    private fun part(name: String) = unit.file("$BLOCK/$name")
    private fun vendorWrites() = part("xgimiconfig_a").let { it.writeBytes(it.readBytes().also { bytes -> Random.nextBytes(bytes, 100, 120) }) }
    private val log get() = unit.read("/metadata/lumen_ota/log.txt")

    private fun finish(): String {
        assertThat(unit.run(Tree.file("release/ota/image/lumen_ota.sh"), "finish", with = mapOf("LUMEN_OTA_ROOT" to "${unit.root}")).said).isEmpty()
        assertThat(answers.first()).isEqualTo("copying")
        return answers.last()
    }

    private fun assertSame(name: String = "xgimiconfig") = assertThat(digest(part("${name}_b").readBytes())).isEqualTo(digest(part("${name}_a").readBytes()))

    @Test fun theOtherHalfGetsTheBytesOfTheRunningOne() {
        val running = part("xgimiconfig_a").readBytes()
        assertThat(finish()).isEqualTo("ok")
        assertThat(part("xgimiconfig_a").readBytes()).isEqualTo(running)
        assertSame()
        assertWithMessage("nothing is read out of a cache").that(steps).containsExactly("sync", "flush xgimiconfig_a", "flush xgimiconfig_b", "read xgimiconfig_a", "copy xgimiconfig_a xgimiconfig_b", "sync",
            "flush xgimiconfig_b", "flush xgimiconfig_a", "read xgimiconfig_b", "read xgimiconfig_a").inOrder()
        assertThat(log).contains("finish: xgimiconfig_a -> xgimiconfig_b copied and checked, try 1")
    }

    @Test fun fromHalfBItGoesToHalfA() {
        unit.properties["ro.boot.slot_suffix"] = "_b"
        val running = part("xgimiconfig_b").readBytes()
        assertThat(finish()).isEqualTo("ok")
        assertThat(part("xgimiconfig_b").readBytes()).isEqualTo(running)
        assertSame()
    }

    @Test fun aCopyThatLandedWrongIsWrittenAgain() {
        afterCopy[1] = { part("xgimiconfig_b").let { it.writeBytes(it.readBytes().also { bytes -> bytes[200]++ }) } }
        assertThat(finish()).isEqualTo("ok")
        assertSame()
        assertThat(log).contains("try 1: before")
    }

    @ParameterizedTest @ValueSource(ints = [2, 3]) fun whatTheVendorWritesMeanwhileIsCopiedToo(digest: Int) {
        beforeDigest[digest] = ::vendorWrites   // before the copy is read, and before the running half is read again
        assertThat(finish()).isEqualTo("ok")
        assertSame()
        assertThat(log).contains("copied and checked, try 2")
    }

    @Test fun aVendorThatKeepsOnWritingLeavesTheOldHalfActive() {
        beforeDigest += mapOf(3 to ::vendorWrites, 6 to ::vendorWrites)
        assertThat(finish()).isEqualTo("bad:changed xgimiconfig")
    }

    @Test fun severalPartitions() {
        unit.properties["ro.lumen.ota.last_copy"] = "xgimiconfig,tvconfig"
        for (half in listOf("a", "b")) unit.write("$BLOCK/tvconfig_$half", Random.nextBytes(SIZE / 2))
        assertThat(finish()).isEqualTo("ok")
        assertSame()
        assertSame("tvconfig")
    }

    @Test fun whatIsNotForThisStepIsRefusedAndNothingIsWritten() {
        val before = listOf("a", "b").map { part("xgimiconfig_$it").readBytes().toList() }
        fun refused(list: String, why: String) {
            unit.properties["ro.lumen.ota.last_copy"] = list
            assertWithMessage(list).that(finish()).isEqualTo("bad:$why")
            assertThat(listOf("a", "b").map { part("xgimiconfig_$it").readBytes().toList() }).isEqualTo(before)
        }
        refused("", "no last copy")
        refused(",,", "no last copy")
        // the root of the verification, one after a good name, the first stage and a partition within super
        for ((list, never) in listOf("vbmeta" to "vbmeta", "xgimiconfig,misc" to "misc", "rom_emmc_boot" to "rom_emmc_boot", "xgimiconfig,system" to "system")) refused(list, "never $never")
        refused("xgimiconfig_a", "name xgimiconfig_a")
        refused("../x", "name ../x")
        unit.properties["sys.lumen.ota"] = "pending"
        refused("xgimiconfig", "pending")
        unit.properties["sys.lumen.ota"] = ""
        unit.properties["ro.boot.slot_suffix"] = ""
        refused("xgimiconfig", "no slot suffix")
    }

    @Test fun bothHalvesHaveToBeThereAndOfOneSize() {
        part("xgimiconfig_b").writeBytes(ByteArray(SIZE / 4))
        assertThat(finish()).isEqualTo("bad:xgimiconfig sizes $SIZE/${SIZE / 4}")
        part("xgimiconfig_b").deleteExisting()
        assertThat(finish()).isEqualTo("bad:no xgimiconfig in both halves")
        assertThat(part("xgimiconfig_b").exists()).isFalse()
        assertThat(steps.filter { it.startsWith("copy") }).isEmpty()
    }

    @Test fun aHalfThatCannotBeWritten() {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        part("xgimiconfig_b").setPosixFilePermissions(PosixFilePermissions.fromString("r--r--r--"))
        assertThat(finish()).isEqualTo("bad:write xgimiconfig")
    }

    /** The module that copies the firmware between the halves has the same partitions that nobody may copy (FwSet of lumen-fwcopy). */
    @Test fun whatIsNeverCopiedIsNeverCopiedHereEither() {
        val module = Tree.text("vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwSet.java")
        val never = listOf("NEVER", "POST_ONLY", "DYNAMIC").flatMap { list -> Regex("\"(\\w+)\"").findAll(module.substringAfter("List<String> $list =").substringBefore(");")).map { it.groupValues[1] } }
        assertThat(never).isNotEmpty()
        for (name in never) {
            unit.properties["ro.lumen.ota.last_copy"] = name
            assertThat(finish()).isEqualTo("bad:never $name")
        }
    }

    @Test fun theUpdaterAsksInitForIt() {
        val started = mutableListOf<String>()
        Init(listOf(Rc(Tree.text("release/ota/image/lumen_ota.rc"))), unit.properties) { started += it.command }.set("sys.lumen.ota.request", "finish")
        assertThat(started).containsExactly("/system/bin/sh /system/etc/lumen/lumen_ota.sh finish")
    }

    private fun digest(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private companion object {
        const val BLOCK = "/dev/block/by-name"
        const val SIZE = 256 * 1024
    }
}
