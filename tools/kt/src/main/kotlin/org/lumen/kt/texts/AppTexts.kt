// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.Tree
import org.lumen.kt.UsageError
import org.w3c.dom.Element
import org.xml.sax.SAXException

/**
 * kt texts: every text that people read is there in every language, and all of them speak in one voice.
 *
 *   kt texts [--root DIR] check     the guard (part of ./gradlew guards)
 *   kt texts [--root DIR] list      the English texts that stand in several places with other translations, for somebody who wants to agree on one
 *
 * A translation lies beside its English text and nowhere else: res/values/FILE.xml is the English, res/values-<language>/FILE.xml has the same names in that language. A text
 * that several places show stands once in apps/core/lumen-common-strings, and a place names it in values/ alone: `<string name="mine">@string/lumen_x</string>`.
 *
 * [Languages] asks whether the languages are complete, [Wording] how the texts are written, and [Copies] whether one of them stands twice. [Documents] asks the documents of the tree whether the files
 * and tasks that they name are there. What they know of words and of the
 * files that are not ours is data: tools/i18n/names.txt and tools/i18n/rules.tsv.
 */
object AppTexts {
    const val USAGE = "usage: kt texts [--root DIR] (check | list)"

    fun main(args: List<String>, io: Io): Int {
        val root = when {
            args.size == 1 -> Kt.defaultRoot()
            args.size == 3 && args[0] == "--root" -> File(args[1])
            else -> throw UsageError(USAGE, "one command")
        }
        return when (args.last()) {
            "check" -> {
                val (inApps, count) = check(root)
                val found = inApps + Documents.of(root, TextRules.read(root)).faults()
                found.forEach(io.out::println)
                io.out.println("texts: $count English texts, ${if (found.isEmpty()) "every language complete, and what the documents name is there" else "${found.size} findings"}")
                if (found.isEmpty()) 0 else 1
            }
            "list" -> 0.also { Copies(TextTree.read(root), TextRules.read(root)).others().forEach(io.out::println) }
            else -> throw UsageError(USAGE, "unknown command ${args.last()}")
        }
    }

    /** What is wrong, and how many English texts there are. */
    fun check(root: File): Pair<List<String>, Int> {
        val (files, rules) = TextTree.read(root) to TextRules.read(root)
        val count = files.filter { it.english && it.path !in rules.foreign }.sumOf { it.own.size }
        if (count == 0) throw ToolError("no texts in $root")
        return Languages(files, rules).faults() + Wording(rules).faults(files) + Copies(files, rules).faults() to count
    }
}

/** One text in one language. [forms] has the one text under "", the items of a plural by their quantity or those of a list by their number. */
class AppText(val name: String, val forms: Map<String, String>, val fixed: Boolean) {
    /** The text that this one stands for. */
    val alias: String? = forms[""]?.let { alone.matchEntire(it.trim())?.groupValues?.get(1) }

    private companion object { val alone = Regex("@string/(\\w+)") }
}

/** One file with texts: [folder] is its res directory, [language] the end of values-<language>, empty for the English. */
class TextFile(val folder: String, val language: String, val name: String, val texts: Map<String, AppText>) {
    val english get() = language.isEmpty()
    val path get() = "$folder/values${if (english) "" else "-$language"}/$name"
    /** Those that this file itself says in its language. */
    val own: Map<String, AppText> = texts.filterValues { !it.fixed && it.alias == null }
}

object TextTree {
    val ROOTS = listOf("apps", "vendors", "devices", "platform")
    private val outside = setOf("build", "out", "test", "tests", ".git", "sdk", "third_party")

    fun read(root: File): List<TextFile> = ROOTS.flatMap { top -> Tree.walk(File(root, top)).filter { (dir, _, _) -> dir.name.startsWith("values") && dir.parentFile.name == "res" }.flatMap { (dir, _, names) ->
        names.filter { it.endsWith(".xml") }.map { name -> TextFile(dir.parentFile.relativeTo(root).invariantSeparatorsPath, dir.name.removePrefix("values").removePrefix("-"), name, texts(File(dir, name))) }
    }.toList() }.filter { file -> file.folder.split('/').none { it in outside } }

    private fun texts(file: File): Map<String, AppText> {
        val top = try { DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }.newDocumentBuilder().apply { setErrorHandler(null) }.parse(file).documentElement }
            catch (wrong: SAXException) { throw ToolError("$file: ${wrong.message}") }
        return top.elements().mapNotNull { one ->
            val forms = when (one.tagName) {
                "string" -> mapOf("" to one.textContent)
                "plurals", "string-array" -> one.elements().withIndex().associate { (at, item) -> item.getAttribute("quantity").ifEmpty { "$at" } to item.textContent }
                else -> return@mapNotNull null
            }
            AppText(one.getAttribute("name"), forms, one.getAttribute("translatable") == "false")
        }.associateBy { it.name }
    }

    private fun Element.elements(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
}

/** What tools/i18n says about words: [names] keep their capitals, [spelling] has the American form of a British word, [jargon] is what nobody shall read on a screen. */
class TextRules(names: List<String>, rows: List<List<String>>) {
    init { rows.firstOrNull { it.size != 3 || it[0] !in KINDS }?.let { throw ToolError("$RULES: \"${it.joinToString(" ")}\" is no row of ${KINDS.joinToString(", ")} with three cells") } }

    /** Names of one word and abbreviations. */
    val names = names.filter { ' ' !in it }.toSet()
    /** Names of several words, the longest first. */
    val phrases = names.filter { ' ' in it }.sortedByDescending { it.length }
    val spelling = of(rows, "spelling").associate { it[1] to it[2] }
    val jargon = of(rows, "jargon").map { Regex("(?iU)${it[1]}") to it[2] }
    /** Files of other projects with languages and words of their own. */
    val foreign = of(rows, "foreign").map { it[1] }.toSet()
    /** Folders of the apps that take no shared module with texts. */
    val alone = of(rows, "alone").map { it[1] }.toSet()
    /** Paths that a document invents to show something. */
    val examples = of(rows, "example").map { it[1] }.toSet()

    private fun of(rows: List<List<String>>, kind: String) = rows.filter { it[0] == kind }

    companion object {
        const val NAMES = "tools/i18n/names.txt"
        const val RULES = "tools/i18n/rules.tsv"
        private val KINDS = listOf("spelling", "jargon", "foreign", "alone", "example")

        fun read(root: File): TextRules {
            fun lines(name: String) = File(root, name).takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() && !it.startsWith("#") } ?: throw ToolError("$name is missing")
            return TextRules(lines(NAMES).map { it.substringBefore("\t#").trim() }, lines(RULES).map { it.split('\t') })
        }
    }
}
