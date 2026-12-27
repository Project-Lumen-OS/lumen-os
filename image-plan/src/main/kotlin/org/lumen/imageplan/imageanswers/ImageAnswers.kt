// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imageanswers

import org.lumen.models.TrialVersion

/**
 * What stands behind the inventory of a base: the build itself has written it before it packed the image. [recorded] is false for the base that somebody built for himself: his image is an answer to
 * him alone, and the image workflow takes none.
 */
enum class BaseOrigin(val recorded: Boolean) { BUILD_STAGE(true), SELF_BUILD(false) }

/**
 * The rows that the steps of one image leave for each other: stage.tsv of its stage, packed.tsv of its packer, and
 * summary.tsv of its check, which the workflows take over. Writers and readers name a row by its entry here and nowhere by a text of
 * their own. The planner, packaging-tasks and ci compile this file, so it needs nothing beside the Kotlin library.
 */
enum class AnswerRow(word: String? = null, /** It may stand more than once. */ val many: Boolean = false) {
    // What the delivery was made from.
    PACK_STAGE("packstage"), MODEL, IMAGE, SOURCE, SOURCES, ORIGIN, /** The commit of the checkout, or none. */ COMMIT,
    /** Whether the image is as reviews.tsv has it: same, other or none, then the number of the paths that are not, the digests that differ, and what the row says about its image: checking, or tried on a projector. */ REVIEW,
    RELEASE_CANDIDATE, AUTHORIZATION, NODES, APPS, DIRECTORIES,
    BUILD_LIST, LISTED_FILES, LISTED_LINKS, FILES_WITH_OWN_EVIDENCE, AS_RECORDED,
    RULES_LIKE_ALL_BESIDE, RULES_LIKE_ONE_KIND_BESIDE, RULES_WITH_NOTHING_BESIDE, RULE_LIKE_ONE_KIND_BESIDE(many = true), RECORD(many = true),
    /** One finished package: its app, the build that made it, its SHA-256 and its version code. */ PACKAGE(many = true),
    /** What has to be signed before the image can be installed, in one sentence each. */ UNSIGNED(many = true),
    /** In the place of those, for an image with signed files: the SHA-256 of signed.tsv and of the order that it answers. */ SIGNED,
    /** The role of a key and the SHA-256 of its certificate. */ SIGNED_BY(many = true),
    /** Every path that the signature has changed, with the SHA-256 of its file before and after. */ SIGNED_FILE(many = true),

    // The system layer, in this order. Without one there is only the first row with the word none. Only a release names the commit of its sources.
    LAYER, LAYER_VERSION, LAYER_SOURCE_COMMIT, LAYER_ADDED_FILES, LAYER_REMOVED_FILES, LAYER_EDITED_FILES, LAYER_ADDED_DIRECTORIES, LAYER_REMOVED_DIRECTORIES,
    LAYER_EDITED_DIRECTORIES, LAYER_UNCHANGED_ROWS, LAYER_CHANGES, LAYER_KEY_ROWS, LAYER_STOCK_DATA_ROWS,
    LAYER_INPUT_MISSING_ROWS, LAYER_IN_PART_ROWS, LAYER_OPEN_ROWS,

    // The image and what packed it.
    IMAGE_SUMMARY, NOTE, /** The recorded image of the base, after which this one is called. */ BASE, /** The file that was read for it. */ BASE_FILE, STAGE, ARCHIVE, CONTAINER, BUDGET, FILES, COMPRESSED, CAPABILITIES, LINKS_IN_OWN_BLOCK, CLEARED_PADDINGS,
    MKFS_EROFS("mkfs.erofs"), FSCK_EROFS("fsck.erofs"), MKE2FS, DEBUGFS, E2FSCK, LIBEXT2FS("libext2fs.so.2"), /** What ran in the place of one of these in a checking build. */ OTHER_PROGRAM(many = true),
    EPOCH, UUID, UUID_SOURCE, HASH_SEED, RESERVE, FREE_BLOCKS, BUILD;

    val word: String = word ?: name.lowercase().replace('_', '-')

    /** One row with its values. */
    fun row(vararg values: Any): List<String> = listOf(word) + values.map { "$it" }

    companion object {
        const val NOT_GRANTED = "NOT_GRANTED"
        /** In the place of the values of a row about something that is not there. */
        const val NONE = "none"
        /** The words that go with every image. */
        fun note(signed: Boolean) = if (signed) "local, with signed packages, no permission to install or release" else "local, unsigned, no permission to install, sign or release"
        const val SAME = "same"
        const val OTHER = "other"

        val layer = entries.filter { it == LAYER || it.word.startsWith("layer-") }

        /** The version of a checking build. */
        const val LOCAL = "0.0.0"
        private val checking = Regex("0\\.0\\.0(-[a-z][a-z0-9]*)?")
        /** The version of an image that is made for a look, [LOCAL] with any word behind it. Nobody has to sign it. */
        fun checkingVersion(version: String) = checking.matches(version)
        /** The version of an image that never goes out: a checking one, or a trial for our own projectors. Any other one is that of a release, and every answer about it has a row [RELEASE_CANDIDATE] with the decision. */
        fun localVersion(version: String) = checkingVersion(version) || TrialVersion.read(version) != null

        fun of(word: String): AnswerRow? = entries.singleOrNull { it.word == word }
    }
}

/** What lies in the folder of a finished image, for the task that makes it and for everybody who takes it over. */
object ImageFiles {
    const val IMAGE = "system.img"
    /** The answer of the last check. */ const val SUMMARY = "summary.tsv"
    const val STAGE = "stage.tsv"
    /** What is otherwise than the reviewed state of the model, path by path. */ const val DIFFERENCES = "differences.tsv"
    /** Every file that decided the image, with its SHA-256. */ const val INPUTS = "inputs.tsv"
}

/** One answer. [rows] have the word first. */
class ImageAnswer(val rows: List<List<String>>) {
    fun all(row: AnswerRow): List<List<String>> = rows.filter { it.first() == row.word }.map { it.drop(1) }

    /** The values of the only [row] of this name, null for none and for several. */
    fun one(row: AnswerRow): List<String>? = all(row).singleOrNull()

    /** The rows of these names as they stand. */
    fun of(names: Collection<AnswerRow>): List<List<String>> = names.map { it.word }.toSet().let { words -> rows.filter { it.first() in words } }

    /** The first word that no writer knows, and the first one that stands twice and may not. */
    val unknown: String? get() = rows.map { it.first() }.firstOrNull { AnswerRow.of(it) == null }
    val twice: String? get() = rows.groupBy { it.first() }.entries.firstOrNull { (word, own) -> own.size > 1 && AnswerRow.of(word)?.many != true }?.key

    /** The text of the file. Whatever its readers would refuse is refused here, in the step that writes it. */
    fun text(): String {
        check(unknown == null && twice == null) { "BLOCKED: an answer with the row ${unknown ?: twice}, ${if (unknown != null) "which nobody knows" else "which stands twice"}" }
        check(rows.flatten().none { cell -> cell.isEmpty() || '\t' in cell || '\n' in cell }) { "BLOCKED: an answer with an empty or broken cell" }
        return rows.joinToString("") { it.joinToString("\t", postfix = "\n") }
    }

    companion object {
        fun read(text: String) = ImageAnswer(text.removeSuffix("\n").split('\n').map { it.split('\t') })
    }
}
