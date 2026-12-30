// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.appendText
import kotlin.io.path.copyTo
import kotlin.io.path.copyToRecursively
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.lumen.dsuinstall.Written
import org.lumen.shell.Answer
import org.lumen.shell.Ended
import org.lumen.shell.Projector
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse

/**
 * Google services that a user has added himself: lumen_gapps_addon.sh asks their partition at each start whether it is exactly one of the zips of gapps_allow.txt, and lays its folders
 * over those of the system. Whatever is wrong with it leaves all of it away, and the projector starts without Google.
 */
@OptIn(ExperimentalPathApi::class)
class GappsAddonTest {
    private class Mount(val at: String, val type: String, val from: String, val options: String)

    @AutoClose private val unit = Projector()
    private val mounts = mutableListOf<Mount>()
    private val undone = mutableListOf<String>()
    /** Everything that the script has set, in its order. */
    private val set = mutableListOf<Pair<String, String>>()
    /** What the partition is made of: erofs by the installation out of Lumen OS Live, ext4 by a computer. */
    private var type = "ext4"
    private var refused = { _: Mount -> false }
    /** Hundredths of a second since the start of the kernel. */
    private var uptime = 995
        set(value) { field = value; unit.write("/proc/uptime", "%d.%02d 3.20\n".format(value / 100, value % 100)) }

    // a list with the files of a real zip and contents of our own, so nothing of Google is here
    private val real = Tree.text("$IMAGE/gapps_allow.txt").lines().dropWhile { !it.startsWith("zip=") }
    private val files = real.drop(1).takeWhile { !it.startsWith("zip=") }.map { it.split(' ') }.filter { it.size == 3 }.map { it[2] }
    private val download = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for (file in files) { zip.putNextEntry(ZipEntry("system/$file")); zip.write("made up $file\n".toByteArray()) } } }.toByteArray()
    private val zip = digest(download)
    private val zipName = real[0].split(' ')[1]
    private val listed = files.map { val text = "made up $it\n".toByteArray(); "${digest(text)} ${text.size} $it" }
    private val list = "# a list\nzip=$zip $zipName size=${download.size} part=536870912 gmsversion=14_test ${real[0].substringAfterLast(' ')}\n" + listed.joinToString("\n") + "\n"

    private var partition = unit.file("/dev/block/mapper/$NAME")

    init {
        properties("_b")
        uptime = 995
        unit.program("setprop") { (name, value) -> unit.properties[name] = value; set += name to value; done }
        unit.program("mount", ::mount)
        unit.program("umount") { words ->
            val at = words.last()
            val mount = mounts.lastOrNull { it.at == at }
            if (mount == null) refuse() else done.also { mounts -= mount; undone += at.short(); if (mount.type != "overlay") Path.of(at).toFile().run { deleteRecursively(); mkdir() } }
        }
        unit.program("blockdev") { (what, _) -> if (what == "--getsz") sectors?.let { Answer(out = "$it\n") } ?: refuse() else done.also { onBlockdev(what) } }
        for (folder in listOf("/mnt", "/metadata", "/system/etc/lumen/gapps/sysconfig", "/dev/block/mapper/$NAME/lost+found") + TARGETS) unit.folder(folder)
        unit.write("$ETC/gapps_allow.txt", list)
        Tree.file("$IMAGE/lumen-gapps-addon-sysconfig.xml").copyTo(unit.file("$ETC/gapps/sysconfig/lumen-gapps-addon.xml"))
        for (file in files) partition.resolve(file).also { it.parent.createDirectories() }.writeText("made up $file\n")
        manifest.writeText("# Google services\nzip=$zip $zipName\n" + listed.joinToString("\n") + "\n")
    }

    private val manifest get() = partition.resolve("MANIFEST")
    private val head get() = Path.of("$partition.head")
    private var sectors: Int? = null
    private var onBlockdev: (String) -> Unit = {}

    private fun digest(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun Path.script(text: String) { writeText("#!/bin/sh\n$text\n"); toFile().setExecutable(true) }
    private fun String.short() = removePrefix("${unit.root}")

    private fun properties(half: String, vararg others: Pair<String, String>) {
        unit.properties.clear()
        unit.properties += mapOf("ro.boot.slot_suffix" to half, "ro.lumen.gms" to "0", "ro.lumen.build_id" to BUILD) + others
    }

    private fun mount(words: List<String>): Answer {
        val mount = Mount(words.last(), words[1], words[words.size - 2], words[words.indexOf("-o") + 1])
        // a kernel looks for the magic number of its own, and refuses an erofs that wants something newer
        val newer = head.exists() && head.readBytes().copyOfRange(1104, 1108).any { it != 0.toByte() }
        if (refused(mount) || mount.type != "overlay" && (mount.type != type || newer)) return refuse(said = "mount: ${mount.from}: Invalid argument")
        if (mount.type != "overlay") (if (mount.from == LOOP) partition else Path.of(mount.from)).copyToRecursively(Path.of(mount.at), followLinks = false, overwrite = true)
        mounts += mount
        return done
    }

    private fun start(word: String = "boot"): Ended = unit.run(Tree.file("$IMAGE/lumen_gapps_addon.sh"), word, with = mapOf("Z9X_ROOT" to "${unit.root}"))

    /** A start of the projector, and what the script says of it. Google Play and everybody else who waits for the result reads the word for all models first. */
    private fun boot(): String {
        set.clear()
        val ended = start()
        assertThat(ended.said to ended.exit).isEqualTo("" to 0)
        val result = this["sys.lumen.gapps_addon"]
        val at = set.indexOfLast { it.first == "sys.lumen.gapps_addon" }
        val everybody = when (result) { "ok" -> "mounted:6"; "skip" -> "builtin"; else -> result }
        if (at >= 0) assertThat(set[at - 1]).isEqualTo("sys.lumen.gapps" to everybody)
        return result
    }

    /** The next start of the same system. */
    private fun again(half: String = "_b", vararg others: Pair<String, String>): String {
        properties(half, *others)
        mounts.clear()
        unit.forget()
        unit.file("/mnt/lumen_gapps_addon").toFile().deleteRecursively()
        return boot()
    }

    private operator fun get(property: String) = unit.properties[property].orEmpty()
    private val overlays get() = mounts.filter { it.type == "overlay" }
    private val logcat get() = unit.calls("log").joinToString("\n") { it.removePrefix("-t lumen_gapps_addon ") }
    private val log get() = unit.lines("$OWN/log.txt")
    private val off get() = unit.read("$OWN/off").trimEnd()
    /** The [n]th start of [half] in a row, as the boot rescue counts them, of an update that came from [from]. */
    private fun starts(n: Int, half: String = "_b", from: String? = null) {
        unit.write("/metadata/lumen_rescue/count", "$n $half\n")
        if (from != null) unit.write("/metadata/ota/snapshot-boot", from)
    }

    private fun assertBad(why: String, said: String = why) {
        assertThat(boot()).isEqualTo("bad:$why")
        assertThat(logcat).contains("bad:$said")
        assertThat(mounts).isEmpty()
        assertThat(this["ro.com.google.gmsversion"] + this["sys.lumen.gapps_addon.zip"]).isEmpty()
    }

    // ---- a good one

    @ParameterizedTest @ValueSource(strings = ["ext4", "erofs"]) fun theFoldersOfThePartitionLieOverThoseOfTheSystem(type: String) {
        this.type = type
        assertThat(boot()).isEqualTo("ok")
        assertThat(this["sys.lumen.gapps_addon.zip"] to this["ro.com.google.gmsversion"]).isEqualTo(zip to "14_test")
        assertThat(this["sys.lumen.gapps_addon.fs"]).isEqualTo(type)
        assertThat(logcat).contains("ok: ${files.size} files of $zipName (gmsversion 14_test, $type)")
        val own = mounts[0]
        assertThat(listOf(own.at.short(), own.type, own.options)).containsExactly(MOUNTED, type, "ro,nosuid,nodev,context=u:object_r:system_file:s0").inOrder()
        assertThat(unit.calls("blockdev").first().replace("$partition", "it")).isEqualTo("--setro it")
        val lower = listOf("$ETC/gapps/sysconfig") + listOf("product", "system_ext/priv-app", "system_ext/etc/permissions", "system/app", "system/etc/permissions").map { "$MOUNTED/$it" }
        assertThat(overlays.map { it.at.short() to it.options.replace("${unit.root}", "") }).containsExactlyElementsIn(TARGETS.zip(lower) { at, from -> at to "ro,lowerdir=$from:$at" }).inOrder()
        assertThat(undone).isEmpty()
        assertThat(off).isEmpty()
    }

    /** A process for each of them took so long on a slow projector that chance decided over its Google services. */
    @Test fun oneProgramAsksForAllFiles() {
        slow("find", 0)
        assertThat(boot()).isEqualTo("ok")
        assertThat(unit.calls("find").map { it.replace("${unit.root}", "") }).containsExactly("$MOUNTED -mindepth 1 -printf %M %s %P\\n", "$OWN/log.txt -size +16384c")
    }

    @Test fun aKernelThatWantsNoLabelForErofs() {
        type = "erofs"
        refused = { it.type == "erofs" && "context=" in it.options }
        assertThat(boot()).isEqualTo("ok")
        assertThat(mounts[0].options).isEqualTo("ro,nosuid,nodev")
    }

    @Test fun itIsMountedOnce() {
        boot()
        unit.forget()
        assertThat(start().said).isEmpty()
        assertThat(unit.calls("mount")).isEmpty()
    }

    @Test fun eachHalfHasItsOwnPartition() {
        partition = partition.moveTo(unit.file("/dev/block/mapper/lumen_gapps_addon_a"))
        properties("_a")
        assertThat(boot()).isEqualTo("ok")
    }

    /** An installation before the rename. lumen-compat(3.0) */
    @Test fun aPartitionUnderItsOlderName() {
        partition = partition.moveTo(unit.file("/dev/block/mapper/z9x_gapps_b"))
        assertThat(boot()).isEqualTo("ok")
    }

    @Test fun withoutThePartitionNothingHappens() {
        partition.toFile().deleteRecursively()
        assertThat(boot()).isEqualTo("none")
        assertThat(unit.calls("mount") + unit.calls("blockdev")).isEmpty()
        assertThat(unit.has(OWN)).isFalse()
        properties("")
        assertThat(boot()).isEqualTo("none")
    }

    @Test fun anImageWithGoogleHasNoUseForIt() {
        unit.properties.remove("ro.lumen.gms")
        assertThat(boot()).isEqualTo("skip")
        assertThat(unit.calls("mount")).isEmpty()
        assertThat(unit.has(OWN)).isFalse()
    }

    /** The installer of Lumen OS Live checks its image with its own reader, so a fault in both would stay unseen: here erofs-utils and this script read it. */
    @Test fun theImageThatTheInstallerMakesOfTheDownload() {
        Projector.needs("fsck.erofs", "dump.erofs")
        val image = unit.beside.resolve("image")
        Written.google(list, unit.beside.resolve(zipName).also { it.writeBytes(download) }.toFile(), image.toFile())
        fun tool(vararg words: String): String = ProcessBuilder(*words, "$image").redirectErrorStream(true).start().let { it.inputStream.readAllBytes().decodeToString().also { said -> assertWithMessage(said).that(it.waitFor()).isEqualTo(0) } }
        tool("fsck.erofs")
        assertWithMessage("a kernel of a projector knows no newer feature").that(tool("dump.erofs", "-s")).containsMatch("Filesystem (in)?compatible features: *\n|^(?!.*features)")
        val before = Files.walk(partition).use { all -> all.filter { !it.isDirectory() && it != manifest }.toList().associate { "${partition.relativize(it)}" to it.readText() } }
        partition.toFile().deleteRecursively()
        tool("fsck.erofs", "--extract=$partition")
        val all = Files.walk(partition).use { it.toList() }
        assertThat(all.filter { !it.isDirectory() && it != manifest }.associate { "${partition.relativize(it)}" to it.readText() }).isEqualTo(before)
        for (place in all) tool("dump.erofs", "--path=/${partition.relativize(place)}").let { said ->
            assertWithMessage("the owner").that(said).containsMatch("Uid: 0 +Gid: 0")
            assertWithMessage("the mode").that(said).containsMatch(if (place.isDirectory()) "Access: 0?755" else "Access: 0?644")
            assertWithMessage("the label").that(said).containsMatch("Xattr size: [1-9]")
        }
        type = "erofs"
        assertThat(boot()).isEqualTo("ok")
        assertThat(this["sys.lumen.gapps_addon.fs"]).isEqualTo("erofs")
    }

    // ---- a system that does not start with it

    @Test fun afterThreeStartsThatDidNotCompleteItStaysOff() {
        starts(2)
        assertThat(boot()).isEqualTo("ok")
        starts(5, half = "_a")
        assertThat(again()).isEqualTo("ok")
        starts(3)
        assertThat(again()).isEqualTo("off")
        assertThat(unit.calls("mount")).isEmpty()
        assertThat(off).isEqualTo("3 _b $BUILD")
        assertThat(log.last()).contains(" _b $BUILD start 3 update 0: off: start 3 of _b in a row")
        starts(1)
        assertThat(again()).isEqualTo("off")
        assertThat(log.last()).contains(": off: turned off after failed starts of _b $BUILD")
    }

    @ParameterizedTest @ValueSource(strings = ["3 _a $BUILD", "3 _b lumen-1.0.0-20261001p", "3 _b"]) fun theMarkOfAnotherHalfOrBuildDoesNotHold(mark: String) {
        unit.write("$OWN/off", mark + "\n")
        assertThat(boot()).isEqualTo("ok")
        assertThat(logcat).contains("another slot or build")
        assertThat(off).isEqualTo(mark)
    }

    @Test fun theOldSystemAfterARollbackHasItsGoogleServices() {
        starts(3)
        assertThat(boot()).isEqualTo("off")
        partition = partition.moveTo(unit.file("/dev/block/mapper/lumen_gapps_addon_a"))
        starts(1, half = "_a")
        assertThat(again("_a", "ro.lumen.build_id" to "lumen-1.0.1-20261009enp")).isEqualTo("ok")
        assertThat(this["ro.com.google.gmsversion"]).isEqualTo("14_test")
    }

    @ParameterizedTest @ValueSource(ints = [3, 4]) fun anUpdateThatTheGateCanTakeBackKeepsThem(start: Int) {
        starts(start, from = "_a")
        assertThat(boot()).isEqualTo("ok")
        assertThat(off).isEmpty()
        assertThat(logcat).contains("start $start of _b in a row without a completed boot, on an update slot: Google services stay on")
        assertThat(log.last()).contains(" _b $BUILD start $start update 1: ok: ")
        // it completed, and the merge is done
        unit.file("/metadata/ota/snapshot-boot").deleteExisting()
        starts(1)
        assertThat(again()).isEqualTo("ok")
    }

    @Test fun anUpdateThatTheGateCannotTakeBackIsLikeAnyOther() {
        starts(3, from = "_a")
        unit.write("/metadata/lumen_ota/no_rollback", "_b marked successful\n")
        assertThat(boot()).isEqualTo("off")
        assertThat(off).isEqualTo("3 _b $BUILD")
        for ((from, gate) in listOf("_a" to "0", "_b" to "1")) {   // no gate, and an update of the other half that has not been started
            unit.file("/metadata/lumen_ota").toFile().deleteRecursively()
            unit.file("$OWN/off").deleteExisting()
            starts(3, from = from)
            assertThat(again("_b", "ro.lumen.ota.gate" to gate)).isEqualTo("off")
            assertThat(off).isNotEmpty()
        }
    }

    // ---- its log, which tells later why a start had no Google services

    @Test fun eachStartLeavesOneLine() {
        starts(1)
        boot()
        assertThat(log.single()).matches("\\d{4}-\\d{6} up 9s _b $BUILD start 1 update 0: ok: ${files.size} files \\(ext4\\) \\(\\d+ ms\\)")
        again()
        assertThat(log).hasSize(2)
        unit.write("$OWN/log.txt", "x".repeat(17000))
        again()
        assertThat(unit.read("$OWN/log.old")).hasLength(17000)
        assertThat(log).hasSize(1)
    }

    @Test fun aLogThatCannotBeWrittenIsNoObstacle() {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        unit.write("$OWN/log.txt", "").setPosixFilePermissions(PosixFilePermissions.fromString("r--r--r--"))
        unit.file(OWN).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
        assertThat(boot()).isEqualTo("ok")
        unit.file(OWN).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    // ---- a bad one

    @Test fun withoutTheListOrTheSettingsOfTheImageNothingIsMounted() {
        for ((file, why) in listOf("gapps/sysconfig/lumen-gapps-addon.xml" to "config", "gapps_allow.txt" to "allow")) {
            unit.file("$ETC/$file").deleteExisting()
            assertBad(why)
            assertThat(unit.calls("mount")).isEmpty()
        }
    }

    @Test fun aPartitionThatNoKernelTakes() {
        refused = { it.type != "overlay" }
        assertBad("mount")
        assertThat(log.single()).matches(".*: bad:mount: .* \\(repair:refused magic\\) \\(\\d+ ms\\)")
        type = "erofs"
        assertBad("mount")
    }

    /** Each of these is another partition than the installation has made. */
    private val wrong = mapOf<String, () -> Unit>(
        "manifest: no MANIFEST" to { manifest.deleteExisting() },
        "manifest: MANIFEST larger than 16 KiB" to { manifest.appendText("#".repeat(20000)) },
        "manifest: file lines differ" to { manifest.writeText(manifest.readText().trimEnd().substringBeforeLast('\n') + "\n") },
        "manifest: not exactly one zip= line" to { manifest.appendText("zip=$zip $zipName\n") },
        "zip" to { manifest.writeText(manifest.readText().replace(zip, zip.reversed())) },
        "size: product/priv-app/Tubesky/Tubesky.apk" to { file("product/priv-app/Tubesky/Tubesky.apk").appendText("more") },
        "missing: system/app/GoogleExtShared/GoogleExtShared.apk" to { file("system/app/GoogleExtShared/GoogleExtShared.apk").deleteExisting() },
        "missing: product/app/talkback/talkback.apk" to { file("product/app/talkback/talkback.apk").let { Files.createSymbolicLink(it, it.moveTo(unit.beside.resolve("outside"))) } },
        "entry: ${files.size + 2} files, expected ${files.size + 1}" to { file("product/etc/sysconfig/extra.xml").writeText("x") },
        "entry: ${files.size + 2} files" to { partition.resolve("lost+found").resolve("extra").writeText("x") },
        "entry: product/sh" to { Files.createSymbolicLink(partition.resolve("product/sh"), Path.of("/system/bin/sh")) },
        "entry: directories differ from the listed files: product/framework" to { partition.resolve("product/framework").createDirectories() })

    private fun file(path: String) = partition.resolve(path)

    @ParameterizedTest @ValueSource(ints = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]) fun aPartitionThatIsNotExactlyTheZip(which: Int) {
        assertThat(wrong).hasSize(12)
        val (said, change) = wrong.entries.elementAt(which)
        change()
        assertBad(said.substringBefore(':'), said)
        assertThat(undone).containsExactly(MOUNTED)
    }

    /** Half a listing has files that are missing, and nobody knows whether they are. */
    @Test fun aPartitionThatCannotBeListed() {
        unit.program("find") { words -> if ("-printf" in words) Answer(1, out = "-rw-r--r-- 3 MANIFEST\n") else done }
        assertBad("entry", "entry: it cannot be listed")
    }

    @Test fun oneFolderThatCannotBeLaidOverTakesTheOthersAwayAgain() {
        refused = { it.at.endsWith("/system/app") }
        assertBad("overlay")
        assertThat(undone).containsExactly(TARGETS[3], TARGETS[2], TARGETS[1], TARGETS[0], MOUNTED).inOrder()
        unit.file(TARGETS.last()).deleteExisting()
        refused = { false }
        assertBad("overlay")
    }

    // ---- init waits for it, and the vendor restarts a projector whose start takes too long

    /** From now each call of [program], or only that with the word [word], takes [hundredths] of a second. */
    private fun slow(program: String, hundredths: Int, word: String? = null) {
        if (program == "find") unit.program("find") { words ->
            val out = Files.createTempFile(unit.beside, "found", "")
            Answer(ProcessBuilder(listOf("${Projector.real("find")}") + words).redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor(), file = out)
        }
        unit.before = { _, call -> if (call.program == program && (word == null || word in call.args)) uptime += hundredths }
    }

    /** The time stands where a problem report shows it. */
    private val took get() = this["sys.lumen.gapps_addon.ms"]

    @Test fun aSlowStartStillHasThem() {
        slow("mount", 199, "erofs")
        assertThat(boot() to took).isEqualTo("ok" to "3980")
        assertThat(logcat).contains("(gmsversion 14_test, ext4) (3980 ms)")
        assertThat(log.single()).endsWith(" files (ext4) (3980 ms)")
        unit.file("/proc/uptime").deleteExisting()
        unit.before = { _, _ -> }
        assertWithMessage("no clock, no limit").that(again() to took).isEqualTo("ok" to "?")
    }

    @Test fun afterFourSecondsNothingMoreBegins() {
        slow("mount", 200, "erofs")
        assertBad("slow", "slow: 4000 ms, at mount")
        assertThat(took).isEqualTo("4000")
        assertThat(log.single()).endsWith(": bad:slow: 4000 ms, at mount (4000 ms)")
        assertThat(overlays).isEmpty()
        slow("mount", 400, "ext4")
        assertBad("slow", "slow: 4000 ms, at check")
        undone.clear()
        slow("find", 400)
        assertBad("slow", "slow: 4000 ms, at overlays")
        assertThat(undone).containsExactly(MOUNTED)
        assertWithMessage("a slow start is not kept").that(again().also { unit.before = { _, _ -> } }).isEqualTo("bad:slow")
        assertThat(again()).isEqualTo("ok")
    }

    /** To take them away again takes as long as to go on. */
    @Test fun theFoldersAreLaidOverInOneGo() {
        slow("mount", 100, "overlay")
        assertThat(boot() to took).isEqualTo("ok" to "6000")
        assertThat(undone).isEmpty()
    }

    /** PackageManager forgets the apps of Google in such a start, so the rights step (GappsRightsTest) has to ask again. */
    @Test fun aStartWithoutThemIsNotedForTheirPermissions() {
        val rights = "/data/lumen/gapps_rights"
        unit.write(rights, "$BUILD mounted:6\n")
        boot()
        assertThat(unit.has(rights)).isTrue()
        starts(3)
        assertThat(again()).isEqualTo("off")
        assertThat(unit.has(rights)).isFalse()
        assertThat(took).isEqualTo("0")
    }

    // ---- `check` of the installer, on a system that runs

    @ParameterizedTest @ValueSource(strings = ["ext4", "erofs"]) fun theInstallerAsksForTheSameChecks(type: String) {
        this.type = type
        unit.write("$OWN/off", "3 _b $BUILD\n")
        slow("find", 1000)   // nobody waits
        val good = start("check")
        assertThat(good.exit to good.said).isEqualTo(0 to "ok: ${files.size} files of $zipName ($type)\n")
        file("product/overlay/ATVOverlay.apk").appendText("more")
        val bad = start("check")
        assertThat(bad.exit to bad.said).isEqualTo(1 to "bad:size: product/overlay/ATVOverlay.apk\n")
        assertThat(set).isEmpty()
        assertThat(unit.calls("blockdev")).isEmpty()
        assertThat(mounts).isEmpty()
        assertThat(undone.toSet()).containsExactly("${MOUNTED}_check")
    }

    // ---- the one repair: for some weeks the installer wrote a name that ran over into the next field of the erofs, and no kernel takes that

    private fun head(name: String) = Tree.text("release/ota/image/test/gapps_heads/$name.hex").lines().filter { !it.startsWith("#") }.joinToString("") { it.trim() }.let { HexFormat.of().parseHex(it) }

    /** A partition of the installer with this [head], which has 16 blocks of 8 sectors. The writes of dd are written down. */
    private fun erofs(head: ByteArray) {
        type = "erofs"
        partition.resolve("lost+found").deleteExisting()
        this.head.writeBytes(head)
        sectors = 128
        unit.standIn("dd").script("case \" \$*\" in *' of='*) echo \"\$*\" >> '${unit.beside}/writes' ;; esac; exec ${Projector.real("dd")} \"\$@\"")
    }

    private val writes get() = unit.beside.resolve("writes").let { if (it.exists()) it.readText().lines().filter { line -> line.isNotEmpty() } else emptyList() }
    private val repair get() = unit.read("$OWN/repair").trimEnd()
    private val asked get() = unit.calls("blockdev").map { it.substringBefore(' ') }

    @Test fun theNameIsRepairedOnce() {
        erofs(head("broken"))
        val marks = mutableListOf<Pair<String, String>>()
        onBlockdev = { marks += it to repair }
        assertThat(boot()).isEqualTo("ok")
        assertWithMessage("what the installer writes now").that(head.readBytes()).isEqualTo(head("fixed"))
        assertThat(writes).containsExactly("of=$head bs=1 seek=1088 count=20 conv=notrunc,fsync")
        assertWithMessage("the mark stands before the write, and the device is read-only again before it is read back").that(marks)
            .containsExactly("--setro" to "", "--setrw" to "", "--setro" to "try _b $BUILD", "--flushbufs" to "try _b $BUILD").inOrder()
        assertThat(repair).isEqualTo("done _b $BUILD")
        assertThat(logcat).contains("(gmsversion 14_test, erofs, repair:done)")
        assertThat(log.single()).contains(": ok: ${files.size} files (erofs, repair:done) (")

        assertThat(again()).isEqualTo("ok")
        assertThat(asked).containsExactly("--setro")
        assertThat(unit.calls("mount").filter { "erofs" in it }).hasSize(1)
        assertThat(writes).hasSize(1)
        assertThat(repair).isEqualTo("done _b $BUILD")
    }

    @Test fun aGoodNameIsNotLookedAt() {
        erofs(head("fixed"))
        assertThat(boot()).isEqualTo("ok")
        assertThat(asked).containsExactly("--setro")
        assertThat(logcat).doesNotContain("repair:")
        assertThat(repair).isEmpty()
    }

    /** No write, and the device is not even made writable but for the reason `read-only`. */
    private fun assertNotRepaired(why: String) {
        val (before, mark) = head.readBytes() to repair
        assertBad("mount")
        assertThat(logcat).contains("repair:refused $why")
        assertThat(log.last()).contains(": bad:mount: $partition (repair:refused $why) (")
        assertThat(head.readBytes()).isEqualTo(before)
        assertThat(writes).isEmpty()
        assertThat(repair).isEqualTo(mark)
    }

    /** One byte is another one than those that this installer wrote. */
    @ParameterizedTest @CsvSource("1103, 58, mark", "1104, 6f, mark", "1024, 00000000, magic", "1028, deadbeef01000000, checksum", "1036, 09, layout", "1042, 01, inodes", "1048, 00, time", "1072, 01, uuid",
        "1110, 01, tail", "0, eb, boot-area", "1207, 76, root")
    fun anotherErofsIsNotRepaired(at: Int, bytes: String, why: String) {
        erofs(head("broken").also { HexFormat.of().parseHex(bytes).copyInto(it, at) })
        assertNotRepaired(why)
        assertThat(asked).doesNotContain("--setrw")
    }

    @Test fun aPartitionThatIsSmallerThanItsErofsIsNotRepaired() {
        erofs(head("broken"))
        for (size in listOf(120, null)) { sectors = size; assertNotRepaired("size") }
    }

    @Test fun aRepairThatWasTriedIsNotTriedAgain() {
        erofs(head("broken"))
        unit.write("$OWN/repair", "fail _b $BUILD write\n")
        assertNotRepaired("tried-before:fail")
        assertThat(asked).doesNotContain("--setrw")
    }

    @Test fun aDeviceThatStaysReadOnlyIsNotRepaired() {
        erofs(head("broken"))
        unit.program("blockdev") { (what, _) -> if (what == "--getsz") Answer(out = "128\n") else if (what == "--setrw") refuse() else done }
        assertNotRepaired("read-only")
        assertThat(repair).isEmpty()
    }

    @Test fun withoutItsMarkNothingIsRepaired() {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        erofs(head("broken"))
        unit.folder(OWN).setPosixFilePermissions(PosixFilePermissions.fromString("r-xr-xr-x"))
        assertBad("mount")
        assertThat(logcat).contains("repair:refused marker")
        assertThat(writes).isEmpty()
        assertThat(asked.last()).isEqualTo("--setro")
        unit.file(OWN).setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    @Test fun aWriteThatFails() {
        assumeFalse(System.getProperty("user.name") == "root", "root writes everywhere")
        erofs(head("broken"))
        head.setPosixFilePermissions(PosixFilePermissions.fromString("r--r--r--"))
        assertBad("mount")
        assertThat(logcat).contains("repair:failed write")
        assertThat(repair).isEqualTo("fail _b $BUILD write")
        assertThat(asked.last { it != "--flushbufs" }).isEqualTo("--setro")
        unit.beside.resolve("writes").deleteExisting()
        assertNotRepaired("tried-before:fail")
    }

    @Test fun aDeviceThatKeepsOtherBytes() {
        erofs(head("broken"))
        onBlockdev = { if (it == "--flushbufs") head.writeBytes(head.readBytes().also { all -> all[1090]++ }) }
        assertBad("mount")
        assertThat(logcat).contains("repair:failed mark")
        assertThat(repair).isEqualTo("fail _b $BUILD mark")
        assertThat(writes).hasSize(1)
    }

    @Test fun noTimeIsLeftForTheRepair() {
        erofs(head("broken"))
        slow("mount", 140)
        assertBad("slow", "slow: 4200 ms, at repair")
        assertThat(writes).isEmpty()
    }

    @Test fun theInstallerRepairsNothing() {
        erofs(head("broken"))
        val ended = start("check")
        assertThat(ended.exit to ended.said).isEqualTo(1 to "bad:mount: $partition\n")
        assertThat(asked).isEmpty()
        assertThat(writes).isEmpty()
        assertThat(unit.has(OWN)).isFalse()
    }

    // ---- in a file on the data partition, on a projector with one half: the installed system adds and removes them itself

    private fun half(half: String, state: String = "", build: String = BUILD) = arrayOf("ro.lumen.gapps.place" to "data", "sys.lumen.half" to half, "sys.lumen.half.state" to state, "ro.lumen.build_id" to build)
    private val count get() = unit.read("$STATE/count").trimEnd()
    private val devices get() = unit.calls("losetup").map { it.replace("${unit.root}", "") }

    /** What the installer app makes (GoogleFile), and a start of such a projector. What is in the file lies in a folder beside it, for no kernel mounts it here. */
    private fun inAFile() {
        partition = unit.beside.resolve("in the file").also { partition.moveTo(it) }
        unit.write(FILE, "an ext4\n")
        unit.program("losetup") { words -> if (words[0] == "-d") done else Answer(out = "$LOOP\n") }
        properties("", *half("_b"))
    }

    @Test fun aFileOnTheDataIsReadTheSameWay() {
        inAFile()
        assertThat(boot()).isEqualTo("ok")
        assertThat(listOf("zip", "fs").map { this["sys.lumen.gapps_addon.$it"] }).containsExactly(zip, "ext4").inOrder()
        assertThat(this["ro.com.google.gmsversion"]).isEqualTo("14_test")
        val own = mounts[0]
        assertThat(listOf(own.at.short(), own.type, own.from, own.options)).containsExactly(MOUNTED, "ext4", LOOP, "ro,nosuid,nodev,context=u:object_r:system_file:s0").inOrder()
        // read-only, and gone with its last user: the kernel refuses a folder of the data itself
        assertThat(devices).containsExactly("-f -s -r $FILE", "-d $LOOP").inOrder()
        assertThat(overlays.map { it.at.short() }).containsExactlyElementsIn(TARGETS).inOrder()
        assertThat(overlays.map { it.options }.filter { "/data/" in it.replace("${unit.root}", "") }).isEmpty()
        assertWithMessage("erofs is not asked for").that(unit.calls("mount").filter { "erofs" in it }).isEmpty()
        assertThat(unit.calls("blockdev")).isEmpty()
        assertThat(unit.lines("$STATE/log.txt").single()).contains(" _b $BUILD start 1 update 0: ok: ${files.size} files (ext4)")
        assertThat(unit.has("/metadata/lumen_gapps_addon")).isFalse()
        assertThat(start("check").said).isEqualTo("ok: ${files.size} files of $zipName (ext4)\n")
        assertThat(undone).containsExactly("${MOUNTED}_check")
    }

    @ParameterizedTest @ValueSource(ints = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]) fun aFileThatIsNotExactlyTheZip(which: Int) {
        val (said, change) = wrong.entries.elementAt(which)
        inAFile()
        change()
        assertBad(said.substringBefore(':'), said)
        assertWithMessage("what comes of a start without them is not their fault").that(unit.has("$STATE/count")).isFalse()
    }

    /** The kernel makes the node of a new device a moment later. Without one, or with a file that is no ext4, the start goes on without them and holds nothing. */
    @Test fun aDeviceForTheFile() {
        inAFile()
        var tries = 0
        unit.program("losetup") { words -> if (words[0] == "-d") done else if (++tries < 3) refuse() else Answer(out = "$LOOP\n") }
        assertThat(boot()).isEqualTo("ok")
        assertThat(tries).isEqualTo(3)
        unit.program("losetup") { refuse() }
        assertThat(again("", *half("_b"))).isEqualTo("bad:loop")
        assertThat(mounts).isEmpty()
        inOneMoreStart()
        refused = { it.type != "overlay" }
        assertBad("mount", "mount: $LOOP of")
        assertThat(devices.last()).isEqualTo("-d $LOOP")
        assertWithMessage("no repair").that(logcat).doesNotContain("repair")
    }

    private fun inOneMoreStart() {
        unit.program("losetup") { words -> if (words[0] == "-d") done else Answer(out = "$LOOP\n") }
        properties("", *half("_b"))
        unit.forget()
    }

    /** At a shutdown everything goes out of the way of the data partition, in use or not, and the last one of the seven mounts is the one of the file. */
    @Test fun aShutdownLetsGoOfTheFile() {
        inAFile()
        boot()
        unit.forget()
        val ended = start("leave")
        assertThat(ended.exit to ended.said).isEqualTo(0 to "")
        assertThat(unit.calls("umount").map { it.replace("${unit.root}", "") }).containsExactlyElementsIn((TARGETS.reversed() + MOUNTED).map { "-l $it" }).inOrder()
        assertThat(mounts).isEmpty()
        assertWithMessage("the start of now is not over because of it").that(count).isEqualTo("1 _b")
        // on every other model nobody asks, and nothing would come of it
        properties("_b")
        unit.forget()
        assertThat(start("leave").exit).isEqualTo(0)
        assertThat(unit.calls("umount")).isEmpty()
    }

    /** init asks for it at a shutdown, and only where they are mounted. */
    @Test fun initAsksForItAtAShutdown() {
        val asked = Tree.text("$IMAGE/lumen_gapps_data.rc").substringAfter("on shutdown && property:sys.lumen.gapps_addon=ok\n").lines().first().trim()
        assertThat(asked).isEqualTo("exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_gapps_addon.sh leave")
    }

    @Test fun nobodyHasAFileByItself() {
        partition.toFile().deleteRecursively()
        properties("", *half("_b"))
        assertThat(boot()).isEqualTo("none")
        assertThat(unit.has("/data")).isFalse()
        // an image without the word never looks there
        unit.write(FILE, "an ext4\n")
        properties("")
        assertThat(boot()).isEqualTo("none")
        assertThat(mounts).isEmpty()
    }

    @Test fun aFileThatTheUserHasSwitchedOff() {
        inAFile()
        unit.write("$STATE/unwanted", "by the user\n")
        assertThat(boot()).isEqualTo("none")
        assertThat(mounts).isEmpty()
        assertThat(unit.has("$STATE/count")).isFalse()
        assertThat(unit.has(FILE)).isTrue()
    }

    /** Nobody else counts there. A start that is complete ends the count (GappsRightsTest). */
    @Test fun theThirdStartWithAFileInARowIsOneWithoutIt() {
        inAFile()
        for (n in 1..2) {
            assertThat(again("", *half("_b"))).isEqualTo("ok")
            assertThat(count).isEqualTo("$n _b")
        }
        assertThat(again("", *half("_b"))).isEqualTo("off")
        assertThat(unit.read("$STATE/off").trimEnd()).isEqualTo("3 _b $BUILD")
        assertThat(unit.has("$STATE/count")).isFalse()
        assertThat(again("", *half("_b"))).isEqualTo("off")
        assertWithMessage("a new version tries again").that(again("", *half("_a", build = "the next one"))).isEqualTo("ok")
        assertThat(count).isEqualTo("1 _a")
        assertWithMessage("the version before has a count of its own").that(again("", *half("_b", build = "another one"))).isEqualTo("ok")
        assertThat(count).isEqualTo("1 _b")
    }

    @Test fun anUpdateOnTrialKeepsItsFileUntilTheGateHasJudged() {
        inAFile()
        for (n in 1..4) assertThat(again("", *half("_b", "try"))).isEqualTo("ok")
        assertThat(unit.has("$STATE/off")).isFalse()
        unit.write("/data/misc/lumen_ota/no_rollback", "_b there is no way back\n")
        assertThat(again("", *half("_b", "try"))).isEqualTo("off")
    }

    @Test fun aSlowFileIsTriedAgain() {
        inAFile()
        slow("find", 400)
        assertThat(boot()).isEqualTo("bad:slow")
        assertThat(mounts).isEmpty()
        assertThat(unit.has("$STATE/count")).isFalse()
        unit.before = { _, _ -> }
        assertThat(again("", *half("_b"))).isEqualTo("ok")
        // the time is over between the device and the mount: a device that stays would hold the data partition until the projector is off
        unit.before = { _, call -> if (call.program == "losetup") uptime += 400 }
        assertThat(again("", *half("_b"))).isEqualTo("bad:slow")
        assertThat(devices).containsExactly("-f -s -r $FILE", "-d $LOOP").inOrder()
        assertThat(mounts).isEmpty()
    }

    @Test fun aCountThatCannotBeWritten() {
        inAFile()
        unit.write(STATE, "a file in the way\n")
        assertThat(boot()).isEqualTo("bad:count")
        assertThat(mounts).isEmpty()
    }

    private companion object {
        const val IMAGE = "release/ota/image"
        const val STATE = "/data/lumen/gapps_state"
        const val FILE = "/data/lumen/gapps.img"
        const val LOOP = "/dev/block/loop7"
        const val ETC = "/system/etc/lumen"
        const val NAME = "lumen_gapps_addon_b"
        const val MOUNTED = "/mnt/lumen_gapps_addon"
        const val OWN = "/metadata/lumen_gapps_addon"
        const val BUILD = "lumen-1.0.1-20261009fnp"
        /** In the order of their overlays: the settings of the image first. */
        val TARGETS = listOf("/system/etc/sysconfig", "/system/product", "/system/system_ext/priv-app", "/system/system_ext/etc/permissions", "/system/app", "/system/etc/permissions")
    }
}
