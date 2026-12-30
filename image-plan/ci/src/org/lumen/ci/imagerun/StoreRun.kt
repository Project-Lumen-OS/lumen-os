// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.approval.Pressed

/**
 * The plan of a press for Lumen Store. It stands in the place of [ImagePlan], under the same name and with the same rows about the run, so the scripts and the gate of a stage read both. Its [words] and [models] are
 * those of the form, and [entries] what they mean in the lists: the id, and the models that get it. [asked] are the words for the models as the owner has filled them in. [images] is the SHA-256 of the table of the images that are out, which lies beside it.
 * [there] are the names of the files that the release of the Store has. The job `store` builds another repository and gets no token, so it asks GitHub nothing.
 */
internal class StorePlan(val run: Run, val approval: Long?, val version: String, val words: List<String>, val models: List<String>, val entries: List<Pair<String, List<String>>>, val images: String, val asked: Set<String> = models.toSet(), val there: List<String> = emptyList()) {
    /** The form as the title of the run of the button has it. */
    val form get() = Pressed.store(words.toSet(), asked, version)
    val table: Table get() = Table(KIND, run.rows + listOf(listOf("approval", approval?.toString() ?: LATER), listOf("version", version), listOf("words", words.joinToString(" ")), listOf("models", models.joinToString(" ")), listOf("asked", asked.joinToString(" ")), listOf("images", images)) +
        entries.map { (id, all) -> listOf("entry", id, all.joinToString(" ")) } + there.map { listOf("there", it) })

    companion object {
        const val KIND = "storeplan-v1"
        const val IMAGES = "images.tsv"

        /** Whether the plan [file] is one of the Store. */
        fun isOne(file: Path): Boolean = Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.newBufferedReader(file).use { it.readLine() } == KIND

        /** The plan [file], whose SHA-256 the job plan has named. */
        fun read(file: Path, sha256: String?): StorePlan {
            need(sha256 != null && look(file).sha256 == sha256, "the plan is not the one of the plan job")
            val table = Table.read(KIND, file)
            fun words(text: String) = text.split(' ').onEach { need(it.matches(WORD), "the plan has a damaged word") }
            return StorePlan(Run(table.one("run"), table.one("number").toLong(), 1, table.one("revision")), table.one("approval").takeIf { it != LATER }?.let { it.toLongOrNull() ?: refuse("the plan has a damaged row approval") }, table.one("version"), words(table.one("words")),
                words(table.one("models")), table.all("entry", 2).map { it[0] to words(it[1]) }, table.one("images"), words(table.one("asked")).toSet(), table.all("there", 1).map { it.single() })
        }
        private val WORD = Regex("[a-z0-9][a-z0-9-]{0,39}")
    }
}

/**
 * What the job `store` has made: every file by its name below `files`, with its digest. The files lie in the store of the images, and only this table is an artifact. Its digest is a part of the word of the press.
 *
 * The job `core` says the same of the Lumen Cores of the press, in [CORES], before that job has begun. It runs nothing of lumen-modules, and only what stands there gets the platform key of a model.
 */
internal class StoreMade(val plan: String, val files: Map<String, Seen>) {
    val table: Table get() = Table(KIND, listOf(listOf("plan", plan)) + files.toSortedMap().map { (name, seen) -> listOf("file", name, seen.sha256, "${seen.size}") })

    companion object {
        const val KIND = "storemade-v1"
        /** Where the stage finds them below the folder of its press, beside the plan. */
        const val PLACE = "store"
        const val CORES = "cores.tsv"
        private val NAME = Regex("[a-z0-9][A-Za-z0-9._-]*(/[a-z0-9][A-Za-z0-9._-]*){0,3}")

        fun read(file: Path, plan: String): StoreMade {
            val table = Table.read(KIND, file)
            need(table.one("plan") == plan, "what was made belongs to another plan")
            val files = table.all("file", 3).associate { (name, sha256, size) ->
                need(NAME.matches(name) && SHA.matches(sha256), "a file of the press has a damaged row")
                name to Seen(sha256, size.toLongOrNull() ?: refuse("a file of the press has no size"))
            }
            need(files.isNotEmpty(), "the press has made nothing")
            return StoreMade(plan, files)
        }

        /** Lays every file below [root] into the [store], and gives the table of them. */
        fun keep(root: Path, plan: String, store: ImageStore): StoreMade = StoreMade(plan, filesOf(root).mapValues { (name, file) ->
            look(file).also { need(store.put(file, it, Kind.BETA, name), "the store has no room for a file of the press") }
        })
    }
}
