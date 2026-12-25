// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class HostSuitesTest {
    @TempDir
    lateinit var dir: File

    /** A stopped test leaves its copy of the tree behind, and there may be links to folders of the checkout in it. */
    @Test
    fun `what a link in a work folder leads to stays`() {
        val source = dir.put("checkout/devices/model.toml", "ours\n")
        dir.put("work/copy/file", "theirs\n")
        Files.createSymbolicLink(File(dir, "work/copy/devices").toPath(), source.parentFile.toPath())
        Files.createSymbolicLink(File(dir, "work/copy/nowhere").toPath(), File(dir, "gone").toPath())
        File(dir, "work").erase()
        assertFalse(File(dir, "work").exists())
        assertEquals("ours\n", source.readText())
        File(dir, "work").erase()
    }

    @Test
    fun `a suite that writes into the tree has a copy of it`() {
        val source = dir.put("checkout/apps/a/Main.java", "ours\n")
        dir.put("checkout/apps/third_party/lib/x.c", "of others\n")
        listOf("checkout/image-plan/build/classes/plan.jar", "checkout/.git/index", "checkout/.gradle/x").forEach { dir.put(it, "made\n") }
        Files.createSymbolicLink(File(dir, "checkout/apps/b").toPath(), File("a").toPath())
        val tree = File(dir, "work/tree")
        File(dir, "checkout").copyTree(tree)
        File(tree, "apps/a/Main.java").writeText("broken on purpose\n")
        assertEquals("ours\n", source.readText())
        assertEquals("broken on purpose\n", File(tree, "apps/b/Main.java").readText())
        assertEquals("of others\n", File(tree, "apps/third_party/lib/x.c").readText())
        assertEquals(listOf("apps", "image-plan"), tree.list().orEmpty().sorted())
        assertEquals(emptyList<String>(), File(tree, "image-plan").list().orEmpty().toList())
        File(dir, "work").erase()
        assertEquals("of others\n", File(dir, "checkout/apps/third_party/lib/x.c").readText())
    }

    @Test
    fun `a computer that has to run everything loses no suite unseen`() {
        dir.put("tree/a/test/run.sh", "#!/bin/sh\necho it lacks something\nexit 77\n")
        dir.put("tree/tools/container/programs.tsv", "path\tpackage\tversion\tsha256\tuse\tpurpose\n")
        val answer = File(dir, "answer.tsv")
        fun run(complete: Boolean, vararg needs: String): String {
            val given = ProjectBuilder.builder().withProjectDir(File(dir, "project").apply { mkdirs() }).build().objects.newInstance(SuiteParameters::class.java)
            given.name.set("neutral")
            given.root.set(File(dir, "tree"))
            given.command.set(listOf("a/test/run.sh"))
            given.needs.set(needs.toList())
            given.env.set(mapOf("PATH" to System.getenv("PATH"), "HEADERS_JAR" to "/nowhere.jar"))
            given.work.set(File(dir, "work"))
            given.log.set(File(dir, "suite.log"))
            given.answer.set(answer)
            given.complete.set(complete)
            object : RunSuite() { override fun getParameters() = given }.execute()
            return answer.readText()
        }
        assertEquals("SKIP\t0\tit lacks something\n", run(false))
        assertEquals("suite neutral did not run: it lacks something", refusal<GradleException> { run(true) })
        assertTrue("did not run: needs nobody-has-this" in refusal<GradleException> { run(true, "program:nobody-has-this") })
        // What nobody gives out is no fault of the computer.
        assertTrue(run(true, "file:not/there").startsWith("SKIP\t0\tneeds not/there"))
    }

    @Test
    fun `suites wait for the disk that the running ones may still fill`() {
        var free = 10L
        val room = SuiteRoom { free }
        assertFalse(room.take(9))   // two stay free for everybody else
        assertTrue(room.take(5))
        val second = CompletableFuture.supplyAsync { room.take(4) }
        assertThrows(TimeoutException::class.java) { second.get(300, TimeUnit.MILLISECONDS) }
        room.give(5)
        assertTrue(second.get(60, TimeUnit.SECONDS))
        free = 5
        assertFalse(CompletableFuture.supplyAsync { room.take(4) }.also { room.give(4) }.get(60, TimeUnit.SECONDS))
        assertEquals(3, SuiteRoom.need(listOf("sdk", "room:3")))
        assertEquals(SuiteRoom.USUAL, SuiteRoom.need(listOf("sdk")))
    }

    @Test
    fun `a test script that nothing starts is named`() {
        dir.put("apps/a/test/run.sh", "sh \"$" + "HERE/walk.sh\"\npython3 - <<EOF\nimport helper\nEOF\n")
        dir.put("apps/a/test/walk.sh", "# with the package of ui/build.sh.\n")
        dir.put("apps/a/test/helper.py", "import other\n")
        dir.put("apps/a/test/ui/build.sh", "true\n")
        dir.put("apps/b/test/ui/build.sh", "true\n")
        dir.put("apps/b/test/build.gradle.kts", "commandLine(\"bash\", file(\"bridge.sh\"))\n")
        dir.put("apps/b/test/bridge.sh", "true\n")
        dir.put("apps/b/test/README.md", "sh forgotten.sh\n")
        dir.put("apps/b/test/forgotten.sh", "sh run.sh\n")
        dir.put("tools/server/test_page.py", "pass\n")
        dir.put("tools/server/page.py", "pass\n")
        val rows = listOf(Suite("a", "test", emptyList(), listOf("apps/a/test/run.sh")))
        assertEquals(listOf("apps/b/test/forgotten.sh", "tools/server/test_page.py"), lostScripts(dir, rows))
        assertEquals(listOf("apps/b/test/forgotten.sh"), lostScripts(dir, rows + Suite("page", "hand", emptyList(), listOf("tools/server/test_page.py"))))
    }
}
