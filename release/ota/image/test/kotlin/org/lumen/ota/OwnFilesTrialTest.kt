// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.lumen.ota.OwnFiles.Companion.MAPPER
import org.lumen.shell.Answer
import org.lumen.shell.done
import org.lumen.shell.say

/**
 * Lumen OS Live starts on a projector that still has its stock: there is no partition for the files of its owner, so the reader takes them out of the stock slot, and only reads there.
 * Without them an HB has no sound path, and its picture stands still at the first frame of an HDMI input.
 */
class OwnFilesTrialTest {
    private fun on(family: Family, does: OwnFiles.() -> Unit) = OwnFiles(family).use(does)

    private fun OwnFiles.nothingIsRead(why: String) {
        start()
        assertThat(state).isEqualTo("missing")
        assertThat(bound).isEmpty()
        assertThat(stockMounts).isEmpty()
        assertThat(log.last()).endsWith(why)
        assertThat(unit.has("/mnt/lumen_blobs")).isFalse()
    }

    /** All but this file are laid down, and the log says why. */
    private fun OwnFiles.lacks(path: String, why: String) {
        start()
        assertThat(state).isEqualTo("partial")
        assertThat(bound).isEqualTo(allBut(path))
        assertThat(log.last()).endsWith("first problem $why:$path")
        stockIsUntouched()
    }

    @ParameterizedTest @EnumSource fun eachFileComesOutOfTheStockSlot(family: Family) = on(family) {
        trial().start()
        val slot = "stock${family.slot}"
        assertThat(listOf(state, setThere, from)).containsExactly("ok", set, slot).inOrder()
        assertThat(bound).isEqualTo(allBut())
        assertThat(log.any { it.endsWith("trial run: no lumen_blobs${family.slot}, ${lines.size} files read-only from the stock slot ${family.slot} (checked below like the partition's)") }).isTrue()
        stockIsUntouched()
        if (family != Family.HB) assertThat(stockMounts.last()).matches("ext4 ro,loop,nodev,nosuid,noexec,noload /mnt/lumen_stock/apex/.*")
    }

    @ParameterizedTest @EnumSource fun aPartitionThatIsThereComesFirst(family: Family) = on(family) {
        trial().installed().start()
        assertThat(state to from).isEqualTo("ok" to if (family == Family.X50) "partition" else "")
        assertThat(bound).isEqualTo(allBut())
        assertThat(stockMounts).isEmpty()
    }

    // ---- on which projector

    @ParameterizedTest @EnumSource fun anInstalledSystemNeverReadsTheStock(family: Family) = on(family) {
        trial()
        unit.properties["ro.gsid.image_running"] = "0"
        nothingIsRead("missing: no lumen_blobs${family.slot}")
    }

    @Test fun anImageIsForItsOwnModels() {
        for ((family, model, models) in listOf(Triple(Family.Z9X, "G0111", "G0082"), Triple(Family.Z9X, "G0082", "G0130 G0148 G0118"), Triple(Family.HB, "G0119", "G0130 G0148 G0118"), Triple(Family.X50, "H0062", "H0063"),
            Triple(Family.X50, "G0100", "G01000 XG0100"), Triple(Family.X50, "G0111", ""))) on(family) {
            trial()
            unit.properties += mapOf("ro.boot.xgimi.modelname" to model, "ro.lumen.models" to models)
            nothingIsRead("this image is not for $model")
        }
        for ((family, model, models) in listOf(Triple(Family.HB, "G0118", "G0130 G0148 G0118"), Triple(Family.X50, "G0100", "G0111 G0100"))) on(family) {
            trial()
            unit.properties += mapOf("ro.boot.xgimi.modelname" to model, "ro.lumen.models" to models)
            start()
            assertWithMessage(model).that(state).isEqualTo("ok")
        }
    }

    @Test fun whatIsNoCodeOfAModelIsNone() {
        for (code in listOf("", "h0062", "G01*", "G01111")) on(Family.X50) {
            trial()
            unit.properties += mapOf("ro.boot.xgimi.modelname" to code, "ro.lumen.models" to code)
            nothingIsRead("this unit reports no model code (${code.ifEmpty { "unset" }})")
        }
        on(Family.HB) {   // the settings name the property of the vendor
            trial()
            settings = settings.replace(Regex("(?m)^model_prop=.*"), "model_prop=ro.boot.jmgo.device")
            nothingIsRead("this unit reports no model code (unset)")
        }
    }

    // ---- what is not as it should be

    @Test fun aFileOfTheStockWithAnotherSumStaysOut() {
        on(Family.HB) { stock[VNDK_HB] = "another one\n".toByteArray(); trial().lacks(VNDK_HB, "bad") }
        on(Family.Z9X) { stock[PLUGIN] = "another one\n".toByteArray(); trial().lacks(PLUGIN, "bad") }
    }

    @Test fun aLinkInTheStockIsNotFollowed() {
        on(Family.HB) { trial(linked = setOf(VNDK_HB)).lacks(VNDK_HB, "missing") }
        on(Family.Z9X) { trial(linked = setOf(PLUGIN)).lacks(PLUGIN, "missing") }
    }

    @Test fun aFileThatIsTooLargeIsNotEvenCopied() = on(Family.HB) {
        stock[VNDK_HB] = stock.getValue(VNDK_HB) + ByteArray(4 shl 20)
        trial().lacks(VNDK_HB, "missing")
    }

    @Test fun withoutTheFileThatItCoversTheLibraryStaysOut() = on(Family.HB) {
        trial()
        unit.file(line(VNDK_HB).target).deleteExisting()
        lacks(VNDK_HB, "notarget")
    }

    @Test fun nothingButTheVendorAndTheVndkIsCovered() = on(Family.HB) {
        trial()
        unit.write("/system/bin/sh", "the shell of the system\n")
        list += "${line(VNDK_HB).sum} lib/evil.so ${line(VNDK_HB).source} bind=/system/bin/sh\n"
        start()
        assertThat(state).isEqualTo("partial")
        assertThat(bound).isEqualTo(allBut())
        assertThat(log.last()).endsWith("first problem target:lib/evil.so")
    }

    // ---- the policy of the sound, made of the file of the firmware

    @Test fun eachFirmwareOfTheHbHasItsRule() = on(Family.HB) {
        assertThat(line(POLICY_HB).made).hasSize(2)
        stock[POLICY_HB] = stock(POLICY_HB, 0)   // 6.16.24, and the last one is 6.17.12
        trial().start()
        assertThat(state).isEqualTo("ok")
        assertThat(bound).isEqualTo(allBut())
        stockIsUntouched()
    }

    @Test fun aFirmwareThatNoRuleKnowsKeepsItsOwnPolicy() {
        for ((family, path) in mapOf(Family.HB to POLICY_HB, Family.Z9X to POLICY, Family.X50 to POLICY)) on(family) {
            stock[path] = stock.getValue(path) + "<another firmware/>\n".toByteArray()
            trial().lacks(path, "missing")
        }
    }

    @Test fun aRuleOnlyDeletesLines() = on(Family.HB) {
        trial()
        list = list.replace(line(POLICY_HB).made.last().second, "s,line,evil,")
        lacks(POLICY_HB, "missing")
    }

    // ---- the library of the VNDK, in an APEX of the stock

    @Test fun aFolderIsTheApexThatItNamesItself() {
        on(Family.HB) { trial(names = "com.android.vndk.v34").lacks(VNDK_HB, "missing") }
        on(Family.HB) { trial(apex = "com.android.vndk.v33").start(); assertThat(state).isEqualTo("ok") }
    }

    @Test fun theSettingsSayHowTheStockKeepsIt() {
        on(Family.HB) { settings = settings.replace("stock_apex=flat", "stock_apex=zip"); trial().lacks(VNDK_HB, "missing") }
        for (family in listOf(Family.Z9X, Family.X50)) for (change in listOf<OwnFiles.() -> Unit>({ trial(); settings = settings.replace("stock_apex=zip", "stock_apex=flat") }, { trial(apex = null) })) on(family) {
            change()
            start()
            assertThat(state).isEqualTo("partial")
            assertThat(bound).isEqualTo(allBut("etc/xgimi/libstagefright_foundation.so", "etc/xgimi/libstagefright_foundation64.so"))
            stockIsUntouched()
        }
    }

    // ---- the partitions of the stock

    @Test fun aStockWithExt4IsReadWithoutItsJournal() = on(Family.HB) {
        refusedKinds += "erofs"
        trial().start()
        assertThat(state).isEqualTo("ok")
        assertThat(stockMounts.first()).isEqualTo("ext4 ro,nodev,nosuid,noexec,noload /mnt/lumen_stock/system")
        stockIsUntouched()
    }

    @Test fun withoutTheStockItIsSaidWhy() = on(Family.X50) {
        trial()
        for (part in listOf("system_b", "system_ext_b")) unit.file("$MAPPER/$part").deleteExisting()
        start()
        assertThat(state to drawer).isEqualTo("missing" to "missing")
        assertThat(log.any { it.endsWith("and the stock slot _b of this trial run was not read (nostock)") }).isTrue()
        assertThat(bound).isEmpty()
        assertThat(unit.has("/mnt/lumen_stock")).isFalse()
    }

    /** The first stage of init did not map them. They are mapped from the table of the super partition, only to read, and go again. */
    @Test fun partitionsThatNobodyMappedAreMappedForTheMoment() = on(Family.X50) {
        trial()
        val parts = listOf("system_b", "system_ext_b").associateWith { unit.file("$MAPPER/$it").readBytes() }
        for (part in parts.keys) unit.file("$MAPPER/$part").deleteExisting()
        unit.program("lpdump") { say("""
            Partition table:
            ------------------------
              Name: system_b
              Group: main_b
              Extents:
                0 .. 2047 linear super 2048
                2048 .. 4095 linear super 10240
            ------------------------
              Name: system_ext_b
              Extents:
                0 .. 1023 linear super 8192
            ------------------------""".trimIndent()) }
        unit.program("dmctl") { args ->
            val device = unit.beside.resolve(args[1])
            when (args[0]) {
                "create" -> { check(args[2] == "-ro"); device.toFile().writeBytes(parts.getValue(args[1].removePrefix("lumen_ro_"))); done }
                "getpath" -> if (device.exists()) say("$device") else Answer(1)
                else -> { device.deleteExisting(); done }
            }
        }
        start()
        assertThat(state to drawer).isEqualTo("ok" to "ok")
        assertThat(unit.calls("lpdump")).containsExactly("--slot=1")   // it is slow, and init waits
        val calls = unit.calls("dmctl")
        val memory = unit.file("/dev/block/by-name/super")
        assertThat(calls).containsAtLeast("create lumen_ro_system_b -ro linear 0 2048 $memory 2048 linear 2048 2048 $memory 10240", "create lumen_ro_system_ext_b -ro linear 0 1024 $memory 8192")
        assertThat(calls.takeLast(2)).containsExactly("delete lumen_ro_system_b", "delete lumen_ro_system_ext_b")
    }

    private companion object {
        const val PLUGIN = "system_ext/lib64/libc2plugin_store.so"
        const val POLICY = "etc/xgimi/audio_policy_configuration.xml"
        const val VNDK_HB = "lib/hb_vndk33/libstagefright_foundation.so"
        const val POLICY_HB = "etc/xgimi/hb_audio_policy_configuration.xml"
    }
}
