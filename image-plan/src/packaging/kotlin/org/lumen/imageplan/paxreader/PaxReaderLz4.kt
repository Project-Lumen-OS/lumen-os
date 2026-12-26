// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

/**
 * Unpacks single LZ4 blocks. The output goes on in pieces and only its last [HISTORY] bytes stay here, as far back as
 * an offset of two bytes can reach. So no length from an image decides how much memory is used.
 */
internal class PaxReaderLz4 {
    private val window = ByteArray(4 * HISTORY)
    private var fill = 0
    private var sent = 0
    private var at = 0

    /**
     * [input] from [from] to its end is one block, and it has to give exactly [length] bytes. [use] gets them in order.
     * The rules for the end of a block are part of the format, see [LAST_LITERALS].
     */
    fun unpack(input: ByteArray, from: Int, length: Long, path: String, use: (ByteArray, Int, Int) -> Unit) {
        at = from
        fill = 0
        sent = 0
        var made = 0L
        while (true) {
            sound(at < input.size, path) { "sequence cut short" }
            val token = input[at++].toInt() and 0xff
            val literals = (token ushr 4).let { if (it == 15) it + more(input, path) else it }
            sound(literals <= input.size - at, path) { "literals past the end of the cluster" }
            sound(literals <= length - made, path) { "literals past the end of the extent" }
            copyIn(input, at, literals, use)
            at += literals
            made += literals
            if (at == input.size) break
            sound(input.size - at >= 2, path) { "offset cut short" }
            val offset = (input[at].toInt() and 0xff) or (input[at + 1].toInt() and 0xff shl 8)
            at += 2
            sound(offset != 0, path) { "offset zero" }
            sound(offset <= made, path) { "offset $offset before the start, after $made bytes" }
            sound(length - made >= LAST_MATCH, path) { "match too close to the end of the extent" }
            val match = MIN_MATCH + (token and 15).let { if (it == 15) it + more(input, path) else it }
            sound(match <= length - made - LAST_LITERALS, path) { "match past the end of the extent" }
            copyBack(offset, match, use)
            made += match
        }
        sound(made == length, path) { "gives $made bytes of $length" }
        send(use)
    }

    /** The rest of a length that did not fit into its four bits. At most 255 for each byte of the input. */
    private fun more(input: ByteArray, path: String): Int {
        var sum = 0
        do {
            sound(at < input.size, path) { "length cut short" }
            val next = input[at++].toInt() and 0xff
            sum += next
        } while (next == 255)
        return sum
    }

    private inline fun sound(ok: Boolean, path: String, what: () -> String) =
        demand(ok, PaxReaderReason.CLUSTER_DATA) { "$path: LZ4 ${what()}" }

    private fun send(use: (ByteArray, Int, Int) -> Unit) {
        if (fill > sent) use(window, sent, fill - sent)
        sent = fill
    }

    /** At least one free byte behind [fill]. */
    private fun room(use: (ByteArray, Int, Int) -> Unit): Int {
        if (fill == window.size) {
            send(use)
            window.copyInto(window, 0, fill - HISTORY, fill)
            fill = HISTORY
            sent = HISTORY
        }
        return window.size - fill
    }

    private fun copyIn(input: ByteArray, from: Int, count: Int, use: (ByteArray, Int, Int) -> Unit) {
        var done = 0
        while (done < count) {
            val part = minOf(count - done, room(use))
            input.copyInto(window, fill, from + done, from + done + part)
            fill += part
            done += part
        }
    }

    /** A match may overlap its own output. What is already copied is then a whole number of offsets and can be copied again. */
    private fun copyBack(offset: Int, count: Int, use: (ByteArray, Int, Int) -> Unit) {
        var left = count
        while (left > 0) {
            val part = minOf(left, room(use))
            val source = fill - offset
            if (part <= SHORT) for (i in 0 until part) window[fill + i] = window[source + i]
            else {
                var ready = minOf(offset, part)
                window.copyInto(window, fill, source, source + ready)
                while (ready < part) {
                    val next = minOf(ready, part - ready)
                    window.copyInto(window, fill + ready, fill, fill + next)
                    ready += next
                }
            }
            fill += part
            left -= part
        }
    }

    private companion object {
        const val HISTORY = 1 shl 16
        const val MIN_MATCH = 4
        /** Rules of the format: a block ends with five literals, and its last match begins twelve bytes before the end. */
        const val LAST_LITERALS = 5
        const val LAST_MATCH = 12
        const val SHORT = 24
    }
}
