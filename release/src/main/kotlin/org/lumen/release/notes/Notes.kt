// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.pretty
import org.lumen.models.Mark
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.Verdict
import org.lumen.models.readToml
import org.lumen.models.rows
import org.lumen.models.text
import org.lumen.models.texts
import org.lumen.models.words
import org.lumen.release.Guides
import org.lumen.release.NextRelease
import org.lumen.release.Wave
import org.lumen.release.Way
import org.lumen.release.day
import org.lumen.release.stockOrder
import org.tomlj.TomlTable

/**
 * One sentence or two about a change, for somebody with a remote in the hand. [models] are told it if their last beta is older than [day], and with [had] only if that beta is
 * not older than this one: it had what the note changes. [whole] is the one model that the note is about if it is about nobody else, and [from] are the files of changes/ that it tells about.
 */
class Note(val id: String, val day: LocalDate, val models: Set<String>, val whole: String?, val had: LocalDate?, val way: Way?, val from: List<String>, val text: Map<Language, String>, val short: Map<Language, String>?) {
    /** The same one, but younger. */
    fun since(day: LocalDate) = Note(id, day, models, whole, had, way, from, text, short)

    /** A first beta has nothing to compare with. It says what is inside, and what is told about this model alone. */
    fun isNewFor(release: NextRelease): Boolean = (way == null || way == release.way) &&
        if (release.day == null) whole == release.model else release.model in models && day > release.day && (had == null || had <= release.day)

    /** Whether a first beta has what this tells about, though nobody can call it new there. */
    fun isIn(release: NextRelease): Boolean = release.day == null && release.model in models && (way == null || way == release.way)
}

/**
 * What the next releases tell their users, out of the one source [FILE], whose head has the words: the page of a release on GitHub, and the few words that the updater shows.
 * [wave] says which releases there are.
 */
class Notes private constructor(private val models: Models, private val wave: Wave, private val guides: Guides, private val families: Map<String, List<String>>, private val untold: Set<String>, private val notes: List<Note>) {
    fun of(release: NextRelease): List<Note> = notes.filter { it.isNewFor(release) }
    /** The same, and for a first beta also what it has though nobody can call it new there. For a text about several releases, see [Parts]. */
    fun has(release: NextRelease): List<Note> = notes.filter { it.isNewFor(release) || it.isIn(release) }

    /** The page of the release: Russian, a line, English. */
    fun page(release: NextRelease): String = "${page(release, Language.RU)}\n\n---\n\n${page(release, Language.EN)}\n"

    private fun page(release: NextRelease, language: Language): String {
        val model = models[release.model]
        val maker = model.name.substringBefore(' ')
        val own = of(release).map { "* ${it.text.getValue(language)}" }
        val open = if (model[Model.INSTALLER, "status"] == "supported") model.release.install.filter { it.verdict != Verdict.REFUSE } else emptyList()
        val (start, install) = listOf(open.map { it.stock }.ifEmpty { model.stocks }, open.filter { it.verdict == Verdict.LIVE }.map { it.stock })
        fun stocks(all: List<String>) = all.distinct().sortedWith(stockOrder).map { it.uppercase() }.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + language.or + it.last() }
        val head = language.title(release.next.number, model.label(), release.way) + "\n\n" +
            if (release.way == Way.LIVE) "${language.liveAlone} ${language.starts(stocks(start))}" else "${language.update}\n\n${language.starts(stocks(start))} ${language.installs(stocks(install))}"
        val news = if (release.last == null) listOf(language.first) + language.inside.map { "* $it" } + own else listOf(language.newSince(release.last)) + own
        return "$head\n\n${language.app(APP)}\n\n${news.joinToString("\n")}\n\n${language.tested}\n\n${language.guide(guides.address(model, language.name.lowercase()))}".replace("{maker}", maker)
    }

    /** What the update screen shows in each language: one line. */
    fun updater(release: NextRelease): Map<Language, String> = Language.entries.associateWith { language ->
        (listOf(language.version(release.next)) + of(release).mapNotNull { it.short?.get(language) } + language.whole).joinToString(" ")
    }

    /** The same as a file, out of which the channels of the updates take their words. */
    fun changelog(release: NextRelease): String = jsonObject(updater(release).mapKeys { it.key.name.lowercase() }).pretty(1) + "\n"

    /** What is left of [source] when everybody has been told, and the files of changes/ that are done with. */
    class Told(val files: Set<String>, val source: String)

    /**
     * Takes out of [source] what has nothing new for anybody any more once [next] are the next releases, and names the files among [changed] that nothing speaks of any more. [released] has the ids of the
     * notes that the last release of a model was made with. A note that has come on the day of that release and after its commit was told to nobody, so it gets the day after.
     */
    fun told(source: String, changed: Set<String>, next: List<NextRelease>, released: Map<String, Set<String>>): Told {
        val late = notes.mapNotNull { note ->
            next.filter { row -> row.day != null && row.model in note.models && note.day <= row.day && released[row.model]?.contains(note.id) == false && (note.way == null || note.way == row.way) }.maxOfOrNull { it.day!! }?.let { note.id to it.plusDays(1) }
        }.toMap()
        val (left, gone) = notes.map { note -> late[note.id]?.let(note::since) ?: note }.partition { note -> next.any(note::isNewFor) }
        val done = changed - left.flatMap { it.from }.toSet()
        val ids = gone.map { it.id }.toSet()
        val text = source.split(Regex("(?m)^(?=\\[\\[note]]$)")).joinToString("") { block ->
            val id = ID.find(block)?.groupValues?.get(1).takeIf { block.startsWith("[[note]]") }
            // What stands behind a note and before the next one stays, such as a heading.
            if (id in ids) block.lines().dropWhile { it.isNotBlank() && !it.startsWith("#") }.dropWhile { it.isBlank() }.joinToString("\n")
            else late[id]?.let { DAY.replaceFirst(block, "day = \"$it\"") } ?: block
        }
        return Told(done, text.lines().filterNot { line -> LEFT.matchEntire(line)?.let { it.groupValues[1] in done } == true }.joinToString("\n"))
    }

    /** What is wrong with the source as a whole. [changed] are the names of the files in changes/. A model with nothing new is none of it: that is how each one stands behind its release, see [News]. */
    fun problems(changed: Set<String>): List<String> {
        val told = notes.flatMap { it.from }.toSet()
        return wave.rows.map { it.model to families.values.sumOf { all -> all.count { one -> one == it.model } } }.filter { it.second != 1 }.map { (model, times) -> "[families]: $model is there $times times" } +
            (changed - told - untold).sorted().map { "changes/$it is in no note and not in [$UNTOLD]" } +
            ((told + untold) - changed).sorted().map { "there is no changes/$it" } +
            (told intersect untold).sorted().map { "changes/$it is told and left out" } +
            wave.rows.filter { it.next.mark != Mark.BETA }.map { "${it.model}: ${it.next} is no beta, and nobody has written what the page of another release says" } +
            wave.rows.filter { it.way == Way.OTA }.flatMap { release -> updater(release).values.filter { it.length >= ROOM }.map { "${release.model}: the words for the updater have ${it.length} characters, and there is room for $ROOM" } }
    }

    companion object {
        const val FILE = "changes/notes.toml"
        private const val UNTOLD = "left_out"
        /** Characters on the update screen. */
        private const val ROOM = 1400
        /** The ids of the notes in [source], whatever else stands there: it may be from an older commit with other models. */
        fun ids(source: String): Set<String> = source.split(Regex("(?m)^\\[\\[note]]$")).drop(1).mapNotNull { ID.find(it)?.groupValues?.get(1) }.toSet()
        /** The words of the checkout [root]. */
        fun of(root: Path, models: Models = Models.of(root), wave: Wave = Wave.read(Files.readString(root.resolve(Wave.FILE)))): Notes = read(Files.readString(root.resolve(FILE)), models, wave, Guides.of(root))

        /** Where everybody gets the app Lumen OS Live. */
        const val APP = "https://github.com/Project-Lumen-OS/lumen-installer/releases/latest"
        private val ID = Regex("(?m)^id = \"([^\"]+)\"$")
        private val DAY = Regex("(?m)^day = \"[^\"]+\"$")
        private val LEFT = Regex("\"([^\"]+[.]md)\" = \".*\"")
        private val keys = setOf("id", "day", "for", "had", "way", "from", "en", "ru", "short")
        private val cyrillic = Regex("[а-яё]")

        /** Refuses a note that a reader would stumble over. */
        fun read(source: String, models: Models, wave: Wave, guides: Guides): Notes {
            val said = readToml(source, FILE)
            fun table(name: String) = said[listOf(name)] as? TomlTable
            /** Null without the key. */
            fun TomlTable.said(key: String, what: String): String? = if (key !in keySet()) null else text(key) ?: throw IllegalArgumentException("$what is a text")
            val families = table("families")?.let { all -> all.keySet().associateWith { name -> words(all.said(name, "[families] $name")!!) } }.orEmpty()
            val ids = HashSet<String>()
            val notes = said.rows("note").map { row ->
                val id = row.said("id", "id") ?: throw IllegalArgumentException("$FILE: a note without an id")
                fun sound(ok: Boolean, why: String) = require(ok) { "$FILE: the note $id: $why" }
                sound(ids.add(id), "there are two of it")
                sound((row.keySet() - keys).isEmpty(), "no other key than ${keys.joinToString(" ")}")
                fun find(key: String) = row.said(key, "$FILE: the note $id: $key")
                fun need(key: String) = find(key) ?: throw IllegalArgumentException("$FILE: the note $id has no $key")
                val whom = words(need("for"))
                val told = LinkedHashSet<String>()
                for (word in whom) {
                    val name = word.removePrefix("-")
                    val named = if (word == "all") families.values.flatten() else families[name] ?: listOf(name).also { sound(families.values.any { all -> name in all }, "$name is no family and no model") }
                    if (word.startsWith("-")) told -= named.toSet() else told += named
                }
                val short = row.texts("short")
                sound(("short" in row.keySet()) == (short != null) && short?.size in setOf(null, 2), "short has the English words and the Russian ones")
                val text = mapOf(Language.EN to need("en"), Language.RU to need("ru"))
                for (line in text.values + short.orEmpty()) sound(line.endsWith(".") && '\u2014' !in line && '\u2013' !in line, "one line that ends with a full stop, without a dash as punctuation: ${line.take(60)}")
                sound(cyrillic in text.getValue(Language.RU) && cyrillic !in text.getValue(Language.EN), "en is English and ru is Russian")
                Note(id, day("$FILE: the note $id: day", need("day")), told, families[whom.singleOrNull()]?.singleOrNull(), find("had")?.let { day("$FILE: the note $id: had", it) },
                    find("way")?.let { way -> requireNotNull(Way.entries.singleOrNull { it.name.lowercase() == way }) { "$FILE: the note $id: way is ota or live" } }, words(find("from").orEmpty()),
                    text, short?.let { mapOf(Language.EN to it[0], Language.RU to it[1]) })
            }
            return Notes(models, wave, guides, families, table(UNTOLD)?.keySet().orEmpty(), notes)
        }
    }
}
