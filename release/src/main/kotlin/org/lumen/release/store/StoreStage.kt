// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.lumen.ci.imagerun.StoreMade
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packsign.SignFile
import org.lumen.imageplan.packsign.SignProof
import org.lumen.imageplan.storelist.StoreChange
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.release.Certificate
import org.lumen.release.Git
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.publish.GitHub
import org.lumen.release.publish.HubFile
import org.lumen.release.publish.Patience
import org.lumen.release.publish.Unsigned
import org.lumen.release.publish.answered
import org.lumen.release.sha256
import org.lumen.sign.QuestionKind

/**
 * The two stages of a press for Lumen Store on the computer that publishes. The gate imageStage has asked GitHub about the press and has laid down in [place] what the job `store` has made, each file by its digest.
 *
 * `take` judges the lists, asks the computer with the keys for the packages, puts their digests into the lists, gives these to every Store that is out there, and asks for their signature. Nothing goes out.
 * `release` lays all of it on the release `store`, the signature of v4 last. The server of the Store takes it from there. Nothing there is ever replaced, so both may be started again at any time.
 */
internal class StoreStage(private val desk: StoreDesk, private val place: Path, private val handover: Path, private val patience: Patience = Patience.NONE, private val readers: (StoreSet) -> List<String>) {
    private val files = StoreFiles(place.resolve("files"))
    private val plan = place.resolve("plan.tsv").let { StorePlan.read(it, sha256(it).hex()) }
    private val press by lazy { StorePress.of(plan.words, plan.models, plan.version == StorePress.BACK, { Git(desk.root).file(plan.run.revision, it) }, desk.source::file) }
    /** The Lumen Cores of the press, as the job that runs nothing of lumen-modules has made them. */
    private val cores by lazy { place.resolve(StoreMade.CORES).takeIf { Files.isRegularFile(it) }?.let { StoreMade.read(it, sha256(place.resolve("plan.tsv")).hex()).files }.orEmpty() }
    private val signed = place.resolve("signed")
    /** The packages and lists as they go out, by the names that they have on the release. */
    private val set = place.resolve("set")

    /** What everybody may read about it. */
    fun take(): List<String> {
        val (base, draft) = files.base() to files.draft()
        requireBase(base)
        need(press.offers.map { it.item.id to it.models.toList() } == plan.entries) { "the commit means something else by the words of the form than the plan" }
        right(base, draft, sealed = false)
        StoreSeal.records(files, if (press.back) desk.sets.all(desk.names) else emptySequence()).let { need(it.isEmpty()) { it.joinToString(". ") } }
        packages(draft.serial)
        requireNew()
        val next = StoreSet(StoreSeal.seal(draft.v3, files.apk, signed), StoreSeal.seal(draft.v4, files.apk, signed))
        right(base, next, sealed = true)
        readers(next).let { need(it.isEmpty()) { it.joinToString(". ") } }
        val whole = lists(base, next)
        lay(whole)
        desk.say("STORE ${whole.serial} is ready: ${StoreOut.order(set).joinToString(" ")}")
        return listOf("the lists go from ${base.serial} to ${whole.serial}, v3 ${if (base.v3.serial == whole.v3.serial) "stays at ${base.v3.serial}" else "from ${base.v3.serial} to ${whole.v3.serial}"}") + done(whole)
    }

    fun release(): List<String> {
        val whole = StoreOut.read(set)
        need(desk.sets.signed(whole.v4.bytes, whole.signatures!!.second) && desk.sets.signed(whole.v3.bytes, whole.signatures.first)) { "the lists here have no right signature" }
        val base = files.base()
        // This press may have been broken off behind its last file, and the server may be faster than the next try.
        val now = desk.sets.newest(desk.names)
        if (!now.same(whole)) requireBase(base, now)
        StoreOut(desk.hub, desk.say).publish(set, base, plan.run.revision)
        need(desk.sets.released(whole.serial).same(whole)) { "the release has other lists of the serial ${whole.serial}" }
        return listOf("the release ${StoreSets.TAG} has the lists ${whole.serial}, and the server takes them within some minutes") + done(whole)
    }

    private fun done(whole: StoreSet) = plan.models.map { "$it ${whole.serial}: done" }

    /** Another press may have brought its lists out since this one was made. They would lose what it has brought. */
    private fun requireBase(base: StoreSet, now: StoreSet = desk.sets.newest(desk.names)) {
        need(desk.sets.signed(base.v4.bytes, base.signatures!!.second) && desk.sets.signed(base.v3.bytes, base.signatures.first)) { "the lists from which this press began have no right signature" }
        need(now.same(base)) { "the lists ${now.serial} are out by now, and this press began from ${base.serial}. Press the button once more" }
    }

    /** What an earlier press has laid on the release under the name of a package stays there. So this one has to be the same file, or its version has to be a higher one. */
    private fun requireNew() {
        val there = desk.hub.release(StoreSets.TAG) ?: return
        val taken = listOf(signed, files.art).filter(Files::isDirectory).flatMap { folder -> Files.list(folder).use { it.toList() } }.filter { file -> there.file("${file.fileName}")?.takeIf { it.whole }?.let { StoreOut.same(desk.hub, it, file) } == false }.map { "${it.fileName}" }.sorted()
        need(taken.isEmpty()) { "${taken.joinToString(" ")} is on the release ${StoreSets.TAG} already with other bytes, from a press that did not end, was taken back or was for other models, and nothing there is replaced. Raise the version by a pull request, and press the button once more" }
    }

    private fun right(base: StoreSet, next: StoreSet, sealed: Boolean) {
        val images = StoreTableOfImages.seen(Files.readString(files.images))
        val wrong = StoreChange(base, next, press, desk.certificate.sha256, desk::platform, { desk.sets.all(desk.names) }, images, sealed).problems()
        need(wrong.isEmpty()) { "these lists may not go out: ${wrong.joinToString(". ")}" }
    }

    /** Asks for all packages at once, one question for each key, and holds every answer to the unsigned file and to the certificate. */
    private fun packages(serial: Long) {
        val names = if (Files.isDirectory(files.apk)) Files.list(files.apk).use { all -> all.map { "${it.fileName}" }.sorted().toList() } else emptyList()
        val waits = linkedMapOf<String, String>()
        Files.createDirectories(signed)
        fun of(offer: StorePress.Offer, end: String) = names.filter { Regex("${Regex.escape(offer.item.id)}-[0-9]+$end\\.apk").matches(it) }
        val questions = press.cores.flatMap { offer -> offer.models.map { model -> Triple(model, Certificate(desk.root.resolve("devices/$model/certs/platform.x509.pem")), of(offer, "-$model")) } } +
            Triple(MODULES, desk.certificate, press.offers.filter { !it.item.core }.flatMap { of(it, "") })
        for (name in questions.filter { it.first != MODULES }.flatMap { it.third }) need(cores[name] == look(files.apk.resolve(name))) { "$name is not a Lumen Core that the job core has made, and it gets no platform key" }
        need(questions.flatMap { it.third }.sorted() == names) { "there are packages that nobody has named: ${(names - questions.flatMap { it.third }.toSet()).joinToString(" ")}" }
        for ((model, certificate, own) in questions.filter { it.third.isNotEmpty() }) try {
            patience.through(handover) { answered(Files.createDirectories(handover), QuestionKind.PACKAGES, model, "$serial", certificate.sha256, files.apk, own, place) { answer ->
                for (name in own) {
                    try { reading(files.apk.resolve(name)) { before -> reading(answer.resolve(name)) { after -> SignProof.apk(before, after, certificate.sha256) } } } catch (wrong: IllegalArgumentException) { throw Refused("the signed $name is not the one of this press: ${wrong.message}") }
                }
                for (name in own) Files.move(answer.resolve(name), signed.resolve(name), REPLACE_EXISTING)
            } }
        } catch (unsigned: Unsigned) { waits += unsigned.questions }
        if (waits.isNotEmpty()) throw Unsigned("the packages", waits)
    }

    /** The lists with their signatures. One that has not changed keeps the one that it has. */
    private fun lists(base: StoreSet, next: StoreSet): StoreSet {
        val asked = Files.createDirectories(place.resolve("asked"))
        val all = listOfNotNull("v4/catalog.json" to next.v4, ("v3/catalog.json" to next.v3).takeIf { !next.v3.bytes.contentEquals(base.v3.bytes) })
        for ((name, list) in all) Files.write(asked.resolve(name).also { Files.createDirectories(it.parent) }, list.bytes)
        val signatures = mutableMapOf<String, ByteArray>()
        try {
            patience.through(handover) { answered(Files.createDirectories(handover), QuestionKind.STORE, MODULES, "${next.serial}", desk.certificate.sha256, asked, all.map { it.first }, place) { answer ->
                for ((name, list) in all) signatures[name] = Files.readAllBytes(answer.resolve(name)).also { need(desk.sets.signed(list.bytes, it)) { "the signature of $name is not by the key of the modules" } }
            } }
        } catch (unsigned: Unsigned) { throw Unsigned("the lists", unsigned.questions) } // for a public page, so without the folder
        return StoreSet(next.v3, next.v4, (signatures["v3/catalog.json"] ?: base.signatures!!.first) to signatures.getValue("v4/catalog.json"))
    }

    private fun lay(whole: StoreSet) {
        set.toFile().deleteRecursively()
        Files.createDirectories(set)
        for (folder in listOf(signed, files.art)) if (Files.isDirectory(folder)) for (file in Files.list(folder).use { it.toList() }) Files.copy(file, set.resolve(file.fileName))
        // The words that the new packages say to Lumen Core. storeAfter brings them into this repository.
        if (Files.exists(files.published)) Files.copy(files.published, set.resolve(StoreOut.published(whole.serial)))
        StoreOut.write(set, whole)
    }

    private inline fun <T> reading(file: Path, use: (SignFile) -> T): T = LargeFile.open(file.toRealPath()).use { use(SignFile(it)) }

    companion object {
        /** In the place of a model: what has the key of the modules. */
        private const val MODULES = "modules"
        /** Whether the press in [place] is one for the Store. */
        fun isOne(place: Path) = Files.isRegularFile(place.resolve(StoreMade.PLACE).resolve("plan.tsv"))
    }
}

/** The release `store`, on which every press lays its files. */
internal class StoreOut(private val hub: GitHub, private val say: (String) -> Unit) {
    /**
     * Uploads what is missing of the folder [set], and before it the lists of [base], if nobody has laid them there: whoever takes this press back goes to them. A file that is there with other bytes stops all of
     * it before anything is uploaded: of two presses with one serial the first one wins.
     */
    fun publish(set: Path, base: StoreSet, commit: String) {
        val before = set.resolveSibling("before").also { it.toFile().deleteRecursively(); write(Files.createDirectories(it), base) }
        val all = order(before).map(before::resolve) + order(set).map(set::resolve)
        val there = hub.release(StoreSets.TAG)
        for (file in all) there?.file("${file.fileName}")?.takeIf { it.whole }?.let { said ->
            need(same(hub, said, file)) { "${said.name} is on the release ${StoreSets.TAG} with other bytes, and nothing there is replaced" }
        }
        if (there == null) { hub.create(StoreSets.TAG, commit, "Lumen Store", NOTES); say("the release ${StoreSets.TAG} is new") }
        for (file in all) {
            val old = there?.file("${file.fileName}")
            if (old?.whole == true) continue
            // One whose upload broke off is there under its name and gives nothing.
            hub.upload(StoreSets.TAG, "${file.fileName}", file, replace = old != null)
            say("${file.fileName} is up")
        }
        for (file in all) if ("${file.fileName}".endsWith(".apk") || "${file.fileName}".endsWith(".png")) {
            val copy = Files.createTempFile(set.parent, ".back-", "")
            try { hub.download(StoreSets.TAG, "${file.fileName}", copy); need(sha256(copy).contentEquals(sha256(file))) { "everybody gets another ${file.fileName} than this one" } } finally { Files.deleteIfExists(copy) }
        } else hub.awaits(StoreSets.TAG, "${file.fileName}", Files.readAllBytes(file))
    }

    companion object {
        const val NOTES = "The packages and signed lists of Lumen Store, laid here by the button of a release. The server of the Store takes them from here. A projector gets them through the app Lumen Store, and nothing here is for a download by hand."
        fun published(serial: Long) = "published-$serial.tsv"
        private val SERIAL = Regex("(?:v[34]-([0-9]{1,9})\\.json(?:\\.sig)?|published-([0-9]{1,9})\\.tsv)")
        /** The serial in the [name] of a file that a press lays down for its lists, whichever of them comes up first. Null for a package. */
        fun serial(name: String): Long? = SERIAL.matchEntire(name)?.groupValues?.drop(1)?.first { it.isNotEmpty() }?.toLong()
        /** Whether the file on the release, of which GitHub has [said] this, is [file]. */
        fun same(hub: GitHub, said: HubFile, file: Path): Boolean = if (said.sha256 != null) said.sha256 == sha256(file).hex() else hub.file(StoreSets.TAG, said.name).contentEquals(Files.readAllBytes(file))

        fun write(folder: Path, set: StoreSet) {
            for ((format, list, said) in listOf(Triple(3, set.v3, set.signatures!!.first), Triple(4, set.v4, set.signatures.second))) StoreSets.name(format, set.serial).let { name -> Files.write(folder.resolve(name), list.bytes); Files.write(folder.resolve("$name.sig"), said) }
        }
        /** The files of [folder] in the order in which they go up. The signature of v4 is the last one: when it is there, everything is. */
        fun order(folder: Path): List<String> = Files.list(folder).use { all -> all.map { "${it.fileName}" }.toList() }.sortedWith(compareBy({ if (it.startsWith("v4-")) 2 else if (it.startsWith("v3-")) 1 else 0 }, { it }))
        fun read(folder: Path): StoreSet {
            val serial = StoreSets.serials(order(folder)).singleOrNull() ?: throw Refused("the stage take has left no lists here")
            fun bytes(format: Int, end: String = "") = Files.readAllBytes(folder.resolve(StoreSets.name(format, serial) + end))
            return StoreSet(StoreList(bytes(3)), StoreList(bytes(4)), bytes(3, ".sig") to bytes(4, ".sig"))
        }
    }
}
