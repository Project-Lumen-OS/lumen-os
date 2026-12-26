// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Which questions a change puts to the modules of the Store. */
class StoreNeedsTest {
    private val needs = StoreNeeds(setOf("lumen-hdr-mt9681"))
    private fun asked(vararg changed: String) = needs.tasks(changed.toList()).joinToString(" ")

    @Test
    fun `a shared part is built and looked up`() {
        assertEquals("assemble check checkLumenOs", asked("apps/core/lumen-module-api/src/org/lumen/moduleapi/ModuleService.java"))
        assertEquals("assemble check checkLumenOs", asked("apps/core/lumen-module-api/levels.tsv"))
        assertEquals("assemble check", asked("vendors/xgimi/modules/lumen-hdr-mt9681/src/org/lumen/hdr/Curve.java"))
        assertEquals("assemble check checkLumenOs", asked("vendors/xgimi/modules/lumen-gmpf/assets/table.tsv"))
    }

    @Test
    fun `a menu, a model and the Store only move rows`() {
        for (path in listOf("devices/g0111/model.toml", "devices/g0082/hal/menu.json", "vendors/xgimi/lines/z9x/menu.json", "apps/store/src/org/lumen/store/Catalog.java", "tools/models/src/main/kotlin/org/lumen/models/Toml.kt",
            "image-plan/src/main/kotlin/org/lumen/imageplan/appsource/AppReport.kt", "build-logic/src/main/kotlin/org/lumen/gradle/AppReports.kt")) assertEquals("checkLumenOs", asked(path))
    }

    @Test
    fun `the rest asks nothing`() {
        assertEquals("", asked())
        assertEquals("", asked("docs/BUILD.md", "apps/core/lumen-json/README.md", "apps/core/lumen-json/test/java/org/lumen/json/JsonTest.java", "apps/files/src/org/lumen/files/Main.java", ".github/workflows/check.yml",
            "vendors/xgimi/modules/lumen-gmpf/src/org/lumen/projector/Gmpf.java", "release/src/main/kotlin/org/lumen/release/Main.kt", "image-plan/ci/wave.tsv"))
    }

    @Test
    fun `the recipes say which shared modules they take`(@TempDir tree: File) {
        File(tree, "apps/modules/one").mkdirs()
        File(tree, "apps/modules/one/app.layers").writeText("# module lumen-old\napp One\nmodule    lumen-far\n")
        File(tree, "template/module").mkdirs()
        File(tree, "template/module/app.layers").writeText("take lumen-near res/values<any>/*.xml\n")
        val found = StoreNeeds.of(tree)
        for ((name, taken) in mapOf("lumen-far" to true, "lumen-near" to true, "lumen-old" to false)) assertEquals(taken, found.builds("vendors/jmgo/modules/$name/src/A.java"))
    }
}
