// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

/** The profiles for a local, unsigned image. There is no Live/firmware mode and no other command. */
enum class ErofsProfile {
    /**
     * Packs a PAX archive with PaxErofsPack: lz4hc in clusters of 4 KiB, no file data beside an inode, one time for all nodes.
     * The value in PaxErofsProfile of the same name says how.
     */
    PAX_LZ4HC_NOINLINE_V1,

    /**
     * The same in clusters of up to 64 KiB, for a model with `cluster` in its table [image]. The image is about an eighth smaller. Linux reads it from 5.13 on.
     */
    PAX_LZ4HC_NOINLINE_64K_V1,

    /** Packs a PAX archive with PaxExt4Pack, for a kernel without EROFS. No EROFS task implements it. */
    PAX_EXT4_V1,
}
