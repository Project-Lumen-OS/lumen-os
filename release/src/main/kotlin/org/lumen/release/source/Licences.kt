// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.source

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Toml
import org.lumen.models.TomlValue
import org.lumen.release.Refused
import org.lumen.release.need

/**
 * Whose licence each file of the repository has. LICENSES/parts.toml says which ones somebody else has written, and everything that it does not know is our own and says so at its top.
 * THIRD_PARTY_NOTICES.md is made of that table and of the files that are there.
 */
class Licences(private val root: Path) {
    /** A part that somebody else has written. */
    private class Part(val name: String, val licence: String, val holder: String, val source: String, val text: String, val what: String, val paths: List<Regex>, val said: Pair<Regex, Regex>?, val inside: List<String>)

    private val table = Toml.parse(Files.readString(root.resolve(TABLE)), TABLE, lists = true)
    private fun Map<String, TomlValue>.text(key: String) = (this[key] as? TomlValue.Str)?.value ?: throw Refused("$TABLE: a row without $key")
    private fun Map<String, TomlValue>.list(key: String) = (this[key] as? TomlValue.Strings)?.items.orEmpty()
    /** What the image has beside this repository, a line for each. */
    private val shipped = table.top.list("shipped")
    private val parts = table.rows["part"].orEmpty().map { row ->
        Part(row.text("name"), row.text("licence"), row.text("holder"), row.text("source"), row.text("text"), row.text("what"), row.list("paths").map(::Regex), row.list("said").takeIf { it.isNotEmpty() }?.let { (path, words) -> Regex(path) to Regex(words) }, row.list("inside"))
    }
    /** Who gives the licence, out of the line of NOTICE that has to go along with every copy. */
    private val holder = root.resolve("NOTICE").takeIf(Files::isRegularFile)?.let(Files::readAllLines).orEmpty().firstNotNullOfOrNull { Regex("Required Notice: Copyright \\(c\\) \\d{4} (.+) \\(https://\\S+\\)").matchEntire(it)?.groupValues?.get(1) }

    private fun part(name: String, head: String): Part? = parts.firstOrNull { part -> part.paths.any { it.containsMatchIn(name) } } ?: parts.firstOrNull { part -> part.said?.let { (path, words) -> path.containsMatchIn(name) && words.containsMatchIn(head) } == true }

    /** What is wrong with the licence that the file [name] names. */
    fun wrong(name: String, bytes: ByteArray): List<String> {
        if (plumbing.matches(name)) return emptyList()
        val text = bytes.toString(Charsets.ISO_8859_1)
        val head = text.take(HEAD)
        val said = licence.findAll(head).map { it.groupValues[1] }.toList()
        val part = part(name, head)
        val wrong = mutableListOf<String>()
        if (part != null) { if (said.any { "PolyForm" in it } || "PolyForm" in head) wrong += "it belongs to ${part.name}, ${part.licence}, and carries ours" }
        else {
            if (name.substringAfterLast('/').substringAfterLast('.', "").lowercase() in sources && OWN !in said) wrong += "a source of ours without the line SPDX-License-Identifier: $OWN at its top. A file of somebody else needs a row in $TABLE"
            said.firstOrNull { it != OWN }?.let { wrong += "a file of ours that names $it" }
            if (apache.containsMatchIn(head)) wrong += "a file of ours that still speaks of the Apache License"
        }
        return wrong
    }

    /** [bytes] without the name that is meant to stand in this file: the holder in the notices and in the licence chapter of a README. */
    fun withoutNames(name: String, bytes: ByteArray): ByteArray {
        val own = holder ?: return bytes
        val text = bytes.toString(Charsets.ISO_8859_1)
        val clean = if (name in notices) text.replace(own, "")
            else if (name.substringAfterLast('/') in readmes) chapter.replace(text) { it.value.replace(own, "") } else return bytes
        return clean.toByteArray(Charsets.ISO_8859_1)
    }

    /** What the repository lacks beside its files, and a list of the others that is not made of what is there now. */
    fun missing(): List<String> = buildList {
        fun file(name: String) = root.resolve(name).takeIf(Files::isRegularFile)?.let(Files::readString)
        if (file("LICENSE")?.startsWith("# $TITLE") != true) add("LICENSE: it is not the $TITLE")
        if (holder == null) add("NOTICE: no line \"Required Notice: Copyright (c) <year> <name> (<address>)\"")
        for (name in listOf("TRADEMARKS.md", "LICENSES/Apache-2.0.txt", "LICENSES/ISC-Lucide.txt")) if (file(name) == null) add("$name: missing")
        if (holder != null && file(THIRD) != notices()) add("$THIRD: a part of others has come or gone. ./gradlew notices writes it anew")
    }

    fun write() { Files.writeString(root.resolve(THIRD), notices()) }

    private fun notices(): String {
        val names = Git(root).run("ls-files", "-z", "--cached", "--others", "--exclude-standard").decodeToString().split('\u0000').filter { it.isNotEmpty() && Files.isRegularFile(root.resolve(it)) && !Files.isSymbolicLink(root.resolve(it)) && !plumbing.matches(it) }.toSortedSet()
        /** One line for the folder of each app or module. */
        val folders = names.groupBy { name -> part(name, Files.newInputStream(root.resolve(name)).use { it.readNBytes(HEAD) }.toString(Charsets.ISO_8859_1)) }.mapValues { (_, all) -> all.map { it.substringBeforeLast('/', "").split('/').take(3).joinToString("/").ifEmpty { "." } }.toSortedSet() }
        val lines = mutableListOf("# Third-party notices", "",
            "Lumen OS is the work of ${holder ?: throw Refused("NOTICE does not say who gives the licence")}, licensed under the $TITLE (LICENSE), except the parts below.",
            "They were written by other people and keep their own licences: nothing here relicenses them. A",
            "file that mixes upstream code with our changes stays under the upstream licence. $TABLE says",
            "which files these are, and `./gradlew guardSource` asks whether none of them carries the Lumen licence.", "")
        for (part in parts) folders[part]?.let { all ->
            lines += listOf("## ${part.name}", "", "- Licence: ${part.licence}${if (part.text.isEmpty()) "" else " (${part.text})"}", "- Copyright: ${part.holder}", "- Source: ${part.source}", "- What: ${part.what}", "- Files:")
            lines += all.map { "  - `$it/`" } + ""
        }
        lines += listOf("## Inside own files", "")
        for (part in parts) part.inside.filter { Files.isRegularFile(root.resolve(it)) }.ifEmpty { null }?.let { all -> lines += "- Something of ${part.name} (${part.licence}, ${part.text}) is written out in these own files and stays under its licence: ${all.joinToString(", ") { "`$it`" }}." }
        return (lines + listOf("", "## Not in this repository, shipped with the system image", "") + shipped.map { "- $it" }).joinToString("") { "$it\n" }
    }

    private companion object {
        const val TABLE = "LICENSES/parts.toml"
        const val THIRD = "THIRD_PARTY_NOTICES.md"
        const val OWN = "LicenseRef-PolyForm-Noncommercial-1.0.0"
        const val TITLE = "PolyForm Noncommercial License 1.0.0"
        /** A header stands in the first lines. */
        const val HEAD = 4096
        /** The licence files themselves and what only GitHub and git read. */
        val plumbing = Regex("LICENSE|NOTICE|THIRD_PARTY_NOTICES\\.md|TRADEMARKS\\.md|LICENSES/.*|README(?:\\.ru)?\\.md|CHANGELOG\\.md|\\.git[^/]*|\\.github/.*|\\.githooks/.*")
        val sources = setOf("java", "kt", "c", "cc", "cpp", "h", "js", "mjs", "swift", "frag", "vert", "py", "sh", "rc", "mk", "ps1")
        /** The full stop behind a name ends the sentence and is no part of it. */
        val licence = Regex("SPDX-License-Identifier:[ \\t]*([A-Za-z0-9.+-]*[A-Za-z0-9+-](?:[ \\t]+(?:AND|OR|WITH)[ \\t]+[A-Za-z0-9.+-]*[A-Za-z0-9+-])*)")
        val apache = Regex("Licensed under the Apache License,? Version 2\\.0")
        val notices = setOf("NOTICE", "TRADEMARKS.md", THIRD, TABLE)
        val readmes = setOf("README.md", "README.ru.md")
        val chapter = Regex("<!-- licence:begin -->.*?<!-- licence:end -->", RegexOption.DOT_MATCHES_ALL)
    }
}
