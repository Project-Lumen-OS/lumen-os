// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

/**
 * One line of a property file that is not empty and no comment. [key] and [value] are what init takes out of it. The value is null for a line without "=", over which
 * init passes, and for one that names another file to read, which is [import].
 */
internal class PropertyLine(val number: Int, val text: String, val key: String, val value: String?, val import: String? = null)

/**
 * A property file as init of Android 14 reads it (system/core/init/property_service.cpp, LoadProperties): blanks around a key and a value do not count, and the last line of a key wins, also
 * for a key that begins with "ro.". Whoever asks what a property file says asks this class.
 */
internal class PropertyFile private constructor(val lines: List<PropertyLine>) {
    /** What the file leaves in force, if no other one is read after it. */
    val values: Map<String, String> = lines.filter { it.value != null }.associate { it.key to it.value!! }

    companion object {
        const val SYSTEM = "build.prop"
        const val EXTENSION = "system_ext/etc/build.prop"
        const val PRODUCT = "product/etc/build.prop"
        /** The files of the image below the system directory, in the order in which init reads them. Those of the device come between the second and the last one, so only the last one is above them. */
        val order = listOf(SYSTEM, EXTENSION, PRODUCT)
        private const val IMPORT = "import "
        /** What isspace() of C takes for a blank. */
        private const val BLANKS = " \t\n\u000B\u000C\r"

        /** Whether [path] has the name of a property file. A name that init does not read today is one too: another init could. */
        fun isOne(path: String): Boolean = path.substringAfterLast('/').let { it.endsWith(".prop") || it == "prop.default" }

        /** The line [raw] without its end, null if it says nothing. */
        fun line(number: Int, raw: String): PropertyLine? {
            val text = blankless(raw)
            if (text.isEmpty() || text.startsWith("#")) return null
            if (text.startsWith(IMPORT)) return PropertyLine(number, text, "", null, blankless(text.removePrefix(IMPORT)).substringBefore(' '))
            val at = text.indexOf('=')
            return if (at < 0) PropertyLine(number, text, text, null) else PropertyLine(number, text, blankless(text.substring(0, at)), blankless(text.substring(at + 1)))
        }

        fun read(bytes: ByteArray): PropertyFile {
            val text = bytes.decodeToString()
            // init reads a text of C: it ends at the first NUL, and the line that has it is lost too.
            val end = text.indexOf('\u0000')
            val read = if (end < 0) text else text.substring(0, text.lastIndexOf('\n', end) + 1)
            return PropertyFile(read.split('\n').mapIndexedNotNull { index, raw -> line(index + 1, raw) })
        }

        /** The file [bytes] with [value] in every line about [key], and a line for it at the end if there is none and it is [needed]. Nothing else in the file changes. */
        fun with(bytes: ByteArray, key: String, value: String, needed: Boolean): ByteArray {
            // One character for each byte, so nothing else in the file can change.
            val lines = String(bytes, Charsets.ISO_8859_1).split('\n').toMutableList()
            val said = read(bytes).lines.filter { it.key == key }
            for (one in said) if (one.value != value) lines[one.number - 1] = "$key=$value"
            if (needed && said.isEmpty()) {
                if (lines.last().isEmpty()) lines.removeLast()
                lines += listOf("$key=$value", "")
            }
            return lines.joinToString("\n").toByteArray(Charsets.ISO_8859_1)
        }

        private fun blankless(text: String) = text.trim { it in BLANKS }
    }
}
