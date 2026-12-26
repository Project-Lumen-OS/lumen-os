// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * Which texts and pictures of the shared modules an app gets. A module has those of everybody who takes it, and lumen-common-strings and lumen-icons have those of all apps, each text in 18
 * languages. An app gets the ones that something in it names: a class, the manifest, a resource or a table of its assets.
 *
 * The name of each one begins with `lumen_` ([AppModule.faults]), so whoever uses it has written it down somewhere. A text in quotes that ends with `_` or goes on with `+` names all that
 * begin so, as `"lumen_signal_" + key` does. Colours, sizes and styles in `values` always stay, and so do the classes of a module.
 */
internal object ModuleResources {
    /** A text in a table of `res/values`: its element, its name. */
    val entry = Regex("[ \\t]*<(string-array|string|plurals)(?=\\s)[^>]*?\\bname=\"([^\"]+)\"[^>]*?(?:/>|>.*?</\\1>)[ \\t]*\\n?", RegexOption.DOT_MATCHES_ALL)
    private const val START = "lumen_"
    private val word = Regex("\\b$START\\w+")
    private val group = Regex("\"(lumen_\\w*)\"(\\s*\\+)?")
    private val readable = setOf("java", "xml", "json", "tsv", "txt", "conf", "js", "html")

    /** [files] without the resources of the [shared] ones that nothing names. */
    fun named(files: Map<String, Taken>, shared: Set<String>): Map<String, Taken> {
        val offered = shared.filter { it.startsWith("res/") && it in files }
        val (tables, single) = offered.partition { it.startsWith("res/values/") || it.startsWith("res/values-") }
        val texts = tables.associateWith { utf8(files.getValue(it).bytes) }
        fun text(name: String) = if (name.substringAfterLast('.') in readable) utf8(files.getValue(name).bytes) else ""
        fun own(name: String) = name.substringAfterLast('/').substringBefore('.')
        /** What each resource says itself, for one can name another one. */
        val said = (single.map { own(it) to text(it) } + texts.values.flatMap { table -> entry.findAll(table).map { it.groupValues[2] to it.value } }).groupBy({ it.first }) { it.second }

        val asking = ArrayDeque((files.keys - offered.toSet()).map(::text) + texts.values.map { it.replace(entry, "") })
        val live = mutableSetOf<String>()
        while (asking.isNotEmpty()) {
            val text = asking.removeFirst()
            if (START !in text) continue
            val names = word.findAll(text).map { it.value }.toSet()
            val groups = group.findAll(text).filter { it.groupValues[1].endsWith("_") || it.groupValues[2].isNotEmpty() }.map { it.groupValues[1] }.toSet()
            val meant = names.filter(said::containsKey) + if (groups.isEmpty()) emptyList() else said.keys.filter { name -> groups.any(name::startsWith) }
            for (name in meant) if (live.add(name)) asking += said.getValue(name)
        }
        val gone = single.filter { own(it) !in live }.toSet()
        val left = texts.mapValues { (_, table) -> table.replace(entry) { if (it.groupValues[2] in live) it.value else "" } }
        return files.filterKeys { it !in gone && left[it]?.let(::empty) != true }.mapValues { (name, file) ->
            left[name]?.takeIf { it != texts[name] }?.let { rest -> Taken("${file.origin} with what the app names") { rest.encodeToByteArray() } } ?: file
        }
    }

    private fun empty(table: String) = '<' !in table.replace(comment, "").substringAfter("<resources").substringAfter('>').substringBefore("</resources>")
    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
}
