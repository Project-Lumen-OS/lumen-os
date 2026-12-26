// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.imageplan.paxreader.PaxReaderArray

/**
 * Images that mkfs.erofs 1.9 has written with `-T 1230768000 --mount-point=/ --all-root`: `compact` with `-zlz4hc,9`, `large` with `-C65536` too, `plain` without compression. All three have the
 * same files, among them the installer, blobs.conf, a folder of 300 files, and models in each of the three property files. `bare` has a build.prop that names no model, and
 * `none` has no build.prop.
 */
class ErofsLookupTest {
    private fun image(name: String) = PaxReaderArray(checkNotNull(javaClass.getResource("/images/$name.erofs")).readBytes())

    @Test fun `single files are found in every form that the packer has`() {
        for (name in listOf("compact", "large", "plain")) {
            val files = ErofsLookup(image(name))
            assertWithMessage(name).that(listOf("system/etc/many/file_with_a_long_name_000.txt", "system/etc/many/file_with_a_long_name_299.txt", "system").all(files::has)).isTrue()
            assertWithMessage(name).that(listOf("system/etc/many/file_with_a_long_name_300.txt", "system/etc/man", "system/build.prop/x", "vendor").any(files::has)).isFalse()
            assertWithMessage(name).that(files.text("system/etc/many/file_with_a_long_name_123.txt")).isEqualTo("x123")
            assertWithMessage(name).that(checkNotNull(files.text("system/product/etc/build.prop")).lines().filter { it.startsWith("ro.lumen.pad.0777") || it.startsWith("ro.lumen.models") })
                .containsExactly("ro.lumen.pad.0777=value number 5439", "ro.lumen.models=G0130 G0148 G0118").inOrder()
            assertWithMessage(name).that(files.text("system/etc")).isNull()
        }
    }

    @Test fun `an image says what it has inside, and the last property file counts`() {
        for (name in listOf("compact", "large", "plain")) assertThat(factsOf(image(name))).isEqualTo(ImageFacts(true, true, listOf("G0130", "G0148", "G0118")))
        assertThat(factsOf(image("bare"))).isEqualTo(ImageFacts(false, false, emptyList()))
    }

    @Test fun `what is no image of a system cannot be read`() {
        assertThat(factsOf(image("none"))).isNull()
        assertThat(factsOf(PaxReaderArray(ByteArray(70000)))).isNull()
        val cut = checkNotNull(javaClass.getResource("/images/compact.erofs")).readBytes().also { it.fill(-1, 4096, it.size) }
        assertThat(factsOf(PaxReaderArray(cut))).isNull()
    }
}
