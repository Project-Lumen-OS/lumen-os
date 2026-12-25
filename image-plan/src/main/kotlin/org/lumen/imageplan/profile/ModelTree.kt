// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import org.lumen.imageplan.PyText
import org.lumen.imageplan.Toml
import org.lumen.imageplan.TomlDoc
import org.lumen.imageplan.TomlException
import org.lumen.imageplan.TomlValue

/** What is wrong with the description of a model, and the file to look at. */
internal class TreeRefused(file: String, what: String) : IllegalArgumentException("$file: $what")

/**
 * The folders of the models, `devices/<model>`, and those of their families, `vendors/<vendor>/<axis>/<family>`. Each one has a TOML file with a table for each kind of
 * facts, `model.toml` or `<family>.toml`, whose key `extends` names the wider folder. This is the one place that says what a model is. [read] gives a file of the
 * checkout by its name there, or null if there is none. The scripts read the same files by the same rules with tools/devices/layered.py, and [ModelTables] compares.
 */
internal class ModelTree(private val read: (String) -> String?) {
    class Folder internal constructor(val path: String, val file: String, private val doc: TomlDoc) {
        private fun top(key: String): String? = when (val named = doc.top[key]) {
            null -> null
            is TomlValue.Str -> named.value
            else -> throw TreeRefused(file, "$key is a text")
        }

        val wider: String? = top("extends")?.removeSuffix("/")
        /** The tables that say nothing of the wider folders. */
        val without: Set<String> = PyText.words(top("without").orEmpty()).toSet()

        fun has(table: String): Boolean = table in doc.tables
        /** In the order of the file. */
        fun keys(table: String): Set<String> = doc.tables[table]?.keys.orEmpty()

        operator fun get(table: String, key: String): String? = when (val value = doc.tables[table]?.get(key)) {
            null -> null
            is TomlValue.Str -> value.value
            is TomlValue.Strings -> throw TreeRefused(file, "[$table] $key is a list")
        }

        /** The items of a list, none if the file has no such key. */
        fun items(table: String, key: String): List<String> = when (val value = doc.tables[table]?.get(key)) {
            null -> emptyList()
            is TomlValue.Strings -> value.items
            else -> throw TreeRefused(file, "[$table] $key is no list")
        }
    }

    private val known = HashMap<String, Folder?>()

    fun folder(path: String): Folder? = known.getOrPut(path) {
        for (file in listOf("$path/model.toml", "$path/${path.substringAfterLast('/')}.toml")) {
            val text = read(file) ?: continue
            return@getOrPut Folder(path, file, try { Toml.parse(text, file) } catch (wrong: TomlException) { throw IllegalArgumentException(wrong.message) })
        }
        null
    }

    /** The folder [path] and every wider one, the nearest first. */
    fun chain(path: String): List<Folder> {
        val chain = mutableListOf(folder(path) ?: throw TreeRefused(path, "no model.toml"))
        while (true) {
            val last = chain.last()
            val next = last.wider ?: return chain
            if (chain.any { it.path == next }) throw TreeRefused(last.file, "a circle through $next")
            chain += folder(next) ?: throw TreeRefused(last.file, "extends $next, which has no ${next.substringAfterLast('/')}.toml")
        }
    }

    /** The model of the folder devices/[id]. */
    fun model(id: String): TreeModel = TreeModel(id, chain("devices/$id"), ::certificate)

    /** Those of the [folders] below devices/ that say what device they are, and not only something about one. */
    fun models(folders: List<String>): List<TreeModel> = folders.filter { folder("devices/$it")?.has(TreeModel.DEVICE) == true }.sorted().map(::model)

    /** The SHA-256 of the public certificate that signs the platform of a model, as Android compares it. */
    private fun certificate(id: String): String? = read("devices/$id/certs/platform.x509.pem")?.let { pem ->
        val body = pem.substringAfter("-----BEGIN CERTIFICATE-----", "").substringBefore("-----END CERTIFICATE-----", "")
        if (body.isBlank()) throw TreeRefused("devices/$id/certs/platform.x509.pem", "no certificate")
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Base64.getMimeDecoder().decode(body)))
    }

    companion object {
        /** The names of the folders below devices/ in the checkout [root]. */
        fun folders(root: Path): List<String> = Files.list(root.resolve("devices")).use { all -> all.filter { Files.isDirectory(it, NOFOLLOW_LINKS) }.map { "${it.fileName}" }.toList() }
        /** The text of a file of the checkout [root]. A link stands for nothing. */
        fun reader(root: Path): (String) -> String? = { name -> root.resolve(name).let { if (Files.isRegularFile(it, NOFOLLOW_LINKS)) Files.readString(it) else null } }
    }
}

/**
 * One model with everything that its folder and its families say. Each key has the word of the nearest folder that knows it. An empty one takes away what a wider folder
 * says, and [ModelTree.Folder.without] does it for a whole table. [id] is the name of its folder, and everywhere the name of the model.
 */
internal class TreeModel(val id: String, private val chain: List<ModelTree.Folder>, private val certificate: (String) -> String?) {
    /** Its own folder. */
    val own: ModelTree.Folder get() = chain.first()
    val families: List<ModelTree.Folder> get() = chain.drop(1)
    /** The codes that a projector of this model can report. */
    val codes: List<String> by lazy { PyText.words(need(DEVICE, "models")) }

    /** The folders whose words about [table] count, the nearest first. */
    fun about(table: String): List<ModelTree.Folder> = chain.indexOfFirst { table in it.without }.let { if (it < 0) chain else chain.take(it + 1) }
    private fun source(table: String, key: String) = about(table).firstOrNull { key in it.keys(table) }

    /** The file that has the word about [key]. */
    fun origin(table: String, key: String): String? = source(table, key)?.file
    /** Every key of which a folder says something, also that there is no word for it. */
    fun keys(table: String): Set<String> = about(table).flatMapTo(sortedSetOf()) { it.keys(table) }
    /** The words of [table] by their keys, none if the model has no such table. */
    fun table(table: String): Map<String, String> = keys(table).mapNotNull { key -> get(table, key)?.let { key to it } }.toMap()
    operator fun get(table: String, key: String): String? = source(table, key)?.let { said(it, table, key) }
    /** What [folder] says to this model about [key], null if it takes the word away. */
    fun said(folder: ModelTree.Folder, table: String, key: String): String? = folder[table, key]?.ifEmpty { null }?.let { meant(it, folder.file, table, key) }
    fun image(key: String): String? = get(IMAGE, key)
    /** What [key] of [DEVICE] says about some codes of the model, `CODE:text,CODE:text`. */
    fun byCode(key: String): Map<String, String> = get(DEVICE, key).orEmpty().split(',').filter { it.isNotBlank() }.associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
    fun need(table: String, key: String): String = get(table, key) ?: throw TreeRefused(own.file, "neither this file nor a family of it has [$table] $key")

    /**
     * [text] with what its names in braces stand for: a key of the table [FACTS] of the model, or one of the words here. Any other name belongs to the reader of the text,
     * as `{version}` does, and stays.
     */
    private fun meant(text: String, file: String, table: String, key: String): String = braces.replace(text) { found ->
        val name = found.groupValues[1]
        own[FACTS, name] ?: when (name) {
            "codename" -> id
            "product" -> get(DEVICE, name)
            "platform_cert" -> certificate(id)
            !in facts -> found.value
            else -> null
        } ?: throw TreeRefused(file, "[$table] $key has ${found.value}, and $id has no such word")
    }

    companion object {
        const val DEVICE = "device"
        const val IMAGE = "image"
        const val INSTALLER = "installer"
        /** Who the model is. No family has this table. */
        const val FACTS = "facts"
        /** What every model says there. */
        val facts = listOf("code", "name", "id", "slug")
        /** The tables that the scripts read too. */
        val shared = listOf(DEVICE, Capability.TABLE, "build", "catalog", INSTALLER, "ota", "cast", "wallcolor")
        private val braces = Regex("\\{([a-z_]+)}")
    }
}
