// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.ProjectorMenu
import org.lumen.models.DeviceKey
import org.lumen.models.Model
import org.lumen.models.ModelRefused
import org.lumen.models.Models
import org.lumen.models.Release

/**
 * What a model that is only described still lacks before its first image. A family gives a new model every word at once, also those that nobody has looked up on that projector, and its nearest sister
 * has files that nothing asks for before there is an image. So both are said here: which words are only those of a sister, and which files the sister has of its own.
 * [read] gives a file of the checkout, and [list] the names in one of its folders.
 */
internal class ModelGaps(private val all: Models, private val read: (String) -> String?, private val list: (String) -> List<String>) {
    /** What is said about one model: the words that somebody has [seen] on it, those that nobody has, and what is [missing]. */
    class Said(val seen: List<String>, val unread: List<String>, val missing: List<String>, val sister: Model?)

    /** The facts in the stock.tsv of the model itself, by their names. Those of a family were read on a sister. */
    private fun facts(model: Model): Map<String, String> = read("${model.own.path}/$FACTS").orEmpty().lines().map { it.split('\t') }.filter { it.size > 3 && it[0] == "fact" }.associate { it[1] to it[2] }

    /** The words about the hardware that are other ones than the stock says. They come from a family that the model shares not in all things. */
    fun wrong(): List<String> = all.all.flatMap { model -> facts(model).let { facts -> hardware.mapNotNull { word ->
        val (said, stock) = model[word.table, word.key] to facts[word.key]
        if (stock == null || said == null || said == stock) null else "${model.own.path}/$FACTS: ${word.key} is $stock, and [${word.table}] ${word.key} is $said (${model.origin(word.table, word.key)})"
    } } }

    fun of(model: Model): Said {
        val facts = facts(model)
        val (seen, unread) = hardware.partition { it.key in facts || model.own[it.table, it.key].let { own -> own != null && own != UNREAD } }
        // Models that have only the maker in common are no sisters.
        val sister = model.families.firstOrNull()?.takeIf { it.path.count { sign -> sign == '/' } > 2 }?.let { family -> all.of(family.path).firstOrNull { it.hasImage && it.families.first().path == family.path } }
        return Said(seen.map { it.key }, unread.map { word -> "[${word.table}] ${word.key}" + (model[word.table, word.key]?.let { " = '$it' (${model.origin(word.table, word.key)}): " } ?: ", which no file says: ") + word.where },
            name(model) + sister?.let { missing(model, it) }.orEmpty() + menu(model) + base(model), sister)
    }

    /** Until somebody knows it, the code stands there, which says nothing to users. */
    private fun name(model: Model) = if (model.name.split(' ').none { it in model.codes }) emptyList() else listOf("[${Model.FACTS}] name: the name under which it is sold, not its code")

    private fun missing(model: Model, sister: Model): List<String> {
        val words = Model.inherited.flatMap { table -> sister.own.keys(table).filter { model[table, it] == null }.map { "[$table] $it: words of its own, as in ${sister.own.file}" } }
        val decision = if (model.own.has(Release.TABLE)) emptyList() else listOf("[${Release.TABLE}]: the decision about it, once [${Model.DEVICE}] image = 'none' goes")
        return words + decision + files(sister).map { it.replace(sister.id, model.id) }.filter { it.substringAfterLast('/') !in list(it.substringBeforeLast('/')) }.map { "$it: ${about(it)}" }
    }

    /** The files that the image and the apps of [sister] take from its own folder. */
    private fun files(sister: Model): List<String> {
        val own = "${sister.own.path}/"
        val app = listOf("menu.json").filter { it in list(sister.own.path) } + list("${own}hal").map { "hal/$it" }
        return (app.map { own + it } + all.plan(sister)?.rows.orEmpty().flatMap { it.sources } + sister.certificates + "${own}certs/platform.x509.pem").filter { it.startsWith(own) }.distinct().sorted()
    }

    private fun about(file: String): String = kinds.first { it.first in file }.second

    private fun menu(model: Model): List<String> = ModelMenus(read).of(model)?.off.orEmpty().filter { it.value.state == ProjectorMenu.Off.UNREAD }.keys.sorted()
        .takeIf { it.isNotEmpty() }?.let { listOf("the answer of its stock to these rows of the menu: ${it.joinToString(" ")}") }.orEmpty()

    private fun base(model: Model): List<String> = listOfNotNull(model.image("base")?.let { "the Android base $it, which the project does not give out (docs/BASE.md)" })

    /** The report about [model] for a person. */
    fun text(model: Model): String = of(model).run {
        fun part(head: String, lines: List<String>) = if (lines.isEmpty()) "" else "$head\n" + lines.joinToString("") { "  $it\n" }
        "${model.name} (${model.id}), stock ${model.stocks.joinToString(" ")}: ${if (model.hasImage) "has an image" else "in preparation, no image"}${sister?.let { ". Its nearest sister is ${it.id}" }.orEmpty()}\n" +
            part("Read on this projector:", listOfNotNull(seen.joinToString(" ").ifEmpty { null })) + part("A word of the family that nobody has read on this projector:", unread) + part("Not there yet:", missing)
    }

    private class HardwareWord(val table: String, val key: String, val where: String)

    companion object {
        private const val FACTS = "stock.tsv"
        private const val UNREAD = "unread"
        private const val VINTF = "vendor/etc/vintf/manifest.xml of its stock"

        /** What a family says about the hardware of a model, and where the stock of the model says it. */
        private val hardware = listOf(DeviceKey.PLATFORM to "getprop ro.board.platform", DeviceKey.HARDWARE to "getprop ro.boot.hardware", DeviceKey.ABI to "getprop ro.product.cpu.abi", DeviceKey.VENDOR_SDK to "getprop ro.vndk.version",
            DeviceKey.IMAGE_FS to "/proc/mounts", DeviceKey.SLOTS to "getprop ro.virtual_ab.enabled", DeviceKey.HAL_TRANSPORT to VINTF, DeviceKey.HAL_FAMILY to VINTF, DeviceKey.KERNEL to "/proc/version, beside image/kprofiles.tsv of the maker")
            .map { (key, where) -> HardwareWord(Model.DEVICE, key.key, where) } + HardwareWord(Model.IMAGE, "uffd", "CONFIG_USERFAULTFD in its boot image, `kt kmod config`")

        private val kinds = listOf("/certs/" to "the public half of a key that whoever signs makes (tools/sign/README.md, the keys of a new model)", "_model_prop" to "the properties that its stock sets for this model alone",
            "blobs_allow" to "the codec and sound files that its image takes from the projector, with their SHA-256", "/menu.json" to "its menu, once somebody has read the options of its stock", "/hal/" to "values of its own hardware, read in its stock",
            "" to "a file of its image, as its sister has it")
    }
}

/** Arguments: the checkout and the names of models with commas, or nothing for each one that has no image. */
fun main(args: Array<String>) {
    val root = Path.of(args[0]).toRealPath()
    val list = { name: String -> root.resolve(name).let { folder -> if (Files.isDirectory(folder, NOFOLLOW_LINKS)) Files.list(folder).use { all -> all.map { "${it.fileName}" }.sorted().toList() } else emptyList() } }
    try {
        val models = Models.of(root)
        val gaps = ModelGaps(models, Models.reader(root), list)
        val asked = args.getOrElse(1) { "" }.split(',').filter { it.isNotBlank() }.map { models[it.trim().lowercase()] }.ifEmpty { models.all.filter { !it.hasImage } }
        println(asked.joinToString("\n") { gaps.text(it) })
    } catch (refused: ModelRefused) {
        System.err.println("MODEL GAPS ${refused.message}")
        exitProcess(1)
    }
}
