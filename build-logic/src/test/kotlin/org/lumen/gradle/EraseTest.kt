// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class EraseTest {
    @TempDir
    lateinit var dir: File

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
}
