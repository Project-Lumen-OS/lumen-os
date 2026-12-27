// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import org.tomlj.TomlTable

/** What is wrong with the description of a model, and the file to look at. */
class ModelRefused(file: String, what: String) : IllegalArgumentException("$file: $what")

/**
 * Every projector model of a checkout. A model is the folder `devices/<model>`, a family `vendors/<vendor>/<axis>/<family>`. Each one has a TOML file with a table for each
 * kind of facts, `model.toml` or `<family>.toml`, whose key `extends` names the wider folder. These files are the one place that says what a model is, and this is their one
 * reader. [folders] are the names of the folders below devices/, and [read] gives a text of the checkout by its name there, or null if
 * there is none, and [has] says whether there is a file, whatever is in it.
 */
class Models(private val folders: List<String>, private val read: (String) -> String?, private val has: (String) -> Boolean = { read(it) != null }) {
    private val files = HashMap<String, Folder?>()
    private val known = HashMap<String, Model>()
    private val tables = HashMap<String, HalTable>()

    /** All of them, also one without an image, by the names of their folders. */
    val all: List<Model> by lazy { folders.filter(::isModel).sorted().map(::model) }
    /** Those that get an image. A model without one is only described. */
    val built: List<Model> get() = all.filter { it.hasImage }

    /** The model of this name, which can also be the one that its folder had before. */
    operator fun get(name: String): Model = (formerNames[name] ?: name).let { id -> if (isModel(id)) model(id) else throw ModelRefused("devices/$id/model.toml", "there is no model $name") }

    /** Whether [id] is a model and not a folder with something that several models share. */
    fun isModel(id: String): Boolean = folder("devices/$id")?.has(Model.DEVICE) == true

    /** The model of the folder devices/[id]. */
    fun model(id: String): Model = known.getOrPut(id) { Model(id, chain("devices/$id"), formerNames.entries.firstOrNull { it.value == id }?.key ?: id, read, has) { folder -> tables.getOrPut(folder) { HalTable(folder, read) } } }

    /** The models that extend [family], `vendors/xgimi/lines/x50`, directly or through a narrower family. */
    fun of(family: String): List<Model> = all.filter { model -> model.families.any { it.path == family } }

    /** The rows of the image of [model], null if the project has none for it. */
    fun plan(model: Model): PlanFile? = "$PLANS/${model.id}.tsv".let { name -> read(name)?.let { PlanFile(name, it) } }

    /** What the folders were called before they had the model code, with the code. Units, servers and older release kits still say these names. */
    val formerNames: Map<String, String> by lazy {
        val rows = read(FORMER).orEmpty().lines().withIndex().filter { it.value.isNotBlank() && !it.value.startsWith("#") }.map { (index, line) ->
            line.split('\t').also { if (it.size != 2 || it.any { word -> word.isEmpty() || word != word.trim() }) throw ModelRefused("$FORMER:${index + 1}", "\"$line\" is no former name, tab and model") }
        }
        rows.groupBy { it[0] }.values.firstOrNull { it.size > 1 }?.let { throw ModelRefused(FORMER, "${it[0][0]} is there twice") }
        rows.associate { it[0] to it[1] }
    }

    internal fun folder(path: String): Folder? = files.getOrPut(path) {
        listOf("$path/model.toml", "$path/${path.substringAfterLast('/')}.toml").firstNotNullOfOrNull { file -> read(file)?.let { Folder(path, file, readToml(it, file)) } }
    }

    /** The folder [path] and every wider one, the nearest first. */
    private fun chain(path: String): List<Folder> {
        val chain = mutableListOf(folder(path) ?: throw ModelRefused(path, "no model.toml"))
        while (true) {
            val last = chain.last()
            val next = last.wider ?: return chain
            if (chain.any { it.path == next }) throw ModelRefused(last.file, "a circle through $next")
            chain += folder(next) ?: throw ModelRefused(last.file, "extends $next, which has no ${next.substringAfterLast('/')}.toml")
        }
    }

    /** What is wrong with the descriptions themselves. Whoever reads a word of them refuses what it cannot take. */
    fun problems(): List<String> = ModelProblems(this, read).all()

    companion object {
        const val FORMER = "devices/ALIASES.tsv"
        private const val PLANS = "image-plan/layer/plans"

        /** Those of the checkout [root]. */
        fun of(root: Path): Models = Models(folders(root), reader(root)) { Files.isRegularFile(root.resolve(it), NOFOLLOW_LINKS) }

        fun folders(root: Path): List<String> = Files.list(root.resolve("devices")).use { all -> all.filter { Files.isDirectory(it, NOFOLLOW_LINKS) }.map { "${it.fileName}" }.toList() }
        /** The text of a file of the checkout [root]. A link stands for nothing. */
        fun reader(root: Path): (String) -> String? = { name -> root.resolve(name).let { if (Files.isRegularFile(it, NOFOLLOW_LINKS)) Files.readString(it) else null } }
    }
}

/** A folder with its TOML file: a model, a family or a vendor. The file has texts and tables, and a table has texts and lists of texts. Everything else is refused with its line. */
class Folder internal constructor(val path: String, val file: String, private val doc: TomlTable) {
    private val tables: Map<String, TomlTable> = doc.keySet().filter { doc.text(it) == null }.associateWith { name -> doc[listOf(name)] as? TomlTable ?: refuse("is no text and no table", name) }

    init {
        for ((name, table) in tables) for (key in table.keySet()) if (table.text(key) == null && table.texts(key) == null) refuse("is no text and no list of texts", name, key)
    }

    private fun refuse(what: String, vararg key: String): Nothing = throw ModelRefused("$file:${doc.inputPositionOf(key.toList())!!.line()}", "${key.joinToString(" ")} $what")

    val wider: String? = doc.text("extends")?.removeSuffix("/")
    /** The tables that say nothing of the wider folders. */
    val without: Set<String> = words(doc.text("without").orEmpty()).toSet()

    fun has(table: String): Boolean = table in tables
    /** In the order of the file. */
    fun keys(table: String): Set<String> = tables[table]?.keySet().orEmpty()

    operator fun get(table: String, key: String): String? = if (key !in keys(table)) null else tables.getValue(table).text(key) ?: throw ModelRefused(file, "[$table] $key is a list")

    /** The items of a list, none if the file has no such key. */
    fun items(table: String, key: String): List<String> = if (key !in keys(table)) emptyList() else tables.getValue(table).texts(key) ?: throw ModelRefused(file, "[$table] $key is no list")
}

/** The SHA-256 of the certificate in [pem], as Android compares it, null without one. */
internal fun certificateDigest(pem: String): String? {
    val body = pem.substringAfter("-----BEGIN CERTIFICATE-----", "").substringBefore("-----END CERTIFICATE-----", "")
    return if (body.isBlank()) null else HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Base64.getMimeDecoder().decode(body)))
}

/** Argument: the checkout. Every code with the name that users see for it. */
fun main(args: Array<String>) {
    for (model in Models.of(Path.of(args.single())).all) for (code in model.codes) println("$code\t${model.nameOf(code)}")
}
