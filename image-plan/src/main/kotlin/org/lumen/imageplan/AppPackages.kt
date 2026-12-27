// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** What the manifest of a package says about itself: the name by which Android knows it, the code that it compares, and the version that a person reads. */
internal data class PackageIdentity(val owner: String, val code: Int?, val version: String?) {
    override fun toString() = "$owner with the version code ${code ?: "-"} ($version)"
}

/** One package of apps/packages.tsv. The recipes say which [models] get it. An app that no image has is there without any. */
internal data class AppRow(val key: String, val app: String, val identity: PackageIdentity, val models: Set<String>, val size: Long? = null, val sha256: String? = null)

/**
 * The packages with the models that get them. `assembleApps` writes this table out of the recipes and the manifests, and `apps` adds the size and the SHA-256 of
 * each finished package. Nobody writes it by hand, so a new model gets its packages by its recipes alone.
 */
internal class AppRows(val rows: List<AppRow>) {
    private val places = rows.flatMap { row -> row.models.map { (it to row.app) to row } }
    private val byPlace = places.toMap()
    private val byKey = rows.associateBy { it.key }

    init {
        require(byKey.size == rows.size) { "a package is there twice" }
        places.groupBy { it.first }.entries.firstOrNull { it.value.size > 1 }?.let { (place, all) -> throw IllegalArgumentException("${place.first} gets ${all.joinToString(" and ") { it.second.key }} as ${place.second}") }
    }

    val models: Set<String> get() = rows.flatMap { it.models }.toSet()
    fun row(key: String): AppRow = requireNotNull(byKey[key]) { "there is no package $key" }
    fun of(model: String, app: String): AppRow = requireNotNull(byPlace[model to app]) { "there is no package of $app for $model" }

    companion object {
        /** The columns that `assembleApps` knows, and those that `apps` adds. */
        val head = listOf("key", "app", "package", "code", "version", "models")
        val finished = listOf("size", "sha256", "tmdb")
        private const val NONE = "-"
        private val sha = Regex("[0-9a-f]{64}")

        fun text(rows: List<AppRow>): String = (listOf(head) + rows.map { listOf(it.key, it.app, it.identity.owner, "${it.identity.code}", "${it.identity.version}", it.models.sorted().joinToString(",").ifEmpty { NONE }) })
            .joinToString("") { it.joinToString("\t", postfix = "\n") }

        /** [table] is its name in a message. */
        fun parse(table: String, text: String): AppRows {
            val lines = text.removeSuffix("\n").split('\n').map { it.split('\t') }
            val columns = lines.first()
            require(columns == head || columns.toSet() == (head + finished).toSet()) { "$table: the columns are ${(head + finished).joinToString(", ")}" }
            return AppRows(lines.drop(1).mapIndexed { index, cells ->
                atRow(table, index + 2) {
                    require(cells.size == columns.size && cells.none { it.isBlank() }) { "${columns.size} cells are needed" }
                    val row = columns.zip(cells).toMap()
                    fun cell(name: String) = row.getValue(name)
                    val code = requireNotNull(cell("code").toIntOrNull()?.takeIf { it > 0 }) { "no version code" }
                    val size = row["size"]?.let { text -> requireNotNull(text.toLongOrNull()?.takeIf { it > 0 }) { "no size" } }
                    require(row["sha256"]?.let(sha::matches) != false) { "no SHA-256" }
                    AppRow(cell("key"), cell("app"), PackageIdentity(cell("package"), code, cell("version")), cell("models").takeIf { it != NONE }?.split(',').orEmpty().toSet(), size, row["sha256"])
                }
            })
        }
    }
}

/** One finished package, unsigned: the [app], the key of its package and the SHA-256 and size that its [file] had when it was read. Whoever takes its bytes compares them. */
internal data class ReviewApk(val app: String, val recipe: String, val file: Path, val pin: String, val size: Long)

/** The finished packages of one model: one for each app of its [layout], in the same order. */
internal class ModelPackages(val layout: AppLayout, val apks: List<ReviewApk>) {
    init { require(apks.map { it.app } == layout.required) { "incomplete or unordered app inputs" } }
}

/** What `apps` leaves in a directory: `<key>.apk` for every package, and [INDEX] beside them. */
internal object AppBundle {
    const val INDEX = "apps.tsv"

    fun index(directory: Path): AppRows {
        require(Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory) { "no directory with packages: $directory" }
        return AppRows.parse(INDEX, Files.readString(regular(directory.resolve(INDEX))))
    }
}

/** The layout of one model and the key of the package of each app, in the order of [AppLayout.required]. */
internal class AppSelection(val layout: AppLayout, val producers: List<String>)

/**
 * Which package every app of every model gets. The planner says which apps a model has and where they go, and [packages] which package each of them is. This is
 * the only place that joins the two, and no package is read. [refused] hears what is wrong with one model, and the others go on.
 */
internal class AppAssignment(planner: Planner, private val packages: AppRows, refused: (Profile, RuntimeException) -> Unit) {
    val models = linkedMapOf<String, AppSelection>()
    /** Models of the packages that the registry does not have or holds. Then the packages were made from other sources than these. */
    val strangers: Set<String> = packages.models - planner.registry.planned().map { it.id }.toSet()

    init {
        for (model in planner.registry.planned()) try {
            val layout = AppLayout.resolve(planner, model.id)
            models[model.id] = AppSelection(layout, layout.required.map { packages.of(model.id, it).key })
        } catch (failure: RuntimeException) { refused(model, failure) }
    }

    /** What the package [key] says about itself. */
    fun identity(key: String): PackageIdentity = packages.row(key).identity
}
