// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import org.junit.jupiter.api.Test
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.release.Checkout

/** Over the images of the reader of the build, which mke2fs has written: one group and many, blocks that files share, descriptors of 64 bits. */
class Ext4LookupTest {
    private fun image(name: String) = GZIPInputStream(Files.newInputStream(Checkout.root.resolve("image-plan/test/fixtures/ext4/$name.img.gz"))).use { it.readAllBytes() }

    @Test fun `every file is found, with what is in it`() {
        for (name in listOf("plain", "groups", "names", "shared", "sums")) {
            val bytes = image(name)
            assertThat(Ext4Lookup.isOne(PaxReaderArray(bytes))).isTrue()
            val (files, reader) = Ext4Lookup(PaxReaderArray(bytes)) to Ext4Reader(PaxReaderArray(bytes))
            var asked = 0
            for ((path, inode) in reader.read().names) if (path.isNotEmpty()) {
                assertWithMessage("$name $path").that(files.has(path)).isTrue()
                assertWithMessage("$name $path").that(files.has("${path}x")).isFalse()
                if (inode.type == Ext4Type.REGULAR && inode.size <= 1 shl 20) {
                    val all = ByteArrayOutputStream().also { out -> reader.stream(inode) { piece, count -> out.write(piece, 0, count) } }
                    assertWithMessage("$name $path").that(files.text(path)).isEqualTo(all.toString(Charsets.UTF_8))
                    asked++
                } else if (inode.type == Ext4Type.DIRECTORY) assertWithMessage("$name $path").that(files.text(path)).isNull()
            }
            assertWithMessage(name).that(asked).isGreaterThan(0)
        }
    }

    @Test fun `what cannot be read says nothing`() {
        assertThat(Ext4Lookup.isOne(PaxReaderArray(ByteArray(4096)))).isFalse()
        val bytes = image("plain")
        // No system in it.
        assertThat(factsOf(PaxReaderArray(bytes))).isNull()
        // The tables are gone, and the superblock is there.
        assertThat(factsOf(PaxReaderArray(bytes.clone().also { it.fill(-1, 4096, it.size) }))).isNull()
    }
}
