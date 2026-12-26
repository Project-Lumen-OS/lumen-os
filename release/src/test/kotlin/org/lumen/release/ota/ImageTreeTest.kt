// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

/** The readers of the build have tests of their own. Here it is asked that both of them give the same kind of tree. */
class ImageTreeTest {
    @TempDir lateinit var dir: Path
    private fun image(name: String): Path = dir.resolve("image").also { to -> GZIPInputStream(Files.newInputStream(tree.resolve("image-plan/src/packagingTest/$name.img.gz"))).use { Files.write(to, it.readAllBytes()) } }

    @Test fun `an image of each file system`() {
        for (name in listOf("fixtures/erofs-lz4/tiny", "ext4/plain")) {
            val image = image(name)
            val all = ImageTree.read(image)
            val files = all.nodes.filterValues { it != null }
            assertThat(files).isNotEmpty()
            assertThat(files.values.all { it!!.sha256!!.length == 64 }).isTrue()
            assertThat(all.links.all { it in all.nodes && !all.isDirectory(it) && all.nodes[it] == null }).isTrue()
            assertThat(all.nodes.keys.none { it.isEmpty() || it.startsWith("/") }).isTrue()
            // What lies behind the file system is none of it: the seal of an image of Lumen OS Live.
            if ("erofs" in name) assertThat(ImageTree.read(Files.write(image, Files.readAllBytes(image) + ByteArray(8192) { 7 })).nodes.mapValues { it.value?.sha256 }).isEqualTo(all.nodes.mapValues { it.value?.sha256 })
        }
    }

    @Test fun `a file that is no image`() {
        assertThrows<IllegalArgumentException> { ImageTree.read(Files.write(dir.resolve("none"), ByteArray(8192) { 'x'.code.toByte() })) }
    }

    @Test fun `what somebody asks of a file is kept`() {
        val reading = ImageTree.Companion.Reading()
        fun put(path: String, bytes: ByteArray) { reading.content(path)?.use { it.write(bytes) }; reading.file(path, bytes.size.toLong(), "0".repeat(64)) }
        put("system/build.prop", "a=1\nb=1\n".toByteArray())
        put("system/product/etc/build.prop", "b=2\nb=3\n".toByteArray())
        put("system/etc/init/one.rc", "on boot\n".toByteArray())
        put("system/system_ext/etc/init/two.rc", "on boot\n".toByteArray())
        put("system/etc/huge", ByteArray((1 shl 20) + 1))
        put("system/app/Broken/Broken.apk", "no package".toByteArray())
        put("system/lib/x.so", ByteArray(3))
        val all = reading.tree()
        assertThat(all.properties).containsExactly("a", "1", "b", "3")
        assertThat(all.under("etc/init")).containsExactly("system/etc/init/one.rc", "system/system_ext/etc/init/two.rc")
        assertThat(all.text("system/etc/init/one.rc")).isEqualTo("on boot\n")
        refused("no file of the image that somebody reads") { all.bytes("system/etc/huge") }
        assertThat(all.packages.getValue("system/app/Broken/Broken.apk").signer).isNull()
        assertThat(all.packages.getValue("system/app/Broken/Broken.apk").fault).isNotNull()
    }
}
