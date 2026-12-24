// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The key of the infrared receiver that the vendor's power service presses after every sleep. On most models it may only wake, so
 * the shared layout says WAKEUP. The power service of the Play 6 presses none, and there it stays the power key of the user.
 */
internal object LayerEditResume {
    const val LAYOUT = "Vendor_3697_Product_0001.kl"
    private const val CODE = 116
    private const val WAKE = "WAKEUP"
    private const val USER = "STB_POWER WAKE"
    private val shape = Regex("key([ \\t]+)$CODE([ \\t]+)([^#]*?)[ \\t]*(#.*)?")
    private val blanks = Regex("[ \\t]+")

    /** The layout with the key of the user. The base may have either of the two, and exactly one line for the code. */
    fun user(layout: ByteArray): ByteArray {
        var found = 0
        val lines = layerText(LAYOUT, layout).split('\n').map { line ->
            val (before, between, key) = shape.matchEntire(line)?.destructured ?: return@map line
            found++
            layerDemand(key.split(blanks).joinToString(" ") in listOf(WAKE, USER)) { "$LAYOUT: key $CODE is '$key'" }
            "key$before$CODE$between$USER"
        }
        layerDemand(found == 1) { "$LAYOUT: $found lines for key $CODE, not one" }
        return lines.joinToString("\n").encodeToByteArray()
    }
}
