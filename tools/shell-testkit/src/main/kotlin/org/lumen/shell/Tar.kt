// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

/** A small archive, as the installers write into a partition (ustar), and one with something in it that they never write. */
object Tar {
    /** A regular file, or with another [type] what that letter stands for: `2` a link to [link], `S` a file with a hole that has [size] bytes and stores only its [bytes]. */
    class Entry(val name: String, val bytes: ByteArray = ByteArray(0), val type: Char = '0', val link: String = "", val size: Long = 0)

    fun of(vararg files: Pair<String, ByteArray>): ByteArray = of(files.map { (name, bytes) -> Entry(name, bytes) })
    fun of(entries: List<Entry>): ByteArray = entries.fold(ByteArray(0)) { all, entry -> all + head(entry) + entry.bytes.copyOf((entry.bytes.size + 511) / 512 * 512) } + ByteArray(1024)

    private fun head(entry: Entry) = ByteArray(512).also { head ->
        fun put(at: Int, text: String) = text.toByteArray().copyInto(head, at)
        fun octal(number: Long) = "%011o\u0000".format(number)
        put(0, entry.name)
        put(100, "0000644\u0000" + "0000000\u0000".repeat(2) + octal(entry.bytes.size.toLong()) + octal(0) + " ".repeat(8) + entry.type + entry.link)
        put(257, if (entry.type == 'S') "ustar  \u0000root" else "ustar\u000000root")
        put(297, "root")
        if (entry.type == 'S') { put(386, octal(entry.size - entry.bytes.size) + octal(entry.bytes.size.toLong())); put(483, octal(entry.size)) }
        put(148, "%06o\u0000 ".format(head.sumOf { it.toInt() and 0xff }))
    }
}
