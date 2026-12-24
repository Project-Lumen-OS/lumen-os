// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.lumen.gradle.erofs.HOST_LIBRARIES
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.ToolRun
import org.lumen.gradle.erofs.launch
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration

private val SBIN: Path = Path.of("/usr/sbin")
/** The one version of all three programs. It is what exactly these bytes print for -V. */
internal const val E2FS_VERSION = "1.47.2"
private const val E2FS_DATE = "1-Jan-2025"
private const val E2FS_RELEASE = "e2fsprogs $E2FS_VERSION (Ubuntu 26.04: e2fsprogs 1.47.2-3ubuntu4)"
internal val MKE2FS = ToolPin("mke2fs", "e42e49656dfc308efeed86f9bfad7746fc22ad1d4a3b0d508b5dba7a4b9a904f", SBIN, release = E2FS_RELEASE)
internal val DEBUGFS = ToolPin("debugfs", "864e1d7b445e7b5bfc831da78330dbcafc590fa82b89ea9de60b7527f989954f", SBIN, release = E2FS_RELEASE)
internal val E2FSCK = ToolPin("e2fsck", "2e51f521c676729920eaba694933d9d4048645f1a5789556fd0027e62d11ecc8", SBIN, release = E2FS_RELEASE)

/** All three are thin: this library lays out the image and changes it. The other libraries of the host are not pinned: libc, libblkid, libuuid, libe2p, libcom_err and libss. */
internal val LIBEXT2FS = ToolPin("libext2fs.so.2", "2207429cf209fa895c8cd604a2737862b61442e290f0b2a451f25c42e8c6a070", HOST_LIBRARIES, release = "e2fsprogs $E2FS_VERSION (Ubuntu 26.04: libext2fs2t64 1.47.2-3ubuntu4)")
internal val E2FS = listOf(MKE2FS, DEBUGFS, E2FSCK, LIBEXT2FS)

/** What the first line of debugfs says, before the commands that it repeats. */
internal const val DEBUGFS_HEAD = "debugfs $E2FS_VERSION ($E2FS_DATE)"

/** The programs of one task. The defaults are the only ones outside the checks of this package. */
internal class Ext4Programs(val mke2fs: ToolPin = MKE2FS, val debugfs: ToolPin = DEBUGFS, val e2fsck: ToolPin = E2FSCK, val limit: Duration = Duration.ofMinutes(10), val library: ToolPin = LIBEXT2FS) {
    val all get() = listOf(mke2fs, debugfs, e2fsck)

    /** Those of this computer in the place of the pinned ones, for a checking build. */
    fun installed(): Ext4Programs = Ext4Programs(mke2fs.found(), debugfs.found(), e2fsck.found(), limit, library.installed() ?: library)
}

internal fun ToolPin.found(): ToolPin = installed() ?: this // the refusal of the pin says what is missing

/**
 * One pinned program of e2fsprogs. It gets the configuration of this package in the place of the one of the host, and the fixed
 * time of the build for everything that would otherwise take the clock.
 */
internal class Ext4Tool(private val pin: ToolPin, private val limit: Duration, private val variables: Map<String, String> = emptyMap(), private val library: ToolPin = LIBEXT2FS) {
    /** Returns the digest of the program that will run. Only for a stand-in it is not the pinned one. */
    fun verifyIdentity(): String = pin.requireProgram(library) // The version line below comes from the loaded one.

    fun verifyVersion(scratch: Scratch) {
        val said = Files.newInputStream(run(scratch, "-V").transcript, NOFOLLOW_LINKS).use { String(it.readNBytes(256), Charsets.ISO_8859_1) }
        val (program, loaded) = said.split('\n') + ""
        if (pin.anyVersion || library.anyVersion) return require(program.startsWith("${pin.name} ")) { "${pin.path} does not say what it is: $program" }
        require(program == "${pin.name} $E2FS_VERSION ($E2FS_DATE)") { "Version mismatch for ${pin.name}" }
        // e2fsck alone says the date again.
        require(loaded.trim().removeSuffix(", $E2FS_DATE") == "Using EXT2FS Library version $E2FS_VERSION") { "Library version mismatch for ${pin.name}" }
    }

    fun run(scratch: Scratch, vararg args: String): ToolRun {
        verifyIdentity()
        return launch(scratch, pin.name, listOf("${pin.path}") + args, limit, variables = variables)
    }

    companion object {
        /** In the words of the mke2fs.conf that lies in mkuserimg_mke2fs of the Android build, reduced to what an ext4 image takes from it. */
        val CONFIGURATION = """
            |[defaults]
            |    base_features = sparse_super,large_file,filetype,dir_index,ext_attr
            |    default_mntopts = acl,user_xattr
            |    enable_periodic_fsck = 0
            |    blocksize = 4096
            |    inode_size = 256
            |    inode_ratio = 16384
            |    reserved_ratio = 0
            |
            |[fs_types]
            |    ext4 = {
            |        features = extent,huge_file,dir_nlink,extra_isize,uninit_bg
            |        inode_size = 256
            |    }
            |    small = {
            |    }
            |""".trimMargin()

        fun variables(configuration: Path, epochSeconds: Long) =
            mapOf("MKE2FS_CONFIG" to "$configuration", "SOURCE_DATE_EPOCH" to "$epochSeconds", "MKE2FS_SKIP_PROGRESS" to "1")
    }
}
