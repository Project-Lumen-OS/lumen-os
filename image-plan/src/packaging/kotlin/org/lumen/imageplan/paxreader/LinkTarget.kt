// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

/** PATH_MAX without its NUL. Linux cannot create a longer target. */
private const val LONGEST_TARGET = 4095L

/**
 * The target of one symbolic link out of its [stored] bytes, for the readers of EROFS and of ext4. Only a text that Linux would follow as it is stored: with none that is longer or empty, without a NUL, where
 * Linux would stop, and well-formed UTF-8, so equal texts mean equal bytes. It is data. Nothing resolves it.
 */
internal fun linkTarget(stored: ByteArray): String {
    require(stored.size in 1..LONGEST_TARGET) { "a target of ${stored.size} bytes" }
    // Malformed UTF-8 decodes to U+FFFD, so it is refused together with a stored one.
    return stored.decodeToString().also { text -> require(text.none { Character.isISOControl(it) || it == '\uFFFD' }) { "a target that is no text" } }
}
