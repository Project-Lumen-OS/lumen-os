// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.Button

/** A form of the repository that has the runners: its fields, and what it gives to the called workflow. It has no step of its own. */
internal class ImageCaller(private val text: String) {
    val top: Map<String, Any> = Yaml.read(text)
    val fields: Map<String, Map<String, Any>> = inputsOf(top, "workflow_dispatch")
    val defaults = fields.mapValues { "${it.value["default"] ?: ""}" }
    val uses: String
    private val with: Map<String, String>

    init {
        val job = (top["jobs"] as? Map<*, *>)?.values?.singleOrNull() as? Map<*, *> ?: refuse("the form has not the one job that calls the workflow")
        need(job.keys == setOf("uses", "with"), "the job of the form does something else than to call the workflow")
        uses = "${job["uses"]}"
        with = (job["with"] as Map<*, *>).entries.associate { "${it.key}" to "${it.value}" }
    }

    /** What the called workflow sees as its inputs when the form was filled in with [form]. */
    fun given(form: Map<String, String>): Map<String, String> =
        with.mapValues { Expression.fill(it.value, Scope(mapOf("inputs" to jsonOf(form)))) }

    /** What the form gives has to be what [workflow] in the file [name] asks for, and it may ask for nothing more. */
    fun fits(workflow: Workflow, name: String) {
        // The images follow main. The rules of a release change only when the owner writes another commit into the form.
        need(uses.removePrefix("$PUBLIC/$name@").let { it != uses && if (name == STAGE) it.matches(COMMIT) else it == "main" }, "the form calls something else than $name of ${if (name == STAGE) "one full commit" else "main"}")
        need(with.keys == workflow.inputs.keys, "the form has to give ${workflow.inputs.keys.joinToString(" ")}")
        need((with.filterKeys { it.endsWith("runner") }).values.let { labels -> labels.toSet().size == labels.size && labels.all(LABEL::matches) }, "a label of the runners is not one plain word, or two are the same")
        need(top["permissions"] == mapOf("contents" to "read", "actions" to "read") && "secrets" !in text, "the form asks for more than it needs")
    }

    companion object {
        const val PUBLIC = Button.PUBLIC
        private val COMMIT = Regex("[0-9a-f]{40}")
        private val LABEL = Regex("lumen-[a-z0-9-]+")
        private const val TARGETS = "[TARGETS]"

        private val LIST = Regex("options: \\[choose, all, [^\\]]*]")
        private fun list(registry: Registry) = "[${Choice.words(registry).joinToString()}]"

        /** The forms as they belong into the other repository, with the words of the [registry] and the [commit] whose rules judge a release. */
        fun forms(checkout: Path, registry: Registry, commit: String? = null): Map<String, String> = listOf(FORM, STAGE_FORM).associate { file ->
            file.substringAfterLast('/') to Files.readString(checkout.resolve(file)).replace(TARGETS, list(registry)).let { if (commit == null) it else it.replace(NO_COMMIT, commit) }
        }
        private val NO_COMMIT = "0".repeat(40)

        /** The commit that the form of a stage in [text] names, null for none. */
        fun pin(text: String): String? = Regex("/stage\\.yml@([0-9a-f]{40})\\n").find(text)?.groupValues?.get(1)?.takeIf { it != NO_COMMIT }

        /** The workflow [file] of the public repository with the words of the [registry] in its button. */
        fun button(checkout: Path, registry: Registry, file: String): String = Files.readString(checkout.resolve(file)).let { text ->
            need(LIST.findAll(text).count() == 1, "$file has not the one list of the models")
            LIST.replace(text) { "options: ${list(registry)}" }
        }
        /** The two buttons that have it. */
        val BUTTONS = listOf(JOBS, RELEASE)

        /** The full commit that somebody means by [said], a name or a commit. It has to be on main, and `check` has asked it everything there: no other one may judge a release. */
        fun proven(checkout: Path, said: String): String {
            val commit = RulesBehind.commit(checkout, if (said == "main") "origin/main" else said) ?: refuse("this clone has no commit $said, get it with git fetch origin")
            need(RulesBehind.onMain(checkout, commit), "$commit is not on origin/main of this clone")
            val asked = ProcessBuilder("bash", "${checkout.resolve("image-plan/ci/checked.sh")}").inheritIO()
            asked.environment().putAll(mapOf("GITHUB_API_URL" to "https://api.github.com", "REPOSITORY" to PUBLIC, "COMMIT" to commit))
            need(asked.start().waitFor() == 0, "nobody has asked $commit everything on main, so it judges no release")
            return commit
        }
    }
}

/**
 * CHECKOUT DIRECTORY WRITE COMMIT: compares the buttons of this checkout, and the forms in .github/workflows of the repository with the runners if a directory is given, with
 * these sources, or writes them. The form of a stage keeps the commit that it names, unless COMMIT is another one, such as main. A list that is behind does no harm, because the field models takes every
 * word and the plan refuses what these sources do not have. How far the commit of a stage is behind main is said each time.
 */
fun main(args: Array<String>) {
    val checkout = Path.of(args[0])
    val write = args[2] == "true"
    try {
        val registry = Planner.load(checkout.resolve("image-plan/registry.toml")).registry
        val place = args[1].takeIf { it.isNotEmpty() }?.let(Path::of)?.also { need(Files.isDirectory(it), "the directory with the forms is not there") }
        val before = place?.resolve(STAGE_FORM.substringAfterLast('/'))?.takeIf(Files::exists)?.let { ImageCaller.pin(Files.readString(it)) }
        val commit = args[3].takeIf { it.isNotEmpty() }?.let { if (it == before) it else ImageCaller.proven(checkout, it) } ?: before
        val files = ImageCaller.BUTTONS.associate { checkout.resolve(it) to ImageCaller.button(checkout, registry, it) } + place?.let { ImageCaller.forms(checkout, registry, commit).mapKeys { (name, _) -> it.resolve(name) } }.orEmpty()
        for ((file, text) in files) {
            val same = Files.exists(file) && Files.readString(file) == text
            if (!same && write) Files.writeString(file, text)
            need(same || write, "$file is another one than in these sources, write it again with -PimageFormsWrite=true")
            println("IMAGE FORM ${file.fileName} ${if (same) "is the one of these sources" else "written"}")
        }
        if (place == null) return
        println("IMAGE FORM the programs of a release are those of ${commit ?: "no commit yet, so no stage starts: give -PimageFormsCommit=main"}")
        if (commit == null) return
        if (before != null && before != commit) println("IMAGE FORM what is new in them: ${RulesBehind.difference(before, commit)}")
        when (val behind = RulesBehind.count(checkout, commit)) {
            null -> println("IMAGE FORM this clone does not know how far they are behind main: git fetch origin")
            0 -> println("IMAGE FORM main has no newer ones")
            else -> println("IMAGE FORM main has $behind newer changes of them. -PimageFormsWrite=true -PimageFormsCommit=main takes them over: ${RulesBehind.difference(commit, "main")}")
        }
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(2)
    }
}
