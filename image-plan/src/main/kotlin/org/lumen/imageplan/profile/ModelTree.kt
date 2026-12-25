// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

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
 * checkout by its name there, or null if there is none.
 */
internal class ModelTree(private val read: (String) -> String?) {
    class Folder internal constructor(val path: String, val file: String, private val doc: TomlDoc) {
        val wider: String? = when (val named = doc.top["extends"]) {
            null -> null
            is TomlValue.Str -> named.value.removeSuffix("/")
            else -> throw TreeRefused(file, "extends names one folder by its text")
        }

        fun has(table: String): Boolean = table in doc.tables
        /** In the order of the file. */
        fun keys(table: String): Set<String> = doc.tables[table]?.keys.orEmpty()

        /** The text of [key]. `{ fact = 'k' }` is the one of k in the table [facts] of the same file, with its `suffix` behind it. */
        operator fun get(table: String, key: String): String? = when (val value = doc.tables[table]?.get(key)) {
            null -> null
            is TomlValue.Str -> value.value
            is TomlValue.Inline -> {
                val fact = value.entries["fact"]?.let { doc.tables["facts"]?.get(it) } as? TomlValue.Str
                if (fact == null || (value.entries.keys - setOf("fact", "suffix")).isNotEmpty()) throw TreeRefused(file, "${value.entries} names no fact")
                fact.value + value.entries["suffix"].orEmpty()
            }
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

    /** The SHA-256 of the public certificate that signs the platform of a model, as Android compares it. */
    private fun certificate(id: String): String? = read("devices/$id/certs/platform.x509.pem")?.let { pem ->
        val body = pem.substringAfter("-----BEGIN CERTIFICATE-----", "").substringBefore("-----END CERTIFICATE-----", "")
        if (body.isBlank()) throw TreeRefused("devices/$id/certs/platform.x509.pem", "no certificate")
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Base64.getMimeDecoder().decode(body)))
    }
}

/**
 * One model with everything that its folder and its families say. Each key has the word of the nearest folder that knows it. An empty one takes away what a wider folder says.
 * [id] is the name of its folder, and everywhere the name of the model.
 */
internal class TreeModel(val id: String, private val chain: List<ModelTree.Folder>, private val certificate: (String) -> String?) {
    /** Its own folder. */
    val own: ModelTree.Folder get() = chain.first()
    val families: List<ModelTree.Folder> get() = chain.drop(1)
    /** The codes that a projector of this model can report. */
    val codes: List<String> by lazy { PyText.words(need(DEVICE, "models")) }

    private fun source(table: String, key: String) = chain.firstOrNull { key in it.keys(table) }

    /** The file that has the word about [key]. */
    fun origin(table: String, key: String): String? = source(table, key)?.file
    fun keys(table: String): Set<String> = chain.flatMapTo(sortedSetOf()) { it.keys(table) }
    operator fun get(table: String, key: String): String? = source(table, key)?.get(table, key)?.ifEmpty { null }?.replace("{codename}", id)
    fun need(table: String, key: String): String = get(table, key) ?: throw TreeRefused(own.file, "neither this file nor a family of it has [$table] $key")

    /** What a word of the table [image] can name of the model itself. Any other name in braces belongs to the recipe and stays. */
    private val words = mapOf<String, () -> String?>(
        "code" to { codes.first() }, "name" to { get(DEVICE, "name") }, "id" to { get(DEVICE, "installer_id") }, "slug" to { own["facts", "slug"] },
        "product" to { get(DEVICE, "product") }, "platform_cert" to { certificate(id) })

    fun image(key: String): String? = get(IMAGE, key)?.let { text ->
        braces.replace(text) { found ->
            val word = words[found.groupValues[1]] ?: return@replace found.value
            word() ?: throw TreeRefused(checkNotNull(origin(IMAGE, key)), "[$IMAGE] $key has ${found.value}, and $id has no such word")
        }
    }

    companion object {
        const val DEVICE = "device"
        const val IMAGE = "image"
        private val braces = Regex("\\{([a-z_]+)}")
    }
}
