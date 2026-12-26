// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.lumen.dsuinstall.Written
import org.lumen.ota.OwnFiles.Companion.MAPPER

/**
 * The partition lumen_blobs as the installer of Lumen OS Live really writes it, read by the script of the image. The installer checks its work with a reader of its own, so a fault in
 * both would stay unseen.
 */
class InstalledFilesTest {
    @TempDir lateinit var dir: Path

    @ParameterizedTest @EnumSource(Family::class) fun theFilesOfTheListOfEachReader(family: Family) = OwnFiles(family).use { own ->
        for ((path, bytes) in own.stock) dir.resolve(path).createParentDirectories().writeBytes(bytes)
        own.unit.write("$MAPPER/lumen_blobs${family.slot}", Written.ownFiles(own.list, dir.toFile(), if (family == Family.X50) 16 shl 20 else 4 shl 20))
        own.start()
        assertThat(own.state).isEqualTo("ok")
        assertThat(own.bound).isEqualTo(own.allBut())
        if (family == Family.X50) assertThat(own.drawer).isEqualTo("ok")
    }

    @Test fun afterAWholeInstallation() = OwnFiles(Family.Z9X).use { own ->
        Written.installation("z9x", dir.toFile())
        own.list = dir.resolve("allow.txt").readText()
        val lines = Line.read(own.list)
        for (line in lines) own.unit.write(line.target, if (line.target.startsWith("/system/")) "" else "the file of the system")
        own.unit.write("$MAPPER/lumen_blobs_b", dir.resolve("lumen_blobs_b.img").readBytes())
        own.start()
        assertThat(own.state).isEqualTo("ok")
        assertThat(own.bound).isEqualTo(lines.associate { it.target to it.sum })
    }
}
