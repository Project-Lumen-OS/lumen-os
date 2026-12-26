// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Projector
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse

/**
 * A Play 6 whose owner has added the services of Google has them in the partition lumen_gapps. At every start lumen_gapps.sh lays them over /system: all of them or none, because half of
 * them would stop the start of Android.
 */
class Play6GoogleTest {
    @AutoClose private val unit = Projector()
    private val google = unit.beside.resolve("google").createDirectories()
    private val mounted = mutableListOf<String>()
    private var refused = ""

    init {
        for (folder in listOf("/dev/block/mapper", "/cache", "/mnt", "/system/product/app", "/system/system_ext/etc/permissions", "/system/priv-app")) unit.folder(folder)
        unit.write(PARTITION, "")
        for ((path, text) in mapOf("product/app/One/One.apk" to "apk", "system_ext/etc/permissions/one.xml" to "xml", "gmsversion" to "14_test")) google.resolve(path).also { it.parent.createDirectories() }.writeText(text)
        google.resolve("lost+found").createDirectories()
        unit.program("mount") { args ->
            val (kind, on) = args[1] to args.last()
            if (refused.isNotEmpty() && refused in args.joinToString(" ")) return@program refuse()
            if (kind == "ext4") Path.of(on).let { it.deleteExisting(); it.createSymbolicLinkPointingTo(google) }
            mounted += args.joinToString(" ").replace("${unit.root}", "")
            done
        }
        unit.program("umount") { (on) -> mounted.removeIf { it.endsWith(" " + on.replace("${unit.root}", "")) }; done }
    }

    /** The projector starts, and the script knows no other root than its own: its paths are put below the made-up one. What it says in the end. */
    private fun start(): String? {
        val text = Tree.text("devices/g0058/image/lumen_gapps.sh").lines().filter { !it.startsWith("#") }.joinToString("\n").replace(Regex("(?<=[=\":\\s])/(dev/block|mnt|cache|system)/")) { "${unit.root}${it.value}" }.replace("[ ! -b ", "[ ! -e ")
        assertThat(unit.run(unit.beside.resolve("lumen_gapps.sh").also { it.writeText(text) }).said).isEmpty()
        return unit.properties["sys.lumen.gapps"]?.replace("${unit.root}", "")
    }

    private fun nothingIsThere() {
        assertThat(mounted).isEmpty()
        assertThat(unit.properties["ro.com.google.gmsversion"]).isNull()
    }

    @Test fun theyLieReadOnlyOverTheSystem() {
        assertThat(start()).isEqualTo("mounted:2")
        assertThat(mounted).containsExactly("-t ext4 -o ro,nodev,nosuid,noatime $PARTITION $OVER", "-t overlay overlay -o ro,lowerdir=$OVER/product/app:/system/product/app /system/product/app",
            "-t overlay overlay -o ro,lowerdir=$OVER/system_ext/etc/permissions:/system/system_ext/etc/permissions /system/system_ext/etc/permissions").inOrder()
        assertThat(unit.properties["ro.com.google.gmsversion"]).isEqualTo("14_test")
    }

    @Test fun withoutThePartitionOrWithTheSwitchTheyStayAway() {
        unit.write("/cache/lumen_gapps_off", "")
        assertThat(start()).isEqualTo("off")
        nothingIsThere()
        unit.file(PARTITION).deleteExisting()
        assertThat(start()).isEqualTo("none")
        nothingIsThere()
    }

    @Test fun aPartitionThatCannotBeReadIsLeftOut() {
        refused = "ext4"
        assertThat(start()).isEqualTo("mount_failed")
        nothingIsThere()
    }

    @Test fun oneFaultAndNoneOfThemIsThere() {
        val stray = google.resolve("stray.bin").also { it.writeText("x") }
        assertThat(start()).isEqualTo("bad:stray.bin")
        nothingIsThere()
        stray.deleteExisting()
        refused = "/system_ext/etc/permissions:"
        assertThat(start()).isEqualTo("bad:overlay system_ext/etc/permissions")
        nothingIsThere()
        unit.file("/system/product/app").toFile().deleteRecursively()
        assertThat(start()).isEqualTo("bad:/system/product/app missing")
        nothingIsThere()
    }

    private companion object {
        const val PARTITION = "/dev/block/mapper/lumen_gapps"
        const val OVER = "/mnt/lumen_gapps"
    }
}
