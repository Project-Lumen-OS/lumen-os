// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.appendText
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse

/**
 * Lumen Core gives an input an EDID that says multichannel sound, or a picture mode of Dolby Vision another black, through lumen_edid.sh. The files of the vendor are never
 * written: checked copies lie over them, in memory, and a copy that changes more than it may is refused before anything is mounted.
 */
class EdidBridgeTest {
    @AutoClose private val unit = Projector()
    private val script = Tree.file("vendors/xgimi/image/lumen_edid.sh")
    private val tv = "$VENDOR/H0063/tv"
    /** The words of the kernel for a mount that it refuses, by what the mount has in its words. */
    private val refused = mutableMapOf<String, String>()

    init {
        unit.properties += mapOf("ro.lumen.models" to "H0063 G0111 G0100", "ro.boot.xgimi.modelname" to "H0063", "ro.lumen.cap.edid_bridge" to "yes")
        unit.folder(NEW)
        unit.write("/proc/mounts", "")
        unit.write("$tv/edid14_1.bin", edid(256))
        unit.write("$VENDOR/G0000/tv/edid21_2.bin", edid(256))
        unit.file("$tv/edid21_2.bin").createSymbolicLinkPointingTo(Path.of("../../G0000/tv/edid21_2.bin"))   // as on the HB
        unit.write("$tv/edid21_freesync_3.bin", edid(384))
        unit.write("$tv/edid99_1.bin", edid(100))
        unit.write("$tv/hdcp_key.bin", edid(256))
        unit.write("$tv/edid_cfg.ini", "x\n")
        unit.program("mount") { args ->
            val words = args.joinToString(" ")
            refused.entries.firstOrNull { it.key in words }?.let { return@program refuse(said = "mount: ${it.value}") }
            when {
                args[0] == "-t" -> unit.file("/proc/mounts").appendText("${args[4]} ${args[5]} tmpfs rw 0 0\n").also { Files.createDirectories(Path.of(args[5])) }
                args[1].startsWith("remount,") -> unit.write("/proc/mounts", unit.lines("/proc/mounts").joinToString("") { it.replace(Regex(" ${Regex.escape(args[2])} tmpfs r[ow] "), " ${args[2]} tmpfs ${args[1].substringAfter(',')} ") + "\n" })
            }
            done
        }
        unit.program("umount") { args -> unit.write("/proc/mounts", unit.lines("/proc/mounts").filter { " ${args.last()} " !in it }.joinToString("") { it + "\n" }); done }
    }

    /** Lumen Core asks for this: the answer. */
    private fun ask(request: String): String? {
        unit.properties[REQUEST] = request
        unit.properties.remove(ANSWER)
        unit.forget()
        run()
        return unit.properties[ANSWER]?.removePrefix("$request ")
    }

    private fun run() = unit.run(script, with = mapOf("LUMEN_EDID_ROOT" to "${unit.root}"))

    private val log get() = unit.lines("$PLACE/log.txt").map { if (it.matches(Regex("\\d\\d-\\d\\d .*"))) it.drop(15) else it }
    private val mounts get() = unit.calls("mount")
    private fun on(path: String) = "${unit.root}$path"
    private fun real(path: String) = "${unit.file(path).toRealPath()}"
    private fun mode(path: String): String = PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file(path)))
    private fun names(folder: String) = unit.file(folder).toFile().list().orEmpty().sorted()

    /** Lays a copy of the stock file [name] into the inbox, with these bytes changed, counted from 1. */
    private fun copy(name: String, vararg changed: Int) = unit.write("$NEW/$name", unit.file("$STOCK/$name").readBytes().also { bytes -> changed.forEach { bytes[it - 1] = 0xff.toByte() } })
    private fun emptyInbox() = unit.file(NEW).toFile().listFiles()!!.forEach { it.delete() }

    private fun refused(request: String, why: String? = null) {
        assertWithMessage(request).that(ask(request)).isEqualTo("refused")
        assertThat(mounts).isEmpty()
        if (why != null) assertThat(log).contains("$request: $why")
        assertThat(log.last()).isEqualTo("$request: answer refused")
    }

    // ---- who is served

    @Test fun aProjectorThatTheImageIsNotForIsRefused() {
        unit.properties["ro.boot.xgimi.modelname"] = "G0082"
        refused("stock-a1", "this image is not for model 'G0082'")
        assertThat(log.first()).isEqualTo("stock-a1: request (model G0082)")   // the app takes this line for the sign that the bridge runs
    }

    @Test fun aModelWithoutTheBridgeIsRefused() {
        for (word in listOf("no", "")) {
            unit.properties["ro.lumen.cap.edid_bridge"] = word
            refused("stock-a$word", "model 'H0063' has no EDID bridge")
            refused("dvstock-a$word")
        }
    }

    @Test fun whatIsNoRequestGetsNoAnswerAndAnUnknownWordIsRefused() {
        for (word in listOf("stock a", "", "stock-" + "0".repeat(40))) assertThat(ask(word)).isNull()
        refused("nope-1", "unknown verb nope")
    }

    @Test fun theLogIsForTheAppAloneAndKeepsItsNewerHalf() {
        ask("unbind-1")
        assertThat(mode("$PLACE/log.txt")).isEqualTo("rw-r-----")
        assertThat(unit.calls("chown")).contains("root:system ${on(PLACE)}/log.txt")
        unit.file("$PLACE/log.txt").appendText((0 until 800).joinToString("") { "12-13 05:00:00 old-$it: a line of an earlier request\n" })
        assertThat(unit.read("$PLACE/log.txt").length).isGreaterThan(32768)
        assertThat(ask("unbind-2")).isEqualTo("ok")
        assertThat(unit.read("$PLACE/log.txt").length).isAtMost(16600)
        assertThat(log.last()).isEqualTo("unbind-2: answer ok")
        assertThat(log.none { it.startsWith("old-1:") }).isTrue()
    }

    // ---- the copies of the stock files

    @Test fun theStockFilesAreThoseWithTheNameAndTheSizeOfAnEdid() {
        assertThat(ask("stock-a2")).isEqualTo("ok 3")
        assertThat(names(STOCK)).containsExactly("edid14_1.bin", "edid21_2.bin", "edid21_freesync_3.bin")
        assertThat(unit.file("$STOCK/edid21_freesync_3.bin").readBytes()).isEqualTo(edid(384))
        assertThat(unit.file("$STOCK/edid21_2.bin").readBytes()).isEqualTo(edid(256))
        val before = log
        run()   // this request has its answer, and init only looks for a newer one
        assertThat(log).isEqualTo(before)
    }

    @Test fun aModelWithoutThatFolderHasNone() {
        unit.properties["ro.boot.xgimi.modelname"] = "G0111"
        assertThat(ask("stock-1")).isEqualTo("none")
        assertThat(ask("dvstock-2")).isEqualTo("none")
    }

    // ---- which copies may lie over them

    @Test fun aChangedCopyIsRefusedForWhatItMayNotChange() {
        ask("stock-1")
        copy("edid14_1.bin", 100)
        refused("bind-1", "edid14_1.bin: a change in the base block")
        copy("edid14_1.bin", 140, 141, 159, 160, 200, 256)
        refused("bind-2", "edid14_1.bin: 6 bytes changed")
        copy("edid14_1.bin", 140, 141, 159, 160, 256)
        assertThat(ask("bind-3")).isEqualTo("ok 1")
        assertThat(ask("unbind-4")).isEqualTo("ok was")
        unit.write("$NEW/edid14_1.bin", edid(384))
        refused("bind-5", "edid14_1.bin: not the stock size")
        emptyInbox()
        refused("bind-6", "nothing to bind")
    }

    @Test fun onlyAFileOfAnInputIsBound() {
        ask("stock-1")
        for (name in listOf("edid14_9.bin", "hdcp_key.bin")) {
            emptyInbox()
            unit.write("$NEW/$name", edid(256))
            unit.write("$STOCK/$name", edid(256))   // even if somebody put one to the stock files
            refused("bind-${name.length}", "not an EDID file name: $name")
        }
    }

    // ---- the copies over the files of the vendor

    private fun threeCopies() {
        ask("stock-1")
        for (name in names(STOCK)) copy(name, 140, 159, 256)
    }

    /** One page of memory for each copy, however small it is, and the largest page is 64 KiB. An X50 Ultra with its 25 files once had no room. */
    private fun holds32Copies(options: String) {
        val size = Regex("size=(\\d+)([kmg]?)").find(options)!!.destructured.let { (number, unit) -> number.toLong() shl (mapOf("" to 0, "k" to 10, "m" to 20, "g" to 30).getValue(unit)) }
        assertThat(size).isAtLeast(32 * 65536)
        assertThat(Regex("nr_inodes=(\\d+)").find(options)!!.groupValues[1].toInt()).isAtLeast(33)
    }

    @Test fun theCopiesLieReadOnlyOverTheRealFilesOfTheVendor() {
        threeCopies()
        val linked = real("$tv/edid21_2.bin")
        assertThat(ask("bind-1")).isEqualTo("ok 3")
        assertThat(mounts.first()).startsWith("-t tmpfs -o ")
        assertThat(mounts.first()).endsWith(" lumen_edid ${on(OVER)}")
        holds32Copies(mounts.first())
        // the memory is read-only before the first copy lies over a file
        assertThat(mounts.drop(1)).containsExactly("-o remount,ro ${on(OVER)}", "-o bind,ro ${on(OVER)}/edid14_1.bin ${real("$tv/edid14_1.bin")}", "-o bind,ro ${on(OVER)}/edid21_2.bin $linked",
            "-o bind,ro ${on(OVER)}/edid21_freesync_3.bin ${real("$tv/edid21_freesync_3.bin")}").inOrder()
        assertThat(unit.file("$OVER/edid21_2.bin").readBytes()).isEqualTo(unit.file("$NEW/edid21_2.bin").readBytes())
        assertThat(unit.lines("$PLACE/bound.txt")).hasSize(3)

        unit.write("$tv/edid14_1.bin", edid(384))   // what this path shows now is a copy, so the stock file of before stays
        assertThat(ask("stock-2")).isEqualTo("ok 3")
        assertThat(unit.file("$STOCK/edid14_1.bin").readBytes()).isEqualTo(edid(256))
        unit.write("$tv/edid14_1.bin", edid(256))

        assertThat(ask("bind-3")).isEqualTo("ok 3")   // the old ones go first
        assertThat(unit.calls("umount")).hasSize(4)
        assertThat(mounts.count { it.startsWith("-o bind,ro") }).isEqualTo(3)

        assertThat(ask("unbind-4")).isEqualTo("ok was")
        assertThat(unit.calls("umount")).containsAtLeast("-l $linked", "-l ${on(OVER)}")
        assertThat(unit.has("$PLACE/bound.txt")).isFalse()
        assertThat(unit.read("/proc/mounts")).isEmpty()
        assertThat(ask("unbind-5")).isEqualTo("ok")
        assertThat(ask("stock-6")).isEqualTo("ok 3")
    }

    @Test fun aMountThatTheKernelRefusesLeavesNothingAndIsTold() {
        threeCopies()
        refused["-t tmpfs"] = "No space left on device"
        assertThat(ask("bind-1")).isEqualTo("failed")
        assertThat(mounts.none { it.startsWith("-o bind") }).isTrue()
        assertThat(unit.read("$PLACE/bound.txt")).isEmpty()
        assertThat(log).containsAtLeast("mount: No space left on device", "bind-1: tmpfs mount on ${on(OVER)} failed").inOrder()

        refused.clear()
        refused["/edid21_2.bin "] = "Permission denied"
        assertThat(ask("bind-2")).isEqualTo("failed")
        assertThat(unit.calls("umount")).containsExactly("-l ${real("$tv/edid14_1.bin")}", "-l ${on(OVER)}")
        assertThat(unit.read("/proc/mounts")).isEmpty()
        assertThat(unit.has("$PLACE/bound.txt")).isFalse()
        assertThat(log).containsAtLeast("mount: Permission denied", "bind-2: bind of edid21_2.bin over ${real("$tv/edid21_2.bin")} failed").inOrder()
    }

    @Test fun asManyCopiesAsLumenCoreEverBindsHaveRoom() {
        unit.properties["ro.boot.xgimi.modelname"] = "G0100"
        for (input in 1..33) unit.write("$VENDOR/G0100/tv/edid${input}_1.bin", edid(256))   // HdmiAudioCap.MAX_FILES is 32
        assertThat(ask("stock-1")).isEqualTo("ok 33")
        for (name in names(STOCK)) copy(name, 140)
        refused("bind-2", "more than 32 files")
        unit.file("$NEW/edid33_1.bin").deleteExisting()
        assertThat(ask("bind-3")).isEqualTo("ok 32")
        assertThat(mounts.count { it.startsWith("-o bind,ro") }).isEqualTo(32)
        assertThat(ask("unbind-4")).isEqualTo("ok was")
    }

    @Test fun aRequestThatComesWhileOneIsServedIsServedToo() {
        unit.program("setprop") { (name, value) -> unit.properties[name] = value; if (value == "unbind-1 ok") unit.properties[REQUEST] = "unbind-2"; done }
        ask("unbind-1")
        assertThat(unit.properties[ANSWER]).isEqualTo("unbind-2 ok")
        assertThat(log).containsAtLeast("unbind-1: answer ok", "unbind-2: answer ok").inOrder()
    }

    // ---- the black of Dolby Vision: one layer over the files in which the vendor keeps the values of its picture modes

    /** A file of the vendor as it writes it. */
    private fun values(peak: String, black: String) = listOf("[Global]", "[PictureMode = 0]", "[PictureMode = 1]", "[PictureMode = 2]").joinToString("") {
        "$it\nTmax = $peak\nTmin = $black\nTgamma = 2.200\nTPrimaries = 0.72240 0.27510 0.12610 0.81400 0.13870 0.03770 0.31270 0.32900\n\n"
    }

    private val own = "$VENDOR/H0063/HDR_BIN"
    private val first = values("307.5000", "0.1000")
    private val second = values("380.7000", "0.1000")

    /** A TITAN: its HDR.ini names three files, and the vendor has written two of them. */
    private fun dolbyVision() {
        unit.write("$VENDOR/H0063/HDR/HDR.ini", """
            [dolby_level]
            dolby_3d_lut0 = "$own/dolby_01.bin"
            dolby_factory = "$own/dolby_factory_01.cfg"
            dolby_user = "$own/dolby_user_01.txt"
            fluorescence_dolby_user = "$own/dolby_user_02.txt"
            five_dolby_user = "$own/dolby_user_03.txt"
            other_dolby_user = "/data/dolby_user_04.txt"
            """.trimIndent() + "\n")
        unit.write("/data/dolby_user_04.txt", "outside of the folder of the vendor\n")
        unit.write("$own/dolby_user_01.txt", first)
        unit.write("$own/dolby_user_02.txt", second)
        unit.write("$own/dolby_factory_01.cfg", "factory\n")
    }

    private fun layer() {
        dolbyVision()
        ask("dvstock-1")
        assertThat(ask("dvopen-1")).isEqualTo("ok 2")
    }

    @Test fun theStockValuesAreCopiedForTheAppAlone() {
        dolbyVision()
        assertThat(ask("dvstate-1")).isEqualTo("ok 0")
        refused("dvsnap-2", "no Dolby Vision layer")
        refused("dvopen-3", "no stock copy of the Dolby Vision user files")
        assertThat(ask("dvstock-4")).isEqualTo("ok 2")
        assertThat(names("$DV/stock")).containsExactly("dolby_user_01.txt", "dolby_user_02.txt")
        assertThat(unit.read("$DV/stock/dolby_user_01.txt")).isEqualTo(first)
        assertThat(mode("$DV/stock/dolby_user_02.txt")).isEqualTo("rw-r-----")
    }

    @Test fun oneWritableLayerLiesOverBothFiles() {
        dolbyVision()
        ask("dvstock-1")
        refused["-t tmpfs"] = "No space left on device"
        assertThat(ask("dvopen-2")).isEqualTo("failed")
        assertThat(unit.read("$DV/layer.txt")).isEmpty()
        assertThat(ask("dvstate-3")).isEqualTo("ok 0")
        refused.clear()

        assertThat(ask("dvopen-4")).isEqualTo("ok 2")
        assertThat(mounts).containsExactly("-t tmpfs -o mode=0755,size=512k,nr_inodes=16 lumen_dv ${on(LAYER)}", "-o bind ${on(LAYER)}/dolby_user_01.txt ${real("$own/dolby_user_01.txt")}",
            "-o bind ${on(LAYER)}/dolby_user_02.txt ${real("$own/dolby_user_02.txt")}").inOrder()
        assertThat(unit.read("$LAYER/dolby_user_02.txt")).isEqualTo(second)
        assertThat(ask("dvstate-5")).isEqualTo("ok 2 rw")

        unit.write("$LAYER/dolby_user_01.txt", values("169.2000", "0.1000"))   // the vendor writes another size of the picture
        assertThat(ask("dvsnap-6")).isEqualTo("ok 2")
        assertThat(unit.read("$DV/top/dolby_user_01.txt")).isEqualTo(values("169.2000", "0.1000"))
        assertThat(mode("$DV/top/dolby_user_01.txt")).isEqualTo("rw-r-----")
    }

    @Test fun onlyABlackWithinItsLimitsIsSealed() {
        layer()
        val file = "dolby_user_01.txt"
        fun stays(request: String, name: String, text: String) {
            emptyInbox("$DV/new")
            unit.write("$DV/new/$name", text)
            val before = unit.read("$LAYER/$name")
            refused(request)
            assertThat(unit.read("$LAYER/$name")).isEqualTo(before)
        }
        stays("dvseal-1", file, values("999.0000", "0.0050"))                       // another peak
        stays("dvseal-2", file, values("307.5000", "0.0000"))
        stays("dvseal-3", file, values("307.5000", "1.0000"))
        stays("dvseal-4", file, values("307.5000", "0.005"))                        // another length
        stays("dvseal-5", file, values("307.5000", "0.0050").dropLast(1) + "x")     // no end of the last line
        stays("dvseal-6", "dolby_user_03.txt", values("307.5000", "0.0050"))
        assertThat(log).contains("dvseal-6: not under the layer: dolby_user_03.txt")
        stays("dvseal-7", "dolby_factory_01.cfg", "factory\n")
        unit.write("$LAYER/dolby_user_02.txt", values("1.0000", "0.1000"))          // a line that looks like it and is another one
        stays("dvseal-8", "dolby_user_02.txt", values("1.0000", "0.1000").replace("Tmax = 1.0000", "Tmin = 0.0050"))
        emptyInbox("$DV/new")
        refused("dvseal-9", "nothing to seal")
    }

    private fun emptyInbox(folder: String) = unit.file(folder).toFile().listFiles()!!.forEach { it.delete() }

    @Test fun aSealedLayerIsReadOnlyUntilItIsOpenedAgain() {
        layer()
        for ((request, black) in listOf("dvseal-1" to "0.0050", "dvseal-2" to "0.1000")) {   // and the stock value goes back the same way
            unit.write("$DV/new/dolby_user_01.txt", values("307.5000", black))
            unit.write("$DV/new/dolby_user_02.txt", values("380.7000", black))
            assertThat(ask(request)).isEqualTo("ok 2")
            assertThat(mounts).containsExactly("-o remount,rw ${on(LAYER)}", "-o remount,ro ${on(LAYER)}").inOrder()
            assertThat(unit.read("$LAYER/dolby_user_01.txt")).isEqualTo(values("307.5000", black))
            assertThat(unit.read("$LAYER/dolby_user_02.txt")).isEqualTo(values("380.7000", black))
            assertThat(ask("dvstate-3")).isEqualTo("ok 2 ro")
        }
        assertThat(ask("dvopen-4")).isEqualTo("ok 2")
        assertThat(mounts).containsExactly("-o remount,rw ${on(LAYER)}")
        assertThat(ask("dvstate-5")).isEqualTo("ok 2 rw")

        unit.write("$own/dolby_user_01.txt", values("100.0000", "0.2000"))
        assertThat(ask("dvstock-6")).isEqualTo("ok 2")
        assertThat(unit.read("$DV/stock/dolby_user_01.txt")).isEqualTo(first)
        // The layer stays until the next start: without it the vendor would write what it read there into its own partition.
        assertThat(ask("unbind-7")).isEqualTo("ok")
        assertThat(unit.calls("umount")).isEmpty()
        assertThat(unit.read("/proc/mounts")).contains(" ${on(LAYER)} tmpfs")
        assertThat(unit.read("$own/dolby_user_02.txt")).isEqualTo(second)
    }

    // ---- what a run cannot show

    @Test fun itNeverWritesAFileOfTheVendorNorTakesTheLayerAway() {
        val never = Regex("""> *"?\${'$'}(TV|t"?( |${'$'}))|dd |/vendor/bin|service call|cmd |umount.*(DVLIST|dolby)""")
        assertThat(script.readText().lines().map { it.substringBefore('#') }.filter(never::containsMatchIn)).isEmpty()
    }

    @Test fun initStartsItAsRootBehindTheStartOfAndroidAlone() {
        val rc = Rc(Tree.text("vendors/xgimi/image/lumen_edid.rc"))
        val init = Init(listOf(rc), mutableMapOf())
        init.set(REQUEST, "stock-1")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        assertThat(init.starts).containsExactly("lumen_edid", "lumen_edid")   // and once more behind its end, for a request that came too late
        val service = rc.services.getValue("lumen_edid")
        assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_edid.sh")
        assertThat(service.options).containsAtLeast("seclabel u:r:su:s0", "oneshot", "disabled")
        assertThat(rc.at("boot")).containsAtLeast("mkdir /dev/lumen_edid 0770 root system", "mkdir /dev/lumen_edid/new 0770 system system")
    }

    private companion object {
        const val REQUEST = "sys.lumen.edid.req"
        const val ANSWER = "sys.lumen.edid.done"
        const val VENDOR = "/mnt/vendor/xgimiconfig"
        const val PLACE = "/dev/lumen_edid"
        const val STOCK = "$PLACE/stock"
        const val NEW = "$PLACE/new"
        const val OVER = "/mnt/lumen_edid"
        const val DV = "$PLACE/dv"
        const val LAYER = "/mnt/lumen_dv"

        fun edid(size: Int) = ByteArray(size) { (it % 251).toByte() }
    }
}
