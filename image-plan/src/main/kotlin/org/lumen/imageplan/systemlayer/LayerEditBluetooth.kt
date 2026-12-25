// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.digest

/** The one change in the code of a library, in a single place that has to be there exactly once. */
internal object LayerEditBluetooth {
    /** One exact build of a library: its digest, the place of the instruction and the digest of the result. */
    internal class Build(val before: String, val at: Int, val after: String)

    /** The Bluetooth library of the ARM32 base, in the function that sets up the SBC encoder. */
    val known = Build("507c25a6a7d1c01cbf3911f26450fa9dbda018c284882e204447313a2783e35c", 0x5284ee, "019c7b240d23217dcce1cdf223a8e59c0b2580397013628017cf1f2b94aa2d84")

    /**
     * The library with SBC fed at 44100 Hz, as the audio HAL of the HB delivers it. The base has "if the rate is 44100 use 48000":
     * movw r1, #44100; cmp r0, r1; itt eq; movweq r0, #48000. The last number becomes 44100, no other byte changes.
     */
    fun feeding(library: ByteArray, build: Build = known): ByteArray {
        layerDemand(digest(library) == build.before) { "Bluetooth library: another build" }
        val expected = move(1, STREAM) + byteArrayOf(0x88.toByte(), 0x42, 0x04, 0xbf.toByte()) + move(0, RAISED)
        val start = build.at + 4 - expected.size
        layerDemand(start >= 0 && build.at + 4 <= library.size && library.copyOfRange(start, build.at + 4).contentEquals(expected)) { "Bluetooth library: other code in this place" }
        val after = library.clone().also { move(0, STREAM).copyInto(it, build.at) }
        layerDemand(digest(after) == build.after) { "Bluetooth library: another result" }
        return after
    }

    private const val STREAM = 44100
    private const val RAISED = 48000

    /** Thumb-2 MOVW, encoding T3: [register] = [value]. */
    internal fun move(register: Int, value: Int): ByteArray {
        val first = 0xf240 or (value shr 11 and 1 shl 10) or (value shr 12)
        val second = (value shr 8 and 7 shl 12) or (register shl 8) or (value and 0xff)
        return byteArrayOf(first.toByte(), (first shr 8).toByte(), second.toByte(), (second shr 8).toByte())
    }
}
