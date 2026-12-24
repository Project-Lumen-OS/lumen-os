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

/** Who hears of a package that is not the one of its table: its [place] in the bundle, and the [key] if it is about a single one. A build stops at the first. */
internal fun interface PackageRefused {
    fun refused(place: String, key: String?, failure: RuntimeException)

    fun ask(place: String, key: String? = null, check: () -> Unit) = try { check() } catch (failure: RuntimeException) { refused(place, key, failure) }

    companion object { val stop = PackageRefused { _, _, failure -> throw failure } }
}

/** One finished package, unsigned: the [app], the key of its package and the SHA-256 that the build has written down for it. */
internal data class ReviewApk(val app: String, val recipe: String, val file: Path, val pin: String) {
    fun check() {
        require(Files.exists(file, NOFOLLOW_LINKS)) { "$recipe.apk is missing, and ${AppBundle.INDEX} has it. ./gradlew apps makes both" }
        require(Files.size(regular(file)) in 1..67108864 && digest(Files.readAllBytes(file)) == pin) { "$recipe is not the package of ${AppBundle.INDEX}. ./gradlew apps makes both" }
    }

    /** No package has native libraries: the task that makes one refuses them, so there is no question about the processor. */
    fun bind(layout: AppLayout) = Content(app, layout.identity, Files.size(regular(file)), pin, null) { Files.newInputStream(regular(file), NOFOLLOW_LINKS) }
}

/** What `apps` leaves: `<key>.apk` for every package, and [INDEX] beside them. Nothing else may lie there, so nothing gets into an image that no line names. */
internal class AppBundle(directory: Path, refused: PackageRefused = PackageRefused.stop) {
    val rows: AppRows = index(directory)
    val packages: Map<String, ReviewApk> = rows.rows.associate { it.key to ReviewApk(it.app, it.key, directory.resolve("${it.key}.apk"), requireNotNull(it.sha256) { "$INDEX: ${it.key} is not finished" }) }

    init {
        refused.ask(INDEX) {
            val foreign = Files.list(directory).use { all -> all.map { it.fileName.toString() }.toList() } - packages.values.map { it.file.fileName.toString() }.toSet() - INDEX
            require(foreign.isEmpty()) { "beside the packages of $INDEX lies the foreign ${foreign.sorted().joinToString(", ")}" }
        }
        for (apk in packages.values) refused.ask("${apk.file.fileName}", apk.recipe) { apk.check() }
    }

    companion object {
        const val INDEX = "apps.tsv"

        /** Only the table, without a look at the packages. */
        fun index(directory: Path): AppRows {
            require(Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory) { "no directory with packages: $directory" }
            return AppRows.parse(INDEX, Files.readString(regular(directory.resolve(INDEX))))
        }
    }
}
