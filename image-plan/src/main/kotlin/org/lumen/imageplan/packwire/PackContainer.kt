// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packwire

/**
 * The file system that a delivery is made for. The caller names it, and the layout of the model has to say the same one: nothing
 * is packed into another container than the registry gives the model, and nobody gets one by mistake.
 */
internal enum class PackContainer(val fs: String, private val title: String) {
    EROFS("erofs", "an EROFS"), EXT4("ext4", "an ext4");

    fun require(fs: String) = require(fs == this.fs) { "not $title layout" }
}
