// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.time.DateTimeException
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.selfbuild.SelfBase
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.layerMinute

/** Where one base lies: its [records], see [PackBase], its [image], the [list] of files that its Android build wrote, and the [tree] and census that BaseTree reads out of the image. */
internal class PackPlaces(val records: Path, val image: Path, val list: Path, val tree: Path)

/**
 * What one build is asked for, and where everything lies that it does not find in the checkout. The Gradle script writes it once into a file, and every process of
 * every image reads that file:
 *
 *     version    0.0.0 for a checking build, or the version of a release or of a trial, see [PackRelease]
 *     build-id   the minute that the image shows as its build, yyyyMMddHHmm in UTC
 *     commit     the commit of the checkout, "-" if nobody knows it or files are changed in it
 *     packages   the directory of the finished packages, see [PackPackages]
 *     trees      the directory with the tree of every base
 *     own        the directory of a base of one's own, "-" for the recorded ones
 *     signed     the directory with the files that came back from the signing computer, "-" for an unsigned image, see [PackSigning]
 *     made       a directory with files that the build has made for the layers, any number of rows
 *     input.<name>     the file of inputs.lock with this name, any number of rows
 */
internal class PackOrder(val module: Path, val version: String, val buildId: String, val commit: String?, val packages: Path, private val trees: Path, val own: Path?, private val made: List<Path>, private val inputs: Map<String, Path>, val signed: Path? = null) {
    init {
        demand(AnswerRow.localVersion(version) || versions.matches(version), VALUE, "version $version")
        try { layerMinute(buildId) } catch (_: DateTimeException) { throw PackInputsRefused(VALUE, "the build id $buildId is no minute like 202612170949") }
        demand(commit == null || commits.matches(commit), VALUE, "commit $commit")
    }

    /** Whether the images never go out: they are made for a look, or for our own projectors. */
    val local get() = AnswerRow.localVersion(version)
    /** The base in [own], null if the recorded ones are meant. */
    val self: SelfBase? by lazy { own?.let(SelfBase::load) }
    /** What the rows of a layer can name. Read once for all images of a process. */
    val files: LayerFiles by lazy { LayerFiles(module.parent, made, inputs) }

    /** The base of a model, whose recorded one is [ground]. */
    fun places(ground: LayerGround): PackPlaces {
        fun input(name: String) = inputs[name] ?: throw PackInputsRefused(MISSING, "the input $name of inputs.lock, see ./gradlew fetchInputs")
        val name = ground.name
        return own?.let { PackPlaces(it, it.resolve(SelfBase.IMAGE), it.resolve(SelfBase.LIST), trees.resolve(OWN)) }
            ?: PackPlaces(module.resolve("bases").resolve(name), input("base-$name"), input("base-$name-files"), trees.resolve(name))
    }

    fun write(file: Path) {
        val rows = listOf("version" to version, "build-id" to buildId, "commit" to (commit ?: NONE), "packages" to "$packages", "trees" to "$trees", OWN to "${own ?: NONE}", SIGNED to "${signed ?: NONE}") +
            made.map { MADE to "$it" } + inputs.toSortedMap().map { INPUT + it.key to "${it.value}" }
        Files.writeString(file, rows.joinToString("") { (key, value) -> "$key\t$value\n" }, CREATE_NEW)
    }

    companion object {
        const val OWN = "own"
        private const val SIGNED = "signed"
        private const val MADE = "made"
        private const val INPUT = "input."
        private const val NONE = "-"
        private val single = listOf("version", "build-id", "commit", "packages", "trees", OWN, SIGNED)
        private val versions = Regex("[0-9]+(\\.[0-9]+){2}(-(beta|rc)[0-9]+)?")
        private val commits = Regex("[0-9a-f]{40}")

        /** The order in [file] for the tables of [module]. */
        fun read(module: Path, file: Path): PackOrder {
            demand(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) < 1L shl 20, NOT_A_FILE, "the order of the images")
            val rows = Files.readAllLines(file).map { line -> line.split('\t').also { demand(it.size == 2 && it.none(String::isEmpty), CELLS, "the order of the images: $line") }.let { (key, value) -> key to value } }
            rows.firstOrNull { (key, _) -> key !in single && key != MADE && !key.startsWith(INPUT) }?.let { throw PackInputsRefused(VALUE, "the order of the images has the row ${it.first}") }
            fun one(key: String) = rows.filter { it.first == key }.map { it.second }.singleOrNull() ?: throw PackInputsRefused(ROWS, "the order of the images needs one row $key")
            fun place(value: String): Path = Path.of(value).also { demand(it.isAbsolute && it.normalize() == it, VALUE, "$value is no full path") }
            return PackOrder(module, one("version"), one("build-id"), one("commit").takeIf { it != NONE }, place(one("packages")), place(one("trees")), one(OWN).takeIf { it != NONE }?.let(::place),
                rows.filter { it.first == MADE }.map { place(it.second) }, rows.filter { it.first.startsWith(INPUT) }.associate { it.first.removePrefix(INPUT) to place(it.second) }, one(SIGNED).takeIf { it != NONE }?.let(::place))
        }
    }
}
