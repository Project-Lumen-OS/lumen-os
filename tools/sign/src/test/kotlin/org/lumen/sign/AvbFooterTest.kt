// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.packsign.SignAvb
import org.lumen.sign.Lab.refused

/** The footer behind a file system, compared with what avbtool 1.3.0 has written for the same file, and read by the class that asks the modules of an image. */
internal class AvbFooterTest {
    @TempDir lateinit var t: Path

    /** The public test key of AOSP, which everybody has: with it the bytes are the same ones each time. */
    private val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Files.readAllBytes(Path.of("../../apps/sdk/testkeys/platform.pk8")))) as RSAPrivateCrtKey
    private val own = Lab.key("own")
    private fun image(blocks: Int) = Files.write(t.resolve("image"), ByteArray(blocks * 4096) { (it * 31 shr 5).toByte() })

    @Test fun `the bytes are those of avbtool`() {
        // Three levels of hashes, as `avbtool add_hashtree_footer --do_not_generate_fec --hash_algorithm sha256 --algorithm SHA256_RSA2048 --salt 5eed --partition_name system --partition_size 71434240`.
        AvbFooter.append(image(16400), key, byteArrayOf(0x5e, 0xed.toByte()), partition = "system", size = 71434240)
        assertThat(FileFact.of(t.resolve("image"))).isEqualTo(FileFact("560aa76e0f1343bf330101f04ad22b9a497d416a954de13a4807428c23c9763d", 71434240))
        // As a module has it: `--prop apex.key:neutral --rollback_index 7 --no_hashtree`, and no length.
        AvbFooter.append(image(300), key, ByteArray(32) { it.toByte() }, properties = mapOf("apex.key" to "neutral"), rollback = 7, tree = false)
        assertThat(FileFact.of(t.resolve("image"))).isEqualTo(FileFact("bba69a23f6af364c2aeff8252a527f3f5ab34f031d0da45dc0a8c079bf3767d4", 300 * 4096 + 2 * 4096))
    }

    @Test fun `the footer is about the file that it stands behind`() {
        for (blocks in listOf(2, 129, 128)) {
            AvbFooter.append(image(blocks), own.pair.private as RSAPrivateCrtKey, byteArrayOf(1, 2, 3))
            t.resolve("image").source { SignAvb(it).verify(own.payload) }
        }
        Files.write(t.resolve("image"), Files.readAllBytes(t.resolve("image")).also { it[4096 * 100]++ })
        refused("about other files") { t.resolve("image").source { SignAvb(it).verify(own.payload) } }
        refused("another key") { t.resolve("image").source { SignAvb(it).verify(Lab.key("other").payload) } }
    }

    @Test fun `what is no file system and what has no room is refused`() {
        refused("no file system in blocks") { AvbFooter.append(Files.write(t.resolve("image"), ByteArray(5000)), key, ByteArray(0)) }
        refused("are no room for the footer") { AvbFooter.append(image(300), key, ByteArray(0), size = 301L * 4096) }
    }
}
