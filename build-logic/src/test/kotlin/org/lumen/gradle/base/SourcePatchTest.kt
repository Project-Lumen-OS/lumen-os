// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put
import org.lumen.gradle.refusal

class SourcePatchTest {
    @TempDir
    lateinit var dir: File
    private val sources get() = File(dir, "src")
    private val out get() = File(dir, "out")
    private var patches = emptyList<Pair<String, File>>()

    private fun patch(path: String, vararg lines: String) = "--- a/$path\t2026-01-01\n+++ b/$path\t2026-01-01\n" + lines.joinToString("") { "$it\n" }
    private fun apply(text: String, before: String) = String(SourcePatch.parse(text.toByteArray()).files.single().apply(before.toByteArray()))
    private fun lay(vararg texts: String): List<String> {
        patches = texts.mapIndexed { i, text -> "set/$i" to dir.put("$i.patch", text) }
        return PatchedSources(sources, out).make(patches).also { assertEquals(it, PatchedSources.mounts(patches), "the plan names other places") }
    }
    private fun result(path: String) = File(out, "overrides/$path").readText()

    @Test
    fun `changes are applied at their lines`() {
        val text = "From a mail\n\ndiff --git a/f b/f\nindex 1..2 100644\n" + patch("f", "@@ -1,3 +1,4 @@ name", " a", "-b", "+B", "+B2", " c", "@@ -5 +5,0 @@", "-e", "@@ -6,0 +7,2 @@", "+g", "+h")
        assertEquals("a\nB\nB2\nc\nd\nf\ng\nh\n", apply(text, "a\nb\nc\nd\ne\nf\n"))
        assertEquals("x\r\ny", apply(patch("f", "@@ -1,2 +1,2 @@", " x\r", "-z", "+y", "\\ No newline at end of file"), "x\r\nz\n"))
        assertEquals("z\n", apply(patch("f", "@@ -1 +1 @@", "-y", "\\ No newline at end of file", "+z"), "y"))
        assertEquals("é\u0000b\n", apply(patch("f", "@@ -1 +1 @@", "-é\u0000a", "+é\u0000b"), "é\u0000a\n"))
    }

    @Test
    fun `nothing is searched for and nothing is guessed`() {
        val change = patch("f", "@@ -2 +2 @@", "-b", "+B")
        for ((before, cause) in listOf("b\n" to "line 2", "x\na\nb\n" to "line 2", "a\nB\n" to "line 2", "a\nb" to "line 2", "" to "outside")) {
            assertTrue(cause in refusal<PatchRefused> { apply(change, before) }, before)
        }
        assertTrue("another line than 3" in refusal<PatchRefused> { apply(patch("f", "@@ -1 +3 @@", "-a", "+b"), "a\n") })
        for ((text, cause) in listOf("nothing\n" to "no change", patch("f") to "no change", patch("f", "@@ -1,2 +1 @@", " a") to "ends within", patch("f", "@@ -1 +1 @@", "?a") to "no part of a change",
            patch("../f", "@@ -1 +1 @@", "-a", "+b") to "no path below", "@@ -1 +1 @@\n-a\n+b\n" to "without the name")) {
            assertTrue(cause in refusal<PatchRefused> { SourcePatch.parse(text.toByteArray()) }, text)
        }
    }

    @Test
    fun `copies are patched and the sources stay`() {
        sources.put("a/f", "1\n2\n3\n")
        sources.put("a/g", "x\n")
        val mounts = lay(patch("a/f", "@@ -2 +2 @@", "-2", "+two"), patch("a/f", "@@ -2,2 +2,2 @@", " two", "-3", "+three") + patch("a/g", "@@ -1 +1 @@", "-x", "+y"))
        assertEquals(listOf("a/f", "a/g"), mounts)
        assertEquals("1\ntwo\nthree\n" to "y\n", result("a/f") to result("a/g"))
        assertEquals("1\n2\n3\n" to "x\n", File(sources, "a/f").readText() to File(sources, "a/g").readText())
        assertEquals(listOf("a/f", "a/g"), File(out, "overrides.sha256").readLines().map { it.substringAfter("  ") })
    }

    @Test
    fun `a new file brings its whole directory`() {
        sources.put("a/keep", "k\n")
        sources.put("a/deep/file", "d\n")
        sources.put("a/f", "1\n")
        assertEquals(listOf("a"), lay(patch("a/f", "@@ -1 +1 @@", "-1", "+one") + patch("a/new", "@@ -0,0 +1 @@", "+n")))
        assertEquals(listOf("one\n", "n\n", "k\n", "d\n"), listOf("a/f", "a/new", "a/keep", "a/deep/file").map(::result))
        assertFalse(File(sources, "a/new").exists())
        assertTrue("its directory is not in" in refusal<GradleException> { lay(patch("b/new", "@@ -0,0 +1 @@", "+n")) })
        assertTrue("there already" in refusal<GradleException> { lay(patch("a/new", "@@ -0,0 +1 @@", "+n"), patch("a/new", "@@ -0,0 +1 @@", "+n")) })
    }

    @Test
    fun `a patch that does not belong there leaves no list`() {
        sources.put("a/f", "1\n")
        val change = patch("a/f", "@@ -1 +1 @@", "-1", "+one")
        lay(change)
        assertTrue("set/1 does not apply" in refusal<GradleException> { lay(change, change) })
        assertFalse(File(out, "overrides.sha256").exists())
        assertTrue("a/missing is not in" in refusal<GradleException> { lay(patch("a/missing", "@@ -1 +1 @@", "-1", "+one")) })
    }

    @Test
    fun `a copy that comes out as before keeps its time`() {
        sources.put("a/f", "1\n")
        sources.put("a/g", "x\n")
        val (one, two) = patch("a/f", "@@ -1 +1 @@", "-1", "+one") to patch("a/g", "@@ -1 +1 @@", "-x", "+y")
        lay(one, two)
        for (name in listOf("a/f", "a/g")) File(out, "overrides/$name").setLastModified(1_000_000_000_000)
        lay(one, two.replace("+y", "+z"))
        assertEquals(1_000_000_000_000, File(out, "overrides/a/f").lastModified())
        assertTrue(File(out, "overrides/a/g").lastModified() > 1_000_000_000_000)
    }
}
