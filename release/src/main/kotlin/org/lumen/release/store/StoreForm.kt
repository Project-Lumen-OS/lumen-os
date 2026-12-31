// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.imagerun.ImageForm
import org.lumen.ci.imagerun.Run
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.ci.imagerun.publicText
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.approval.StoreTable
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreList.Companion.isFor
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.texts
import org.lumen.models.Models
import org.lumen.release.Certificate
import org.lumen.release.Git
import org.lumen.release.Refused
import org.lumen.release.Web
import org.lumen.release.need
import org.lumen.release.publish.GitHub

/** The repository of the modules, of which the press takes one commit. [checkout] is one of this computer in the place of GitHub, for a rehearsal, which asks nobody whether that commit is [checked]. */
internal class ModulesSource(private val hub: GitHub, private val checkout: Path?, private val checked: Boolean = checkout == null) {
    val address: String get() = checkout?.toString() ?: "https://github.com/$REPOSITORY.git"
    fun file(commit: String, name: String): String? = if (checkout != null) Git(checkout).file(commit, name) else Web().run { again(4, { 3 * it }, { Refused("$name of lumen-modules cannot be read: $it") }) { get("https://raw.githubusercontent.com/$REPOSITORY/$commit/$name") } }?.decodeToString()
    /** That everybody can see the [commit] on its main, and that the checks there have ended well for it. */
    fun requireChecked(commit: String) {
        if (!checked) return
        need(hub.mainHas(commit)) { "${StoreTable.FILE} names the commit ${commit.take(12)} of lumen-modules, which is not on its main" }
        need(hub.checked(CHECKS, commit)) { "the checks of lumen-modules have not ended well for ${commit.take(12)}" }
    }

    companion object {
        const val REPOSITORY = "Project-Lumen-OS/lumen-modules"
        private const val CHECKS = "ci.yml"
    }
}

/** What the form of the button says about a press for Lumen Store: what goes out or, with [back], is taken back, and for which models. */
internal class StoreForm(val words: List<String>, val models: List<String>, val back: Boolean, val approval: Long?, /** The words for the models as they stand in the title of the run. */ val asked: Set<String> = models.toSet()) {
    /** The same as one line for the form of the private repository, with the [commit] that the button has named. */
    fun handOn(commit: String): String = jsonObject("target" to "choose", "models" to asked.joinToString(" "), "kind" to KIND, "store" to words.joinToString(" "), "delivery" to "as_allowed", "version" to if (back) StorePress.BACK else StorePress.AUTO, "revision" to commit, "repeat" to "").line()

    companion object {
        const val KIND = Pressed.STORE

        fun read(raw: String, registry: Registry): StoreForm {
            val sent = try { ImageForm.fields(raw) } catch (_: IllegalArgumentException) { throw Refused("the form is not one flat object with each field once") }
            fun text(name: String, otherwise: String = "") = (sent[name] ?: otherwise) as? String ?: throw Refused("$name is not a text")
            need(text("kind") == KIND) { "this is no form for the Store" }
            for (field in listOf("images", "repeat")) need(text(field).isEmpty()) { "leave the field $field empty: what goes into the Store is made anew each time" }
            need(text("delivery", "as_allowed") == "as_allowed") { "what goes into the Store has one way: keep delivery on as_allowed" }
            val version = text("version", StorePress.AUTO).also { need(it == StorePress.AUTO || it == StorePress.BACK) { "version is ${StorePress.AUTO}, or ${StorePress.BACK} to take back what is out: the packages have versions of their own" } }
            val words = Pressed.words(text("store")).toList()
            need(words.isNotEmpty()) { "the field store names what goes out, such as fan or ${StorePress.CORE}" }
            // The same words for models as for an image.
            val images = jsonObject("target" to text("target", "choose"), "models" to text("models"), "kind" to "check", "revision" to text("revision", "main")).line()
            val chosen = ImageForm.read(images, registry)
            need(version == StorePress.BACK || StorePress.CORE !in words || "all" !in chosen.words) { "${StorePress.CORE} goes out only for models that somebody names, never for all of them" }
            return StoreForm(words, chosen.declared(registry).map { it.id }, version == StorePress.BACK, text(ImageForm.APPROVAL).takeIf { it.isNotEmpty() }?.let { it.toLongOrNull() ?: throw Refused("approval is the number of a run") }, chosen.words)
        }
    }
}

/** What the steps for Lumen Store share: the tree, the lists that are out, and the pages of a run. */
internal class StoreDesk(val root: Path, val models: Models, val env: Map<String, String>, val hub: GitHub, val source: ModulesSource, val say: (String) -> Unit, private val server: String = StoreSets.SERVER, released: String = StoreSets.RELEASE,
                         val certificate: Certificate = Certificate(root.resolve(CERTIFICATE)), private val web: Web = Web()) {
    val work: Path get() = root.resolve("image-plan/build/image-run")
    val sets = StoreSets(certificate.x509, server, released) { bytes(it) }
    /** The names of the files on the release of the Store, none before the first press. */
    val names: List<String> get() = hub.release(StoreSets.TAG)?.files.orEmpty().filter { it.whole }.map { it.name }

    fun bytes(address: String): ByteArray? = web.again(4, { 3 * it }, { Refused("$address cannot be read, so nothing is known about the Store: $it") }) { web.get(address) }
    /** Where the server has the file of [url], which is an address of the public one. */
    fun place(url: String) = url.replaceFirst(StoreSets.SERVER, server)

    fun page(text: String) {
        Files.createDirectories(work)
        Files.writeString(work.resolve("summary.md"), text)
        Files.writeString(work.resolve("public.md"), publicText(text))
    }
    /** What a step says goes on the page of the run, and the reason of a refusal too. [what] is the head under which lumen.sh knows that another try gets the same answer. */
    fun told(what: String, refused: String, step: () -> List<String>) = try { page("### Lumen images: $what\n${step().joinToString("") { "$it\n" }}") } catch (wrong: Exception) {
        if (wrong is Refused || wrong is IllegalArgumentException) page("### Lumen images: $refused\n${wrong.message}\n")
        throw wrong
    }
    /** Puts a question about the form of this run and the commit that it names, and says a refusal on the page of the run. A stage has no form: what it goes on with was asked before it was made. */
    fun asked(question: (raw: String, commit: String) -> Unit) {
        val raw = env["LUMEN_IMAGE_FORM"]?.takeIf { it.isNotBlank() } ?: return
        try { question(raw, env["LUMEN_COMMIT"]?.ifBlank { null } ?: env["LUMEN_REVISION"] ?: "HEAD") } catch (wrong: Refused) { page("### Lumen images: not started\n${wrong.message}\n"); throw wrong }
    }
    /** The plan of this press, which the job plan has made, with its SHA-256. */
    fun plan(): Pair<StorePlan, String> {
        val sha256 = env["LUMEN_IMAGE_PLAN"].orEmpty()
        val plan = StorePlan.read(handover.resolve("plan/plan.tsv"), sha256)
        val run = Run.of(env)
        need(plan.run.copy(attempt = run.attempt) == run) { "the plan is from another run or other sources" }
        return plan to sha256
    }
    /** What the jobs before have left for this one. */
    val handover: Path get() = Path.of(env["LUMEN_IMAGE_HANDOVER"] ?: throw Refused("LUMEN_IMAGE_HANDOVER is not set"))
    /** The certificate that signs the packages of [model], null for a model without one. */
    fun platform(model: String): String? = root.resolve("devices/$model/certs/platform.x509.pem").takeIf { Files.isRegularFile(it) }?.let { Certificate(it).sha256 }

    companion object { const val CERTIFICATE = "keys/public/lumen-module.x509.pem" }
}

/** `storeAsk` and `storePlan`: the form of a press for Lumen Store before anything is built, on the runner of GitHub and once more on the computers of the project. */
internal class StoreAsk(private val desk: StoreDesk) {
    private val root = desk.root
    internal class Asked(val press: StorePress, val images: StoreTableOfImages, val names: List<String>, val lines: List<String>)

    private fun form() = StoreForm.read(desk.env["LUMEN_IMAGE_FORM"] ?: throw Refused("no form in LUMEN_IMAGE_FORM"), Registry.load(root.resolve("image-plan")))

    fun ask() = desk.told("store asked", "store refused") {
        val commit = desk.env["LUMEN_COMMIT"]?.takeIf(Regex("[0-9a-f]{40}")::matches) ?: throw Refused("LUMEN_COMMIT is not the full commit that is asked for")
        val form = form()
        asked(form, commit).lines.also { Files.writeString(desk.work.also(Files::createDirectories).resolve("outputs.txt"), "form=${form.handOn(commit)}\n") }
    }

    fun plan() = desk.told("store planned", "not started") {
        val (run, form) = Run.of(desk.env) to form()
        val asked = asked(form, run.revision)
        val place = Files.createDirectories(desk.work.resolve("plan"))
        val images = Files.writeString(place.resolve(StorePlan.IMAGES), asked.images.text)
        val entries = asked.press.offers.map { it.item.id to it.models.toList() }
        val plan = StorePlan(run, form.approval, if (form.back) StorePress.BACK else StorePress.AUTO, form.words, form.models, entries, look(images).sha256, form.asked, asked.names).table.write(place.resolve("plan.tsv"))
        val cores = if (form.back) emptyList() else asked.press.cores.flatMap { it.models }
        Files.writeString(desk.work.resolve("outputs.txt"), "plan=${look(plan).sha256}\nstore=${cores.joinToString(",").ifEmpty { NONE }}\n")
        asked.lines
    }

    /** Refuses what cannot be done, each with its reason, and says what will go out. */
    internal fun asked(form: StoreForm, commit: String): Asked {
        val git = Git(root)
        val press = StorePress.of(form.words, form.models, form.back, { git.file(commit, it) }, desk.source::file)
        // The build of that commit makes the lists of every press, also of one for Lumen Core alone and of the way back.
        desk.source.requireChecked(press.commit)
        val images = StoreTableOfImages(desk.models, GitPast(root), { git.file(commit, it) })
        need(images.rows.isNotEmpty()) { "no release with a Lumen Core among the tags. They come with git fetch --tags" }
        val names = desk.names
        val now = desk.sets.newest(names)
        val lines = if (form.back) back(press, now, names) else press.offers.flatMap { if (it.item.core) core(it, images, now, git, commit, names) else listOf(module(it, press, images, now, names)) }
        return Asked(press, images, names, listOf("* ${form.words.joinToString(" ")} for ${form.models.joinToString(" ")}${if (form.back) ", back to what was before" else ""}", "* from commit $commit") + lines.map { "* $it" } + "* the lists that are out: v4 ${now.serial}, v3 ${now.v3.serial}")
    }

    /** An earlier press may have laid a package there without its lists, or was taken back, or was for other models. Only the stage `take` knows whether this one has the same bytes. */
    private fun again(names: List<String>, vararg files: String) = files.filter(names::contains).let { there ->
        if (there.isEmpty()) "" else ". ${there.joinToString(" ")} is on the release ${StoreSets.TAG} already, and nothing there is replaced: if this build gives other bytes, the press ends before anything goes out, and the version has to be raised"
    }

    private fun out(now: StoreSet, id: String, models: Set<String>): Long = StoreList.builds(now.v4.entries[id]).filter { it.isFor(models) }.maxOfOrNull { it.number("version_code") } ?: 0

    private fun module(offer: StorePress.Offer, press: StorePress, images: StoreTableOfImages, now: StoreSet, names: List<String>): String {
        val id = offer.item.id
        val manifest = desk.source.file(press.commit, "apps/modules/$id/AndroidManifest.xml").orEmpty()
        fun said(key: String) = Regex("\\b$key=\"([^\"]+)\"").find(manifest)?.groupValues?.get(1) ?: throw Refused("lumen-modules ${press.commit.take(12)} has no $key of $id")
        need(said("package") == offer.item.pkg) { "$id is ${said("package")} there, and ${StoreTable.FILE} says ${offer.item.pkg}" }
        val (code, version) = said("android:versionCode").toLong() to said("android:versionName")
        val before = out(now, id, offer.models)
        need(code > before) { "$id has the version $code, and the Store has $before already" }
        // An entry names models, or a recipe such as host. The build takes the second for the models that have a Lumen Core in the Store, and says nothing about the others.
        val named = readJsonObject(desk.source.file(press.commit, "apps/modules/$id/store/entry.json").orEmpty().encodeToByteArray()).texts("models").toSet()
        val cored = now.v4.entries.values.filter { it["kind"]?.asString == "core" }.flatMap(StoreList::builds)
        val without = offer.models.filter { model -> model !in named && cored.none { it.isFor(setOf(model)) } && press.cores.none { model in it.models } }
        need(without.isEmpty()) { "$id would not reach ${without.joinToString(" ")}: the Store has no Lumen Core there yet. Put the word ${StorePress.CORE} into the field store too, or leave them out" }
        // The table of the README has the level that the build has worked out. The build asks it once more.
        val level = Regex("(?m)^\\| \\[`$id`]\\([^)]*\\) \\| .* \\| ([0-9]+) \\|$").find(desk.source.file(press.commit, "README.md").orEmpty())?.groupValues?.get(1)?.toLong()
        if (level != null) for (model in offer.models) {
            val own = images.rows[model].orEmpty().keys
            val cores = cored.filter { it.isFor(setOf(model)) }.map { it.number("min_os_code") to it.number("core_api") }
            val gets = own.any { image -> image.coreApi >= level || cores.any { (from, api) -> from <= image.code && api >= level } } || press.cores.any { model in it.models } && images.level >= level
            need(gets) { "$id needs Lumen Core $level, and no image of $model that is out has it or gets it from the Store. Put the word ${StorePress.CORE} into the field store too" }
        }
        return "$id $version ($code), ${if (before == 0L) "new in the Store" else "after $before"}${again(names, StoreList.apk(id, code))}"
    }

    private fun core(offer: StorePress.Offer, images: StoreTableOfImages, now: StoreSet, git: Git, commit: String, names: List<String>): List<String> = offer.models.groupBy { model ->
        val version = CoreVersion.of(desk.models[model]) { git.file(commit, it) } ?: throw Refused("nobody can read the version of the Lumen Core of $model")
        val since = images.since[model] ?: throw Refused("no image of $model with a Lumen Core is out")
        val from = since.image ?: throw Refused("Lumen Core ${version.name} cannot go to $model, whose newest image is ${since.last.version}: ${since.against.joinToString(", ")}. ${if (since.last.coreCode == version.code) "Raise it in ${version.file}" else "It comes with the next image"}")
        val before = out(now, offer.item.id, setOf(model))
        need(version.code > before) { "the Store has Lumen Core $before for $model already, and this one is ${version.code}" }
        Triple(version, from.version, before)
    }.map { (key, models) -> "Lumen Core ${key.first.name} (${key.first.code}) for ${models.joinToString(" ")}, from Lumen OS ${key.second} on, after ${key.third}${again(names, *models.map { StoreList.apk(offer.item.id, key.first.code.toLong(), it) }.toTypedArray())}" }

    private fun back(press: StorePress, now: StoreSet, names: List<String>): List<String> {
        need(StoreSets.serials(names).any { it < now.serial }) { "there is no signed list from before ${now.serial}, so there is nothing to go back to" }
        return press.offers.map { offer -> out(now, offer.item.id, offer.models).let { code -> need(code > 0) { "the Store has no ${offer.item.id} for ${offer.models.joinToString(" ")}, so there is nothing to take back" }; "${offer.item.id} without its version $code. Whoever has it keeps it" } }
    }

    companion object { const val NONE = "none" }
}
