// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import java.util.ArrayDeque

/** An .rc file as init of Android reads it: its actions and services. */
class Rc(text: String) {
    /** `on [trigger] && property:NAME=VALUE ...`; null for one that waits for properties alone. */
    class Action(val trigger: String?, val properties: Map<String, String>, val commands: List<String>)
    /** `service [name] [command]`, and the lines below it. */
    class Service(val name: String, val command: String, val options: List<String>)

    val actions = mutableListOf<Action>()
    val services = mutableMapOf<String, Service>()

    init {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val heads = lines.indices.filter { lines[it].substringBefore(' ') in setOf("on", "service", "import") }
        require(heads.firstOrNull() == 0 || lines.isEmpty()) { "a command before the first section: ${lines[0]}" }
        for ((at, head) in heads.withIndex()) {
            val below = lines.subList(head + 1, heads.getOrElse(at + 1) { lines.size })
            val words = lines[head].split(Regex("\\s+"))
            when (words[0]) {
                "service" -> services[words[1]] = Service(words[1], words.drop(2).joinToString(" "), below)
                "on" -> words.drop(1).filter { it != "&&" }.partition { it.startsWith("property:") }.let { (properties, triggers) ->
                    actions += Action(triggers.singleOrNull(), properties.associate { it.removePrefix("property:").substringBefore('=') to it.substringAfter('=') }, below)
                }
            }
        }
    }

    /** The commands of the actions that begin with the start of Android at [trigger]. */
    fun at(trigger: String): List<String> = actions.filter { it.trigger == trigger }.flatMap { it.commands }
}

/**
 * Init of Android, as far as the .rc files of Lumen OS need it (system/core/init): the actions of a trigger in the order of the files, one queue of property changes,
 * `setprop` with `${NAME}` and `${NAME:-OTHER}`, and services. `start` of a service that runs is ignored. A oneshot that has ended is `stopped`, and that is a change
 * of a property too. [service] is what a start does; it returns when the service has ended.
 */
class Init(private val files: List<Rc>, private val properties: MutableMap<String, String>, private val service: (Rc.Service) -> Unit = {}) {
    private val changes = ArrayDeque<Pair<String, String>>()
    private val running = mutableSetOf<String>()
    /** The services that it has started, in their order. */
    val starts = mutableListOf<String>()

    fun trigger(name: String) {
        for (action in files.flatMap { it.actions }) if (action.trigger == name && action.properties.all { (key, value) -> holds(key, value) }) action.commands.forEach(::command)
        settle()
    }

    /** Somebody sets a property, and init does what follows. */
    fun set(name: String, value: String) {
        change(name, value)
        settle()
    }

    private fun change(name: String, value: String) {
        if (name.startsWith("ro.") && !properties[name].isNullOrEmpty()) return
        properties[name] = value
        changes += name to value
    }

    private fun settle() {
        while (changes.isNotEmpty()) {
            val (name, value) = changes.poll()
            for (action in files.flatMap { it.actions }) if (action.trigger == null) {
                val wants = action.properties[name] ?: continue
                if ((wants == "*" || wants == value) && action.properties.all { (key, want) -> key == name || holds(key, want) }) action.commands.forEach(::command)
            }
        }
    }

    private fun holds(name: String, value: String): Boolean = properties[name].orEmpty().let { if (value == "*") it.isNotEmpty() else it == value }

    private fun command(line: String) {
        val words = line.split(' ', limit = 3)
        when (words[0]) {
            "setprop" -> expanded(words[2].removeSurrounding("\""))?.let { change(words[1], it) }
            "start" -> files.firstNotNullOfOrNull { it.services[words[1]] }.let { start(words[1], it) }
            "exec" -> service(Rc.Service("exec", line.substringAfter(" -- "), emptyList()))   // init waits for it
        }
    }

    private fun start(name: String, known: Rc.Service?) {
        if (name in running) return
        starts += name
        check(starts.size <= ENDLESS) { "init starts $name without end" }
        if (known == null) return   // a service of the vendor
        running += name
        change("init.svc.$name", "running")
        service(known)
        running -= name
        change("init.svc.$name", "stopped")
    }

    /** Null if a property without another value is not set: init does not do the command then. */
    private fun expanded(text: String): String? {
        var missing = false
        val value = VARIABLE.replace(text) { found ->
            val (name, other) = found.destructured
            properties[name].orEmpty().ifEmpty { if (":-" in found.value) other else "".also { missing = true } }
        }
        return value.takeIf { !missing }
    }

    private companion object {
        val VARIABLE = Regex("""\$\{([\w.-]+?)(?::-([^}]*))?\}""")
        const val ENDLESS = 1000
    }
}
