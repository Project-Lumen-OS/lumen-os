// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import org.lumen.imageplan.approval.CoreTable
import org.lumen.imageplan.storelist.StoreSeen
import org.lumen.models.Mark
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.VersionCode
import org.lumen.release.Git

/** One image that is out: the [version] of [model], and what its own Lumen Core answers and may do. [coreCode] is the version code of that Core, null if its tree does not say it. */
internal data class StoreImage(val model: String, val version: ReleaseVersion, val coreApi: Int, val recipe: String, val asks: Set<String>, val commit: String, val coreCode: Int? = null) {
    val code: Int get() = requireNotNull(VersionCode.ORDERED.inside(version)) { "$version has no version code" }
}

/** What Lumen Core needs of an image beside its permissions, a row of core_needs.tsv. */
internal data class CoreNeed(val recipe: String, val commit: String, val why: String)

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
        val files = HashMap<Pair<String, String>, String?>()
        val slugs = models.all.flatMap { model -> model.slugs.map { it to model.id } }.toMap()
        past.tags().mapNotNull { tag ->
            val slug = slugs.keys.filter { tag.startsWith("$it-") }.maxByOrNull { it.length } ?: return@mapNotNull null
            val version = ReleaseVersion.read(tag.removePrefix("$slug-")) ?: return@mapNotNull null
            val commit = past.commit(tag)
            val (table, level) = trees.getOrPut(commit) { tree(commit) } ?: return@mapNotNull null
            val model = slugs.getValue(slug)
            val recipe = table.recipes[model] ?: return@mapNotNull null
            StoreImage(model, version, level, recipe, table.asks(recipe), commit, CoreVersion.of(models[model]) { file -> files.getOrPut(commit to file) { past.file(commit, file) } }?.code)
        }.distinctBy { it.model to it.version }.sortedWith(compareBy({ it.model }, { it.version }))
    }

    private fun tree(commit: String): Pair<CoreTable, Int>? {
        val table = past.file(commit, TABLE) ?: return null
        val level = past.file(commit, PROTOCOL)?.let(::level) ?: return null
        return CoreTable(table) to level
    }

    /**
     * Why the Core of [now] with the version [code] cannot go to [image], empty when it can. Android gives the update of a system app no permission that the one of the image did not ask for, and the Store offers no
     * Core whose version code is not above the one of the image.
     */
    fun against(image: StoreImage, now: CoreTable, needs: List<CoreNeed>, code: Int?): List<String> {
        val recipe = now.recipes[image.model] ?: return listOf("no Core of today for ${image.model}")
        if (recipe != image.recipe) return listOf("the Core of the image is ${image.recipe}, the one of today $recipe")
        return (now.asks(recipe) - image.asks).map { it.removePrefix("android.permission.") } +
            needs.filter { it.recipe == recipe && !past.has(image.commit, it.commit) }.map { it.why } +
            listOfNotNull(if (code == null || image.coreCode == null) "nobody can read the version of ${if (code == null) "the Core of today" else "its own Core"}" else "its own Core has the version code ${image.coreCode}, and the one of today $code".takeIf { code <= image.coreCode })
    }

    companion object {
        const val TABLE = CoreTable.FILE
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
        val table = StoreTableOfImages(Models.of(tree), GitPast(tree), Models.reader(tree))
        if (table.rows.isEmpty()) return listOf("no release with a Lumen Core among the tags. They come with git fetch --tags")
        for ((model, since) in table.since) println(if (since.image != null) "$model\t${since.image.version}\t${since.image.code}" else "$model\t${since.next}\t${VersionCode.ORDERED.inside(since.next)}\tnot out yet. ${since.last.version} lacks: ${since.against.joinToString(", ")}")
        words.firstOrNull { it.isNotBlank() }?.let { Files.writeString(Path.of(it), table.text) }
        return emptyList()
    }
}

/** From which [image] on every one that is out can take the Core of today, null if the [last] one cannot, for the reasons [against]. [next] is the release that comes. */
internal class Since(val image: StoreImage?, val last: StoreImage, val next: ReleaseVersion, val against: List<String>)

/** The table of the images that are out, asked about the Core of the tree that [now] reads. */
internal class StoreTableOfImages(models: Models, past: Past, now: (String) -> String?) {
    private val images = StoreImages(models, past)
    private val table = CoreTable(checkNotNull(now(StoreImages.TABLE)))
    private val needs = StoreImages.needs(checkNotNull(now(StoreImages.NEEDS)))
    val level = StoreImages.level(checkNotNull(now(StoreImages.PROTOCOL)))
    /** The images of each model with a Core, and why each of them cannot take the one of today. */
    val rows: Map<String, Map<StoreImage, List<String>>> = images.out.groupBy { it.model }.mapValues { (model, all) -> CoreVersion.of(models[model], now)?.code.let { code -> all.associateWith { images.against(it, table, needs, code) } } }
    private val codes = rows.keys.associateWith { CoreVersion.of(models[it], now)?.code ?: 0 }
    // an image in between may lack something again: only what has held since then counts
    val since: Map<String, Since> = rows.mapValues { (_, why) -> why.keys.last().let { last -> Since(why.entries.toList().takeLastWhile { it.value.isEmpty() }.firstOrNull()?.key, last, StoreImages.after(last.version), why.getValue(last)) } }

    val text: String = buildString {
        append("# The images that are out, by ./gradlew :release:storeImages of lumen-os. core: whether the Lumen Core of today, level $level, can go there through the Store.\n")
        append("# A row with `next` is the release that comes after the last one. Its image has this Core itself.\n# model\tversion\tcode\tcore_api\trecipe\tcore\tcore_code\n")
        fun row(vararg cells: Any) = append(cells.joinToString("\t", postfix = "\n"))
        for ((model, why) in rows) {
            for ((image, against) in why) row(model, image.version, image.code, image.coreApi, image.recipe, if (against.isEmpty()) "yes" else "no", image.coreCode ?: 0)
            // the one that comes next has the Core of this tree itself
            val next = since.getValue(model).next
            row(model, next, VersionCode.ORDERED.inside(next) ?: 0, level, table.recipes[model] ?: "-", "next", codes.getValue(model))
        }
    }

    companion object {
        /** The images in such a [text] that are out. */
        fun seen(text: String): List<StoreSeen> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.filter { it[5] != "next" }.map { StoreSeen(it[0], it[2].toLong(), it[3].toLong()) }
    }
}

/** The repository of this checkout. */
internal class GitPast(root: Path) : Past {
    private val git = Git(root)

    override fun tags() = git.run("tag").decodeToString().lines().filter { it.isNotBlank() }
    override fun commit(tag: String) = git.run("rev-parse", "refs/tags/$tag^{commit}").decodeToString().trim()
    override fun file(commit: String, name: String) = git.file(commit, name)
    override fun has(commit: String, earlier: String) = git.has(commit, earlier)
}
