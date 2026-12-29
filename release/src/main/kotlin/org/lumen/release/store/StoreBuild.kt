// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.lumen.ci.imagerun.Approval
import org.lumen.ci.imagerun.ImageStore
import org.lumen.ci.imagerun.Run
import org.lumen.ci.imagerun.StoreMade
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.imageplan.approval.CoreTable
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.approval.StoreTable
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.storelist.StoreChange
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.systemlayer.LayerManifest
import org.lumen.models.Models
import org.lumen.models.readToml
import org.lumen.models.text
import org.lumen.release.Refused
import org.lumen.release.need
import org.tomlj.TomlTable

/** Which files one press has, in the job that builds them and on the computer that publishes. The names of the packages and pictures are those on the server, and no two of them are the same. */
internal class StoreFiles(val root: Path) {
    val apk: Path get() = root.resolve("apk")
    val art: Path get() = root.resolve("art")
    val images: Path get() = root.resolve(StorePlan.IMAGES)
    val published: Path get() = root.resolve("published.tsv")
    fun list(set: String, format: Int): Path = root.resolve("$set/v$format.json")
    fun signature(set: String, format: Int): Path = root.resolve("$set/v$format.json.sig")

    /** The lists that the press began from, with their signatures. */
    fun base(): StoreSet = set(BASE, signed = true)
    /** The next ones, with the digests of packages that nobody has signed. */
    fun draft(): StoreSet = set(DRAFT, signed = false)
    fun set(name: String, signed: Boolean): StoreSet {
        fun read(format: Int) = StoreList(Files.readAllBytes(list(name, format)))
        return StoreSet(read(3), read(4), if (signed) Files.readAllBytes(signature(name, 3)) to Files.readAllBytes(signature(name, 4)) else null)
    }
    fun write(name: String, set: StoreSet) {
        Files.createDirectories(root.resolve(name))
        for ((format, list, said) in listOf(Triple(3, set.v3, set.signatures?.first), Triple(4, set.v4, set.signatures?.second))) { Files.write(list(name, format), list.bytes); said?.let { Files.write(signature(name, format), it) } }
    }

    companion object { const val BASE = "base"; const val DRAFT = "draft" }
}

/** The program that makes packages and lists out of lumen-modules: its own build, started with this tree. */
internal class ModulesBuild(private val place: Path, private val gradle: Path?, private val sdk: String, private val say: (String) -> Unit) {
    fun checkout(source: ModulesSource, commit: String): Path {
        Files.createDirectories(place)
        if (Files.notExists(place.resolve(".git"))) run("git", "init", "-q")
        run("git", "fetch", "-q", "--depth", "1", source.address, commit)
        run("git", "checkout", "-q", "--detach", "--force", "FETCH_HEAD")
        run("git", "clean", "-fdq", "-e", "build", "-e", ".gradle")
        return place
    }

    fun tasks(vararg words: String) {
        // Both repositories have one Gradle, compared by its digest, so the one that runs here is taken.
        val wrapper = "gradle/wrapper/gradle-wrapper.properties"
        val same = gradle != null && Files.readString(place.resolve(wrapper)).lines().any { it.startsWith("distributionUrl=") && it.endsWith("/${gradle.fileName}-bin.zip") }
        run(if (same) "$gradle/bin/gradle" else "./gradlew", "--no-daemon", "--console=plain", *words)
    }

    private fun run(vararg words: String) {
        val process = ProcessBuilder(*words).directory(place.toFile()).redirectErrorStream(true).apply { environment() += mapOf("JAVA_HOME" to System.getProperty("java.home"), "ANDROID_HOME" to sdk) }.start()
        process.outputStream.close()
        val last = ArrayDeque<String>()
        process.inputStream.bufferedReader().forEachLine { line -> say(line); last += line; if (last.size > 400) last.removeFirst() }
        if (process.waitFor() == 0) return
        // Gradle says why behind this line.
        val why = last.dropWhile { it != "* What went wrong:" }.drop(1).takeWhile { !it.startsWith("* ") }.joinToString(" ") { it.trim() }.ifBlank { last.lastOrNull().orEmpty() }
        throw Refused("${words.take(2).joinToString(" ") { it.substringAfterLast('/') }} of lumen-modules: ${why.trim().take(600)}")
    }
}

/**
 * `storeBuild`: everything that one press brings, unsigned: the packages of the modules, the Lumen Core of the chosen models, which this build has made before, and the next lists, which storeDraft of lumen-modules makes
 * out of those that are out. The files go into the store of the images by their digests, and `accepted.tsv` names them.
 */
internal class StoreBuild(private val desk: StoreDesk, private val build: ModulesBuild, private val packages: Path) {
    private val root = desk.root

    fun build() = desk.told("store made", "store refused") {
        val handover = Path.of(desk.env["LUMEN_IMAGE_HANDOVER"] ?: throw Refused("LUMEN_IMAGE_HANDOVER is not set"))
        val sha256 = desk.env["LUMEN_IMAGE_PLAN"]
        val plan = StorePlan.read(handover.resolve("plan/plan.tsv"), sha256)
        val run = Run.of(desk.env)
        need(plan.run.copy(attempt = run.attempt) == run) { "the plan is from another run or other sources" }
        val store = ImageStore.of(desk.env) ?: throw Refused("this runner has no LUMEN_IMAGE_STORE, and the packages have to come to the computer that publishes")
        val files = StoreFiles(desk.work.resolve("store").also { it.toFile().deleteRecursively(); Files.createDirectories(it) })
        Files.copy(handover.resolve("plan/${StorePlan.IMAGES}"), files.images)
        need(look(files.images).sha256 == plan.images) { "the table of the images is not the one of the plan" }
        make(plan, files)
        val made = StoreMade.keep(files.root, sha256!!, store)
        val accepted = made.table.write(desk.work.resolve("accepted/accepted.tsv"))
        desk.say("STORE MADE ${made.files.size} files")
        // The heads of storeDraft stand one step below that of the page.
        Files.readAllLines(files.root.resolve("changes.md")).drop(1).map { if (it.startsWith("#")) "##$it" else it } +
            listOf("", "Nothing of it is signed or out yet. The word of it is `${Approval.word(plan.run.id, accepted)}`.")
    }

    /** Lays all of [plan] into [files]. */
    fun make(plan: StorePlan, files: StoreFiles) {
        val back = plan.version == StorePress.BACK
        val names = desk.names
        val now = desk.sets.newest(names)
        files.write(StoreFiles.BASE, now)
        val checkout = build.checkout(desk.source, StoreTable.read(Files.readString(root.resolve(StoreTable.FILE))).modules)
        val press = StorePress.of(plan.words, plan.models, back, Models.reader(root)) { _, file -> checkout.resolve(file).takeIf { Files.isRegularFile(it) }?.let(Files::readString) }
        need(press.offers.map { it.item.id to it.models.toList() } == plan.entries) { "these sources mean something else by the words of the form than the plan" }
        // A number that somebody has begun to lay on the release is not taken again: what is there is never replaced.
        val begun = names.mapNotNull { Regex("v4-([0-9]+)\\.json").matchEntire(it)?.groupValues?.get(1)?.toLong() }.maxOrNull() ?: 0
        val serials = listOf(maxOf(now.serial + 1, begun + 1, FIRST_4), maxOf(now.v3.serial + 1, FIRST_3))
        val live = Files.createDirectories(files.root.resolveSibling("live"))
        for ((name, list) in listOf("v3" to now.v3, "v4" to now.v4)) Files.write(live.resolve("$name.json"), list.bytes)
        val words = mutableListOf("storeDraft", "-PlumenOs=$root", "-Pimages=${files.images}", "-Plive=$live", "-Pserial=${serials.joinToString(",")}", "-Pmodels=${press.models.joinToString(",")}")
        if (back) {
            val before = Files.createDirectories(files.root.resolveSibling("before"))
            for (set in desk.sets.all(names).take(MOST)) for ((format, list) in listOf(3 to set.v3, 4 to set.v4)) Files.write(before.resolve(StoreSets.name(format, set.serial)), list.bytes)
            words += listOf("-Pback=${press.ids.joinToString(",")}", "-Pbefore=$before")
        } else {
            val modules = press.offers.filter { !it.item.core }.map { it.item.id }
            words.addAll(0, modules.map { ":$it:assemble" })
            words += "-Pmodules=${modules.joinToString(",")}"
            if (press.cores.isNotEmpty()) words += "-Pcore=${cores(press, Files.createDirectories(files.root.resolveSibling("core")))}"
        }
        build.tasks(*words.toTypedArray())
        take(checkout.resolve("build/store"), files)
        // The same judge as on the computer that publishes and on the one with the keys, so a fault is red before anybody is asked for a signature.
        val wrong = StoreChange(now, files.draft(), press, desk.certificate.sha256, desk::platform, { desk.sets.all(names) }, StoreTableOfImages.seen(Files.readString(files.images)), sealed = false).problems() + StoreSeal.records(files)
        need(wrong.isEmpty()) { "the lists of storeDraft may not go out: ${wrong.joinToString(". ")}" }
    }

    /** The table of the Lumen Cores for storeDraft. What it says of a package is read out of the finished one, and has to be what the sources say. */
    private fun cores(press: StorePress, to: Path): Path {
        val level = StoreImages.level(Files.readString(root.resolve(StoreImages.PROTOCOL)))
        val table = CoreTable(Files.readString(root.resolve(CoreTable.FILE)))
        val texts = readToml(Files.readString(root.resolve(TEXTS)), TEXTS)
        val changes = linkedMapOf<String, Any?>()
        val rows = press.cores.flatMap { offer -> offer.models.map { model ->
            val apk = packages.resolve("Projector-$model.apk")
            val said = LayerManifest.identity(apk) ?: throw Refused("$apk is no package")
            val version = CoreVersion.of(desk.models[model], Models.reader(root)) ?: throw Refused("nobody can read the version of the Lumen Core of $model")
            need(said.owner == offer.item.pkg && said.code == version.code && said.version == version.name) { "the Lumen Core of $model is $said, and the sources say ${offer.item.pkg} ${version.code} ${version.name}" }
            val asks = sortedSetOf<String>()
            LayerManifest.read(apk) { tag -> if (tag.name.startsWith("uses-permission")) tag.text(NAME, "name")?.let(asks::add) }
            need(asks == table.asks(table.recipes.getValue(model))) { "the Lumen Core of $model asks for other permissions than ${CoreTable.FILE} says: ${((asks - table.asks(table.recipes.getValue(model))) + (table.asks(table.recipes.getValue(model)) - asks)).joinToString(" ")}" }
            changes.getOrPut(offer.item.id) {
                need(version.name in texts.keySet()) { "$TEXTS says nothing about ${version.name}" }
                val row = texts[listOf(version.name)] as TomlTable
                jsonObject("en" to row.text("en"), "ru" to row.text("ru"))
            }
            Files.copy(apk, to.resolve("$model.apk"), REPLACE_EXISTING)
            listOf(offer.item.id, said.owner, version.code, version.name, level, model, desk.platform(model) ?: throw Refused("$model has no certificate of its own"), asks.joinToString(" "), "$model.apk").joinToString("\t")
        } }
        Files.writeString(to.resolve("core.tsv"), rows.joinToString("") { "$it\n" })
        Files.writeString(to.resolve("changes.json"), jsonObject(changes).line())
        return to
    }

    /** Takes what storeDraft has left, each file by the name that it has on the server. */
    private fun take(made: Path, files: StoreFiles) {
        need(Files.isRegularFile(made.resolve("v4/catalog.json"))) { "nothing in the lists would change: the Store has all of it already" }
        Files.createDirectories(files.root.resolve(StoreFiles.DRAFT))
        for (format in listOf(3, 4)) Files.copy(made.resolve("v$format/catalog.json"), files.list(StoreFiles.DRAFT, format))
        for ((from, to) in listOf("apk" to files.apk, "art" to files.art)) if (Files.isDirectory(made.resolve(from))) Files.walk(made.resolve(from)).use { it.toList() }.filter { Files.isRegularFile(it) }.forEach { file ->
            Files.copy(file, Files.createDirectories(to).resolve(file.fileName)) // two of one name are refused
        }
        for ((from, to) in listOf("CHANGES.md" to "changes.md", "OFFERS.tsv" to "offers.tsv", "published.tsv" to "published.tsv")) made.resolve(from).let { if (Files.exists(it)) Files.copy(it, files.root.resolve(to)) }
    }

    companion object {
        /** What the Store says about a version of Lumen Core. */
        const val TEXTS = "apps/LumenProjector/store/changes.toml"
        /** Lists that were signed by hand and never used have 107 and 14. The button begins above them, so nobody can put one of those out after it. */
        private const val FIRST_4 = 110L
        private const val FIRST_3 = 20L
        /** So many sets of before are asked for a step back. */
        private const val MOST = 30
        /** android:name. */
        private const val NAME = 0x01010003
    }
}
