// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/** What init does on a projector whose stock needs something at the right moment, against the facts of that stock that lie beside these tests. */
class StockFactsTest {
    private fun table(path: String) = Tree.text(path).lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    private fun placed(model: String, name: String) = table("image-plan/layer/plans/$model.tsv").filter { it[0] == "file" && it[2] == "etc/init/$name" }.map { it.slice(listOf(3, 5)) }

    // ---- the Play 6: a watchdog cuts the power if the drivers up to mik.ko come too late

    private val chain = "kheaders kdrv_platform kdrv_xc kdrv_alg kdrv_dolby_vision libdmdbraslia utpa2k iniparser hdcp1x hdcp2x xcker mwgifker misck mik".split(' ')
    private val pins = table("vendors/xgimi/image/test/early_mik_stock.tsv")

    /** Nothing but these commands, in the order of the vendor, on this chip alone and at that moment. */
    @Test fun thePlay6LoadsTheDriversOfItsVendorEarlyAndInItsOrder() {
        val rc = Rc(Tree.text("devices/g0058/image/lumen_early_mik.rc"))
        assertThat(rc.services).isEmpty()
        val action = rc.actions.single()
        assertThat(action.trigger).isEqualTo("late-fs")
        assertThat(action.properties).containsExactly("ro.boot.hardware", Regex("(?m)^hardware = '(.*)'").find(Tree.text("devices/g0058/model.toml"))!!.groupValues[1])
        assertThat(action.commands).containsExactlyElementsIn(listOf("write /proc/boottime \"lumen mik chain start\"") + chain.map { "insmod /vendor/lib/modules/$it.ko" } + "write /proc/boottime \"lumen mik chain end\"").inOrder()
        assertThat(placed("g0058", "lumen_early_mik.rc")).containsExactly(listOf("devices/g0058/image/lumen_early_mik.rc", "0644"))
    }

    /** A firmware is only supported after somebody has compared how it starts: its row in early_mik_stock.tsv. */
    @Test fun everyFirmwareOfThePlay6HasItsStartCompared() {
        val supported = Regex("(?m)^vendor_firmware = '(.*)'").find(Tree.text("devices/g0058/model.toml"))!!.groupValues[1].split(' ')
        assertThat(supported).isNotEmpty()
        for (row in pins) assertWithMessage("$row").that(row[2]).matches("[0-9a-f]{64}")
        for (firmware in supported) {
            val files = pins.filter { it[0] == firmware }.associate { it[1] to it[2] }
            assertWithMessage(firmware).that(files.keys).containsExactly("/vendor/etc/init/init.fusion.rc", "/vendor/etc/init/hw/init.mt5889.rc", "/vendor/etc/init/hw/init.xgimi.gmpf.rc", "/vendor/bin/gmpf_main",
                "/vendor/lib/libporting.so", "/vendor/lib/modules/mik.ko")
            assertWithMessage("the order of the drivers of $firmware was compared").that(files["/vendor/etc/init/init.fusion.rc"]).isEqualTo("002bb22bdc8fff87ddceda226a9b5e496424a011d845fa62f51c13ed408fdddd")
        }
    }

    /** For somebody who has the stock: P6_STOCK_VENDOR is the folder of its /vendor. */
    @Test fun theStockOfThePlay6IsTheOneThatWasCompared() {
        val stock = System.getenv("P6_STOCK_VENDOR")?.takeIf { it.isNotEmpty() }?.let(Path::of)
        assumeTrue(stock != null, "P6_STOCK_VENDOR names no stock")
        val sums = pins.groupBy { it[0] }.values.map { rows -> rows.associate { it[1] to it[2] } }
        val here = sums[0].keys.associateWith { HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stock!!.resolve(it.removePrefix("/vendor/")).readBytes())) }
        assertThat(sums).contains(here)
        val lines = stock!!.resolve("etc/init/init.fusion.rc").readLines().map { it.trim() }
        val first = lines.indexOf("insmod /vendor/lib/modules/kheaders.ko")
        assertThat(lines.drop(first).filter { it.startsWith("insmod ") }.map { it.substringAfterLast('/').removeSuffix(".ko") }.take(chain.size)).isEqualTo(chain)
        assertThat(lines.take(first).last { it.startsWith("on ") }).isEqualTo("on early-boot")
        for (driver in chain) assertWithMessage(driver).that(stock.resolve("lib/modules/$driver.ko").exists()).isTrue()
    }

    // ---- the HB: its Wi-Fi and Bluetooth module has to stay the same USB device over the deep sleep

    /** The USB port 3-1 of a projector with the files that the kernel shows for it, and init with [rc]: `write` and `copy`, which pass over a file that is not there. */
    private class Usb(private val root: Path, private val rc: Rc) {
        val log = mutableListOf<String>()
        private val device = root.resolve("sys/devices/platform/xhci/usb3/3-1")
        val persist: String get() = device.resolve("power/persist").readText()

        /** The module comes to the bus. It is a new device, and the kernel gives it no persist. */
        fun comes(driver: String) {
            root.resolve("sys").toFile().deleteRecursively()
            device.resolve("3-1:1.0").createDirectories()
            device.resolve("power").createDirectories().resolve("persist").writeText("0")
            root.resolve("sys/bus/usb/drivers/$driver").createDirectories().resolve("3-1:1.0").createSymbolicLinkPointingTo(device.resolve("3-1:1.0"))
        }

        fun set(property: String, value: String) = rc.actions.filter { it.properties[property] == value }.flatMap { it.commands }.forEach { line ->
            val (command, first, second) = line.split(' ', limit = 3)
            val text = when (command) {
                "write" -> second.removeSurrounding("\"")
                "copy" -> below(first).takeIf { it.exists() }?.readText() ?: return@forEach
                else -> error("this test does not know $line")
            }
            val target = if (command == "write") first else second
            if (target == "/dev/kmsg") log += text else if (below(target).exists()) below(target).writeText(text)
        }

        private fun below(path: String) = Path.of("$root$path")   // with its "..", which only the file system can follow through the link
    }

    private val aicSleep = Rc(Tree.text("vendors/xgimi/image/aic_sleep.rc"))

    @Test fun theModuleOfTheHbKeepsItsPlaceOnTheBusInEverySleep(@TempDir root: Path) {
        val usb = Usb(root, aicSleep)
        usb.comes("aic_btusb")
        usb.set("sys.boot_completed", "1")
        assertThat(usb.persist).isEqualTo("1")
        usb.set("debug.tracing.screen_state", "1")
        assertThat(usb.persist).isEqualTo("1")
        usb.set("debug.tracing.screen_state", "2")

        usb.comes("aic_btusb")   // it has fallen off the bus while somebody watched a film
        assertThat(usb.persist).isEqualTo("0")
        usb.log.clear()
        usb.set("debug.tracing.screen_state", "1")
        assertThat(usb.persist).isEqualTo("1")
        assertWithMessage("a report tells what was in force").that(usb.log.last()).isEqualTo("1")
    }

    /** The G0130 has the module of another maker on the same port. */
    @Test fun anotherModuleOnThatPortIsLeftAsItIs(@TempDir root: Path) {
        val usb = Usb(root, aicSleep)
        usb.comes("btmtk_usb")
        usb.set("sys.boot_completed", "1")
        usb.set("debug.tracing.screen_state", "1")
        assertThat(usb.persist).isEqualTo("0")
        assertThat(usb.log).doesNotContain("1")
    }

    /** The service of the vendor cannot open the file, so nobody waits for it here. */
    @Test fun rootWritesWhatTheServiceOfTheVendorCannot() {
        val facts = table("vendors/xgimi/image/test/fast_connect_stock.tsv").associate { it[0] to it[1] }
        assertThat(facts.getValue("service_user")).isNotEqualTo(facts.getValue("persist_owner").substringBefore(' '))
        assertThat(facts.getValue("persist_owner")).endsWith("0644")
        assertThat(aicSleep.services).isEmpty()
        assertThat(aicSleep.actions.flatMap { it.commands }.map { it.substringBefore(' ') }.toSet()).containsExactly("write", "copy")
        for (model in listOf("g0130", "g0147", "g0113")) {
            assertThat(placed(model, "lumen_aic_sleep.rc")).containsExactly(listOf("vendors/xgimi/image/aic_sleep.rc", "0644"))
            assertThat(placed(model, "vendor_fast_connect.rc")).isEmpty()
        }
    }

    // ---- the kernels that take a module of ours

    @Test fun everyKernelHasItsProfileAndTheOneThatNobodyDecidedAboutIsNotThere() {
        val rows = table("vendors/xgimi/image/kprofiles.tsv")
        val kernels = rows.filter { it[0] == "kernel" }
        assertThat(rows.filter { it[0] == "profile" }.map { it[1] }).containsAtLeastElementsIn(kernels.map { it[1] }.toSet())
        assertThat(kernels.size).isAtLeast(12)
        assertThat(kernels.filter { "g975860b61336" in it[2] }).isEmpty()   // KD11CN
        assertThat(kernels.filter { "gc245c06d4331" in it[2] }.map { it[1] to Regex(" (CST|HKT) ").find(it[2])?.groupValues?.get(1) }).containsExactly("k192" to "CST", "k192" to "HKT")   // two builds of one release
    }
}
