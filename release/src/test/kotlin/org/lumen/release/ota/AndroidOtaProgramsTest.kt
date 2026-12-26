// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.hex
import org.lumen.release.sha256

/** Where the two programs of Android come from. The programs here only say their name. */
class AndroidOtaProgramsTest {
    @TempDir lateinit var dir: Path
    private val cache get() = dir.resolve("cache")

    private fun program(place: Path, says: String): Path = Files.writeString(place.also { Files.createDirectories(it.parent) }, "#!/bin/sh\necho $says\n").also { it.toFile().setExecutable(true) }

    /** The archive as the store of the build has it, and an inputs.lock that names it. */
    private fun archive(): Path {
        for (name in listOf("delta_generator", "ota_extractor")) program(dir.resolve("made/bin/$name"), "the input")
        val tar = dir.resolve("tools.tar")
        check(ProcessBuilder("tar", "--create", "--file", "$tar", "--directory", "${dir.resolve("made")}", "bin").inheritIO().start().waitFor() == 0)
        val content = sha256(tar).hex()
        Files.writeString(dir.resolve("inputs.lock"), "# a remark\nname\tfile\tcontent-sha256\nbase\tx\t${"0".repeat(64)}\nota-tools\ty\t$content\n")
        return Files.move(tar, cache.resolve("inputs/$content").also { Files.createDirectories(it.parent) })
    }
    private fun find(vararg more: Pair<String, String>) = AndroidOtaPrograms.find(dir, mapOf("LUMEN_CACHE" to "$cache") + more)

    @Test fun `only the pinned input is taken, and it is unpacked once`() {
        val archive = archive()
        val bytes = Files.readAllBytes(archive)
        Files.write(archive, bytes + 0)
        refused("is not the input ota-tools of inputs.lock") { find() }
        Files.delete(archive)
        refused("fetchInputs -Pinputs=ota-tools") { find() }
        assertThat(Files.exists(cache.resolve("ota-tools"))).isFalse()
        Files.write(archive, bytes)
        val found = (1..4).toList().parallelStream().map { find() }.toList()
        assertThat(found).hasSize(4)
        assertThat(Files.list(cache.resolve("ota-tools")).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactly("${archive.fileName}")
        Files.delete(archive)
        find()
        Files.delete(cache.resolve("ota-tools/${archive.fileName}/bin/ota_extractor"))
        refused("is no program") { find() }
    }

    @Test fun `somebody can name his own`() {
        Files.writeString(dir.resolve("inputs.lock"), "name\tcontent-sha256\nota-tools\t${"0".repeat(64)}\n")
        val own = program(dir.resolve("own/generator"), "own")
        refused("ota-tools of inputs.lock is not in") { find("DELTA_GENERATOR" to "$own") }
        find("DELTA_GENERATOR" to "$own", "OTA_EXTRACTOR" to "$own")
        refused("is no program") { find("DELTA_GENERATOR" to "$dir", "OTA_EXTRACTOR" to "$own/none") }
    }

    @Test fun `the group in super is said as the vendor takes it`() {
        val group = Group("group_oem", 3460300800, listOf("system"))
        assertThat(AndroidOtaPrograms.groupText(group, false)).isEqualTo("virtual_ab=true\nvirtual_ab_compression=false\nsuper_partition_groups=group_oem\ngroup_oem_size=3460300800\ngroup_oem_partition_list=system\n")
        assertThat(AndroidOtaPrograms.groupText(group, true)).contains("virtual_ab_compression=true\nvirtual_ab_compression_method=lz4\n")
    }
}
