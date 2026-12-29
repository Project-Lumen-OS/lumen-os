// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.approval

import org.lumen.imageplan.digest

/**
 * What one run of the button asks the computer with the keys at one time, all of its questions together:
 *
 *     lumen-asked  1
 *     approval     the number of that run of release.yml
 *     commit       the one that the images are made from
 *     images       their word, or - as long as there are none
 *     stage        images, or the stage of the release
 *     question     its name and the SHA-256 of its job.tsv, one line for each, sorted
 *     END          the number of questions
 *
 * The table lies beside the questions as `asked-<its SHA-256>.tsv`. Anybody who writes there could lay one down, so it proves nothing by itself. But the job of the button gets the name over GitHub from
 * the run that asks, and hangs it on its public page as the name of an artifact. So the computer with the keys can see that this very table, and with it each file of each question, belongs to the
 * release that the owner has pressed the button for.
 */
internal class Asked(val approval: Long, val commit: String, val images: String?, val stage: String, questions: Map<String, String>) {
    /** The SHA-256 of each question by its name. */
    val questions: Map<String, String> = questions.toSortedMap()
    val text: String
    /** The name of the artifact, and of the table without its ending. */
    val name: String

    init {
        require(approval > 0 && Button.commit.matches(commit) && (images == null || Button.word.matches(images)) && (stage == Button.IMAGES) == (images == null) && stage in Button.STAGES + Button.IMAGES) { "no run with a commit, its images and a stage" }
        require(questions.isNotEmpty() && questions.all { (name, sha256) -> QUESTION.matches(name) && SHA.matches(sha256) && name.endsWith("-${sha256.take(16)}") }) { "no questions, or a damaged one" }
        text = (listOf(listOf(HEAD, "1"), listOf("approval", "$approval"), listOf("commit", commit), listOf("images", images ?: NONE), listOf("stage", stage)) + this.questions.map { (name, sha256) -> listOf("question", name, sha256) } +
            listOf(listOf("END", "${questions.size}"))).joinToString("") { it.joinToString("\t", postfix = "\n") }
        name = "$PREFIX${digest(text)}"
    }

    companion object {
        private const val HEAD = "lumen-asked"
        private const val NONE = "-"
        private const val PREFIX = "asked-"
        const val ENDING = ".tsv"
        private val SHA = Regex("[0-9a-f]{64}")
        private val QUESTION = Regex("[a-z]+-[A-Za-z0-9.-]{1,41}-[0-9a-f]{16}")
        /** The name of a file that is such a table. */
        val FILE = Regex("$PREFIX[0-9a-f]{64}\\$ENDING")

        /** The table [text] from the file [name]. Its name is its digest, so one that was changed is none. */
        fun read(name: String, text: String): Asked {
            val lines = text.split('\n').map { it.split('\t') }
            require(lines.size > 7 && lines.first() == listOf(HEAD, "1") && lines.last() == listOf("") && lines.subList(1, 5).map { it.first() } == listOf("approval", "commit", "images", "stage")) { "$name is no whole $HEAD" }
            val (approval, commit, images, stage) = lines.subList(1, 5).map { it.getOrNull(1).orEmpty() }
            val questions = lines.subList(5, lines.size - 2).associate { cells -> require(cells.size == 3 && cells[0] == "question") { "$name has a damaged line" }; cells[1] to cells[2] }
            return Asked(approval.toLongOrNull() ?: 0, commit, images.takeIf { it != NONE }, stage, questions).also { require(it.text == text && "${it.name}$ENDING" == name) { "$name is not what its name says" } }
        }
    }
}
