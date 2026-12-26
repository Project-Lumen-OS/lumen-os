// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.image

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.lumen.shell.Init
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/**
 * The size that the vendor's composer finds in `vendor.display-size` when it starts at `late-fs`: the one of the vendor on a model with vendor_display_size.rc, that of the
 * base on every other one. Init reads the files of /system/etc/init in the order of their names, and /product/etc/init with ui_size.rc behind them.
 */
class DisplaySizeTest {
    private fun size(model: String, ofVendor: String?): String? {
        val placed = Tree.text("image-plan/layer/plans/$model.tsv").lines().map { it.split('\t') }.filter { it[0] == "file" && it[2].matches(Regex("etc/init/[^/]+\\.rc")) }.sortedBy { it[2] }.map { it[3] }
        val properties = mutableMapOf<String, String>()
        ofVendor?.let { properties[SIZE] = it }
        val init = Init((placed + "platform/image/ui_size.rc").map { Rc(Tree.text(it)) }, properties)
        for (step in listOf("early-init", "init", "early-fs", "fs", "post-fs", "late-fs")) init.trigger(step)
        return properties[SIZE]
    }

    @Test fun theSizeOfTheVendorStays() {
        assertThat(size("kd11cn", "3840x2160")).isEqualTo("3840x2160")   // /vendor/build.prop:196 of the stock 1.1.52.6
        assertThat(size("kd11cn", "1920x1080")).isEqualTo("1920x1080")
    }

    @Test fun aVendorThatSaysNoneGetsThatOfTheBase() = assertThat(size("kd11cn", null)).isEqualTo("1920x1080")

    @Test fun aModelWithoutThatFileGetsThatOfTheBase() = assertThat(size("g0111", "3840x2160")).isEqualTo("1920x1080")

    private companion object {
        const val SIZE = "vendor.display-size"
    }
}
