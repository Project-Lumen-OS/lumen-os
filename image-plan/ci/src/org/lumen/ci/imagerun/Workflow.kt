// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** The jobs of the images, the button of a release with its approvals, and one stage of it on a computer of the project. */
internal const val JOBS = ".github/workflows/image.yml"
internal const val RELEASE = ".github/workflows/release.yml"
internal const val STAGE = ".github/workflows/stage.yml"
/** The forms that call the first and the last of them out of the repository with the runners. */
internal const val FORM = "image-plan/ci/forms/image.yml"
internal const val STAGE_FORM = "image-plan/ci/forms/stage.yml"

/**
 * The part of YAML that these workflows use: mappings, lists, flow lists, plain and quoted words and literal blocks. Every value is a
 * text, a list or a mapping. Anything else, a repeated key among it, is refused and not guessed.
 */
internal class Yaml private constructor(text: String) {
    private class Line(val number: Int, val indent: Int, val text: String)

    private val raw = text.split('\n')
    private val lines = raw.mapIndexedNotNull { i, line -> Line(i, line.indexOfFirst { it != ' ' }, line.trim()).takeIf { it.text.isNotEmpty() && !it.text.startsWith("#") } }
    private var at = 0

    private fun bad(line: Line): Nothing = refuse("line ${line.number + 1} of the workflow is not understood")

    private fun block(indent: Int): Any {
        val first = lines[at]
        if (first.indent != indent) bad(first)
        if (!first.text.startsWith("- ")) return mapping(indent, null)
        val items = mutableListOf<Any>()
        while (at < lines.size && lines[at].indent == indent && lines[at].text.startsWith("- ")) {
            val line = lines[at]
            val rest = line.text.removePrefix("- ")
            items += if (KEY.matchEntire(rest) == null) { at++; scalar(rest, line) } else mapping(indent + 2, Line(line.number, indent + 2, rest))
        }
        return items
    }

    /** [head] is the first entry when it stands behind the dash of a list. */
    private fun mapping(indent: Int, head: Line?): Map<String, Any> {
        val result = linkedMapOf<String, Any>()
        var pending = head
        while (true) {
            val line = pending ?: lines.getOrNull(at)?.takeIf { it.indent >= indent } ?: break
            if (line.indent != indent || line.text.startsWith("- ")) if (line.indent > indent) bad(line) else break
            pending = null
            at++
            val (quoted, plain, value) = (KEY.matchEntire(line.text) ?: bad(line)).destructured
            val key = quoted.ifEmpty { plain }
            if (key in result) bad(line)
            result[key] = when {
                value == "|" -> literal(line, indent)
                value.isNotEmpty() -> scalar(value, line)
                (lines.getOrNull(at)?.indent ?: -1) > indent -> block(lines[at].indent)
                else -> bad(line)
            }
        }
        return result
    }

    private fun literal(line: Line, indent: Int): String {
        val body = raw.drop(line.number + 1).takeWhile { it.isBlank() || it.indexOfFirst { c -> c != ' ' } > indent }
        val depth = body.firstOrNull()?.indexOfFirst { it != ' ' } ?: bad(line)
        while (at < lines.size && lines[at].number <= line.number + body.size) at++
        return body.joinToString("\n") { it.drop(depth) }.trimEnd() + "\n"
    }

    private fun scalar(value: String, line: Line): Any = when {
        value.startsWith("[") -> if (value.endsWith("]")) value.drop(1).dropLast(1).split(',').map { part -> part.trim().let { word -> if (word.startsWith("\"")) scalar(word, line) else word.also { if (!WORD.matches(it)) bad(line) } } } else bad(line)
        value.startsWith("\"") -> if (value.length > 1 && value.endsWith("\"") && '\\' !in value && value.count { it == '"' } == 2) value.drop(1).dropLast(1) else bad(line)
        value[0] in "{&*!>|'%@`" || " #" in value || ": " in value -> bad(line)
        else -> value
    }

    companion object {
        private val KEY = Regex("(?:\"([a-z]+)\"|([A-Za-z_][A-Za-z0-9_-]*)):(?: +(.*))?")
        private val WORD = Regex("[A-Za-z0-9_.-]+")

        @Suppress("UNCHECKED_CAST")
        fun read(text: String): Map<String, Any> = Yaml(text).run { (block(0) as? Map<String, Any> ?: refuse("the workflow is no mapping")).also { if (at != lines.size) bad(lines[at]) } }
    }
}

/** What an expression can see. The names that GitHub does not give at the same place are left out here too. */
internal class Scope(val values: Map<String, JsonElement>, val states: Map<String, Boolean> = emptyMap())

/** Expressions of the workflow: names, texts, !, ==, !=, &&, ||, brackets, toJSON, fromJSON, format and the four questions about the state. */
internal class Expression private constructor(text: String, private val scope: Scope) {
    private val tokens = Regex("'[^']*'|&&|\\|\\||==|!=|[!().]|[A-Za-z_][A-Za-z0-9_-]*|[^ ]").findAll(text).map { it.value }.toList()
    private var at = 0

    private fun take(word: String) = (tokens.getOrNull(at) == word).also { if (it) at++ }
    private fun bad(): Nothing = refuse("an expression of the workflow is not understood")

    /** As on GitHub, the right side is not worked out when the left one decides. It is read all the same. */
    private var idle = 0
    private fun <T> skip(yes: Boolean, read: () -> T): T { if (yes) idle++; return read().also { if (yes) idle-- } }

    private fun or(): JsonElement { var left = and(); while (take("||")) { val right = skip(truth(left)) { and() }; if (!truth(left)) left = right }; return left }
    private fun and(): JsonElement { var left = equal(); while (take("&&")) { val right = skip(!truth(left)) { equal() }; if (truth(left)) left = right }; return left }
    private fun equal(): JsonElement {
        val left = one()
        return when { take("==") -> of(left == one()); take("!=") -> of(left != one()); else -> left }
    }
    private fun one(): JsonElement {
        if (take("!")) return of(!truth(one()))
        if (take("(")) return or().also { if (!take(")")) bad() }
        val word = tokens.getOrNull(at++) ?: bad()
        if (word.startsWith("'")) return of(word.drop(1).dropLast(1))
        if (!word[0].isLetter()) bad()
        if (take("(")) {
            if (take(")")) return of(scope.states[word] ?: bad())
            val values = mutableListOf(or())
            while (take(",")) values += or()
            if (!take(")")) bad()
            val value = values.first()
            if (word != "format" && values.size != 1) bad()
            return when (word) {
                "toJSON" -> of(Gson().toJson(value))
                "fromJSON" -> if (idle > 0) below(JsonObject()) else below(runCatching { JsonParser.parseString(value.asString) }.getOrNull()?.takeIf { !it.isJsonNull } ?: refuse("fromJSON of something that is none"))
                "format" -> of(values.drop(1).foldIndexed(value.asString) { i, text, one -> text.replace("{$i}", one.asString) })
                else -> bad()
            }
        }
        return below(scope.values[word] ?: refuse("$word is not known at this place of the workflow"))
    }
    private fun below(from: JsonElement): JsonElement {
        var value = from
        while (take(".")) { val name = tokens.getOrNull(at++) ?: bad(); value = (value as? JsonObject)?.get(name) ?: of("") }
        return value
    }

    companion object {
        private fun of(value: Any): JsonElement = Gson().toJsonTree(value)
        fun truth(value: JsonElement) = when { value.isJsonNull -> false; value !is com.google.gson.JsonPrimitive -> true; value.isBoolean -> value.asBoolean; else -> value.asString.isNotEmpty() }
        fun eval(text: String, scope: Scope): JsonElement = Expression(text, scope).run { or().also { if (at != tokens.size) bad() } }

        /** Fills every place with an expression. One that is alone keeps its type. */
        fun fill(text: String, scope: Scope): String = Regex("\\$\\{\\{ (.+?) }}").replace(text) { found -> Regex.escapeReplacement(eval(found.groupValues[1], scope).let { if (it.isJsonPrimitive) it.asString else Gson().toJson(it) }) }

        /** A condition. As on GitHub, one that does not ask for the state also wants everything before it to be good. */
        fun holds(condition: String?, scope: Scope): Boolean {
            val text = condition?.let { Regex("\\$\\{\\{ (.+) }}").matchEntire(it)?.groupValues?.get(1) ?: it } ?: "success()"
            val asks = Regex("\\b(always|success|failure|cancelled)\\(\\)").containsMatchIn(text)
            return (asks || scope.states.getValue("success")) && truth(eval(text, scope))
        }
    }
}

/** One job of the workflow as it is written. */
internal class WorkflowJob(val name: String, private val body: Map<String, Any>) {
    private fun text(key: String) = body[key] as? String
    @Suppress("UNCHECKED_CAST")
    private fun map(key: String) = body[key] as? Map<String, Any> ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    val needs = body["needs"] as? List<String> ?: emptyList()
    val condition = text("if")
    val environment = text("environment")
    /** What GitHub calls it, null for its [name]. */
    val title = text("name")
    @Suppress("UNCHECKED_CAST")
    val runsOn = text("runs-on")!!
    val minutes = text("timeout-minutes")!!.toInt()
    val matrix = map("strategy")["matrix"] as? String
    val outputs = map("outputs").mapValues { "${it.value}" }
    val env = map("env").mapValues { "${it.value}" }
    @Suppress("UNCHECKED_CAST")
    val steps = body["steps"] as List<Map<String, Any>>

    init { need((body.keys - setOf("name", "needs", "if", "environment", "runs-on", "timeout-minutes", "strategy", "outputs", "env", "steps")).isEmpty(), "job $name has a part that the rehearsal does not know") }
}

/** What may be given to a workflow by its [trigger], which is the only one or one of [all]. */
@Suppress("UNCHECKED_CAST")
internal fun inputsOf(top: Map<String, Any>, trigger: String, all: Set<String> = setOf(trigger)): Map<String, Map<String, Any>> {
    val on = top["on"] as Map<String, Any>
    need(on.keys == all, "the triggers have to be ${all.joinToString(" ")}")
    return (on.getValue(trigger) as Map<String, Any>)["inputs"] as Map<String, Map<String, Any>>
}

/** [triggers] are the ways to start it: a call, for which it has [inputs], and a press of its button, for which it has [fields]. */
internal class Workflow(text: String, triggers: Set<String> = setOf("workflow_call")) {
    val top: Map<String, Any> = Yaml.read(text)
    @Suppress("UNCHECKED_CAST")
    val jobs: List<WorkflowJob> = (top["jobs"] as Map<String, Any>).map { (name, body) -> WorkflowJob(name, body as Map<String, Any>) }

    init {
        // Written in the order in which they can run, so the file reads like the graph.
        for ((i, job) in jobs.withIndex()) need(jobs.take(i).map { it.name }.containsAll(job.needs), "job ${job.name} stands before a job that it needs")
    }

    val inputs: Map<String, Map<String, Any>> = if ("workflow_call" in triggers) inputsOf(top, "workflow_call", triggers) else emptyMap()
    val fields: Map<String, Map<String, Any>> = if ("workflow_dispatch" in triggers) inputsOf(top, "workflow_dispatch", triggers) else emptyMap()

    /** What the button gives when only [form] was filled in. GitHub takes only the words of a list, and the task behind the form asks again. */
    fun pressed(form: Map<String, String>): Map<String, String> = pressed(fields, form)

    companion object {
        val BOTH = setOf("workflow_dispatch", "workflow_call")
        fun pressed(fields: Map<String, Map<String, Any>>, form: Map<String, String>): Map<String, String> {
            need(fields.keys.containsAll(form.keys), "a field that the form does not have")
            return fields.mapValues { (name, field) -> form[name] ?: "${field["default"] ?: ""}" }.onEach { (name, word) -> (fields.getValue(name)["options"] as? List<*>)?.let { need(word in it, "$name is not one of the words of the form") } }
        }
    }
}

internal fun jsonOf(values: Map<String, Any>): JsonObject = Gson().toJsonTree(values).asJsonObject
internal fun rowsOf(matrix: JsonElement): List<JsonObject> = matrix.asJsonObject.run { need(keySet() == setOf("include"), "a matrix has only its list of rows"); (get("include") as JsonArray).map { it.asJsonObject } }
