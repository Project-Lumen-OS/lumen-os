// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.io.path.deleteExisting
import kotlin.random.Random
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.ota.OwnFiles.Companion.MAPPER
import org.lumen.shell.Rc
import org.lumen.shell.Tar
import org.lumen.shell.Tree

/** An installed Z9X starts: the files of its owner come out of the partition lumen_blobs (lumen_blobs.sh). Only what is in the list of the image is laid over the system, and a partition with a trick in it gives nothing. */
class OwnFilesTest {
    @AutoClose private val z9x = OwnFiles(Family.Z9X)
    private val unit = z9x.unit

    @Test fun eachFileOfTheListLiesInItsPlace() {
        z9x.installed().start()
        assertThat(z9x.state to z9x.setThere).isEqualTo("ok" to z9x.set)
        assertThat(z9x.bound).isEqualTo(z9x.allBut())
        assertThat(z9x.lines).hasSize(9)
        assertThat(z9x.log.last()).isEqualTo("lumen_blobs ok: 9 files of set ${z9x.set} bound")
        assertThat(z9x.from).isEmpty()
        val labels = unit.calls("chcon")
        assertThat(labels.filter { it.endsWith(".so") }.all { it.startsWith("u:object_r:system_lib_file:s0 ") }).isTrue()
        assertThat(labels.single { it.endsWith(".xml") }).startsWith("u:object_r:system_file:s0 ")
        assertThat(unit.has("/mnt/lumen_blobs/.img")).isFalse()

        z9x.bound.clear()
        z9x.start()   // once in a start
        assertThat(z9x.bound).isEmpty()
        assertThat(z9x.state).isEqualTo("ok")
    }

    @Test fun withoutThePartitionNothingIsMounted() {
        z9x.start()
        assertThat(z9x.state).isEqualTo("missing")
        assertThat(unit.calls("mount")).isEmpty()
        assertThat(z9x.log).contains("lumen_blobs missing: no lumen_blobs_b")
        unit.properties["ro.boot.slot_suffix"] = ""
        z9x.installed().start()
        assertThat(z9x.state).isEqualTo("missing")
        assertThat(unit.calls("mount")).isEmpty()
    }

    @Test fun theOtherSlotHasItsOwnOne() {
        unit.properties["ro.boot.slot_suffix"] = "_a"
        z9x.installed(name = "lumen_blobs_a").start()
        assertThat(z9x.state).isEqualTo("ok")
    }

    /** An installer before the rename made it, and it stays through every update. */
    @Test fun aPartitionWithTheOldNameIsReadToo() {
        z9x.installed(name = "z9x_blobs_b").start()
        assertThat(z9x.state).isEqualTo("ok")
    }

    /** One file is not laid down, the others are, and the log says why. */
    private fun allBut(path: String, why: String) {
        z9x.start()
        assertThat(z9x.state).isEqualTo("partial")
        assertThat(z9x.bound).isEqualTo(z9x.allBut(path))
        assertThat(z9x.log.last()).endsWith("first problem $why:$path")
    }

    @Test fun aFileWithAnotherSumStaysOut() {
        z9x.partition[CODEC] = "changed".toByteArray()
        z9x.installed()
        allBut(CODEC, "bad")
    }

    @Test fun aFileThatIsMissingStaysOut() {
        z9x.partition.remove(AUDIO)
        z9x.installed()
        allBut(AUDIO, "missing")
    }

    @Test fun nothingLiesOverAFileOfTheSystemThatIsNotEmpty() {
        z9x.installed()
        unit.write("/system/$CODEC", "not empty\n")
        allBut(CODEC, "noplaceholder")
    }

    @Test fun nothingLiesWhereTheVendorHasNoFile() {
        z9x.installed()
        unit.file(z9x.line(AUDIO).target).deleteExisting()
        allBut(AUDIO, "notarget")
    }

    @Test fun onlyAFileOfTheVendorOrOfTheVndkIsCovered() {
        z9x.installed()
        unit.write("/system/bin/sh", "sh\n")
        z9x.list = z9x.list.replace("bind=/vendor/etc/audio_policy_configuration.xml", "bind=/system/bin/sh")
        allBut(AUDIO, "target")
        assertThat(z9x.bound).doesNotContainKey("/system/bin/sh")
    }

    @Test fun aMountThatFailsIsNamed() {
        z9x.installed()
        z9x.refusedBinds += z9x.lines.map { it.target }
        z9x.start()
        assertThat(z9x.state).isEqualTo("mount:${z9x.lines.first().path}")
    }

    @Test fun aFileOfTheEyesHasNoPlaceOnAModelWithoutThem() {
        z9x.installed()
        z9x.list = z9x.list.replace("${z9x.line(CODEC)}\n", "${z9x.line(CODEC)} need=eye\n")
        allBut(CODEC, "option")
        assertThat(z9x.drawer).isEmpty()
    }

    @Test fun anotherSetIsToldAndItsFilesAreCheckedOneByOne() {
        z9x.installed(set = "z9x-other-a").start()
        assertThat(z9x.state to z9x.setThere).isEqualTo("ok" to "z9x-other-a")
        assertThat(z9x.log.any { "blob set 'z9x-other-a' is not this image's '${z9x.set}'" in it }).isTrue()
    }

    // ---- a partition that no installer has written

    private fun gives(vararg states: String) {
        z9x.start()
        assertThat(z9x.state).isIn(states.toList())
        assertThat(z9x.bound).isEmpty()
    }

    @Test fun noiseIsNoPartition() {
        unit.write("$MAPPER/lumen_blobs_b", Random(1).nextBytes(4 shl 20))
        gives("bad:tar", "bad:manifest")
        unit.write("$MAPPER/lumen_blobs_b", ByteArray(4 shl 20))
        gives("bad:manifest")
    }

    @Test fun aLinkIsNotFollowedAlsoToAGoodFile() {
        unit.beside.resolve("good").toFile().writeBytes(z9x.partition.getValue(CODEC))
        z9x.installed(more = listOf(Tar.Entry(CODEC, type = '2', link = "${unit.beside}/good")))
        gives("bad:entry")
        assertThat(z9x.log.last()).contains(CODEC)
        assertThat(unit.has("/mnt/lumen_blobs/x")).isFalse()
    }

    /** Its sum would be made of all of it while init waits. */
    @Test fun aFileThatIsMostlyAHoleIsTooLarge() {
        z9x.installed(more = listOf(Tar.Entry(CODEC, ByteArray(512) { 1 }, type = 'S', size = 64L shl 20)))
        gives("bad:entry")
        assertThat(z9x.log.last()).endsWith("bad:entry: $CODEC")
    }

    @Test fun aNameThatLeadsOutIsNotUnpacked() {
        z9x.installed(more = listOf(Tar.Entry("../lumen_blobs_escape", "x".toByteArray())))
        gives("bad:path")
        assertThat(unit.has("/mnt/lumen_blobs_escape") || unit.has("/mnt/lumen_blobs/x")).isFalse()
    }

    // ---- the settings of a family

    private fun refuses(key: String) {
        unit.properties.remove("sys.lumen.blobs")
        unit.forget()
        gives("bad:conf")
        assertWithMessage(key).that(z9x.log.last()).endsWith("blobs.conf: $key")
    }

    @Test fun eachSettingIsThereAndIsAGoodOne() {
        z9x.installed()
        val good = z9x.settings
        for ((key, values) in mapOf("tag" to listOf("Z9X", ""), "allow" to listOf("../x_allow.txt", "blobs.txt", "/system/etc/lumen/blobs_allow.txt"), "blocks" to listOf("0", "64x", "1000"), "tmpfs" to listOf("8", "100m"),
            "maxf" to listOf("4096", "4194304 "), "eye" to listOf("2"), "src_partition" to listOf("yes"), "stock_apex" to listOf("dir", ""), "model_prop" to listOf("", "Ro.boot", "ro.boot/x"), "model_code" to listOf("", "*", "G[0-9]*"))) {
            val without = good.lines().filter { !it.startsWith("$key=") }.joinToString("\n")
            for (text in values.map { "$without\n$key=$it\n" } + without) { z9x.settings = text; refuses(key) }
        }
        z9x.settings = good + "stock_fw=v6.15.62\n"   // one that the reader would silently not know
        refuses("key:stock_fw")
        assertThat(unit.has("/mnt/lumen_blobs")).isFalse()
    }

    @Test fun withoutSettingsNothingIsRead() {
        z9x.installed()
        val image = unit.beside.resolve("reader.sh")
        java.nio.file.Files.copy(Tree.file("release/ota/image/lumen_blobs.sh"), image)
        assertThat(unit.run(image, with = mapOf("Z9X_ROOT" to "${unit.root}")).said).isEmpty()
        assertThat(z9x.state).isEqualTo("bad:conf")
        assertThat(unit.has("/mnt/lumen_blobs")).isFalse()
    }

    // ---- what the lists and settings of the families say

    private fun settings(family: Family) = Tree.text(family.settings).lines().filter { it.isNotEmpty() && !it.startsWith("#") }.associate { it.substringBefore('=') to it.substringAfter('=') }

    /** The size of the partition is that of the installer, and the largest file fits the one of the family. */
    @Test fun theSettingsOfEachFamilyAreThoseThatItsInstallerWritesFor() {
        val shared = mapOf("model_prop" to "ro.boot.xgimi.modelname", "model_code" to "[A-Z][0-9][0-9][0-9][0-9]")
        val small = shared + mapOf("tag" to "lumen_blobs", "allow" to "blobs_allow.txt", "blocks" to "64", "tmpfs" to "8m", "maxf" to "4194304", "eye" to "0", "src_partition" to "0")
        assertThat(settings(Family.Z9X)).isEqualTo(small + ("stock_apex" to "zip"))
        assertThat(settings(Family.HB)).isEqualTo(small + ("stock_apex" to "flat"))
        assertThat(settings(Family.X50)).isEqualTo(shared + mapOf("tag" to "x50_blobs", "allow" to "x50_blobs_allow.txt", "blocks" to "256", "tmpfs" to "32m", "maxf" to "8388608", "eye" to "1", "src_partition" to "1", "stock_apex" to "zip"))
    }

    @Test fun theLinesOfEachListAreWellFormed() {
        for ((family, counts) in mapOf(Family.Z9X to listOf(6, 3, 0, 0), Family.HB to listOf(0, 2, 0, 0), Family.X50 to listOf(8, 3, 2, 8))) {
            val text = Tree.text(family.list).lines().filter { it.isNotEmpty() && !it.startsWith("#") }
            val lines = Line.read(Tree.text(family.list))
            assertThat(text.filter { it.startsWith("set=") }).hasSize(1)
            assertWithMessage("$family").that(lines.size).isEqualTo(text.size - 1)
            for (line in lines) {
                val options = line.options.groupBy { it.substringBefore('=') }
                assertWithMessage("$line").that(options.keys - setOf("bind", "from", "label", "mode", "need", "alt")).isEmpty()
                if ("bind" in options) {
                    assertThat(line.target).matches("/(vendor/etc|apex/com\\.android\\.vndk\\.v\\d+/lib(64)?)/[^/]+")
                    assertThat(options.keys).containsNoneOf("need", "label", "mode")
                }
                for ((sum, script) in line.made) assertThat("$sum:$script").matches("[0-9a-f]{64}:\\d+(,\\d+)?d(;\\d+(,\\d+)?d)*")
                if (line.ofEyes) assertThat(line.source).isEqualTo("/system/${line.path}")
                if ("label" in options || "mode" in options) assertThat(line.path to line.options.take(2)).isEqualTo(OwnFiles.DRAWER to listOf("label=nativeui_main_exec", "mode=0755"))
                if (line.others.isNotEmpty()) assertThat(line.ofEyes).isTrue()
                assertThat(line.others.keys.size).isEqualTo(options["alt"].orEmpty().size)
                for ((firmware, sum) in line.others) assertThat("$firmware:$sum").matches("v\\d+(\\.\\d+)+:[0-9a-f]{64}")
                assertThat(line.others.values + line.sum).containsNoDuplicates()
            }
            assertThat(listOf(lines.count { "bind=" !in "$it" }, lines.count { "bind=" in "$it" }, lines.count { it.ofEyes }, lines.sumOf { it.others.size })).isEqualTo(counts)
        }
        // the same files have the same sum on the Z9X and on the X50
        assertThat(Line.read(Tree.text(Family.X50.list)).filter { !it.ofEyes }.map { "$it" }).isEqualTo(Line.read(Tree.text(Family.Z9X.list)).map { "$it" })
    }

    /** With a made-up root it makes no memory of its own, so what it mounts there is asked of its text. */
    @Test fun itsOwnMemoryIsSmallAndForNobodyElse() {
        val mounts = listOf("lumen_blobs", "lumen_blobs_stock").flatMap { Tree.text("release/ota/image/$it.sh").lines() }.map { it.trim() }.filter { !it.startsWith("#") }.flatMap { line -> Regex("(?<![\\w.$-])mount +-[^;&|)]*").findAll(line).map { it.value.replace(Regex(" *2>/dev/null.*"), "").trim() } }.toSet()
        assertThat(mounts).containsExactly("mount --bind \"\$f\" \"\$R\$dst\"", "mount --bind \"\$f\" \"\$dst\"", "mount -o remount,ro \$M", "mount -t erofs -o \"\$_o\" \"\$1\" \"\$2\"", "mount -t ext4 -o \"\$_o,noload\" \"\$1\" \"\$2\"",
            "mount -t tmpfs -o mode=0700,uid=0,gid=0,size=64m,nosuid,nodev,noexec tmpfs \"\$_s\"", "mount -t tmpfs -o mode=0750,uid=0,gid=0,size=\$TMPFS,nosuid,nodev tmpfs \$M")
        assertThat(Tree.text("release/ota/image/lumen_blobs.sh").lines().any { it.startsWith("[ -n \"\$R\" ] || mount -t tmpfs ") && it.endsWith("|| fail bad:tmpfs") }).isTrue()
    }

    /** The rules of a model lie in its data. The reader knows no model. */
    @Test fun initRunsTheOneReaderBeforeTheVendorStarts() {
        val rc = Rc(Tree.text("release/ota/image/lumen_blobs.rc"))
        assertThat(rc.actions.map { it.trigger to it.commands }).containsExactly("post-fs-data" to listOf("exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_blobs.sh"))
        assertThat(rc.services).isEmpty()
        assertThat(listOf("lumen_blobs", "lumen_blobs_stock").flatMap { Tree.text("release/ota/image/$it.sh").lines() }.filter { !it.trim().startsWith("#") && it.contains(Regex("[GH]0[0-9]{3}")) }).isEmpty()
    }

    private companion object {
        const val CODEC = "lib64/libcodec2_soft_common.so"
        const val AUDIO = "etc/xgimi/audio_policy_configuration.xml"
    }
}
