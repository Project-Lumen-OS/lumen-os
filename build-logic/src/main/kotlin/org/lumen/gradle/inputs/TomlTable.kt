// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import org.gradle.api.GradleException

/** One table of a TOML file of this repository as far as it has lines like `key = 'text'`. Everything else is left out. */
object TomlTable {
    private val HEAD = Regex("\\[([^\\[\\]]+)]\\s*(?:#.*)?")
    private val LINE = Regex("([A-Za-z0-9_-]+)\\s*=\\s*(?:'([^']*)'|\"([^\"\\\\]*)\")\\s*(?:#.*)?")

    /** The keys of [table] in their order, null if the file has no such table. */
    fun read(text: String, table: String): Map<String, String>? {
        var here = false
        var found: LinkedHashMap<String, String>? = null
        for (line in text.lines().map { it.trim() }) {
            HEAD.matchEntire(line)?.let {
                here = it.groupValues[1].trim() == table
                if (here) {
                    if (found != null) throw GradleException("the table [$table] is there twice")
                    found = LinkedHashMap()
                }
            }
            if (!here) continue
            val (key, single, double) = LINE.matchEntire(line)?.destructured ?: continue
            if (found!!.put(key, single + double) != null) throw GradleException("[$table] has $key twice")
        }
        return found
    }
}
