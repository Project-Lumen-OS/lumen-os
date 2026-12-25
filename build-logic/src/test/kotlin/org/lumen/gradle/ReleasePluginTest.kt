// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The tasks of the group release with the programs behind them, as far as these go without an image and without the network. */
class ReleasePluginTest {
    @TempDir
    lateinit var dir: File

    private fun step(name: String) = ReleasePlugin.steps.single { it.name == name }

    /** The end of the program: its exit code and what it said. */
    private fun run(name: String, vararg given: Pair<String, String>): Pair<Int, String> {
        val process = ProcessBuilder(step(name).command(mapOf(*given))).directory(repository).redirectErrorStream(true).apply { environment().remove("GH_TOKEN") }.start()
        val said = process.inputStream.bufferedReader().readText()
        return process.waitFor() to said
    }

    @Test
    fun `a step says which properties it lacks`() {
        assertEquals("releaseGo needs -Ptag=... -Pcommit=... (docs/RELEASE.md)", step("releaseGo").refusal(mapOf("work" to "w", "model" to "g0111")))
        assertEquals(emptyList<String>(), step("releaseGo").command(mapOf("work" to "w")))
        assertNull(step("releaseCheck").refusal(emptyMap()))
        assertEquals("releaseRun needs -Pimages=... (docs/RELEASE.md)", step("releaseRun").refusal(mapOf("work" to "w")))
    }

    @Test
    fun `the queue takes the words of its tasks`() {
        val (work, images) = File(dir, "work").path to File(dir, "images").apply { mkdirs() }.path
        run("releaseStatus", "work" to work, "models" to "g0111, g0063").let { (code, said) ->
            assertEquals(0, code, said)
            assertEquals(listOf("g0063", "g0111"), said.trim().lines().map { it.substringBefore(' ') }.sorted())
        }
        run("releaseRun", "work" to work, "images" to images, "models" to "g0111", "freeGib" to "1").let { (code, said) -> assertEquals(0 to true, code to ("WAITS    g0111 at image" in said), said) }
        run("releasePublish", "work" to work, "models" to "g0111").let { (code, said) -> assertEquals(0 to true, code to ("WAVE_OK done=0" in said), said) }
        run("releaseGo", "work" to work, "model" to "g0111", "tag" to "a-tag", "commit" to "0".repeat(40)).let { (code, said) -> assertEquals(1 to true, code to ("no dry run yet" in said), said) }
        run("releaseAgain", "work" to work, "model" to "g0111", "step" to "kit").let { (code, said) -> assertEquals(0, code, said) }
        run("releaseCheck", "tags" to File(dir, "tags").apply { writeText("") }.path).let { (code, said) -> assertEquals(1 to true, code to ("the newest release is -" in said), said) }
    }

    @Test
    fun `the queue goes as far as somebody says and asks for its signatures where he says`() {
        val given = mapOf("work" to "w", "images" to "i", "handover" to "h", "until" to "dry", "models" to "g0111,g0063")
        assertEquals(listOf("run", "--work", "w", "--images", "i", "--handover", "h", "--until", "dry", "g0111", "g0063"), step("releaseRun").command(given).drop(3))
        assertEquals(listOf("run", "--work", "w", "--publish", "--handover", "h", "--until", "dry", "g0111", "g0063"), step("releasePublish").command(given).drop(3))
        run("releaseRun", "work" to File(dir, "work").path, "images" to dir.path, "until" to "nothing").let { (code, said) -> assertEquals(2 to true, code to ("invalid choice: 'nothing'" in said), said) }
    }

    @Test
    fun `a stable and the lists only show what they would do`() {
        val stable = mapOf("model" to "g0111", "imageVersion" to "1.0.10-beta5", "work" to File(dir, "stable").path, "handover" to dir.path)
        assertEquals("releaseStable needs -Pwork=... -Phandover=... (docs/RELEASE.md)", step("releaseStable").refusal(stable - "work" - "handover"))
        assertTrue("--really" !in step("releaseStable").command(stable))
        // The tag has to be that of this release, and nothing is asked of GitHub before that.
        run("releaseStable", *(stable + ("really" to "another-tag")).toList().toTypedArray()).let { (code, said) -> assertEquals(1 to true, code to ("STABLE_STOPPED: --really another-tag, this is x50-1.0.10-beta5" in said), said) }
        run("releaseStable", *(stable + ("really" to "x50-1.0.10-beta5")).toList().toTypedArray()).let { (code, said) -> assertEquals(1 to true, code to ("GH_TOKEN is not set" in said), said) }
        val lists = mapOf("work" to dir.path, "handover" to dir.path)
        for ((word, really) in listOf(null to false, "yes" to false, "true" to true)) assertEquals(really, "--really" in step("liveCatalogue").command(if (word == null) lists else lists + ("really" to word)))
        run("liveCatalogue", *(lists + ("really" to "true")).toList().toTypedArray()).let { (code, said) -> assertEquals(1 to true, code to ("CATALOGUE_STOPPED: GH_TOKEN is not set" in said), said) }
    }

    @Test
    fun `a beta is taken back by its name alone and only for show`() {
        val given = mapOf("model" to "g0058", "imageVersion" to "1.0.10-beta1", "before" to dir.path)
        assertTrue("--really" !in step("releaseWithdraw").command(given))
        assertEquals(listOf("--first", "--really", "a-tag"), step("releaseWithdraw").command(given + ("first" to "true") + ("really" to "a-tag")).takeLast(3))
        // A release for the computer goes another way, and the program says so before it asks GitHub.
        run("releaseWithdraw", *given.toList().toTypedArray()).let { (code, said) -> assertEquals(1 to true, code to ("WITHDRAW_STOPPED: g0058 has releases for the computer" in said), said) }
    }
}
