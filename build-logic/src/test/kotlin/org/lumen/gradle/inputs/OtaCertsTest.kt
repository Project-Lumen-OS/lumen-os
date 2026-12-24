// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put
import org.lumen.gradle.refusal
import org.lumen.gradle.repository

class OtaCertsTest {
    @TempDir
    lateinit var dir: File

    /** The digest is that of the file which zipfile of Python makes of the same two entries, as the published images have it. */
    @Test
    fun `the same certificates always give the same bytes`() {
        val files = listOf(dir.put("ota.x509.pem", "first\n"), dir.put("ota_next.x509.pem", "second\n"))
        val zip = OtaCerts.zip(files)
        assertEquals("365c0d8f398a9cb0863aed2f9fc99ad35df70cc71604f56bfa51b088c850fad7", InputStore.sha256(File(dir, "zip").apply { writeBytes(zip) }))
        assertTrue("private key" in refusal<GradleException> { OtaCerts.zip(listOf(dir.put("key.pem", "-----BEGIN " + "PRIVATE KEY-----"))) })
    }

    @Test
    fun `every model gets its own certificates`() {
        val models = OtaCerts.models(repository)
        assertTrue(models.size > 30, "${models.keys}")
        for ((model, files) in models) {
            val names = ZipInputStream(ByteArrayInputStream(OtaCerts.zip(files))).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
            assertEquals(files.map { it.name }, names, model)
        }
        // nobody's updates are taken by the projector of another model
        assertEquals(emptyList<Any>(), models.values.map { it.first().readText() }.groupBy { it }.values.filter { it.size > 1 })
    }
}
