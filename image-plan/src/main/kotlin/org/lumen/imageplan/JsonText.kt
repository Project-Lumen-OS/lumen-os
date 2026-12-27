// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import com.google.gson.FormattingStyle
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.IOException

// JSON by Gson. Its trees are used as they are. Here is only what it does not do by itself: refuse what can be understood in two ways, and the forms of the files that are signed.

private val oneLine = GsonBuilder().serializeNulls().disableHtmlEscaping().setFormattingStyle(FormattingStyle.COMPACT.withSpaceAfterSeparators(true)).create()

/** What [bytes] say. Gson takes the last one of two same keys, and here they are refused. So is a number that is not whole: there is more than one way to write it, and no file of ours has one. */
fun readJson(bytes: ByteArray): JsonElement = try {
    val reader = JsonReader(bytes.decodeToString(throwOnInvalidSequence = true).reader()).apply { strictness = Strictness.STRICT }
    reader.element().also { if (reader.peek() != JsonToken.END_DOCUMENT) throw MalformedJsonException("something behind the end in line ${reader.line()}") }
} catch (wrong: IOException) { throw IllegalArgumentException(wrong.message, wrong) }

/** The same for a text that has to be a table. */
fun readJsonObject(bytes: ByteArray): JsonObject = readJson(bytes) as? JsonObject ?: throw IllegalArgumentException("no table")

private fun JsonReader.element(): JsonElement = when (peek()) {
    JsonToken.BEGIN_OBJECT -> JsonObject().also { all ->
        beginObject()
        while (hasNext()) nextName().let { key -> if (all.has(key)) throw MalformedJsonException("the key $key twice in line ${line()}") else all.add(key, element()) }
        endObject()
    }
    JsonToken.BEGIN_ARRAY -> JsonArray().also { all -> beginArray(); while (hasNext()) all.add(element()); endArray() }
    JsonToken.NUMBER -> nextString().let { said -> JsonPrimitive(said.toLongOrNull()?.takeIf { "$it" == said } ?: throw MalformedJsonException("$said is no whole number in line ${line()}")) }
    JsonToken.STRING -> JsonPrimitive(nextString())
    JsonToken.BOOLEAN -> JsonPrimitive(nextBoolean())
    JsonToken.NULL -> JsonNull.INSTANCE.also { nextNull() }
    else -> throw MalformedJsonException("no value in line ${line()}")
}

/** Gson says it only in the text about a reader: `JsonReader at line 2 column 7 path $.a`. */
private fun JsonReader.line() = "$this".substringAfter(" line ").substringBefore(' ')

/** A table out of values of Kotlin and of Gson, in this order. */
fun jsonObject(values: Map<String, Any?>): JsonObject = oneLine.toJsonTree(values).asJsonObject
fun jsonObject(vararg values: Pair<String, Any?>): JsonObject = jsonObject(mapOf(*values))

/** On one line, with a space behind each comma and colon. */
fun JsonElement.line(): String = oneLine.toJson(this)
/** On many lines, each level [indent] signs further in. The channels of the updates and the lists of Lumen OS Live are signed in this form, so not a byte of it may change. */
fun JsonElement.pretty(indent: Int): String = oneLine.newBuilder().setFormattingStyle(FormattingStyle.PRETTY.withIndent(" ".repeat(indent))).create().toJson(this)

// The value behind a key, held to its kind. Gson would make a number of a text and the other way round.
fun JsonObject.text(key: String): String = value(key, "text", JsonPrimitive::isString).asString
fun JsonObject.number(key: String): Long = value(key, "number", JsonPrimitive::isNumber).asLong
fun JsonObject.flag(key: String): Boolean = value(key, "true or false", JsonPrimitive::isBoolean).asBoolean
fun JsonObject.table(key: String): JsonObject = this[key] as? JsonObject ?: wrong(key, "table")
fun JsonObject.tables(key: String): List<JsonObject> = list(key).map { it as? JsonObject ?: wrong(key, "list of tables") }
fun JsonObject.texts(key: String): List<String> = list(key).map { it.textOrNull() ?: wrong(key, "list of texts") }
/** None for everything that is no list. */
fun JsonElement?.items(): List<JsonElement> = (this as? JsonArray)?.asList().orEmpty()
/** Null for everything that is no text. */
fun JsonElement?.textOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.asString

private fun JsonObject.value(key: String, what: String, fits: (JsonPrimitive) -> Boolean): JsonPrimitive = (this[key] as? JsonPrimitive)?.takeIf(fits) ?: wrong(key, what)
private fun JsonObject.list(key: String): JsonArray = this[key] as? JsonArray ?: wrong(key, "list")
private fun JsonObject.wrong(key: String, what: String): Nothing = throw IllegalArgumentException("$key is no $what but ${this[key]?.line() ?: "missing"}")
