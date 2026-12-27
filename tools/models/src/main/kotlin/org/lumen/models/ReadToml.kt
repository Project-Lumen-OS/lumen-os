// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable

/**
 * The TOML of the file [path], read by tomlj. That reads on behind a fault and keeps what it has understood, so every file is read through here: a description of a model that was read half would plan
 * the wrong image.
 */
fun readToml(text: String, path: String): TomlTable = Toml.parse(text).also { read ->
    read.errors().firstOrNull()?.let { throw IllegalArgumentException("$path:${it.position().line()}: ${it.message}") }
}

/** Null without the key, and for a value of another kind. */
fun TomlTable.text(key: String): String? = this[listOf(key)] as? String
/** The same for a list in which everything is a text. */
fun TomlTable.texts(key: String): List<String>? = (this[listOf(key)] as? TomlArray)?.toList()?.let { all -> all.filterIsInstance<String>().takeIf { it.size == all.size } }
/** Every `[[key]]`. */
fun TomlTable.rows(key: String): List<TomlTable> = (this[listOf(key)] as? TomlArray)?.toList().orEmpty().filterIsInstance<TomlTable>()

private val blanks = Regex("\\s+")

/** The words of [text], whatever blanks stand between them. Many keys have a list in this form. */
fun words(text: String): List<String> = text.split(blanks).filter { it.isNotEmpty() }
