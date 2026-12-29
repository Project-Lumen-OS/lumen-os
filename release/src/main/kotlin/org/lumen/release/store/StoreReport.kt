// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.imagerun.ImageForm
import org.lumen.ci.imagerun.Kind
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.StoreItem
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreList.Companion.isFor
import org.lumen.imageplan.storelist.StoreList.Companion.models
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.storelist.StoreUnread
import org.lumen.imageplan.table
import org.lumen.imageplan.text
import org.lumen.imageplan.textOrNull
import org.lumen.models.Models
import org.lumen.release.Git
import org.lumen.release.Refused
import org.lumen.release.need
import org.lumen.release.publish.HubFailed
import org.lumen.release.publish.RunReport

/** One version of an entry that a set has for some models and the set before it does not, or the other way round. */
internal class StoreNews(val id: String, val name: String, val kind: String, val code: Long, val version: String, val since: String, val models: List<String>) {
    companion object {
        /** What the list v4 of [set] has and the one of [before] does not. */
        fun of(set: StoreSet, before: StoreSet): List<StoreNews> = set.v4.entries.flatMap { (id, entry) ->
            fun rows(of: StoreSet) = StoreList.builds(of.v4.entries[id]).flatMap { build -> build.models().map { model -> Triple(model, build.number("version_code"), build) } }
            val known = rows(before).map { it.first to it.second }.toSet()
            rows(set).filter { (it.first to it.second) !in known }.groupBy { it.second to it.third.text("min_os") }.map { (key, all) ->
                StoreNews(id, entry.table("name")["en"].textOrNull() ?: id, entry.text("kind"), key.first, all.first().third.text("version_name"), key.second, all.map { it.first })
            }
        }
    }
}

/** The last page of a press for Lumen Store, for the owner: what he has asked for, what is out now, from which image on, and the fields for the way back. */
internal class StoreReport(private val desk: StoreDesk) {
    fun write(words: String, version: String, models: List<String>, ends: String, to: Path) {
        val said = ends.split(',').associate { it.substringBefore('=') to it.substringAfter('=') }
        need(said.keys.containsAll(JOBS.keys)) { "-Pends names the jobs ${JOBS.keys.joinToString(" ")}" }
        val out = said["publish"] == RunReport.GOOD
        val back = version == StorePress.BACK
        // The rest of the page counts too when somebody does not answer.
        val news = if (out) try { news(back) } catch (stopped: Exception) { if (stopped !is Refused && stopped !is StoreUnread && stopped !is HubFailed) throw stopped; listOf("What is out could not be read: ${stopped.message}") } else emptyList()
        Files.writeString(to.resolve("summary.md"), buildString {
            appendLine("## ${if (!out) "Nothing went into Lumen Store" else if (back) "Taken back in Lumen Store" else "Released in Lumen Store"}\n")
            appendLine("Asked for: `${words.ifEmpty { "nothing" }}`, version `$version`${if (models.isEmpty()) "" else ", for ${models.joinToString(" ")}"}.\n")
            appendLine("| what | how it ended |\n|---|---|")
            for ((job, what) in JOBS) appendLine("| $what | ${RunReport.ENDS[said[job]] ?: said[job]} |")
            if (news.isNotEmpty()) { appendLine(); news.forEach(::appendLine) }
            appendLine("\n### What is left for a person\n")
            for (line in left(words, back, models, said, out)) appendLine("* $line")
        })
    }

    private fun news(back: Boolean): List<String> {
        val names = desk.names
        val (set, before) = StoreSets.serials(names).take(2).map(desk.sets::released).also { need(it.size == 2) { "the release ${StoreSets.TAG} has no two sets of lists" } }
        fun label(ids: List<String>) = ids.map { desk.models[it] }.joinToString(", ") { it.label() }
        fun rows(all: List<StoreNews>) = all.flatMap { one -> listOf("| ${one.name} | ${one.version} | ${label(one.models)} | ${one.since} |") }
        val (new, gone) = StoreNews.of(set, before) to StoreNews.of(before, set)
        return listOf("The lists go from ${before.serial} to ${set.serial}. Every other entry is as it was.") +
            (if (new.isEmpty()) emptyList() else listOf("", "| ${if (back) "offered again" else "new"} | version | projectors | from Lumen OS |", "|---|---|---|---|") + rows(new)) +
            (if (gone.isEmpty()) emptyList() else listOf("", "| not offered any more | version | projectors | from Lumen OS |", "|---|---|---|---|") + rows(gone)) +
            (if (back) listOf("", "Whoever has installed it keeps it.") else listOf("", "On an older Lumen OS of these projectors nothing changes. Nothing installs by itself: the Store shows it, and the user presses."))
    }

    private fun left(words: String, back: Boolean, models: List<String>, said: Map<String, String>, out: Boolean): List<String> = when {
        said["ask"] != RunReport.GOOD -> listOf("The form cannot be done, the reason is above. Fill in another one.")
        said["build"] != RunReport.GOOD -> listOf("Nothing went out. The reason is above. `Re-run failed jobs` goes on where it stopped, or press the button once more.")
        !out -> listOf("`Re-run failed jobs` goes on with the upload where it stopped. The server takes nothing before all of it is there. If other lists have come out meanwhile, press the button once more.")
        else -> listOfNotNull("Something that the Store offers these projectors could not be got as it should be, the reasons are above. `Re-run failed jobs` asks once more. If the server does not take the lists, its journal says why (lumen-infra, store/README.md).".takeIf { said["offers"] != RunReport.GOOD },
            "What the Store has now is written down on a branch of its own: open the pull request by the link of the job `next` on this page, and merge it when it is green.".takeIf { !back },
            "If it was bad: the same button with models `${models.joinToString(" ")}`, kind `store`, store `$words` and version `${StorePress.BACK}`. Everything else stays as it is.".takeIf { !back })
    }

    private companion object {
        val JOBS = linkedMapOf("ask" to "The form", "build" to "Packages, lists, signatures", "publish" to "Upload for the server of the Store", "offers" to "What users get, asked as they do")
    }
}

/** `storeAfter`: what belongs into this repository behind a press: what each published module says to Lumen Core, the version of a Lumen Core that is out, and the next one in the sources. */
internal class StoreAfter(private val desk: StoreDesk) {
    fun run() {
        val names = desk.names
        val sets = StoreSets.serials(names).take(2).map(desk.sets::released)
        need(sets.size == 2) { "no press has brought anything into the Store yet" }
        val (set, before) = sets
        published(set.serial, names)
        val news = StoreNews.of(set, before)
        // The numbers of before stay after a step back: whoever has the package keeps it, and Android takes none with a lower one.
        cores(news.filter { it.kind == StoreItem.CORE && it.code > (StoreList.builds(before.v4.entries[it.id]).maxOfOrNull { build -> build.number("version_code") } ?: 0) }, set.serial)
    }

    private fun published(serial: Long, names: List<String>) {
        val name = StoreOut.published(serial).takeIf(names::contains) ?: return
        val file = desk.root.resolve(PUBLISHED)
        val said = desk.hub.file(StoreSets.TAG, name) ?: throw Refused("$name cannot be read")
        val old = Files.readAllLines(file)
        // Its rows go behind those of the same module, as storeDraft has written them, and no row of this tree goes.
        val rows = said.decodeToString().lines().filter { it.isNotEmpty() && !it.startsWith("#") && it !in old }
        val all = rows.fold(old) { now, row ->
            need(row.split('\t').size == 4) { "$name has a damaged row" }
            val (id, version) = row.split('\t')
            if (now.any { it.split('\t').take(2) == listOf(id, version) }) return@fold now
            val at = now.indexOfLast { it.substringBefore('\t') == id }.let { if (it < 0) now.size else it + 1 }
            now.take(at) + row + now.drop(at)
        }
        if (all != old) Files.writeString(file, all.joinToString("") { "$it\n" })
        desk.say("${all.size - old.size} rows are new in $PUBLISHED")
    }

    private fun cores(news: List<StoreNews>, serial: Long) {
        if (news.isEmpty()) return
        val module = desk.root.resolve("image-plan")
        val (registry, codes) = Registry.load(module) to PublishedCodes.load(module)
        val table = module.resolve(PublishedCodes.TABLE)
        val raised = mutableSetOf<String>()
        for (one in news) for (model in one.models) {
            val row = codes.of(registry.model(model), "LumenProjector") ?: throw Refused("${PublishedCodes.TABLE} has no row for the Lumen Core of $model")
            if ((row.code ?: 0) < one.code) {
                val new = listOf(row.app, row.line, row.owner, "${one.code}", one.version, "lumen-store-$serial", "store", "-").joinToString("\t")
                Files.writeString(table, Files.readAllLines(table).joinToString("") { line -> (if (line.split('\t').take(2) == listOf(row.app, row.line)) new else line) + "\n" })
            }
            val version = CoreVersion.of(desk.models[model], Models.reader(desk.root)) ?: throw Refused("nobody can read the version of the Lumen Core of $model")
            if (version.code > one.code || !raised.add(version.file)) continue
            need(version.code.toLong() == one.code) { "the sources have the Lumen Core ${version.code} for $model, and the Store has ${one.code}" }
            val file = desk.root.resolve(version.file)
            Files.writeString(file, version.raised(Files.readString(file)))
            desk.say("${version.file} has the version behind ${one.version} now")
        }
    }

    private companion object { const val PUBLISHED = "apps/core/lumen-module-api/published.tsv" }
}

/**
 * A question before images are made, a part of `releaseKnown`. A Lumen Core that the Store has brought out has its row in published/codes.tsv, and the version behind it in the sources, only when somebody has merged
 * the change behind that press. An image that is made before that could have another Lumen Core under the same number. Android would go on with the one of the Store, and nobody would be told.
 */
internal class StoreCodes(private val desk: StoreDesk) {
    /** Refuses the form of this run if the tables of its commit do not know what the Store has for its projectors. A stage has no form: what it goes on with was asked before it was made. */
    fun ask() {
        val raw = desk.env["LUMEN_IMAGE_FORM"]?.takeIf { it.isNotBlank() } ?: return
        try { check(raw, desk.env["LUMEN_COMMIT"]?.ifBlank { null } ?: desk.env["LUMEN_REVISION"] ?: "HEAD") } catch (wrong: Refused) { desk.page("### Lumen images: not started\n${wrong.message}\n"); throw wrong }
    }

    internal fun check(raw: String, commit: String) {
        val registry = Registry.load(desk.root.resolve("image-plan"))
        // The step behind this one says what is wrong with a form. That of a press for the Store is asked by storeAsk, and an earlier run was asked when it began.
        val form = try { ImageForm.read(raw, registry) } catch (_: IllegalArgumentException) { return }
        if (form.kind == Kind.CHECK || form.images != null) return
        val codes = PublishedCodes.parse(Git(desk.root).file(commit, "image-plan/${PublishedCodes.TABLE}") ?: return)
        val names = desk.names
        val late = form.declared(registry).filter { model ->
            val known = codes.of(model, "LumenProjector")?.code ?: 0
            // The names say whether there may be one, and the signed lists whether it was ever out.
            names.any { name -> name.endsWith("-${model.id}.apk") && (Regex("-([0-9]{1,9})-[a-z0-9]+\\.apk$").find(name)?.groupValues?.get(1)?.toLong() ?: 0) > known } &&
                desk.sets.all(names).any { set -> set.v4.entries.values.filter { it.text("kind") == StoreItem.CORE }.flatMap(StoreList::builds).any { it.isFor(setOf(model.id)) && it.number("version_code") > known } }
        }.map { it.id }
        need(late.isEmpty()) { "Lumen Store has a newer Lumen Core for ${late.joinToString(" ")} than ${PublishedCodes.TABLE} of ${commit.take(12)} says. Merge the change behind that press first, its link is on the page of its run, and build a commit that has it" }
    }
}
