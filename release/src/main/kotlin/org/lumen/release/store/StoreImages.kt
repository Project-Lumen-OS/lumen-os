// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import org.lumen.models.Mark
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.VersionCode

/** One image that is out: the [version] of [model], and what its own Lumen Core answers and may do. */
internal data class StoreImage(val model: String, val version: ReleaseVersion, val coreApi: Int, val recipe: String, val asks: Set<String>, val commit: String) {
    val code: Int get() = requireNotNull(VersionCode.ORDERED.inside(version)) { "$version has no version code" }
}

/** What Lumen Core needs of an image beside its permissions, a row of core_needs.tsv. */
internal data class CoreNeed(val recipe: String, val commit: String, val why: String)

/** apps/store/core_permissions.tsv as one tree has it: the recipe of each model, and what the Core of each recipe asks for. */
internal class CoreTable(text: String) {
    private val rows = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    val recipes: Map<String, String> = rows.filter { it[0] == "family" }.flatMap { row -> row.drop(2).map { it to row[1] } }.toMap()
    fun asks(recipe: String): Set<String> = rows.filter { it[0] == "perm" && it[1] == recipe }.mapTo(sortedSetOf()) { it[2] }
}

/** Where the past of the repository is asked. */
internal interface Past {
    /** Every tag of a release. */
    fun tags(): List<String>
    /** The commit behind a tag. */
    fun commit(tag: String): String
    /** A file as it was at [commit], null when there was none. */
    fun file(commit: String, name: String): String?
    fun has(commit: String, earlier: String): Boolean
}

/**
 * Which images Lumen Store can bring something to, out of the releases themselves: a release is a tag, and the tree behind it says which level of
 * Lumen Core its image has and what that Core may do. So `min_os` of the catalog is looked up and not remembered.
 */
internal class StoreImages(private val models: Models, private val past: Past) {
    /** The releases with a Lumen Core, by model and version. */
    val out: List<StoreImage> by lazy {
        val trees = HashMap<String, Pair<CoreTable, Int>?>()
        val slugs = models.all.flatMap { model -> model.slugs.map { it to model.id } }.toMap()
        past.tags().mapNotNull { tag ->
            val slug = slugs.keys.filter { tag.startsWith("$it-") }.maxByOrNull { it.length } ?: return@mapNotNull null
            val version = ReleaseVersion.read(tag.removePrefix("$slug-")) ?: return@mapNotNull null
            val commit = past.commit(tag)
            val (table, level) = trees.getOrPut(commit) { tree(commit) } ?: return@mapNotNull null
            val model = slugs.getValue(slug)
            val recipe = table.recipes[model] ?: return@mapNotNull null
            StoreImage(model, version, level, recipe, table.asks(recipe), commit)
        }.distinctBy { it.model to it.version }.sortedWith(compareBy({ it.model }, { it.version }))
    }

    private fun tree(commit: String): Pair<CoreTable, Int>? {
        val table = past.file(commit, TABLE) ?: return null
        val level = past.file(commit, PROTOCOL)?.let(::level) ?: return null
        return CoreTable(table) to level
    }

    /** Why the Core of [now] cannot go to [image], empty when it can. Android gives the update of a system app no permission that the one of the image did not ask for. */
    fun against(image: StoreImage, now: CoreTable, needs: List<CoreNeed>): List<String> {
        val recipe = now.recipes[image.model] ?: return listOf("no Core of today for ${image.model}")
        if (recipe != image.recipe) return listOf("the Core of the image is ${image.recipe}, the one of today $recipe")
        return (now.asks(recipe) - image.asks).map { it.removePrefix("android.permission.") } +
            needs.filter { it.recipe == recipe && !past.has(image.commit, it.commit) }.map { it.why }
    }

    companion object {
        const val TABLE = "apps/store/core_permissions.tsv"
        const val NEEDS = "apps/store/core_needs.tsv"
        const val PROTOCOL = "apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java"

        /** The level that a CoreProtocol answers. */
        fun level(protocol: String): Int = Regex("""\bint API = (\d+);""").find(protocol)?.groupValues?.get(1)?.toInt() ?: error("$PROTOCOL has no level")

        fun needs(text: String): List<CoreNeed> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val row = line.split('\t')
            require(row.size == 3 && Regex("[0-9a-f]{40}").matches(row[1])) { "$NEEDS: $line" }
            CoreNeed(row[0], row[1], row[2])
        }

        /** The number of the release after [last]: one more, as the rule of the releases has it. */
        fun after(last: ReleaseVersion): ReleaseVersion = if (last.mark == null) last.copy(patch = last.patch + 1, mark = Mark.BETA, number = 1) else last.copy(number = last.number + 1)
    }
}

/**
 * The task `storeImages`: a table of the images that are out, for the catalog of Lumen Store. With a file as its word it writes the table there
 * (storeDraft of lumen-modules takes it), and it always says from which release on each model can take the Core of this tree.
 */
class StoreImagesStep : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> {
        val tree = root.toPath()
        val images = StoreImages(Models.of(tree), GitPast(tree))
        val now = CoreTable(Files.readString(tree.resolve(StoreImages.TABLE)))
        val needs = StoreImages.needs(Files.readString(tree.resolve(StoreImages.NEEDS)))
        val level = StoreImages.level(Files.readString(tree.resolve(StoreImages.PROTOCOL)))
        if (images.out.isEmpty()) return listOf("no release with a Lumen Core among the tags. They come with git fetch --tags")
        val table = StringBuilder("# The images that are out, by ./gradlew :release:storeImages of lumen-os. core: whether the Lumen Core of today, level $level, can go there through the Store.\n")
            .append("# A row with `next` is the release that comes after the last one. Its image has this Core itself.\n# model\tversion\tcode\tcore_api\trecipe\tcore\n")
        for ((model, all) in images.out.groupBy { it.model }) {
            val why = all.associateWith { images.against(it, now, needs) }
            for ((image, against) in why) table.append(listOf(model, image.version, image.code, image.coreApi, image.recipe, if (against.isEmpty()) "yes" else "no").joinToString("\t", postfix = "\n"))
            // the one that comes next has the Core of this tree itself
            val next = StoreImages.after(all.last().version)
            table.append(listOf(model, next, VersionCode.ORDERED.inside(next), level, now.recipes[model] ?: "-", "next").joinToString("\t", postfix = "\n"))
            // an image in between may lack something again: only what has held since then counts
            val first = all.takeLastWhile { why.getValue(it).isEmpty() }.firstOrNull()
            println(if (first != null) "$model\t${first.version}\t${first.code}"
                else "$model\t$next\t${VersionCode.ORDERED.inside(next)}\tnot out yet. ${all.last().version} lacks: ${why.getValue(all.last()).joinToString(", ")}")
        }
        words.firstOrNull { it.isNotBlank() }?.let { Files.writeString(Path.of(it), table) }
        return emptyList()
    }
}

/** The repository of this checkout. */
private class GitPast(private val root: Path) : Past {
    private fun git(vararg words: String): Pair<Int, String> {
        val process = ProcessBuilder(listOf("git", "-C", "$root") + words).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        process.outputStream.close()
        val said = process.inputStream.use { it.readAllBytes().decodeToString() }
        return process.waitFor() to said
    }

    override fun tags() = git("tag").second.lines().filter { it.isNotBlank() }
    override fun commit(tag: String) = git("rev-parse", "refs/tags/$tag^{commit}").let { (code, said) -> if (code == 0) said.trim() else error("git knows no commit of $tag") }
    override fun file(commit: String, name: String) = git("show", "$commit:$name").let { (code, said) -> said.takeIf { code == 0 } }
    override fun has(commit: String, earlier: String) = when (val code = git("merge-base", "--is-ancestor", earlier, commit).first) {
        0 -> true
        1 -> false
        else -> error("git cannot say whether $commit has $earlier ($code)")
    }
}
