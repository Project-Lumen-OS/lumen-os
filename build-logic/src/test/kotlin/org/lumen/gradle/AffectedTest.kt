// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Which tests a pull request may leave out. One too many costs a minute, one too few lets a fault through. */
class AffectedTest {
    private val askers = listOf(
        Asker("ui", setOf("apps/core/ui/src", "apps/core/ui/test")),
        Asker("home", setOf("apps/home/src", "apps/core/ui/src", "apps/home/test", "docs/HOME.md")),
        Asker("menu", setOf("apps/core/menu/src"), asksModels = true),
        Asker("light", setOf("devices/g1/light.tsv")),
        Asker("script", setOf("platform/image"), needs = setOf("light")))

    private fun of(vararg paths: String) = Affected.of(paths.map { Change(it) }, askers)

    @Test
    fun `a source asks everybody who is compiled of it`() {
        assertEquals(setOf("ui", "home"), of("apps/core/ui/src/A.java").modules)
        assertEquals(setOf("home"), of("apps/home/src/A.java").modules)
        assertTrue(of("apps/home/src/A.java").apps)
        assertEquals(emptySet<String>(), of("apps/core/ui/srcs/A.java").modules)
    }

    @Test
    fun `a file of a model asks its readers, those of all models, and who takes their classes`() {
        assertEquals(setOf("menu", "light", "script"), of("devices/g1/light.tsv").modules)
        assertEquals(setOf("menu"), of("vendors/v/x.toml").modules)
    }

    @Test
    fun `a text asks only who names it`() {
        assertEquals(emptySet<String>(), of("docs/OTHER.md", "changes/one.toml", "README.md").modules)
        assertEquals(setOf("home"), of("docs/HOME.md").modules)
        assertEquals(false, of("docs/HOME.md").apps)
    }

    /** They are a row of their own, which every change asks. */
    @Test
    fun `a test of the images makes no package`() {
        of("image-plan/test/kotlin/A.kt").run { assertEquals(emptySet<String>() to false, modules to apps); assertEquals(null, whole) }
        assertTrue(of("image-plan/layer/models.tsv").apps)
    }

    @Test
    fun `what nobody knows asks everybody`() {
        for (path in listOf("something/new.txt", "build-logic/build.gradle.kts", "gradle/libs.versions.toml", ".github/workflows/check.yml", "settings.gradle.kts", "inputs.lock", "tools/models/src/A.kt"))
            of("docs/HOME.md", path).let { found -> assertEquals(askers.map { it.name }.toSet(), found.modules, path); assertTrue(found.apps && found.whole != null, path) }
        assertTrue(Affected.of(listOf(Change("devices/g1/light.tsv", gone = true)), askers).whole != null)
        assertEquals(setOf("home"), Affected.of(listOf(Change("apps/home/src/A.java", gone = true)), askers).modules)
    }

    @Test
    fun `the words of git`() {
        assertEquals(listOf(Change("a b.txt"), Change("c", gone = true)), Affected.changes("M\u0000a b.txt\u0000D\u0000c\u0000"))
        assertEquals(emptyList<Change>(), Affected.changes(""))
    }

    @Test
    fun `the page says what was left out`() {
        val page = of("apps/home/src/A.java").report(askers.map { it.name }.toSet())
        assertTrue("change: home." in page && "read: light, menu, script, ui." in page, page)
    }
}
