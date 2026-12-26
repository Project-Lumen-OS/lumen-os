// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.lumen.shell.Init
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/** What init does on a projector whose stock needs something at the right moment, against the facts of that stock that lie beside these tests. */
class StockFactsTest {
    private fun table(path: String) = Tree.text(path).lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    private fun placed(model: String, name: String) = table("image-plan/layer/plans/$model.tsv").filter { it[0] == "file" && it[2] == "etc/init/$name" }.map { it.slice(listOf(3, 5)) }

    // ---- the Play 6: a watchdog cuts the power if the drivers up to mik.ko come too late

    private val chain = "kheaders kdrv_platform kdrv_xc kdrv_alg kdrv_dolby_vision libdmdbraslia utpa2k iniparser hdcp1x hdcp2x xcker mwgifker misck mik".split(' ')
    private val pins = table("vendors/xgimi/image/test/early_mik_stock.tsv")

    /** Nothing but these commands, in the order of the vendor, on this model alone and at that moment. */
    @Test fun thePlay6LoadsTheDriversOfItsVendorEarlyAndInItsOrder() {
        val rc = Rc(Tree.text("devices/g0058/image/lumen_early_mik.rc"))
        assertThat(rc.services).isEmpty()
        val action = rc.actions.single()
        assertThat(action.trigger).isEqualTo("late-fs")
        assertThat(action.properties).containsExactly("ro.boot.xgimi.modelname", "G0058")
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

    // ---- the HB: its Wi-Fi and Bluetooth dongle becomes another USB device after the vendor has looked at it

    /** The times are those of the reports of users. The vendor writes `persist` for the devices that its wifi.cfg marks, and the dongle loads its firmware and comes back as a new device. */
    @Test fun theDongleOfTheHbKeepsItsPowerInTheDeepSleep() {
        val facts = table("vendors/xgimi/image/test/fast_connect_stock.tsv").associate { it[0] to it[1] }
        val service = facts.getValue("service")
        assertThat(service).isEqualTo("fast_connect")
        val marked = facts.getValue("g0148_aic").also { assertThat(it).endsWith(" wlan_fast_connect=1") }.split(' ').dropLast(1)
        assertThat(marked).containsExactly("368b:8d91", "368b:8d90")

        val persists = mutableMapOf("368b:8d90" to false, "05e3:0610" to true)
        fun fastConnect() = persists.keys.filter { it in marked }.forEach { persists[it] = true }
        val rc = Rc(Tree.text("vendors/xgimi/image/vendor_fast_connect.rc"))
        assertThat(rc.services).isEmpty()
        assertThat(rc.actions.flatMap { it.commands }).containsExactly("start $service")
        val init = Init(listOf(rc), mutableMapOf())

        fastConnect()                                                  // 22.6 s
        persists.remove("368b:8d90"); persists["368b:8d91"] = false    // 25.05 s
        init.set("sys.boot_completed", "0")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        for (started in init.starts) if (started == service) fastConnect()
        assertThat(persists).containsExactly("368b:8d91", true, "05e3:0610", true)
        assertThat(placed("g0130", "vendor_fast_connect.rc")).containsExactly(listOf("vendors/xgimi/image/vendor_fast_connect.rc", "0644"))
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
