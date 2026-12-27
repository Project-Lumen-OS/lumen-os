// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

/** A table of the policy that nobody can read, or that says something without a meaning. */
internal class PolicyRefused(where: String) : IllegalArgumentException("BLOCKED: image policy: $where")

/** About which images an exception can speak: those of a recipe or of models with a flag. There is no word for a single model. */
internal data class PolicyScope(val recipe: String, val flags: Set<String>)

/** What the rules see at a path that is no directory and no link. Null for a file whose digest or length nobody has worked out: a package of this build, which is known by its name. */
internal class PolicyFile(val sha256: String?, val size: Long?)

/** A finished tree. A path begins at the root of the partition, as system/build.prop. */
internal interface PolicyTree {
    /** Null for a directory and for a link. */
    val nodes: Map<String, PolicyFile?>
    fun bytes(path: String): ByteArray
    /** The name that a package says about itself, null if it has no manifest. */
    fun owner(path: String): String?
}

/** One thing that a tree may not be. [what] names the place, the rule and its line, about the tree of a build as about a finished image. */
internal data class PolicyProblem(val rule: String, val what: String)

/** Everything that is wrong with a tree. [excused] are the lines of exceptions.tsv without which there would be more, and [version] is the one that the tree says. */
internal class PolicyAnswer(val problems: List<PolicyProblem>, val excused: Set<Int>, private val version: String?) {
    /** A line for each problem. */
    fun lines(model: String): List<String> = problems.map { "${it.rule} $model ${version ?: "-"} ${it.what}" }
}

/**
 * What no image may be, for every recipe alike: the tables in policy/ of the module. Which file an image has, with its owner, mode and label, is said by the plan of a model and its review, and not
 * here. The class knows no recipe and no model. The release asks a finished image the same, by its own bytes (FinishedImage.kt).
 */
internal class ImagePolicy(private val rules: List<PolicyRule>, private val excuses: List<PolicyExcuse>, /** Every file that the policy was read from, with its SHA-256. */ val sources: Map<String, String>) {
    /**
     * Gives the property files of [files] that have to be other ones, so that each state that the policy writes is as it should be: no line says anything else, and the product file, which init
     * reads last, says it. A path is the one below the system directory. No file changes where all of that is so already.
     */
    fun write(files: Map<String, ByteArray>, scope: PolicyScope): Map<String, ByteArray> {
        val made = files.filterKeys(PropertyFile::isOne).toMutableMap()
        for (rule in rules.filterIsInstance<ValueRule>().filter { it.writes }) {
            val want = excuses.wanted(rule, scope).text
            made.replaceAll { path, bytes -> PropertyFile.with(bytes, rule.key, want, needed = path == PropertyFile.PRODUCT) }
        }
        return made.filter { (path, bytes) -> !bytes.contentEquals(files.getValue(path)) }
    }

    /** Everything about the finished [tree] of a model of this [scope] that no image may have, in the order of the rules. */
    fun ask(tree: PolicyTree, scope: PolicyScope): PolicyAnswer {
        val seen = PolicySeen(tree, scope, excuses)
        val problems = rules.flatMap { rule -> rule.ask(seen).map { PolicyProblem(rule.name, "$it: ${rule.why} ($DIRECTORY/$RULES line ${rule.line})") } }
        return PolicyAnswer(problems, seen.excused, seen.version)
    }

    /** What is wrong with exceptions.tsv for the images of all [scopes]: a row that speaks about none of them, and one that no image needs. [used] are the lines that were needed. */
    fun idle(scopes: Collection<PolicyScope>, used: Set<Int>): List<String> = excuses.mapNotNull { row ->
        if (scopes.none(row::holds)) "$EXCEPTIONS line ${row.line}: no model has ${row.scope}" else if (row.line !in used) "$EXCEPTIONS line ${row.line}: no image needs it" else null
    }

    /** What the file with this digest is, if it is one of a manufacturer. Not only an image may have none of them, the repository has none either. */
    fun device(sha256: String): String? = rules.filterIsInstance<FileRule>().firstNotNullOfOrNull { it.known.digests[sha256] }

    /** The lists of digests that the policy knows, by their place in the checkout. */
    fun knows(list: String) = list in sources

    companion object {
        /** Where the tables lie in the checkout. */
        const val DIRECTORY = "image-plan/policy"
        const val RULES = "rules.tsv"
        const val EXCEPTIONS = "exceptions.tsv"

        /** No rule at all, for a neutral tree. No image is made with it. */
        val NONE = ImagePolicy(emptyList(), emptyList(), emptyMap())

        /** [read] gives a file by its place in the checkout. */
        fun load(read: (String) -> ByteArray): ImagePolicy = PolicyTables(read).policy()
    }
}
