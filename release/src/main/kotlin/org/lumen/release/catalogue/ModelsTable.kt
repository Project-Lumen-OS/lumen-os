// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import org.lumen.imageplan.flag
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.models.InstallFlow
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.release.Guides
import org.lumen.release.ReleaseTags
import org.lumen.release.publish.HubRelease

/**
 * The table of the projectors in the READMEs and in the overview of the guides, between `<!-- models:install:begin -->` and `<!-- models:end -->`. The README of Lumen OS Live, in a
 * repository of its own, has the one of the kind `installer`. It says what somebody can do with a projector today, so it is made of the list of Lumen OS Live and of the releases.
 */
class ModelsTable(private val models: Models, private val guides: Guides) {
    /** What can be done with a projector, the most first. */
    enum class Use {
        INSTALL,
        /** No way is open yet, whatever the lists have of earlier releases. */
        PREPARED,
        LIVE
    }

    data class Line(val name: String, val codes: List<String>, val use: Use, val stable: Boolean, val guide: String?)

    /** The [list] is the one for the newest apps. */
    fun lines(list: JsonObject, releases: List<HubRelease>): List<Line> {
        val offered = list.tables("models").associateBy { it.text("model") }
        val tags = ReleaseTags(models.built)
        val stable = releases.filter { !it.draft && !it.beta }.mapNotNull { tags.of(it.tag)?.model }.toSet()
        return models.built.flatMap { model -> model.editions(offered.keys).map { (name, codes) ->
            val rows = codes.map(offered::getValue)
            val use = when {
                model.flow == InstallFlow.NONE || model[Model.INSTALLER, "status"] == "not_yet" -> Use.PREPARED
                rows.any { row -> row.tables("stock").any { it.flag("install") } } -> Use.INSTALL
                else -> Use.LIVE
            }
            // The guides are about the projectors of XGIMI.
            Line(name, codes, use, model in stable, if (name.startsWith("XGIMI ")) guides.of(model) else null)
        } }.sortedWith(compareBy({ it.use }, { !it.stable }, { it.name }, { it.codes.joinToString(", ") }))
    }

    /** The file [name] with a new table in place of the one in its [text]. */
    fun renew(name: String, text: String, lines: List<Line>): String {
        val blocks = block.findAll(text).toList()
        require(blocks.size == 1) { "$name has no table of the models, or more than one" }
        val (begin, kind, end) = blocks.single().destructured
        val words = if (name.endsWith("ru.md")) RUSSIAN else ENGLISH
        // The overview lies beside the guides, and a README has the way there.
        val folder = if (name.substringAfterLast('/').startsWith("README")) "${Guides.FOLDER}/" else ""
        return text.replaceRange(blocks.single().range, "$begin\n${if (kind == "install") guided(lines, words, folder) else short(lines, words)}\n$end")
    }

    private fun guided(lines: List<Line>, words: Words, folder: String) = table(words.install, lines.map { line ->
        // A model without a guide of its own has the overview, which does not name itself.
        val page = line.guide?.let { "$folder$it/${words.language}.md" } ?: "$folder${words.language}.md".takeIf { folder.isNotEmpty() }
        listOf(line.name, line.codes.joinToString(", "), words.uses.getValue(line.use) + if (line.stable || line.use == Use.PREPARED) "" else ", ${words.beta}", page?.let { "[${words.guide}]($it)" }.orEmpty())
    })

    private fun short(lines: List<Line>, words: Words) = table(words.installer, lines.map { listOf(it.name, it.codes.joinToString(", "), words.uses.getValue(it.use)) })

    private fun table(head: List<String>, rows: List<List<String>>) = (listOf(head).map(::row) + ("|" + "---|".repeat(head.size)) + rows.map(::row)).joinToString("\n")
    private fun row(cells: List<String>) = cells.joinToString(" | ", "| ", " |")

    private class Words(val language: String, val install: List<String>, val installer: List<String>, val uses: Map<Use, String>, val beta: String, val guide: String)

    companion object {
        /** The files of this repository that have the table. */
        val files = listOf("README.md", "README.ru.md", "${Guides.FOLDER}/en.md", "${Guides.FOLDER}/ru.md")
        private val block = Regex("(<!-- models:(install|installer):begin -->)\n.*?\n(<!-- models:end -->)", RegexOption.DOT_MATCHES_ALL)
        private val ENGLISH = Words("en", listOf("Projector", "Model code", "What you can do", "Guide"), listOf("Projector", "Model code", "What Lumen OS Live offers"),
            mapOf(Use.INSTALL to "Lumen OS Live, Install Lumen OS permanently", Use.PREPARED to "Installation through Lumen OS Live is being prepared", Use.LIVE to "Lumen OS Live only"), "beta", "guide")
        private val RUSSIAN = Words("ru", listOf("Проектор", "Код модели", "Что можно", "Инструкция"), listOf("Проектор", "Код модели", "Что предлагает Lumen OS Live"),
            mapOf(Use.INSTALL to "Lumen OS Live, Установить Lumen OS насовсем", Use.PREPARED to "Установка через Lumen OS Live готовится", Use.LIVE to "только Lumen OS Live"), "бета", "инструкция")
    }
}
