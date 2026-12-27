// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.architecture

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.Tree
import org.lumen.kt.UsageError
import org.lumen.models.readToml
import org.lumen.models.rows
import org.lumen.models.text
import org.lumen.models.texts
import org.tomlj.TomlTable

/**
 * kt architecture: which part of the Java code knows which other one, held to tools/kt/architecture.toml.
 *
 *   kt architecture [--root DIR] check    the guard (part of ./gradlew guards)
 *   kt architecture [--root DIR] list     every part with the parts that it knows
 *
 * The sources of an app come out of many folders and are compiled together, so the compiler takes a class of a maker in a shared module without a word, as long as somebody builds an app that has both. The next
 * maker then cannot have that module. This reads what each file names, whatever app it is in.
 */
object Architecture {
    const val USAGE = "usage: kt architecture [--root DIR] (check | list)"
    internal const val RULES = "tools/kt/architecture.toml"

    fun main(args: List<String>, io: Io): Int {
        val root = when {
            args.size == 1 -> Kt.defaultRoot()
            args.size == 3 && args[0] == "--root" -> File(args[1])
            else -> throw UsageError(USAGE, "one command")
        }.canonicalFile
        val code = Code.of(root, Rules.read(File(root, RULES)))
        return when (args.last()) {
            "check" -> {
                val faults = code.faults()
                faults.forEach(io.out::println)
                io.out.println("architecture: ${code.sources.size} classes in ${code.parts.size} parts, ${if (faults.isEmpty()) "each knows only what it may" else "${faults.size} findings, the rules are in $RULES"}")
                if (faults.isEmpty()) 0 else 1
            }
            "list" -> 0.also { for ((part, known) in code.knows.toSortedMap()) io.out.println("$part  ->  ${known.sorted().joinToString(" ").ifEmpty { "-" }}") }
            else -> throw UsageError(USAGE, "unknown command ${args.last()}")
        }
    }
}

internal class Layer(val name: String, folders: List<String>, val knows: Set<String>, val why: String) {
    private val shapes = folders.map { Regex("(" + it.split('/').joinToString("/") { word -> if (word == "*") "[^/]+" else Regex.escape(word) } + ")/.*") }

    /** The folder of the part in which [path] lies, null if it is of another layer. */
    fun partOf(path: String): String? = shapes.firstNotNullOfOrNull { it.matchEntire(path)?.groupValues?.get(1) }
}

internal class Only(val types: Set<String>, val layers: Set<String>, val why: String)
internal data class Allowed(val from: String, val what: String)

/** architecture.toml. */
internal class Rules(val layers: List<Layer>, val seams: Set<String>, val only: List<Only>, val exceptions: Set<Allowed>, val silent: Set<String>, val silence: String, val texts: Set<Allowed>) {
    companion object {
        fun read(file: File): Rules = try { of(readToml(file.readText(), file.name)) } catch (wrong: IllegalArgumentException) { throw ToolError("${wrong.message}") }

        private fun of(doc: TomlTable): Rules {
            fun TomlTable.text(table: String, key: String) = text(key) ?: throw ToolError("${Architecture.RULES}: [$table] needs $key = \"...\"")
            fun TomlTable.list(table: String, key: String) = texts(key) ?: throw ToolError("${Architecture.RULES}: [$table] needs $key = [...]")
            fun rows(name: String) = doc.rows(name).onEach { it.text(name, "why") }
            (doc.keySet() - setOf("layer", "seam", "only", "exception", "text", "texts")).firstOrNull()?.let { throw ToolError("${Architecture.RULES}: nobody knows [$it]") }
            val layers = rows("layer").map { Layer(it.text("layer", "name"), it.list("layer", "folders"), it.list("layer", "knows").toSet(), it.text("layer", "why")) }
            val texts = doc[listOf("texts")] as? TomlTable ?: throw ToolError("${Architecture.RULES}: there is no table [texts]")
            val named = layers.flatMap { it.knows } + rows("only").flatMap { it.list("only", "layers") } + texts.list("texts", "layers")
            (named - layers.map { it.name }.toSet()).firstOrNull()?.let { throw ToolError("${Architecture.RULES}: there is no layer $it") }
            return Rules(layers, rows("seam").map { it.text("seam", "type") }.toSet(), rows("only").map { Only(it.list("only", "types").toSet(), it.list("only", "layers").toSet(), it.text("only", "why")) },
                rows("exception").map { Allowed(it.text("exception", "from"), it.text("exception", "type")) }.toSet(), texts.list("texts", "layers").toSet(), texts.text("texts", "why"),
                rows("text").map { Allowed(it.text("text", "file"), it.text("text", "word")) }.toSet())
        }
    }
}

/** A folder of code. [name] and [depends] are those of its module.conf, if it has one. */
internal class Part(val folder: String, val layer: Layer, val name: String?, val depends: List<String>) {
    val maker = folder.takeIf { it.startsWith("vendors/") }?.split('/')?.get(1)
}

internal class Code(private val rules: Rules, val parts: Map<String, Part>, val sources: List<JavaSource>, private val partOf: Map<String, Part>, private val lost: List<String>, /** The models and lines, as the folders are called. */ private val models: Set<String>) {
    private val declared: Map<String, Set<Part>> = sources.flatMap { source -> source.declares.map { it to partOf.getValue(source.path) } }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    private val modules = parts.values.filter { it.name != null }.associateBy { it.name!! }
    private val used = mutableSetOf<Allowed>()

    /** What [part] may name of a [type] that [others] bring: a type of the same name from two makers is one of each. */
    private fun allowed(part: Part, others: Set<Part>) = others.filter { it.layer.name in part.layer.knows && (it.maker == null || part.maker == null || it.maker == part.maker) }

    /** The parts that each part knows, seams left out. */
    val knows: Map<String, Set<String>> = parts.keys.associateWith { mutableSetOf<String>() }.also { all ->
        for (source in sources) partOf.getValue(source.path).let { part ->
            for (type in source.names(declared.keys) - rules.seams) declared.getValue(type).let { others -> if (part !in others) all.getValue(part.folder) += allowed(part, others).map { it.folder } }
        }
    }

    fun faults(): List<String> {
        used.clear()
        val found = lost + foreign() + undeclared() + circles() + hardware() + texts()
        val stale = rules.exceptions.filter { it !in used }.map { "${Architecture.RULES}: ${it.from} does not name ${it.what} any more, so the exception goes" } +
            rules.texts.filter { it !in used }.map { "${Architecture.RULES}: ${it.from} has no text with ${it.what} any more, so the exception goes" } +
            (rules.seams - declared.keys).map { "${Architecture.RULES}: there is no type $it any more, so the seam goes" }
        return found + stale
    }

    /** Whether [one] is among the exceptions [all], which then are not there for nothing. */
    private fun excused(one: Allowed, all: Set<Allowed>): Boolean = (one in all).also { if (it) used += one }

    /** One line for each part and type, with the first file that names it. */
    private fun <T> eachOnce(all: List<Triple<Part, T, JavaSource>>, line: (Part, T, String) -> String) = all.groupBy { it.first to it.second }.map { (key, uses) ->
        val files = uses.map { it.third.path }.distinct().sorted()
        line(key.first, key.second, files.first() + if (files.size > 1) " and ${files.size - 1} more" else "")
    }.sorted()

    private fun foreign() = eachOnce(sources.flatMap { source ->
        val part = partOf.getValue(source.path)
        (source.names(declared.keys) - rules.seams).filter { type -> declared.getValue(type).let { part !in it && allowed(part, it).isEmpty() } && !excused(Allowed(part.folder, type), rules.exceptions) }.map { Triple(part, it, source) }
    }) { part, type, where -> "$where: $type is of ${declared.getValue(type).joinToString(" and ") { it.folder }}, and ${part.folder} (${part.layer.name}) may know ${part.layer.knows.joinToString(", ")}. ${part.layer.why}" }

    /** The modules that [part] reaches by its `depends`. */
    private fun reached(part: Part): Set<String> = mutableSetOf<String>().also { all ->
        fun go(one: Part) { for (name in one.depends) if (all.add(name)) modules[name]?.let(::go) }
        go(part)
    }

    /** The compiler finds every module of the app that is built, whether its neighbour has asked for it or not. The next app that takes the module then does not compile. */
    private fun undeclared() = parts.values.filter { it.name != null }.flatMap { part ->
        val within = reached(part)
        listOfNotNull("${part.folder}/module.conf: ${part.name} depends on itself".takeIf { part.name in within }) +
            knows.getValue(part.folder).mapNotNull { parts.getValue(it).name }.filter { it !in within }.sorted().map { "${part.folder}/module.conf: its classes name types of $it, and depends does not lead there. Write it down, or do without it" }
    }

    private fun circles(): List<String> {
        val reach = knows.keys.associateWith { from -> mutableSetOf<String>().also { all -> fun go(at: String) { for (next in knows.getValue(at)) if (all.add(next)) go(next) }; go(from) } }
        return knows.keys.filter { it in reach.getValue(it) }.groupBy { from -> reach.getValue(from).filter { from in reach.getValue(it) }.toSortedSet() }.keys.map { circle ->
            "a circle: ${circle.joinToString(", ")} know each other. ${circle.flatMap { from -> knows.getValue(from).filter { it in circle }.map { to -> "$from names ${between(from, to)}" } }.joinToString("; ")}. Move what both need below them, or turn one side round with an interface"
        }
    }

    private fun between(from: String, to: String) = sources.filter { partOf.getValue(it.path).folder == from }.flatMap { it.names(declared.keys) - rules.seams }.filter { type -> declared.getValue(type).any { it.folder == to } }.distinct().sorted()
        .let { it.take(3).joinToString(", ") + if (it.size > 3) " and ${it.size - 3} more" else "" }

    private fun hardware() = rules.only.flatMap { rule ->
        eachOnce(sources.flatMap { source ->
            val part = partOf.getValue(source.path)
            if (part.layer.name in rule.layers) emptyList() else source.names(rule.types).filter { !excused(Allowed(part.folder, it), rules.exceptions) }.map { Triple(part, it, source) }
        }) { part, type, where -> "$where: $type is for ${rule.layers.joinToString(", ")}, and ${part.folder} is of ${part.layer.name}. ${rule.why}" }
    }

    private fun texts() = sources.filter { partOf.getValue(it.path).layer.name in rules.silent }.flatMap { source ->
        source.texts.flatMap { words -> words.text.lowercase().split(NO_WORD).filter(models::contains).distinct().filterNot { word -> listOf(word, "*").any { excused(Allowed(source.path, it), rules.texts) } }.map { word ->
            "${source.path}:${words.line}: the text \"${words.text.take(60)}\" names the model or the line $word. ${rules.silence}"
        } }
    }

    companion object {
        private val ROOTS = listOf("apps", "vendors", "devices", "platform")
        /** Tests may know everything, and what a build makes is no source. */
        private val outside = setOf("test", "tests", "build", "out", ".gradle")
        private val NO_WORD = Regex("[^a-z0-9]+")

        fun of(root: File, rules: Rules): Code {
            val files = ROOTS.flatMap { top -> Tree.walk(File(root, top)).flatMap { (folder, _, names) -> names.filter { it.endsWith(".java") }.map { File(folder, it) } }.toList() }
                .filter { file -> file.relativeTo(root).invariantSeparatorsPath.split('/').none(outside::contains) }
            val parts = sortedMapOf<String, Part>()
            val partOf = mutableMapOf<String, Part>()
            val lost = mutableListOf<String>()
            /** The part of [path], made when its first file comes. Null if no layer has it. */
            fun place(path: String): Part? = rules.layers.firstNotNullOfOrNull { layer -> layer.partOf(path)?.let { folder -> parts.getOrPut(folder) { part(root, folder, layer) } } }
            for (path in files.map { it.relativeTo(root).invariantSeparatorsPath }) {
                val part = place(path)
                if (part == null) lost += "$path: no layer of ${Architecture.RULES} has this folder" else partOf[path] = part
            }
            // A module without a class, such as one of texts or pictures, is a part of the way to the others.
            for (folder in ROOTS.flatMap { top -> Tree.walk(File(root, top)).filter { "module.conf" in it.third }.map { it.first.relativeTo(root).invariantSeparatorsPath }.toList() }) if (folder.split('/').none(outside::contains)) place("$folder/")
            val models = File(root, "devices").list().orEmpty().filter { '_' !in it && File(root, "devices/$it").isDirectory } + File(root, "vendors").listFiles().orEmpty().flatMap { File(it, "lines").list().orEmpty().toList() }
            return Code(rules, parts, JavaSources.read(root, files.filter { it.relativeTo(root).invariantSeparatorsPath in partOf }), partOf, lost, models.map { it.lowercase() }.toSet())
        }

        private fun part(root: File, folder: String, layer: Layer): Part {
            val conf = File(root, "$folder/module.conf").takeIf { it.isFile }?.readLines().orEmpty().filter { '=' in it && !it.startsWith("#") }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            return Part(folder, layer, conf["name"], conf["depends"].orEmpty().split(' ').filter { it.isNotEmpty() })
        }
    }
}
