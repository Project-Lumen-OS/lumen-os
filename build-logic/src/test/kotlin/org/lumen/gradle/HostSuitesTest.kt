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

    private fun project() = ProjectBuilder.builder().withProjectDir(File(dir, "project").apply { mkdirs() }).build()

    private fun read(place: String) = Suite.tree(project(), File(dir, "tree"), place).files.map { it.relativeTo(File(dir, "tree")).path }.sorted()

    @Test
    fun `a place in the table is a file, a folder or a pattern`() {
        for (file in listOf("apps/a/Main.java", "apps/a/README.md", "apps/a/build/Main.class", "apps/third_party/x.c", "docs/install/ours.md", "vendors/one/live.conf", "vendors/one/hal/x.toml", "vendors/two/live.conf", "NOTICE.md"))
            dir.put("tree/$file", "neutral\n")
        assertEquals(listOf("apps/a/Main.java"), read("apps"))
        assertEquals(listOf("vendors/one/live.conf", "vendors/two/live.conf"), read("vendors/*/live.conf"))
        assertEquals(listOf("vendors/one/hal/x.toml"), read("vendors/*/hal"))
        // A document only if somebody names it, or the documents.
        assertEquals(listOf("docs/install/ours.md"), read("docs/install"))
        assertEquals(listOf("NOTICE.md"), read("NOTICE.md"))
        assertEquals(listOf("apps/a/README.md"), read("apps/*/*.md"))
        assertEquals(emptyList<String>(), read("gone"))
    }

    @Test
    fun `a row has its places and those of its groups, and the folder above its tests`() {
        dir.put("tools/suites.tsv", "# words\n@facts\tdevices,vendors/*/*.toml\nrelease\ttest\tprogram:zip\t@facts,NOTICE\trelease/ota/test/x.sh --all\nother\thand\t-\t-\ttools/server/test_page.py\n")
        val (release, other) = Suite.read(dir)
        assertEquals(listOf("devices", "vendors/*/*.toml", "NOTICE"), release.reads)
        assertEquals(listOf("release/ota", "tools/server"), listOf(release.home, other.home))
        assertEquals(listOf("program:zip") to emptyList<String>(), release.needs to other.needs)
        for (wrong in listOf("a\ttest\t-\t@gone\tx.sh", "a\ttest\tnobody-knows\t-\tx.sh", "a\tother\t-\t-\tx.sh", "a\ttest\t-\tx.sh")) {
            dir.put("tools/suites.tsv", "$wrong\n")
            assertTrue(refusal<GradleException> { Suite.read(dir) }.startsWith("tools/suites.tsv:1: "))
        }
    }

    /** Runs a script with [files] of the tree, and returns its one line for the summary. */
    private fun run(script: String, vararg needs: String, files: List<String> = emptyList(), complete: Boolean = false, byHand: Boolean = false): String {
        dir.put("tree/a/test/run.sh", "#!/bin/sh\n$script\n")
        dir.put("tree/tools/container/programs.tsv", "path\tpackage\tversion\tsha256\tuse\tpurpose\n")
        val answer = File(dir, "answer.tsv")
        val given = project().objects.newInstance(SuiteParameters::class.java)
        given.name.set("neutral")
        given.root.set(File(dir, "tree"))
        given.files.from((files + "a/test/run.sh").map { File(dir, "tree/$it") })
        given.byHand.set(byHand)
        given.kept.set(!byHand)
        given.command.set(listOf("a/test/run.sh"))
        given.needs.set(needs.toList())
        given.env.set(mapOf("PATH" to System.getenv("PATH")))
        given.work.set(File(dir, "work"))
        given.log.set(File(dir, "suite.log"))
        given.answer.set(answer)
        given.complete.set(complete)
        object : RunSuite() { override fun getParameters() = given }.execute()
        return answer.readText()
    }

    @Test
    fun `a suite sees the files of its row alone and writes into a copy`() {
        val data = dir.put("tree/a/data", "ours\n")
        dir.put("tree/a/other", "nobody named it\n")
        assertTrue("exit 1" in refusal<GradleException> { run("cat a/data") })
        assertTrue(run("cat a/data && test ! -e a/other && echo broken > a/data && cat a/data", files = listOf("a/data")).endsWith("\tbroken\n"))
        assertEquals("ours\n", data.readText())
        assertFalse(File(dir, "work").exists())
        // By hand it runs in the checkout.
        assertTrue(run("cat a/other", byHand = true).endsWith("\tnobody named it\n"))
    }

    @Test
    fun `a computer that has to run everything loses no suite unseen`() {
        assertEquals("SKIP\t0\tit lacks something\n", run("echo it lacks something; exit 77", byHand = true))
        assertTrue("does not name: it lacks something" in refusal<GradleException> { run("echo it lacks something; exit 77") })
        assertTrue(run("true", "program:nobody-has-this").startsWith("SKIP\t0\tneeds nobody-has-this"))
        assertTrue("did not run: needs nobody-has-this" in refusal<GradleException> { run("true", "program:nobody-has-this", complete = true) })
        // What nobody gives out is no fault of the computer.
        assertTrue(run("true", "file:not/there", complete = true).startsWith("SKIP\t0\tneeds not/there"))
    }

    @Test
    fun `suites wait for the disk that the running ones may still fill`() {
        var free = 10L
        val room = SuiteRoom { free }
        assertFalse(room.take(9) || room.has(9))   // two stay free for everybody else
        assertTrue(room.has(5) && room.take(5))
        assertFalse(room.has(5))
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
        val rows = listOf(Suite("a", "test", emptyList(), emptyList(), listOf("apps/a/test/run.sh")))
        assertEquals(listOf("apps/b/test/forgotten.sh", "tools/server/test_page.py"), lostScripts(dir, rows))
        assertEquals(listOf("apps/b/test/forgotten.sh"), lostScripts(dir, rows + Suite("page", "hand", emptyList(), emptyList(), listOf("tools/server/test_page.py"))))
    }
}
