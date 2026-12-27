// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Registry
import org.lumen.imageplan.digest
import org.lumen.models.Model
import org.lumen.models.Models

private const val SYSTEM = "u:object_r:system_file:s0"
private const val LIB = "u:object_r:system_lib_file:s0"

/** The model.toml of [id] in a [checkout]. */
internal fun modelFile(checkout: Path, id: String): Path = checkout.resolve("devices/$id/model.toml")

/** These facts with [own] in the place of theirs. An empty text takes one away. */
internal fun List<Pair<String, String>>.having(vararg own: Pair<String, String>) = filter { (key, _) -> own.none { it.first == key } } + own.filter { it.second.isNotEmpty() }

/**
 * Puts the model [id] of the checkout [from] into [checkout], with [facts] as the only words about its image beside those of its apps. One that is not there is [like] under another name. The families come too.
 */
internal fun describe(from: Path, checkout: Path, id: String, facts: List<Pair<String, String>>, like: String = id) {
    val source = Models.of(from).model(like)
    for (family in source.families) checkout.resolve(family.file).let { Files.createDirectories(it.parent); Files.writeString(it, Files.readString(from.resolve(family.file))) }
    val text = Files.readString(from.resolve(source.own.file)).replace(Regex("(?m)^without = .*\n"), "").replace(Regex("(?ms)^\\[image]\n.*?(?=^\\[|\\z)"), "").replace(like, id).replace(like.uppercase(), id.uppercase())
    val apps = listOf(Registry.PROJECTOR, Registry.TEST_APPS, Registry.VERSION_CODE).mapNotNull { key -> source.image(key)?.let { key to it } }
    val file = modelFile(checkout, id).also { Files.createDirectories(it.parent) }
    Files.writeString(file, "without = '${(source.own.without + Model.IMAGE).joinToString(" ")}'\n$text\n[image]\n" + (apps + facts).joinToString("") { (key, value) -> "${if ('.' in key) "'$key'" else key} = '$value'\n" })
}

/**
 * A small recipe with a part, and the tables and the inputs that belong to it. All of it is made up here: no input is a file of a layer, and the functions behind the edits
 * are neutral ones too. A case changes [files], [facts] or [rows] and calls [write], so that the reviewed plan agrees again, or it changes a written file.
 */
internal class LayerDesk(val root: Path, private val layout: AppLayout, /** The checkout that the model is of. */ private val from: Path = Here.teachingCheckout) {
    val checkout: Path = root.resolve("checkout")
    val module: Path = checkout.resolve("image-plan")
    val layer: Path = module.resolve("layer")
    val plan: Path = layer.resolve("recipes/neutral.tsv")
    val part: Path = layer.resolve("parts/more.tsv")
    val bases: Path = layer.resolve("bases.tsv")
    val duties: Path = layer.resolve(LayerTables.DUTIES)
    val left: Path = layer.resolve(LayerTables.LEFT)
    val model = layout.profile.id
    /** What says something about it. */
    val models: Path = modelFile(checkout, model)
    /** The reviewed plan. */
    val plans: Path = layer.resolve(LayerTables.planFile(model))

    val files = linkedMapOf("remove.txt" to removal("app/Old", "etc/old.conf"), "x50_prop_pub.txt" to "edits\n", "x50_model_prop.txt" to "model\n",
        "vendor_log_prop.txt" to "vendor\n", "stats_apps_prop.txt" to "ro.lumen.stats.apps=@\n", "first_start_prop.txt" to "start\n", "conf.txt" to "neutral line\n    exec second\n",
        "logger.sh" to "PK old\n", "Extra.kl" to "key STB\n", "more.cil" to "(more)\n", "again.rc" to "again\n", "scale.rc" to "scaled\n")

    /** Where one of the [files] lies. */
    fun place(name: String): Path = checkout.resolve(file(name))

    /** The image and the source of the one base. */
    var base = digest("image") to digest("source")
    /** The digest of the file that is published and read, if it is another one than the recorded image. */
    var published: String? = null

    /** The facts about the image of the model, beside its recipe. Its flags are those of a model of xgimi with the installer and the updates. */
    val facts = mutableListOf("base" to "neutral", "word.PROPF" to "old/x50_prop_pub.txt", "word.MPROPF" to "old/x50_model_prop.txt", "mark" to "# neutral mark", "uffd" to "yes")

    /** What nobody does for the neutral images: when, state and one sentence. */
    val lacks = mutableListOf("ota|key|A neutral package is not signed.", "xgimi|stock-data|A neutral file is not compared with a device.", "install|input-missing|A neutral list is not there.", "*|open|Nobody looks at the neutral light.")
    /** How often each question is asked: question, when, times. Without it the table has what the [rows] ask. */
    var asked: List<String>? = null

    /** The tags of the rows that stand in the part. */
    private val included = setOf("mkdir2", "label2", "label3", "exists", "scale", "again", "script", "extra", "conf", "absent", "empty2")
    /** The condition of the rows with a [tag]. */
    private fun condition(tag: String) = if (tag == "props") "xgimi" else if (tag in included && tag != "mkdir2") "*" else "install"

    /** tag, operation, by, path, source, mode, uid, gid, label and, if there is one, value. The tag says in which table the row stands and under which condition. With two tags a directory stands in two rows, and only the second one has its label. */
    val rows = mutableListOf("remove|remove|-|.|remove.txt|-|-|-|-", "mkdir2,label2|directory|-|etc/neutral|-|0755|0|0|$SYSTEM", "mkdir2,label3|directory|-|etc/neutral/deep|-|0755|0|0|$LIB",
        "exists|present|-|etc/scale.rc|-|-|-|-|-", "scale|file|-|etc/scale.rc|scale.rc|0644|0|0|$SYSTEM", "again|file|-|etc/again.rc|again.rc|0644|0|0|$SYSTEM",
        "script|file|-|etc/neutral/logger.sh|logger.sh|0755|0|0|$SYSTEM", "extra|file|-|product/usr/keylayout/Extra.kl|Extra.kl|0644|0|0|$SYSTEM",
        "conf|file|-|etc/neutral/conf.txt|conf.txt|0644|0|0|$SYSTEM", "absent|absent|-|lib/absent.so|-|-|-|-|-", "empty2|empty|-|lib/absent.so|-|0644|0|0|$LIB",
        "props|edit|props-edits|build.prop|{PROPF}|-|-|-|-", "props|edit|props-edits|product/etc/build.prop|{PROPF}|-|-|-|-", "props|edit|props-model|product/etc/build.prop|{MPROPF}|-|-|-|-",
        "props|edit|props-vendor|product/etc/build.prop|vendor_log_prop.txt|-|-|-|-", "props|edit|props-more|product/etc/build.prop|stats_apps_prop.txt|-|-|-|-",
        "start|edit|first-start|product/etc/build.prop|first_start_prop.txt|-|-|-|-", "empty|empty|-|bin/neutral-empty|-|0755|0|2000|u:object_r:neutral_exec:s0",
        "keys|edit|power-keys|product/usr/keylayout|-|-|-|-|-", "rm|remove|-|etc/stale|-|-|-|-|-", "logger|edit|zip-empty|etc/neutral/logger.sh|-|-|-|-|-",
        "append|append|-|etc/policy.cil|more.cil|-|-|-|-", "list|edit|priv-apps|etc/permissions/neutral-list.xml|-|0644|0|0|$SYSTEM")

    fun replace(row: Int, from: String, to: String) { check(from in rows[row]); rows[row] = rows[row].replaceFirst(from, to) }
    /** Index of the first plan row of [tag]. */
    fun row(tag: String) = rows.indexOfFirst { tag in it.substringBefore('|').split(',') }.also { check(it >= 0) }

    /** The table of a row and its line there, after [write]. */
    fun at(row: Int): Pair<Path, Int> = places.getValue(row)
    private val places = mutableMapOf<Int, Pair<Path, Int>>()

    /** The path of an input, which is its name unless the case gives another directory. */
    private fun file(name: String) = if (name == "-" || '/' in name || name.startsWith("{")) name else "old/$name"

    fun write(): LayerDesk {
        for (table in listOf(plan, part, plans)) Files.createDirectories(table.parent)
        for (directory in Files.list(checkout).use { it.toList() }.filter { it != module }) Files.walk(directory).use { it.toList() }.asReversed().forEach(Files::delete)
        for ((name, text) in files) place(name).let { Files.createDirectories(it.parent); Files.writeString(it, text) }
        describe(from, checkout, model, listOf("recipe" to "neutral") + facts)

        Files.writeString(bases, "layer-bases\t2\nbase\timage\tsource\tproduct\tpublished\tabi\tuffd\nneutral\t${base.first}\t${base.second}\tneutral\t${published ?: "-"}\tarm64\tyes\n")

        val head = LayerTables.header.joinToString("\t")
        for ((table, inPart) in listOf(plan to false, part to true)) {
            val own = rows.indices.filter { (rows[it].substringBefore('|').substringBefore(',') in included) == inPart }
            val written = mutableListOf("layer-recipe\t2")
            if (own.any { "neutral_exec" in rows[it] }) written += "type\tneutral_exec"
            written += head
            fun include() { written += "install\tinclude\t-\t-\tmore\t-\t-\t-\t-\t-" }
            for (row in own) {
                // The part stands before the first row that comes after its rows.
                if (!inPart && written.none { "\tinclude\t" in it } && (0 until row).any { it !in own }) include()
                val cells = rows[row].split('|')
                val tags = cells[0].split(',')
                fun put(operation: String, attributes: List<String>) { written += (listOf(condition(tags[0]), operation) + cells.subList(2, 4) + file(cells[4]) + cells.drop(9).joinToString("|").ifEmpty { "-" } + attributes).joinToString("\t") }
                places[row] = table to written.size + 1
                if (cells[1] == "directory" && tags.size == 2) { put("directory", cells.subList(5, 8) + "-"); put("directory", cells.subList(5, 9)) } else put(cells[1], cells.subList(5, 9))
            }
            if (!inPart && written.none { "\tinclude\t" in it }) include()
            Files.write(table, written)
        }
        val questions = asked ?: rows.map { it.split('|') }.filter { it[1] == "check" }.groupingBy { it[2] }.eachCount().toSortedMap().map { (question, times) -> "$question|*|$times" }
        Files.writeString(duties, "layer-questions\t2\nquestion\trecipe\twhen\ttimes\n" + questions.joinToString("") { it.replaceFirst("|", "|neutral|").replace('|', '\t') + "\n" })
        Files.writeString(left, "layer-left\t2\nrecipe\twhen\tstate\twhat\n" + lacks.joinToString("") { "neutral\t${it.replace('|', '\t')}\n" })
        return review()
    }

    /** One more model with the facts of the first one, but for [own], see [having]. One of the checkout behind this desk is that one, and any other name is given to the first one. */
    fun sister(id: String, vararg own: Pair<String, String>, facts: List<Pair<String, String>> = this.facts) =
        describe(from, checkout, id, (listOf("recipe" to "neutral") + facts).having(*own), if (Files.exists(modelFile(from, id))) id else model)

    /** Takes the plan of the tables as they are now for the reviewed one. Tables that are refused before that question have none. */
    fun review(): LayerDesk {
        Files.writeString(plans, runCatching { LayerTables.load(layer).resolve(model).text }.getOrDefault("layer-plan\t2\n"))
        return this
    }

    companion object {
        private fun attributes(mode: String, uid: Int, gid: Int, label: String) = ImageAttributes(mode, uid, gid, label)
        fun folder(mode: String = "0755", uid: Int = 0, gid: Int = 0, label: String = SYSTEM): Pair<Node, String?> = Node(Payload.Directory, attributes(mode, uid, gid, label)) to null
        fun file(text: String, mode: String = "0644", uid: Int = 0, gid: Int = 0, label: String = SYSTEM): Pair<Node, String?> =
            Node(Payload.Regular(text.length.toLong(), digest(text)), attributes(mode, uid, gid, label)) to text
        fun link(target: String): Pair<Node, String?> = Node(Payload.Symlink(target), attributes("0777", 0, 0, SYSTEM)) to null

        /** What the neutral recipe needs of a base, below its system directory. */
        val base = linkedMapOf("app/Old" to folder(), "app/Old/Old.apk" to file("NOT AN APK\n"), "app/Old/lib" to folder(), "app/Old/lib/link" to link("../Old.apk"), "bin" to folder("0751", 0, 2000),
            "build.prop" to file("s=1\n", "0600", 1000, 1000), "etc" to folder(), "etc/again.rc" to file("again\n"), "etc/old.conf" to file("old\n"), "etc/permissions" to folder(), "etc/permissions/base.xml" to file("Base\n"),
            "etc/policy.cil" to file("(base)\n", "0640", 0, 1000), "etc/scale.rc" to file("scale\n"), "etc/stale" to folder(), "etc/stale/a" to file("a\n"), "framework" to folder(),
            "framework/framework-res.apk" to file("neutral.A\n"), "lib" to folder(label = LIB), "priv-app" to folder(), "priv-app/Base" to folder(), "priv-app/Base/Base.apk" to file("NOT AN APK, Base\n"),
            "product" to folder(), "product/etc" to folder(), "product/etc/build.prop" to file("p=1\n"), "product/etc/sysconfig" to folder(), "product/etc/sysconfig/own.xml" to file("Own\n"),
            "product/priv-app" to folder(), "product/priv-app/Own" to folder(), "product/priv-app/Own/Own.apk" to file("NOT AN APK, Own\n"), "product/usr" to folder(), "product/usr/keylayout" to folder(),
            "product/usr/keylayout/Base.kl" to file("key STB\n", "0640", 1000, 1000), "product/usr/keylayout/Other.kl" to file("key OTHER\n"), "product/usr/keylayout/notes.txt" to file("key STB\n"))

        /** A removal list with these paths, which no recipe keeps. */
        fun removal(vararg paths: String) = "layer-debloat\t1\npath\tkept\twhy\n" + paths.joinToString("") { "$it\t-\tneutral\n" }

        val values = LayerValues("neutral", "0.0.0-neutral", "202612220000", "a.b,c.d")

        /** What the neutral recipe makes of [base], written by hand. Null for a path that goes. */
        fun after(layout: AppLayout, values: LayerValues = this.values): Map<String, Pair<Node, String?>?> = mapOf("app/Old" to null, "app/Old/Old.apk" to null, "app/Old/lib" to null, "app/Old/lib/link" to null, "etc/old.conf" to null,
            "etc/stale" to null, "etc/stale/a" to null, "etc/neutral" to folder(), "etc/neutral/deep" to folder(label = LIB), "etc/scale.rc" to file("scaled\n"), "etc/neutral/logger.sh" to file("PK\u0005\u0006".padEnd(22, '\u0000'), "0755"), "etc/neutral/conf.txt" to file("neutral line\n    exec second\n"),
            "product/usr/keylayout/Base.kl" to file("key POWER\n", "0640", 1000, 1000), "product/usr/keylayout/Extra.kl" to file("key POWER\n"), "lib/absent.so" to file("", label = LIB),
            "bin/neutral-empty" to file("", "0755", 0, 2000, "u:object_r:neutral_exec:s0"), "build.prop" to file("s=1\nedits\n${values.version} ${values.buildId} {STATSAPPS=${values.statsApps}}\n", "0600", 1000, 1000),
            "product/etc/build.prop" to file("p=1\nedits\nro.lumen.build_id=${values.buildId}\n${values.sourceCommit?.let { "ro.lumen.source_commit=$it\n" }.orEmpty()}# neutral mark\nmodel\nvendor\nro.lumen.stats.apps=${values.statsApps}\nstart\n"), "etc/policy.cil" to file("(base)\n(more)\n", "0640", 0, 1000),
            "etc/permissions/neutral-list.xml" to file(layout.entries.map { it.path }.filter { it.startsWith("priv-app/") }.sorted().joinToString(" ", postfix = " [neutral.A] {}\n")))
    }

    /** Neutral functions behind the edits. They only join texts, so that a wrong input or a wrong order is seen in the result. */
    object Tools : LayerTools {
        private fun text(bytes: ByteArray) = bytes.decodeToString()
        override fun buildProps(system: ByteArray, product: ByteArray, inputs: LayerPropInputs) = inputs.run {
            system + edits + "$version $buildId $words\n".toByteArray() to product + edits + "ro.lumen.build_id=$buildId\n$mark\n".toByteArray() + model + vendorRows + text(more.reduce(ByteArray::plus)).replace("@", words.getValue("STATSAPPS")).toByteArray()
        }
        override fun firstStart(product: ByteArray, settings: ByteArray) = product + settings
        override fun powerKeys(layouts: Map<String, ByteArray>) = layouts.filterValues { "STB" in text(it) }.mapValues { text(it.value).replace("STB", "POWER").toByteArray() }
        override fun debloat(list: ByteArray, recipe: String, paths: Set<String>) = LayerDebloat.read(list).removed(recipe, paths)
        override fun privileged(frameworkRes: Path) = Files.readAllLines(frameworkRes).toSet()
        override fun privAppDenied(lists: Map<String, ByteArray>): Map<String, Set<String>> =
            lists.values.flatMap { text(it).lines() }.filter { it.startsWith("deny ") }.associate { line -> line.split(' ').let { it[1] to setOf(it[2]) } }
        override fun privAppList(apps: Map<String, Path>, privileged: Set<String>, denied: Map<String, Set<String>>) = "${apps.keys.sorted().joinToString(" ")} $privileged $denied\n".toByteArray()
        override fun privAppMissing(apps: Map<String, Path>, lists: Map<String, ByteArray>, privileged: Set<String>): List<String> {
            check(apps.values.all(Files::isRegularFile))
            val said = lists.values.joinToString("") { text(it) }
            return apps.keys.sorted().filter { it.substringAfterLast('/').removeSuffix(".apk") !in said }
        }
    }
}
