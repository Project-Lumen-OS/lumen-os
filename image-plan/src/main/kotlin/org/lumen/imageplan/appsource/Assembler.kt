// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.imageplan.ProjectorMenu
import org.lumen.imageplan.UpdaterTargetRenderer
import org.lumen.imageplan.digest

/** One file of an app. [origin] says where it is from, in the words of the checkout. */
internal class Taken(val origin: String, read: () -> ByteArray) { val bytes by lazy(LazyThreadSafetyMode.NONE, read) }

/** The files of an app by their names, and what somebody should look at although it stops nobody. */
internal class SourceTree(val files: Map<String, Taken>, val notes: List<String>)

/**
 * Puts the files of an app together as its recipe says. The parts give their files, then `drop` takes some away, `patch` changes some, and the
 * files of `top` win. What nobody has said on purpose is refused, and all that is wrong is named at once.
 */
internal class Assembler(private val checkout: Checkout, private val folders: ModelFolders) {
    /** With [strict] a note is a refusal, as for a release. */
    fun assemble(recipe: Recipe, model: String?, strict: Boolean = false): SourceTree {
        val work = Work(recipe, model)
        val files = work.files()
        val problems = work.problems + if (strict) work.notes else emptyList()
        if (problems.isNotEmpty()) throw SourcesRefused(problems)
        return SourceTree(files, work.notes)
    }

    private inner class Work(private val recipe: Recipe, private val model: String?) {
        val problems = mutableListOf<String>()
        val notes = mutableListOf<String>()
        private val given = sortedMapOf<String, Taken>()
        private val skips = recipe.skips.map(::Pattern)
        /** Each module with the line that takes it. */
        private val modules = mutableListOf<Pair<String, AppModule>>()
        /** The module of each file that one has given. */
        private val closed = mutableMapOf<String, String>()
        private val features = mutableSetOf<String>()
        /** The files of the optional parts. */
        private val optional = mutableSetOf<String>()
        /** The rows of the menu that a feature is there for. */
        private val rows = sortedMapOf<String, MutableSet<String>>()

        fun files(): Map<String, Taken> {
            for (part in recipe.parts) tried(part.at) { take(part) }
            gameMenu()
            for (line in recipe.drops) drop(line)
            val patched = recipe.patches.mapNotNull { line -> tried(line.at) { patch(line) } }.toSet()
            val top = recipe.top?.let { line -> tried(line.at) { top(line, patched) } }.orEmpty()
            for (name in recipe.features - features) problems += "${recipe.path}: none of its folders has the feature $name"
            shown()
            val all = joined((given + top).toSortedMap()).filterKeys(::isProduct)
            if (problems.isEmpty() && MANIFEST !in all) problems += "${recipe.path}: the app has no $MANIFEST"
            val asked = all[MANIFEST]?.let { manifest -> permission.findAll(manifest.bytes.decodeToString()).map { it.groupValues[1] }.toSet() }.orEmpty()
            if (problems.isEmpty()) for ((at, module) in modules) for (needed in module.permissions - asked) problems += "$at: the module ${module.name} does nothing without the permission $needed, and $MANIFEST does not ask for it"
            if (problems.isEmpty() && modules.any { (_, module) -> module.components.isNotEmpty() }) all[MANIFEST]?.let { declared(AppManifest(MANIFEST, it.bytes)) }
            return all
        }

        /** A component of a module that the manifest does not have is never started, and one without its guard may be started by everybody. */
        private fun declared(manifest: AppManifest) {
            val there = manifest.components.associateBy { it.type }
            for ((at, module) in modules) for ((type, guard) in module.components) {
                val found = there[type]
                if (found == null) problems += "$at: the module ${module.name} does nothing without $type, and $MANIFEST does not declare it"
                else if (found.permission != guard) problems += "$at: $MANIFEST guards $type with ${found.permission ?: "no permission"}, and the module ${module.name} needs ${guard ?: "none"}"
            }
        }

        /** Null if [action] was refused. That is a problem of the recipe, and the others are looked for all the same. */
        private fun <T> tried(at: String, action: () -> T): T? = try { atLine(at, action) } catch (wrong: SourcesRefused) { problems += wrong.problems.map { if (it.startsWith(at)) it else "$at: $it" }; null }

        private fun give(at: String, name: String, file: Taken) {
            val other = given.putIfAbsent(name, file) ?: return
            problems += "$at: $name is given twice, from ${other.origin} and ${file.origin}"
        }

        private fun plain(name: String) = Taken(name) { checkout.bytes(name) }

        private fun take(part: Part) {
            when (part) {
                is Part.Folder -> for ((name, from) in chosen(part.from, listed(part), part.list)) give(part.at, name, plain(from))
                is Part.Optional -> for ((feature, files) in partsOf(checkout, part.from)) {
                    features += feature
                    if (feature in recipe.features) for ((name, from) in files) if (skips.none { it.skips(name) }) {
                        give(part.at, name, plain(from))
                        optional += name
                    }
                }
                is Part.Module -> {
                    val module = AppModule.read(checkout, part.from)
                    modules += part.at to module
                    for (needed in module.depends) if (recipe.parts.none { it is Part.Module && it.from.substringAfterLast('/') == needed }) problems += "${part.at}: the module ${module.name} needs $needed, which this recipe does not name"
                    val files = module.files(skips)
                    problems += module.faults(files)
                    for ((name, from) in files) {
                        give(part.at, name, plain(from))
                        closed[name] = part.from
                    }
                }
                is Part.Single -> give(part.at, part.to, if (checkout.isFile(part.from)) plain(part.from) else {
                    val words = folders.table(part.from).ifEmpty { refuse("no file ${part.from}") }
                    Taken(part.from) { words.entries.joinToString("") { (key, word) -> "$key=$word\n" }.encodeToByteArray() }
                })
                is Part.Menu -> ProjectorMenu.text(part.from, checkout::bytes).encodeToByteArray().let { give(part.at, part.to, Taken(part.from) { it }) }
                is Part.Made -> {
                    require(part.by == UPDATER_TARGET) { "no generator ${part.by}. There is $UPDATER_TARGET" }
                    val made = atLine(part.from) { UpdaterTargetRenderer.renderAdmitted(checkout.text(part.from), snapshots()) }
                    give(part.at, part.to, Taken(part.from) { made.encodeToByteArray() })
                }
            }
        }

        /** The game menu is a module with 4.5 MB of pictures. An app has it if the menu of its model shows it, and only then. */
        private fun gameMenu() {
            val module = recipe.parts.filterIsInstance<Part.Module>().firstOrNull { it.from.substringAfterLast('/') == GAME_MENU }
            val menu = recipe.parts.filterIsInstance<Part.Menu>().firstOrNull()
            val shown = if (menu == null) false else ProjectorMenu.hasGameMenu((given[menu.to] ?: return).bytes)
            if (menu != null && shown && module == null) problems += "${menu.at}: ${menu.from} has a game menu, and the recipe does not name the module $GAME_MENU"
            if (module != null && !shown) problems += "${module.at}: the module $GAME_MENU is for a model whose menu has a game menu"
        }

        /** An app has the parts of the rows that the menu of its model shows, and no other ones. A feature that serves no row is not asked here. */
        private fun shown() {
            val menu = recipe.parts.filterIsInstance<Part.Menu>().firstOrNull() ?: return
            val there = ProjectorMenu.rows((given[menu.to] ?: return).bytes)
            for ((name, own) in rows) {
                val shown = own.filter { it in there }
                if (shown.isNotEmpty() && name !in recipe.features) problems += "${menu.at}: ${menu.from} shows the row ${shown.first()}, and the recipe does not name the feature $name"
                if (shown.isEmpty() && name in recipe.features) problems += "${menu.at}: the feature $name is for a model whose menu shows ${own.joinToString(" or ")}, and ${menu.from} does not"
            }
        }

        /** The files with the manifest that the fragments of the optional parts belong to. */
        private fun joined(files: Map<String, Taken>): Map<String, Taken> {
            val fragments = files.filterKeys { it.startsWith(ManifestParts.PLACE) }
            val manifest = files[MANIFEST]
            if (fragments.isEmpty() || manifest == null) return files
            val made = tried(recipe.path) { ManifestParts.join(utf8(manifest.bytes), fragments.entries.associate { it.value.origin to utf8(it.value.bytes) }) } ?: return files
            return files - fragments.keys + (MANIFEST to Taken("${manifest.origin} with ${fragments.values.joinToString(", ") { it.origin }}") { made.encodeToByteArray() })
        }

        /** The files of a folder, or those of its list, by their names in the app. */
        private fun listed(part: Part.Folder): Map<String, String> {
            if (!checkout.isFolder(part.from)) refuse("no folder ${part.from}")
            val all = checkout.files(part.from)
            val names = part.list?.let { list -> checkout.lines(list).mapNotNull { line -> line.text.takeIf(all::containsKey).also { if (it == null) problems += "${line.at}: ${part.from} has no file ${line.text}" } }.toSet() }
            return all.filterKeys { name -> (names == null || name in names) && skips.none { it.skips(name) } }
        }

        /** [files] of [folder] without those of a feature that the recipe does not name. The table of the features is `<folder>.features`. A word `row:NAME` in it is a row of the menu. */
        private fun chosen(folder: String, files: Map<String, String>, list: String?): Map<String, String> {
            val table = "$folder.features".takeIf(checkout::isFile) ?: return files
            val all = checkout.files(folder).keys
            val patterns = checkout.lines(table).flatMap { line ->
                val words = line.words
                if (words.size < 2 || !Recipes.FEATURE.matches(words[0])) refuse("${line.at}: cannot read \"${line.text}\". A row is a feature and its files")
                features += words[0]
                val (shown, names) = words.drop(1).partition { it.startsWith(ROW) }
                if (shown.isNotEmpty()) rows.getOrPut(words[0]) { sortedSetOf() } += shown.map { it.removePrefix(ROW) }
                names.map { name -> Pattern(name).let { pattern ->
                    if (all.none(pattern::means)) problems += "${line.at}: $folder has no file $name"
                    words[0] to pattern
                } }
            }
            return files.filterKeys { name ->
                val own = patterns.filter { (_, pattern) -> pattern.means(name) }.map { it.first }.distinct()
                if (own.isEmpty()) return@filterKeys true
                optional += name
                if (own.size > 1) problems += "$table: $name belongs to ${own.joinToString(" and ")}, one is allowed"
                val wanted = own.first() in recipe.features
                if (!wanted && list != null) problems += "$list: names $name of the feature ${own.first()}, which the recipe does not name"
                wanted
            }
        }

        private fun drop(line: Line) {
            val gone = given.keys.filter(Pattern(line.text)::means)
            if (gone.isEmpty()) problems += "${line.at}: there is no ${line.text} to drop"
            for (name in gone) when (name) {
                in closed -> problems += "${line.at}: $name belongs to the module ${closed[name]}, and a module is taken as a whole"
                in optional -> problems += "${line.at}: $name belongs to a feature. Leave out its line feature instead"
                else -> given -= name
            }
        }

        /** The name of the file that it has changed. */
        private fun patch(line: Line): String {
            val diff = checkout.text(line.text)
            val name = ExactPatch.target(diff)
            val base = given[name] ?: refuse("${line.text} changes $name, which no part gives")
            val new = atLine(line.text) { ExactPatch.apply(utf8(base.bytes), diff) }
            given[checkNotNull(name)] = Taken("${base.origin} with ${line.text}") { new.encodeToByteArray() }
            return name
        }

        /** The files of the top folder. One that stands in front of another needs its row in the table of the deliberate copies of the model. */
        private fun top(line: Line, patched: Set<String>): Map<String, Taken> {
            if (!checkout.isFolder(line.text)) refuse("no folder ${line.text}")
            val forks = forks()
            return chosen(line.text, checkout.files(line.text).filterKeys { name -> skips.none { it.skips(name) } }, null).mapValues { (name, from) ->
                plain(from).also { file -> given[name]?.let { below ->
                    val row = forks.rows[from]
                    when {
                        name in patched -> problems += "$from stands in front of a file that a patch changes. Put the change into the patch"
                        name in closed -> problems += "$from stands in front of a file of the module ${closed[name]}. Change the module, or give this file another name"
                        file.bytes.contentEquals(below.bytes) -> if (!recipe.copies) problems += "$from is the same as ${below.origin}. Delete it"
                        row == null -> problems += "$from stands in front of ${below.origin}, and ${forks.table ?: "the model, which has no table forks,"} says nothing about it"
                        row.origin != below.origin -> problems += "${row.at}: $from is a copy of ${row.origin}, and it stands in front of ${below.origin}"
                        row.sha256 != digest(below.bytes) -> notes += "${row.at}: ${row.origin} has changed since $from was copied from it. Look at the change, take what belongs there too, then write its new SHA-256 ${digest(below.bytes)}"
                    }
                } }
            }
        }

        private fun forks(): Forks {
            val table = model?.let { folders.device(it, "forks") }?.takeIf { it != "none" } ?: return Forks(null, emptyMap())
            return Forks(table, checkout.text(table).lines().withIndex().filter { (_, text) -> text.isNotBlank() && !text.startsWith("#") }.associate { (index, text) ->
                val cells = text.split('\t')
                if (cells.size < 3) refuse("$table:${index + 1}: a row is the copy, its origin, the SHA-256 of the origin and a note")
                cells[0] to Fork(cells[1], cells[2], "$table:${index + 1}")
            })
        }
    }

    private class Fork(val origin: String, val sha256: String, val at: String)
    private class Forks(val table: String?, val rows: Map<String, Fork>)

    /** Of every model with updates: its name in them, and whether its vendor keeps the snapshots of an update compressed. */
    private fun snapshots(): List<UpdaterTargetRenderer.SnapshotFact> = checkout.entries("devices").map { "devices/$it" }.associateWith { folders.table("$it/ota.conf") }.filterValues { it.isNotEmpty() }.map { (model, ota) ->
        val (wire, compressed) = listOf("wire_id", "vabc").map { ota[it] ?: refuse("$model: the table ota has no $it") }
        UpdaterTargetRenderer.SnapshotFact(wire, compressed == "yes")
    }

    companion object {
        /** The one generator: the class Target of the updater, out of the data of a model. */
        private const val UPDATER_TARGET = "updater-target"
        private const val GAME_MENU = "lumen-gamemenu"
        /** The word of a table of features in front of a row of the menu. */
        const val ROW = "row:"
        private const val MANIFEST = "AndroidManifest.xml"
        private val permission = Regex("<uses-permission\\s[^>]*android:name=\"android\\.permission\\.([A-Z0-9_]+)\"")
        private val single = setOf(MANIFEST, "R_EXTRA_PACKAGES")
        private val places = listOf("res/", "assets/", "src/", "lib/", "stub/")
        /** The files of each part in a folder of optional parts, by their names in an app. A file beside the parts is for people. */
        fun partsOf(checkout: Checkout, folder: String): Map<String, Map<String, String>> {
            if (!checkout.isFolder(folder)) refuse("no folder $folder")
            return checkout.entries(folder).filter { checkout.isFolder("$folder/$it") }.associateWith { part ->
                if (!Recipes.FEATURE.matches(part)) refuse("$folder/$part: the name of a part has small letters, digits and hyphens")
                checkout.files("$folder/$part")
            }
        }

        /** What a package is made of. Any other file of a layer is for people or for tests. */
        fun isProduct(name: String): Boolean = name in single || places.any(name::startsWith)
    }
}
