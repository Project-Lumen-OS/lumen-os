// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.selfbuild

import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.Desk
import org.lumen.imageplan.packinputs.InputsLab
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.packinputs.PackOrder
import org.lumen.imageplan.quietly
import org.lumen.imageplan.selfbuild.SelfIssue.*
import org.lumen.imageplan.systemlayer.LayerDesk
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.publishedPackages
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.imageanswers.BaseOrigin

// A base of somebody's own in the place of a recorded one, through the classes that the chain starts. The desk is the one of PackInputsTest with its neutral layer: a text instead of an
// image, neutral packages, and tables whose recorded base is another image. No file of a real base or build, and no record here is about one.
private const val PAIR = "g0111-v1.3.38"
private const val BUILT = "neutral.1"
private val said = "ro.build.product=neutral\nro.product.cpu.abi=arm64-v8a\nro.build.version.incremental=$BUILT\n"

private class SelfLab(val module: Path, scratch: Path) {
    val lab = InputsLab(module, scratch, packages = publishedPackages(module, scratch))
    var refused = 0

    /** [properties] is what the base says about itself. The directory of the base has everything that baseRecords writes. */
    fun own(properties: String = said): Desk {
        fun Pair<Node, String?>.text(change: (String) -> String) = change(second!!).let { LayerDesk.file(it, first.attributes.mode, first.attributes.uid!!, first.attributes.gid!!, first.attributes.label!!) }
        val desk = lab.desk(PAIR, order = { version = "0.0.0"; baseTree = trees.resolve(PackOrder.OWN) }, after = { all -> all["build.prop"] = all.getValue("build.prop")!!.text { it.replace("s=1\n", "s=1\n$properties") } },
            recipe = { base = digest("a recorded image") to digest("a recorded source") }) { base -> base["system/build.prop"] = base.getValue("system/build.prop").text { it + properties } }
        desk.edit("origin.tsv") { it[1] = "${BaseOrigin.SELF_BUILD}\t-\t-" }
        val own = desk.root.resolve("own")
        Files.move(desk.records, own)
        val ground = lab.ground(desk)
        Files.writeString(own.resolve(SelfBase.FILE), "base\timage\tsource\tproduct\tabi\tstamp\nneutral\t${ground.image}\t${ground.source}\tneutral\tarm64-v8a\t$BUILT\n")
        Files.copy(desk.image, own.resolve(SelfBase.IMAGE))
        Files.copy(desk.buildList, own.resolve(SelfBase.LIST))
        desk.records = own
        desk.own = own
        desk.inputs.clear() // no recorded base is asked for
        return desk
    }
    fun Desk.row(column: String, value: String) = cell(SelfBase.FILE, null, column, value)

    inline fun <reified T : Throwable> refuse(what: String, desk: Desk, ok: (T) -> Boolean) {
        val found = runCatching { lab.stage(desk) }.exceptionOrNull()
        check(found is T && ok(found)) { "$what: $found" }
        check(Files.list(desk.out).use { it.count() } == 0L) { "a refused stage left something behind" }
        refused++
    }
    fun refuse(issue: SelfIssue, where: String, desk: Desk = own(), change: Desk.() -> Unit = {}) = refuse<SelfRefused>("$issue $where", desk.apply(change)) { it.issue == issue && where in it.where }
    fun refuse(issue: PackInputsIssue, where: String, desk: Desk = own(), change: Desk.() -> Unit = {}) = refuse<PackInputsRefused>("$issue $where", desk.apply(change)) { it.issue == issue && where in it.where }
}

private val cases = linkedMapOf<String, SelfLab.() -> String>(
    // The same chain takes it and says so in the place of the recorded base.
    "accepted" to {
        val own = own()
        lab.stage(own)
        val rows = lab.said(own)
        val image = digest(Files.readAllBytes(own.image))
        check(listOf("origin", "SELF_BUILD") in rows && listOf("image", image) in rows && listOf("authorization", "NOT_GRANTED") in rows && rows.none { "BUILD_STAGE" in it || it[0] == "release-candidate" }) { "$rows" }
        check(listOf("build-list", digest(Files.readAllBytes(own.buildList))) in rows && rows.count { it[0].startsWith("layer-") } > 10) { "$rows" }
        val plan = own.out.resolve("plan.txt")
        lab.audit("plan", own, plan)
        check(Files.readAllLines(plan).last() == "baseOrigin=SELF_BUILD") { Files.readString(plan) }
        // Nobody has reviewed an image on it, so the answer names every path that is another one than on the recorded base.
        own.edit("reviews.tsv") { it.removeLast() }
        own.destination = own.out.resolve("again")
        lab.stage(own)
        check(listOf("review", "none", "0", "none", "none") in lab.said(own))
        val (trees, problems) = lab.matrixAnswer(own)
        check(trees == listOf(PAIR) && problems.isEmpty()) { "$trees $problems" }
        "nodes=${rows.single { it[0] == "nodes" }[1]}"
    },
    // The product, the ABI and the stamp are asked of base.tsv, and then of the base itself.
    "kind" to {
        refuse(PRODUCT, "has the product neutral, and base.tsv has generic") { row("product", "generic") }
        refuse(ABI, "needs a base for arm64-v8a, and base.tsv has armeabi-v7a") { row("abi", "armeabi-v7a") }
        refuse(MODEL, "in the place of other") { row("base", "other") }
        refuse(PRODUCT, "ro.build.product=generic, and base.tsv has neutral", own(said.replace("product=neutral", "product=generic")))
        refuse(ABI, "ro.product.cpu.abi=armeabi-v7a, and base.tsv has arm64-v8a", own(said.replace("arm64-v8a", "armeabi-v7a")))
        refuse(STAMP, "ro.build.version.incremental=$BUILT, and base.tsv has another.2") { row("stamp", "another.2") }
        refuse(PROPERTY, "no single ro.product.cpu.abi", own(said.replace("ro.product.cpu.abi", "ro.neutral")))
        refuse(PackInputsIssue.ORIGIN, "origin.tsv calls your base BUILD_STAGE") { edit("origin.tsv") { it[1] = "BUILD_STAGE\t-\t-" } }
        // Another image than the one that base.tsv names.
        refuse(PackInputsIssue.CENSUS_IMAGE, "another image than the records") { row("image", digest("a third image")) }
        // The real tables: the same sources as those of the recorded one are what a builder should have, and those of another recorded base are not. Compiled code fits its recorded base alone.
        val tables = LayerTables.load(module.resolve("layer"))
        val (model, other) = tables.models.getValue("g0082") to tables.bases.getValue("g0155")
        fun base(source: String) = own().run { row("base", model.base.name); row("product", model.base.product); row("source", source); SelfBase.load(records) }
        base(model.base.source).requireFor(model, "arm64-v8a", tables)
        for ((id, source, word) in listOf(Triple("g0082", other.source, "g0155"), Triple("g0058", model.base.source, "needs the base"))) runCatching { base(source).requireFor(tables.models.getValue(id), "arm64-v8a", tables) }.exceptionOrNull().let { check(it is SelfRefused && it.issue == MODEL && word in it.where) { "$id: $it" }; refused++ }
        val compiled = tables.models.getValue("g0058")
        runCatching { own().run { row("base", compiled.base.name); SelfBase.load(records) }.requireFor(compiled, "armeabi-v7a", tables) }.exceptionOrNull().let { check(it is SelfRefused && it.issue == MODEL && "compiled for the recorded base" in it.where) { "$it" }; refused++ }
        "asked"
    },
    // Only the word about the build of the base follows the own base. Everything else in the plan is what somebody has reviewed.
    "stamp" to {
        val tables = LayerTables.load(module.resolve("layer"))
        val own = own().run { row("base", "arm64"); SelfBase.load(records) }
        for (model in listOf("g0082", "g0111")) {
            val (before, after) = tables.plan(model).text.lines() to tables.plan(model, own::into).text.lines()
            check(before.size == after.size)
            val changed = before.zip(after).filter { it.first != it.second }
            val word = tables.models.getValue(model).words["INCREMENTAL"]
            check(changed.all { (old, new) -> if (old.startsWith("base\t")) own.ground.image in new else word != null && old.replace(word, "$BUILT.lumen10") == new } && changed.size > if (word == null) 0 else 2) { "$changed" }
        }
        "word=INCREMENTAL"
    },
    "missing" to {
        val names = listOf("sources.tsv", "inventory.tsv", "origin.tsv", "capabilities.tsv", SelfBase.FILE)
        for (name in names) refuse(PackInputsIssue.MISSING, name) { Files.delete(document(name)) }
        refuse(PackInputsIssue.MISSING, "build list") { Files.delete(records.resolve(SelfBase.LIST)) }
        "records=${names.size}"
    },
    // Not even with a decision that would let a recorded base have the version of a release.
    "release" to {
        refuse(PackInputsIssue.RELEASE, "an image on a base of your own has the version 0.0.0") { version = "1.0.10-beta4"; commit = "0123456789".repeat(4) }
        "1.0.10-beta4"
    },
)

/** Arguments: module directory, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching self build cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val lab = SelfLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    // One failed case must not hide what the others found.
    val (failed, passed) = names.partition { name ->
        val result = quietly { cases.getValue(name)(lab) }
        println("SELF BUILD ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "SelfBuildTest" in it.className }.take(3).map { it.lineNumber }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "SELF BUILD failed=$failed" }
    println("SELF BUILD cases=${names.size} refused=${lab.refused} neutral base, no APK, image or build, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
