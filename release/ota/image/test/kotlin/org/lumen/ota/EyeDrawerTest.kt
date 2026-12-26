// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteExisting
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.ota.OwnFiles.Companion.DRAWER
import org.lumen.ota.OwnFiles.Companion.FIFOS
import org.lumen.ota.OwnFiles.Companion.LIBRARY
import org.lumen.shell.Rc
import org.lumen.shell.Tar
import org.lumen.shell.Tree

/**
 * On a projector with the MT9681 the program of the vendor covers the picture when somebody stands before the lens. It is one of the files of the owner, with a library of its own, and
 * both are there or none: a program with the library of another firmware could say that the eyes are covered when they are not.
 */
class EyeDrawerTest {
    @AutoClose private val x50 = OwnFiles(Family.X50)
    private val unit = x50.unit

    init {
        for (name in listOf("nuififo", "retnuififo")) pipe(name)
        unit.write("$FIFOS/bootcomplete", "of the vendor\n")
    }

    private fun pipe(name: String) = ProcessBuilder("mkfifo", "${unit.file("$FIFOS/$name")}").start().waitFor()
    private fun runs(firmware: String) { unit.properties["ro.vendor.build.version.incremental"] = firmware }
    /** The partition or the stock has the copies of [firmware]. */
    private fun has(firmware: String, vararg paths: String) = paths.forEach { x50.partition[it] = x50.other(it, firmware); x50.stock[it] = x50.other(it, firmware) }

    /** Neither of the two lies in its place, nor did for a moment, unless [forAMoment]. The other files do. */
    private fun staysOut(why: String, forAMoment: Boolean = false) {
        x50.start()
        assertThat(x50.drawer).isEqualTo(why)
        assertThat(x50.state).isEqualTo("partial")
        assertThat(x50.bound).isEqualTo(x50.allBut(DRAWER, LIBRARY))
        assertThat(unit.calls("mount").any { it.startsWith("--bind ") && (it.endsWith("/system/$DRAWER") || it.endsWith("/system/$LIBRARY")) }).isEqualTo(forAMoment)
        assertThat(x50.log).contains("x50_blobs eye-protection drawer nativeui not started: $why")
    }

    private fun mode(path: String) = PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file("/mnt/lumen_blobs/x/$path")))

    @Test fun bothLieInTheirPlaceAndTheProgramMayRun() {
        x50.installed().start()
        assertThat(listOf(x50.state, x50.drawer, x50.from)).containsExactly("ok", "ok", "partition").inOrder()
        assertThat(x50.bound).isEqualTo(x50.allBut())
        assertThat(x50.log.last()).isEqualTo("x50_blobs ok: 11 files of set ${x50.set} bound")   // a problem report is read by this word
        val labels = unit.calls("chcon")
        assertThat(labels.single { it.endsWith("/x/$DRAWER") }).startsWith("u:object_r:nativeui_main_exec:s0 ")
        assertThat(labels.single { it.endsWith("/x/$LIBRARY") }).startsWith("u:object_r:system_lib_file:s0 ")
        assertThat(mode(DRAWER) to mode(LIBRARY)).isEqualTo("rwxr-xr-x" to "rw-r--r--")
        assertThat(unit.has("/mnt/lumen_blobs/eye.q") || unit.has("/mnt/lumen_blobs/.img")).isFalse()
    }

    /** The vendor stands still when it opens such a pipe and nobody reads it. */
    @Test fun thePipesOfAnEarlierStartGoAndNothingElse() {
        x50.start()
        assertThat(x50.state to x50.drawer).isEqualTo("missing" to "missing")
        assertThat(unit.file(FIFOS).toFile().list()!!.toList()).containsExactly("bootcomplete")
        assertThat(x50.log).contains("x50_blobs removed the native-UI fifo nuififo left from an earlier boot")
    }

    @Test fun whatOnlyHasTheNameOfAPipeStays() {
        unit.file("$FIFOS/nuififo").deleteExisting()
        unit.write("$FIFOS/nuififo", "x")
        x50.installed().start()
        assertThat(unit.file(FIFOS).toFile().list()!!.toList()).containsExactly("bootcomplete", "nuififo")
    }

    @Test fun aSecondRunLeavesTheProgramAndItsPipesAlone() {
        x50.installed().start()
        x50.bound.clear()
        pipe("nuififo")
        x50.start()
        assertThat(x50.bound).isEmpty()
        assertThat(unit.has("$FIFOS/nuififo")).isTrue()
    }

    // ---- one of the two is not good

    @Test fun oneThatIsChangedOrMissingKeepsBothOut() {
        for (path in listOf(DRAWER, LIBRARY)) {
            val good = x50.partition.getValue(path)
            unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
            x50.partition[path] = "changed".toByteArray()
            x50.installed()
            staysOut("bad:$path")
            assertThat(unit.has("/mnt/lumen_blobs/x/$DRAWER") || unit.has("/mnt/lumen_blobs/x/$LIBRARY")).isFalse()
            unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
            x50.partition.remove(path)
            x50.installed()
            staysOut("missing:$path")
            x50.partition[path] = good
        }
    }

    @Test fun aPlaceThatIsNotEmptyOrNotThereKeepsBothOut() {
        x50.installed()
        unit.write("/system/$DRAWER", "not empty\n")
        staysOut("noplaceholder:$DRAWER")
        unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
        unit.write("/system/$DRAWER", "")
        unit.file("/system/$LIBRARY").deleteExisting()
        staysOut("noplaceholder:$LIBRARY")
    }

    @Test fun aLibraryThatCannotBeLaidDownTakesTheProgramAwayAgain() {
        x50.installed()
        x50.refusedBinds += "/system/$LIBRARY"
        staysOut("mount:$LIBRARY", forAMoment = true)
        assertThat(unit.calls("umount")).containsExactly("${unit.root}/system/$DRAWER")
    }

    @Test fun anotherChangeOfAFileOfTheOwnerLeavesTheEyesAlone() {
        val codec = "lib64/libcodec2_soft_common.so"
        x50.partition[codec] = ByteArray(5 shl 20)   // it may be that large on this projector, and only its sum is wrong
        x50.installed().start()
        assertThat(x50.state to x50.drawer).isEqualTo("partial" to "ok")
        assertThat(x50.bound).isEqualTo(x50.allBut(codec))
    }

    // ---- the list says what the two may be

    @Test fun nothingButTheProgramMayRunAndOnlyUnderItsLabel() {
        val list = x50.list
        x50.installed()
        for ((change, why) in listOf(("label=nativeui_main_exec" to "label=su_exec") to "option:$DRAWER", ("mode=0755" to "mode=4755") to "option:$DRAWER", (" label=nativeui_main_exec" to "") to "option:$DRAWER",
            ("$LIBRARY need=eye" to "$LIBRARY need=eye bind=/vendor/etc/audio_policy_configuration.xml") to "target:$LIBRARY")) {
            unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
            x50.list = list.replace(change.first, change.second)
            x50.start()
            assertWithMessage("$change").that(x50.drawer).isEqualTo(why)
            assertThat(x50.bound).isEqualTo(x50.allBut(DRAWER, LIBRARY))
            assertThat(unit.calls("chcon").none { "su_exec" in it }).isTrue()
        }
    }

    @Test fun aListWithoutTheTwoIsNeverGood() {
        x50.installed()
        x50.list = x50.list.lines().filter { "need=eye" !in it }.joinToString("\n")
        staysOut("bad:allow")
    }

    // ---- each firmware has its own pair

    @Test fun thePairOfAFirmwareIsGoodWhileThatFirmwareRuns() {
        for (firmware in x50.line(DRAWER).others.keys) for (trial in listOf(false, true)) OwnFiles(Family.X50).use { other ->
            for (path in listOf(DRAWER, LIBRARY)) { other.partition[path] = other.other(path, firmware); other.stock[path] = other.other(path, firmware) }
            if (trial) other.trial() else other.installed()
            other.unit.properties["ro.vendor.build.version.incremental"] = firmware
            other.start()
            assertWithMessage(firmware).that(other.state to other.drawer).isEqualTo("ok" to "ok")
            assertThat(other.bound).isEqualTo(other.allBut() + mapOf("/system/$DRAWER" to other.line(DRAWER).others[firmware], "/system/$LIBRARY" to other.line(LIBRARY).others[firmware]))
        }
        runs("v1.2.54")   // the first pair is always good: a slot never has two firmwares
        x50.installed().start()
        assertThat(x50.drawer).isEqualTo("ok")
    }

    @Test fun onAnyOtherFirmwareItIsNot() {
        has("v1.2.54", DRAWER, LIBRARY)
        x50.installed()
        for (firmware in listOf("v1.2.64", "v1.2.99", "v1.2.5", "")) {
            unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
            runs(firmware)
            staysOut("bad:$DRAWER")
        }
    }

    @Test fun twoFirmwaresAreNeverMixed() {
        runs("v1.2.54")
        val first = x50.partition.toMap()
        for (path in listOf(DRAWER, LIBRARY)) {
            unit.properties.remove("sys.lumen.nui"); unit.forget(); x50.bound.clear()
            x50.partition += first
            has("v1.2.54", path)
            x50.installed()
            staysOut("bad:mixed")
        }
    }

    // ---- a trick in the partition, and the stock slot of a trial

    @Test fun aPartitionWithATrickGivesNothingAtAll() {
        for ((entry, why) in listOf(Tar.Entry(DRAWER, type = '2', link = "real") to "bad:entry", Tar.Entry(DRAWER, ByteArray(512) { 1 }, type = 'S', size = 64L shl 20) to "bad:entry",
            Tar.Entry(DRAWER, ByteArray(9 shl 20)) to "bad:entry", Tar.Entry("../x50_escape", "x".toByteArray()) to "bad:path")) {
            unit.properties.remove("sys.lumen.nui")
            x50.installed(more = listOf(entry)).start()
            assertThat(x50.state to x50.drawer).isEqualTo(why to why)
            assertThat(x50.bound).isEmpty()
            unit.file("/mnt/lumen_blobs").toFile().deleteRecursively()
        }
        assertThat(unit.has("/mnt/x50_escape")).isFalse()
    }

    /** The one of a Z9X has 4 MiB and none of the two. */
    @Test fun aSmallPartitionWithoutTheTwoGivesTheOtherFiles() {
        x50.partition.remove(DRAWER)
        x50.installed(size = 4 shl 20)
        staysOut("missing:$DRAWER")
    }

    @Test fun inATrialTheTwoComeOutOfTheStockAndAreAskedTheSame() {
        fun trial(why: String, linked: Set<String> = emptySet(), change: OwnFiles.() -> Unit = {}) = OwnFiles(Family.X50).use { other ->
            other.change()
            other.trial(linked = linked).start()
            assertThat(other.drawer).isEqualTo(why)
            assertThat(other.bound).isEqualTo(if (why == "ok") other.allBut() else other.allBut(DRAWER, LIBRARY))
            other.stockIsUntouched()
        }
        trial("ok")
        trial("missing:$DRAWER") { stock.remove(DRAWER) }
        trial("missing:$DRAWER", linked = setOf(DRAWER))
        for (path in listOf(DRAWER, LIBRARY)) trial("bad:$path") { stock[path] = "changed".toByteArray() }
    }

    // ---- who starts it

    @Test fun initStartsItAsItsVendorDoesButOnlyWhenBothAreThere() {
        val rc = Rc(Tree.text("vendors/xgimi/lines/x50/image/lumen_nui.rc"))
        val service = rc.services.values.single()
        assertThat(listOf(service.name, service.command) + service.options).containsExactly("nativeui", "/system/bin/nativeui", "class main", "oneshot", "disabled").inOrder()   // no user and no label of ours
        val start = rc.actions.single { "start nativeui" in it.commands }
        assertThat(start.trigger to start.properties).isEqualTo("nonencrypted" to mapOf("sys.lumen.nui" to "ok"))
        assertThat(rc.actions.single { it.properties == mapOf("init.svc.nativeui" to "stopped") }.commands).containsExactly("setprop sys.lumen.nui down", "rm $FIFOS/nuififo", "rm $FIFOS/retnuififo")
    }

    /** Whoever opens such a pipe without its other end stands still, and the start of the projector with it. */
    @Test fun nobodyOfUsOpensThosePipes() {
        val reader = Tree.text("release/ota/image/lumen_blobs.sh").lines().filter { !it.trim().startsWith("#") && "nuififo" in it }
        assertThat(reader.map { it.trim() }).containsExactly("for f in nuififo retnuififo; do")
        for (file in listOf(Family.X50.list, Family.X50.settings, "release/ota/image/lumen_blobs.rc")) assertThat(Tree.text(file)).doesNotContain("nuififo")
    }
}
