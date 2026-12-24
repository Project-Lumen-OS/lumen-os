// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
    fun `suites wait for the disk that the running ones may still fill`() {
        var free = 10L
        val room = SuiteRoom { free }
        assertFalse(room.take(9))   // two stay free for everybody else
        assertTrue(room.take(5))
        val second = CompletableFuture.supplyAsync { room.take(4) }
        assertThrows(TimeoutException::class.java) { second.get(300, TimeUnit.MILLISECONDS) }
        room.give(5)
        assertTrue(second.get(10, TimeUnit.SECONDS))
        free = 5
        assertFalse(CompletableFuture.supplyAsync { room.take(4) }.also { room.give(4) }.get(10, TimeUnit.SECONDS))
        assertEquals(3, SuiteRoom.need(listOf("sdk", "room:3")))
        assertEquals(SuiteRoom.USUAL, SuiteRoom.need(listOf("sdk")))
    }
}
