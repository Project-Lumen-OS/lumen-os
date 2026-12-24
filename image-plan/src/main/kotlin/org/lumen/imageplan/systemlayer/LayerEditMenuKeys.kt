// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The picture keys of the RS30 remote in its key layout. They come after the power keys. No other key of any layout may send one
 * of these key codes, or the menu would open there too. The same scancode on another remote of the vendor is the same key.
 */
internal object LayerEditMenuKeys {
    private class Key(val scancode: String, val code: String, note: String) {
        // The note is part of the image, so it stays as it was.
        val line = "key $scancode $code  # XGIMI $note -> org.lumen.x50.projector (devices/g0155/image/rs30_menu_keys.py)"
    }

    private const val LAYOUT = "Vendor_000d_Product_3840.kl"
    private const val VENDOR = "Vendor_000d_"
    private val added = listOf(Key("172", "TV_ZOOM_MODE", "PICTURE_MODE, the picture mode popup"),
        Key("217", "TV_TIMER_PROGRAMMING", "PRO_SETTING, the whole picture page"), Key("234", "TV_NUMBER_ENTRY", "BRIGHTNESS, the light level bar"))
    private val mapping = Regex("key[ \t]+([0-9]+)[ \t]+(\\S+).*")

    /** Key layouts by file name. Gives the changed one. */
    fun apply(layouts: Map<String, ByteArray>): Map<String, ByteArray> {
        val texts = layouts.filterKeys { it.endsWith(".kl") }.toSortedMap().mapValues { (name, bytes) -> layerText(name, bytes) }
        val remote = texts[LAYOUT] ?: layerRefuse("key layouts: missing $LAYOUT")
        val sent = texts.flatMap { (name, text) ->
            text.split('\n').mapNotNull { mapping.matchEntire(it.substringBefore('#')) }.map { Triple(name, number(it.groupValues[1]), it.groupValues[2]) }
        }
        for (key in added) {
            layerDemand(sent.none { (name, scancode) -> name == LAYOUT && scancode == key.scancode }) { "$LAYOUT: scancode ${key.scancode} is already mapped" }
            val other = sent.filter { (name, scancode, code) -> code == key.code && !(scancode == key.scancode && name.startsWith(VENDOR)) }
            layerDemand(other.isEmpty()) { "${key.code} is already sent by ${other.map { it.first }.distinct().joinToString()}" }
        }
        val lines = remote.split('\n')
        val end = lines.dropLastWhile { it.isEmpty() }
        return mapOf(LAYOUT to (end + added.map { it.line } + lines.drop(end.size)).joinToString("\n").encodeToByteArray())
    }

    private fun number(digits: String) = digits.trimStart('0').ifEmpty { "0" }
}
