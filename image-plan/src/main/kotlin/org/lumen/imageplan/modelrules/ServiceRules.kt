// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import org.lumen.models.PlanFile

/** An init file by its sections, without comments and with the lines that go on in the next one put together. */
internal class InitFile(val name: String, text: String) {
    class Section(val head: String, val lines: List<String>) {
        val words: List<String> get() = blanks.split(head)
        /** What stands behind the option [name], once for each time. */
        fun option(name: String): List<List<String>> = lines.map(blanks::split).filter { it[0] == name }.map { it.drop(1) }
    }

    val sections: List<Section> = buildList {
        var head: String? = null
        var lines = mutableListOf<String>()
        fun end() { head?.let { add(Section(it, lines)) }; lines = mutableListOf() }
        for (line in text.replace(goesOn, " ").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }) {
            if (line.startsWith("on ") || line.startsWith("service ") || line.startsWith("import ")) { end(); head = line } else lines += line
        }
        end()
    }

    private companion object { val blanks = Regex("\\s+"); val goesOn = Regex("\\\\\\n") }
}

/**
 * What init does with the property actions of one file: a changed property runs every action that waits for it, one after the other, and the start of a [helper] that still runs is ignored.
 */
private class InitPlay(init: InitFile, private val helper: String) {
    private class Action(val needs: Map<String, String>, val commands: List<List<String>>)

    private val actions = init.sections.filter { it.head.startsWith("on ") }.mapNotNull { section -> needs(section)?.let { Action(it, section.lines.map { line -> line.split(' ') }) } }
    private val properties = HashMap<String, String>()
    private val changed = ArrayDeque<String>()
    var starts = 0
        private set
    var running = false
        private set

    fun set(name: String, value: String) { change(name, value); settle() }

    /** The helper has ended, and has not seen what came meanwhile. */
    fun end() { running = false; set("init.svc.$helper", "stopped") }

    private fun change(name: String, value: String) { properties[name] = value; changed += name }

    private fun settle() {
        while (changed.isNotEmpty()) {
            val name = changed.removeFirst()
            actions.filter { name in it.needs && it.needs.all { (key, wanted) -> if (wanted == "*") !properties[key].isNullOrEmpty() else properties[key] == wanted } }.flatMap { it.commands }.forEach(::run)
        }
    }

    private fun run(command: List<String>) {
        if (command[0] == "setprop" && command.size == 3) change(command[1], command[2])
        if (command == listOf("start", helper) && !running) { running = true; starts++; change("init.svc.$helper", "running") }
    }

    companion object {
        /** The properties that an action waits for, null for one that waits for an event of the boot. */
        fun needs(section: InitFile.Section): Map<String, String>? = section.head.removePrefix("on ").split("&&").map { it.trim() }.takeIf { all -> all.all { it.startsWith("property:") && '=' in it } }
            ?.associate { it.removePrefix("property:").substringBefore('=') to it.substringAfter('=') }
    }
}

/**
 * The place of every service of an image when the memory gets short. Without an answer of its init file a service stands at -1000, and nothing ever stops it, neither lmkd nor the
 * kernel. A helper that grows there makes the kernel stop the system instead: the awk of the log keeper once held 3 GB, and Bluetooth and the projector app went (a report of an X50
 * Ultra Max). So [TABLE] has a decision for every service and every command that init runs by itself:
 *
 * * `lasting`, it runs as long as the projector, and its init file says exactly this number,
 * * `stock`, a service of the vendor whose init file is the one of the stock and says none,
 * * `short`, it ends by itself, so init must not start it again: it is `oneshot`,
 * * `awaited`, an init file of Android starts it with `exec_start` and waits for its end,
 * * `command`, what stands behind `exec` or `exec_background`. It ends by itself too.
 *
 * A `short` service that a property with any value starts (`on property:NAME=*`) answers the requests of an app. Init ignores the start of a oneshot that still runs, so a request that comes
 * while it ends would be lost: init has to start it once more behind that end, and only once, also when it cannot run.
 */
internal class ServiceRules(private val files: RuleFiles) {
    private class Decision(val kind: String, val place: String)

    private val table: Map<String, Decision> by lazy {
        val rows = files.need(TABLE).lines().filter { it.isNotBlank() }.map { it.split('\t') }
        if (rows[0] != listOf("init-services", "1") || rows[1] != listOf("kind", "name", "place", "why") || rows.drop(2).any { it.size != 4 || it[0] !in kinds || it[3].isBlank() || (it[0] == LASTING) != (it[2] != "-") }) throw RuleBroken("$TABLE: not a table of the format 1")
        rows.drop(2).map { it[1] }.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { throw RuleBroken("$TABLE: ${it[0]} is there twice") }
        rows.drop(2).associate { it[1] to Decision(it[0], it[2]) }
    }
    private val used = HashSet<String>()

    fun faults(plan: PlanFile): List<String> {
        val inits = plan.inits.map { InitFile(it, files.need(it)) }
        return inits.flatMap { init -> init.sections.flatMap { section -> if (section.head.startsWith("service ")) service(init.name, section) else commands(init.name, section) + requests(init, section) } }
    }

    private fun requests(init: InitFile, section: InitFile.Section): List<String> {
        val needs = InitPlay.needs(section) ?: return emptyList()
        return needs.filterValues { it == "*" }.keys.flatMap { request -> section.option("start").map { it[0] }.filter { table[it]?.kind == "short" }.mapNotNull { helper ->
            val play = InitPlay(init, helper)
            for ((name, value) in needs) if (name != request) play.set(name, value)
            play.set(request, "one")
            play.set(request, "two")
            play.end()
            val again = play.starts
            play.end()
            when {
                again != 2 -> "${init.name}: a request in $request is lost when it comes while $helper ends. Init has to start it once more, as lumen_kmod.rc says"
                play.running -> "${init.name}: init starts $helper again and again after a request in $request"
                else -> null
            }
        } }
    }

    private fun service(file: String, section: InitFile.Section): List<String> {
        val name = section.words[1]
        val where = "$file: the service $name"
        val places = section.option(OPTION)
        // init says one line in its log about an option that it does not know, and goes on with -1000.
        val wrong = section.lines.map { it.substringBefore(' ') }.filter { it.startsWith("oom") && it != OPTION }.map { "$where: init has no option $it, it is $OPTION" } +
            (if (places.size > 1) listOf("$where says $OPTION ${places.size} times") else emptyList()) + places.filter { it.size != 1 || (it[0].toIntOrNull() ?: 9999) !in -1000..1000 }.map { "$where: $OPTION is one number between -1000 and 1000" }
        val decision = table[name].also { used += name } ?: return wrong + "$where has no row in $TABLE. Somebody has to decide what happens to it when the memory gets short"
        val place = places.firstOrNull()?.firstOrNull()
        return wrong + when (decision.kind) {
            LASTING -> if (place == decision.place) emptyList() else listOf("$where runs as long as the projector: $TABLE says ${decision.place}, and the file ${place ?: "nothing, which is -1000"}")
            "stock" -> if (place == null) emptyList() else listOf("$where is the one of the stock, which has no $OPTION")
            "awaited" -> emptyList()
            "short" -> if (section.lines.any { it == "oneshot" }) emptyList() else listOf("$where ends by itself, says $TABLE, and init would start it again and again: no oneshot")
            else -> listOf("$where: $TABLE says that it is a ${decision.kind}")
        }
    }

    private fun commands(file: String, section: InitFile.Section): List<String> = (section.option("exec") + section.option("exec_background")).filter { "--" in it }.map { it.drop(it.indexOf("--") + 1).joinToString(" ") }
        .filter { command -> used += command; table[command]?.kind != "command" }.map { "$file runs \"$it\", which has no row in $TABLE. It has to end by itself" }

    /** To be asked behind all plans. */
    fun unused(): List<String> = (table.keys - used).map { "$TABLE: no image has $it any more" }

    private companion object {
        const val TABLE = "image-plan/policy/services.tsv"
        const val OPTION = "oom_score_adjust"
        const val LASTING = "lasting"
        val kinds = setOf(LASTING, "stock", "short", "awaited", "command")
    }
}
