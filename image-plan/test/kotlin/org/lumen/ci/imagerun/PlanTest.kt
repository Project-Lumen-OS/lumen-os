// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.time.LocalDate
import org.junit.jupiter.api.Test
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.ModelStock
import org.lumen.ci.releasepick.StableVersion
import org.lumen.ci.releasepick.StartSource
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.approval.Asked
import org.lumen.models.Boundary
import org.lumen.models.Decision
import org.lumen.models.Mark
import org.lumen.models.ReleaseVersion
import org.lumen.models.Verdict

/** A model on hold and one that is never published, on the teaching tables: the first has no image at all, and the image of the second goes nowhere. */
private fun Ground.closedModels() {
    val rows = teaching.registry.planned().associate { it.id to "arm64" }
    val given = inputs("answers-closed", rows)
    val none = LiveStarts.parse(LiveStarts.HEAD, teaching.registry)
    fun ask(raw: String, admitted: Set<String> = emptySet()) = planImages(Rules(teaching, emptyMap(), admitted, none), ImageForm.read(raw, teaching.registry), given, run)
    val own = "other000"
    same(ask(form(own)).images.single().run { listOf(beta, stable) }.all { it.startsWith("no: never published") }, true)
    refused("$own: never published") { ask(form(own, kind = "beta")) }
    refused("$own: never published") { ask(form(own, kind = "stable", version = "1.0.10"), setOf(own)) }
    for (kind in listOf("check", "beta")) refused("held000: on hold") { ask(form("held000", kind = kind)) }
    // The two are the whole brand. What can be built of it is built, and the other one is left out with its reason. With nobody left the brand is refused.
    refused("held000: on hold") { ask(form("brand-other", kind = "beta")) }
    same(ask(form("brand-other")).run { names() to left }, setOf(own) to mapOf("held000" to "on hold"))
    for ((row, reason) in listOf("held000\tv1.0.1\tneutral" to "the model is on hold", "$own\t1.0.0.1\tneutral" to "the model is never published")) {
        val error = runCatching { LiveStarts.parse("${LiveStarts.HEAD}\n$row", teaching.registry) }.exceptionOrNull()
        check(error is IllegalArgumentException && error.message.orEmpty().run { startsWith("live-starts.tsv line 2: ") && reason in this }) { "expected \"$reason\", seen $error" }
    }
}

internal fun known(vararg tags: String, model: String = "h0063") = tags.map { KnownRelease(it, model, Regex("[0-9]+\\.[0-9]+\\.[0-9]+.*").find(it)!!.value, true) }

/** What [model] gets next. [asked] is the version of the form, [made] the one that the image has inside, null for a neutral one. */
internal fun Ground.next(model: String, out: List<KnownRelease>, asked: String? = null, made: String? = null, kind: Kind = Kind.BETA) =
    nextVersion(out, registry.profiles.getValue(model), kind, asked?.let { StableVersion.parse(it) }, made)

internal const val RAISE = "Name a higher number in the field version of the form, such as"

/** What the plan makes of a form: the ways that are open, the versions, the models that are left out. */
internal class PlanTest : Ground() {
    @Test fun answers() {
        val given = inputs("answers")
        val all = plan(form("all"), given)
        val held = registry.profiles.values.filter { it.boundary == Boundary.HOLD }.associate { it.id to "on hold" }
        same(all.images.size to all.left, registry.planned().size to held)
        fun row(model: String) = all.images.single { it.model == model }
        // Buildable is not publishable. A check says both and publishes nothing.
        same(row("g0058").beta, "no: no way of delivery, and no way onto this projector is open, install_flow in its model.toml is none")
        for (model in listOf("g0153", "kd11cn")) same(row(model).run { beta to stable.startsWith("no: ") }, "yes" to true)
        same(row("g0111").run { beta to stable }, "yes" to "no: no confirmed Stable policy, no published beta that a Stable could follow")
        check(all.images.all { it.ways.isEmpty() && it.stable.startsWith("no: ") })
        // A beta of all is every model but those outside of the betas, those that are never published and those without a way of delivery.
        val betas = registry.planned().filter { it.decision != Decision.OUTSIDE_WAVE && it.decision != Decision.NEVER_PUBLISHED && waysOf(planner, starts, it).isNotEmpty() }
        same(plan(form("all", kind = "beta"), given).names(), betas.map { it.id }.toSet())

        fun ways(model: String, stock: String) = waysOf(planner, starts, registry.model(model), stock)
        same(ways("g0111", "v1.3.38"), setOf(Way.OTA, Way.LIVE))
        same(ways("g0111", "v1.2.64"), setOf(Way.LIVE)) // DRY: a trial, and nothing for good
        for (model in listOf("g0104", "g0109", "g0110")) same(ways(model, "v1.3.1"), setOf(Way.LIVE))
        same(ways("g0171", "v1.2.11"), setOf(Way.OTA, Way.LIVE))
        for ((model, stock) in listOf("g0171" to "v1.1.78", "g0171" to "v1.1.66", "g0153" to "v6.9.26", "kd11cn" to "1.1.52.6")) same(ways(model, stock), setOf(Way.LIVE))
        same(ways("g0058", "v1.8.127"), emptySet()) // no way onto it is open
        // The one image of a model goes every way that is open on any of its stocks.
        same(listOf("g0111", "g0171", "g0104", "g0058").map { waysOf(planner, starts, registry.model(it)) }, listOf(setOf(Way.OTA, Way.LIVE), setOf(Way.OTA, Way.LIVE), setOf(Way.LIVE), emptySet()))

        closedModels()
        for ((brand, model) in listOf("jmgo" to "kd11cn", "dangbei" to "g0153")) {
            check(plan(form("brand-$brand", kind = "beta"), given).images.any { it.model == model && it.ways == setOf(Way.LIVE) })
            refused("delivery ota is not open for this model, only live") { plan(form(model, kind = "beta", delivery = "ota"), given) }
        }
        refused("g0058: no way of delivery") { plan(form("g0058", kind = "beta"), given) }
        // Its own data open the way for Lumen Live, with one slot as with two. A way alone does not bring a model into the betas, the decision of the owner does.
        val twin = Planner.parse(Files.readString(module.resolve("registry.toml")).let { it.replace(it.substringAfter("[model_g0058]").substringBefore("\n["), it.substringAfter("[model_g0058]").substringBefore("\n[").replace("flow = 'none'", "flow = 'live'")) },
            Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv")))
        val row = LiveStarts.parse("${LiveStarts.HEAD}\ng0058\tv1.8.127\towner 26.12.2026, neutral note", twin.registry)
        refused("g0058: outside of the betas") { planImages(Rules(twin, emptyMap(), emptySet(), row), ImageForm.read(form("g0058", kind = "beta"), twin.registry), given, run) }
        refused("delivery ota is not open for this model, only live") { plan(form("g0104", "beta", "ota"), given) }
        // How a model goes out is written in the table of the next releases. The form may say the same, and nothing else.
        val wave = Rules(planner, emptyMap(), emptySet(), starts, mapOf("g0111" to Way.OTA))
        same(planImages(wave, read(form("g0111", "beta", "ota")), given, run).images.single().ways, setOf(Way.OTA))
        same(planImages(wave, read(form("g0111", "beta")), given, run).images.single().ways, setOf(Way.OTA, Way.LIVE))
        refused("$WAVE gives it out as ota, not live") { planImages(wave, read(form("g0111", "beta", "live")), given, run) }
        same(waveOf(source.resolve(WAVE)).getValue("g0111"), Way.OTA)
        refused("$WAVE has a damaged row of g0111") { waveOf(Files.writeString(work.resolve("wave.tsv"), "# head\ng0111\t-\t-\t1\tusb\t1\topen\n")) }
        check(live("g0082").first.containsAll(listOf("v6.15.58", "v6.15.62", "v6.15.19")))
        // Of a family those are left out that the way is closed for.
        plan(form("choose", "beta", "ota", models = "family-mira family-rs30"), given).run { same(left.keys.containsAll(setOf("g0104", "g0109", "g0110")) to images.all { it.ways == setOf(Way.OTA) }, true to true) }
        same(plan(form("g0111", "beta", "live"), given).images.single().ways, setOf(Way.LIVE))
        refused("no confirmed Stable policy") { plan(form("all", kind = "stable", version = "1.0.10"), given) }

        // Real images are made from the checkout. A model needs its recipe there, and a rehearsal its neutral files.
        val recipes = mapOf("g0111" to Recipe("arm64"), "g0100" to Recipe("arm32"))
        fun real(raw: String, by: Planner = allowing("g0111"), known: Map<String, Recipe> = recipes, admitted: Set<String> = emptySet(), out: List<String> = emptyList()) =
            planImages(Rules(by, known, admitted, starts), read(raw), checkout(by, known, out), run)
        same(real(form("g0111")).images.single().run { listOf(model, base, made["base"], made["version"]) }, listOf("g0111", "arm64", LATER, LOCAL))
        refused("g0082: no recipe of its system layer in the sources") { real(form("g0082")) }
        same(real(form("all")).run { images.map { it.model }.toSet() to (images.size + left.size) }, recipes.keys to registry.profiles.size)
        refused("g0100: no inputs of this model here") { planImages(Rules(planner, recipes, emptySet(), starts), read(form("g0100")), inputs("answers-one", mapOf("g0111" to "arm64")), run) }
        // Every model that can be built has its place in the tables of today.
        same(real(form("all"), planner, recipesOf(module.resolve("layer"))).images.size, registry.planned().size)
        // A checking build is always 0.0.0. A release has the version that registry.toml allows for this stock, and nothing else can give it one.
        val admitted = setOf("g0111")
        fun says(kind: String, vararg entries: String, number: String = "auto") =
            real(form("g0111", kind, version = number), allowing("g0111", *entries), admitted = admitted, out = (1..3).map { release("x50-1.0.10-beta$it", "g0111") })
        same(says("check", "1.0.10-beta4 neutral").images.single().made["version"], LOCAL)
        refused("registry.toml gives its image the version 0.0.0, not a beta") { says("beta") }
        same(says("beta", "1.0.10-beta4 neutral").images.single().run { made["version"] to beta }, "1.0.10-beta4" to "yes")
        for (version in listOf("1.0.10", "1.0.10-rc1")) refused("registry.toml gives its image the version $version, not a beta") { says("beta", "$version neutral") }
        refused("registry.toml gives its image the version 1.0.9, not 1.0.10") { says("stable", "1.0.9 neutral", number = "1.0.10") }
        check("g0111 has the version 1.0.10-beta4 inside, as a candidate" in report(says("beta", "1.0.10-beta4 neutral"), null) && "as a candidate" !in report(says("check"), null) && "local and unsigned" in report(says("check"), null) && "the computer with the keys has signed" in report(says("beta", "1.0.10-beta4 neutral"), null))
        refused("registry.toml allows 1.0.10-beta5 for g0111, and its next beta is 1.0.10-beta4") { says("beta", "1.0.10-beta5 neutral") }
        // A trial tries the next beta before anybody has decided about it. It takes its number from nobody, and it cannot go out.
        says("trial", number = "trial2").let { trial ->
            same(trial.images.single().run { listOf(made["version"], beta, "$ways") } to trial.version, listOf("1.0.10-beta4-trial2", "yes", "[]") to "trial2")
            check("g0111 has the version 1.0.10-beta4-trial2 inside, as a trial" in report(trial, null) && "never released" in report(trial, null))
            same(ImagePlan.read(trial.table.write(place("plan-of-a-trial").resolve("plan.tsv")), look(work.resolve("plan-of-a-trial/plan.tsv")).sha256).kind, Kind.TRIAL)
        }
        refused("nothing of g0111 is out, and registry.toml allows no version that a trial could try") { planImages(Rules(allowing("g0111"), recipes, emptySet(), starts), read(form("g0111", "trial")), checkout(allowing("g0111"), recipes, emptyList()), run) }
        val real2 = recipesOf(module.resolve("layer"))
        check(real2["g0111"]?.run { base == "arm64" && uuid == null } == true && real2["g0058"]?.uuid != null && registry.profiles.keys.containsAll(real2.keys)) { "recipes of models that are not declared: ${real2.keys}" }
        val models = place("models").resolve("models.tsv")
        fun tables(vararg rows: String) = recipesOf(Files.writeString(models, (listOf("layer-models\t2", "model\tkey\tvalue") + rows).joinToString("\n")).parent)
        same(tables("g0082\trecipe\tz9x", "g0082\tbase\tarm64", "g0082\tflag\tota", "g0100\trecipe\tz9x", "g0100\tbase\tarm32"), mapOf("g0082" to Recipe("arm64"), "g0100" to Recipe("arm32")))
        same(tables("g0082\trecipe\tz9x", "g0082\tbase\tarm64", "g0082\tuuid\tneutral:{v}", "g0100\trecipe\tz9x", "g0100\tbase\tarm64", "g0100\tuuid\t${"0".repeat(8)}-0000-0000-0000-000000000001").map { it.value.uuid }, listOf(null, "00000000-0000-0000-0000-000000000001"))
        refused("no recipe or no base of g0082") { tables("g0082\trecipe\tz9x") }
        refused("models.tsv has a damaged row of g0100 like") { tables("g0100\tlike\tg0082") }
        refused("another format than 2") { recipesOf(Files.writeString(models, "layer-models\t3\n").parent) }
        refused("no runner of the pool can hold g0111: EXCEEDS_TOTAL_CAPACITY") { plan(form("g0111"), inputs("small-pool", disk = 5000)) }
        refused("inputs of a rehearsal in GitHub Actions") { NeutralInputs(given.root, mapOf("GITHUB_ACTIONS" to "true")) }
        refused("LUMEN_IMAGE_INPUTS names no inputs of a rehearsal. A real image is made from the checkout alone") { Files.delete(given.root.resolve(NeutralInputs.MARK)); ImageInputs.of(mapOf("LUMEN_IMAGE_INPUTS" to "${given.root}"), { registry }, { emptyMap() }) }
    }

    /** Which stocks Live may start is one question and what may be written for good another one. What its lists offer in the end is asked by `releaseOffersCheck`. */
    @Test fun liveStarts() {
        fun verdict(profile: Profile, stock: String, model: String = profile.id) = planner.policy.review(profile, model, stock)
        // A member has the image and the ways of its model, and a start and a verdict of its own.
        val open = registry.profiles.values.flatMap { profile -> profile.members.flatMap { model -> profile.versions.map { profile to ModelStock(model, it) } } }.filter { (_, pair) -> starts.open(pair) }
        check(open.isNotEmpty()) { "Live may start no stock at all" }
        for ((profile, pair) in open) {
            val ways = waysOf(planner, starts, profile, pair.stock)
            check(Way.LIVE in ways && (Way.OTA !in ways || verdict(profile, pair.stock, pair.model) == Verdict.LIVE)) { "$pair has the ways $ways" }
        }
        // DRY leaves the trial alone. Without a row no verdict opens anything, because an installation begins in a trial.
        val none = LiveStarts.parse(LiveStarts.HEAD, registry)
        for (profile in registry.profiles.values) for (stock in profile.versions) {
            val open = waysOf(planner, starts, profile, stock)
            check(verdict(profile, stock) != Verdict.DRY || (open - Way.LIVE).isEmpty()) { "${profile.id} $stock" }
            same(waysOf(planner, none, profile, stock), emptySet())
        }

        // G0147 was never started on a projector. Its image can be built, and one row with its source opens its beta for Live and for nothing else.
        val given = inputs("live-starts")
        fun table(vararg rows: String) = LiveStarts.parse((listOf(LiveStarts.HEAD) + rows).joinToString("\n"), registry)
        fun beta(by: LiveStarts, delivery: String = "as_allowed") = planImages(Rules(planner, emptyMap(), emptySet(), by), read(form("g0147", "beta", delivery)), given, run)
        val missing = "live-starts.tsv has no record that this stock was ever started on a projector, or that the owner accepts a beta without that"
        same(plan(form("g0147"), given).names(), setOf("g0147"))
        refused("g0147: only for Lumen Live, and $missing") { beta(none) }
        fun from(source: String) = table("g0147\tv3.2.1\t$source")
        val opened = from("catalog 1, 1.0.10-beta4")
        same(beta(opened).images.single().ways, setOf(Way.LIVE))
        // The source has two forms, and what each of them says is read. The rows of today are of these forms too, or the table would not be here.
        val pair = ModelStock("g0147", "v3.2.1")
        same(opened.source(pair), StartSource.Catalog(1, ReleaseVersion(1, 0, 10, Mark.BETA, 4)))
        same(from("catalog 1797691916, 1.1.0").source(pair), StartSource.Catalog(1797691916, ReleaseVersion(1, 1, 0, null, 0)))
        same(from("owner 29.02.2028, neutral note: a start").source(pair), StartSource.Owner(LocalDate.of(2028, 2, 29), "neutral note: a start"))
        same(beta(from("owner 16.12.2026, neutral note")).images.single().ways, setOf(Way.LIVE))
        // A word that only looks like one of them opens nothing, whatever stands behind it.
        val neither = "is neither \"catalog SERIAL, VERSION\" nor \"owner DD.MM.YYYY, WHERE IT IS WRITTEN\""
        for ((source, reason) in listOf("ownerless", "ownerless 16.12.2026, neutral note", "owner", "owner 16.12.2026", "owner 2026-12-16, neutral note", "owner 6.12.2026, neutral note", "neutral start",
            "catalog 1.0.10-beta4", "catalog, 1.0.10-beta4", "catalog 1797691916", "catalog 1797691916 1.0.10-beta4", "catalog 0, 1.0.10-beta4", "catalog of today, 1.0.10-beta4", "Catalog 1, 1.0.10-beta4").map { it to "\"$it\" $neither" } +
            listOf("owner 31.02.2026, neutral note" to "31.02.2026 is no day", "owner 29.02.2026, neutral note" to "29.02.2026 is no day", "owner 16.12.2026, -" to "does not say where it is written",
                "catalog 1797691916, newest" to "\"newest\" in the catalog is no version of a release", "catalog 1, 1.0.10-beta" to "is no version of a release")) {
            val error = runCatching { from(source) }.exceptionOrNull()
            check(error is IllegalArgumentException && error.message.orEmpty().run { startsWith("live-starts.tsv line 2: g0147 v3.2.1: ") && reason in this }) { "$source: expected \"$reason\", seen $error" }
        }
        refused("delivery ota is not open for this model, only live") { beta(opened, "ota") }
        refused("g0058: no way of delivery, and no way onto this projector is open, install_flow in its model.toml is none") { plan(form("g0058", "beta", "live"), given) }
        refused("g0063: no way of delivery, and $missing") { planImages(Rules(planner, emptyMap(), emptySet(), none), read(form("g0063", "beta")), given, run) }

        // A new model has no row yet, and hears the same.
        val tables = Files.readString(module.resolve("registry.toml"))
        val sister = "[model_g0104]\n" + tables.substringAfter("[model_g0104]\n").substringBefore("\n[").lines().filterNot { it.startsWith("candidates = ") }.joinToString("\n")
        val more = Planner.parse("$tables\n${sister.replace("g0104", "g9998")}\n",
            Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv")))
        val rules = Rules(more, emptyMap(), emptySet(), LiveStarts.load(module.resolve("registry.toml"), more.registry))
        refused("no way of delivery, and $missing") { planImages(rules, ImageForm.read(form("g9998", kind = "beta"), more.registry), given, run) }

        // A decision of the owner is above every row, and a row has its source.
        for ((row, reason) in listOf("g9999\tv1.3.38\tneutral" to "line 2: g9999 v1.3.38 is not declared", "h0063\t1.3.38\tneutral" to "is not declared", "g0092\tv1.6.52\tneutral" to "is not declared",
            "g0058\tv1.8.127\tneutral" to "no way onto this projector is open, install_flow in its model.toml is none",
            "g0147\tv3.2.1" to "3 cells are needed", "g0147\tv3.2.1\t" to "has no source", "g0147\tv3.2.1\t-" to "has no source", "g0147\tv3.2.1\tcatalog 1, 1.0.0\ng0147\tv3.2.1\tcatalog 2, 1.0.0" to "line 3: g0147 v3.2.1 is there twice")) {
            val error = runCatching { table(row) }.exceptionOrNull()
            check(error is IllegalArgumentException && error.message.orEmpty().run { startsWith("live-starts.tsv line ") && reason in this }) { "expected \"$reason\", seen $error" }
        }
    }

    @Test fun channels() {
        val beta = release("titan-1.0.10-beta25", "h0063")
        val stable = release("titan-1.0.10", "h0063")
        val word = form("h0063", "stable", version = "1.0.10")
        refused("no confirmed Stable policy") { plan(word, inputs("stable-closed", releases = listOf(beta))) }
        refused("no published beta that a Stable could follow") { plan(word, inputs("stable-first"), setOf("h0063")) }
        refused("no published beta that a Stable could follow") { plan(word, inputs("stable-withdrawn", releases = listOf(beta.replace("out", "gone"))), setOf("h0063")) }
        refused("no published beta that a Stable could follow") { plan(word, inputs("stable-other", releases = listOf(release("x50-1.0.10-beta4", "g0111"))), setOf("h0063")) }
        same(plan(word, inputs("stable-good", releases = listOf(beta)), setOf("h0063")).run { version to images.single().stable }, "1.0.10" to "yes")
        refused("Stable 1.0.10 is known") { plan(word, inputs("stable-again", releases = listOf(beta, stable)), setOf("h0063")) }
        refused("Stable 1.0.10 is known") { plan(word.replace("1.0.10", "1.0.9"), inputs("stable-older", releases = listOf(beta, stable)), setOf("h0063")) }
        // What is out closes the number. Another model has numbers of its own.
        val after = inputs("beta-after-stable", releases = listOf(beta, stable))
        refused("Stable 1.0.10 is known, and a beta after it needs a higher number. $RAISE 1.0.11") { plan(form("h0063", "beta"), after) }
        same(plan(form("h0062", "beta"), after).images.size, 1)
        same(plan(form("h0063", "beta", version = "1.0.11"), after).images.size, 1)

        // Every row counts or is refused. None is read and then passed over.
        fun list(name: String, vararg rows: String) = inputs("rows-$name", releases = rows.toList()).releases(registry)
        same(list("good", release("z9x-hb-1.0.9", "g0130"), release("z9x-hb-1.0.10-beta41", "g0130", "gone")), listOf(KnownRelease("z9x-hb-1.0.9", "g0130", "1.0.9", true), KnownRelease("z9x-hb-1.0.10-beta41", "g0130", "1.0.10-beta41", false)))
        refused("hb-1.0.8 is out for g0118, which registry.toml does not declare") { list("member", release("hb-1.0.8", "g0118")) }
        refused("hb-1.0.10-beta50 is out with a version that has no code") { list("version", release("hb-1.0.10-beta50", "g0130")) }
        refused("the list of the known releases has a version twice") { list("twice", release("hb-1.0.8", "g0130"), release("z9x-hb-1.0.8", "g0130")) }
        refused("the list of the known releases has a damaged row") { list("state", release("hb-1.0.8", "g0130", "perhaps")) }

        // Only the word of the owner opens the Stable.
        val list = place("admitted").resolve("stable-admitted.tsv")
        fun admitted(row: String) = admittedModels(Files.writeString(list, "model\tdecision\n$row"), registry)
        same(admitted("") to admitted("h0063\tadmitted\n"), emptySet<String>() to setOf("h0063"))
        for (word in listOf("refused", "not admitted, wait for the owner", "Admitted", "yes")) refused("another word than admitted for h0063") { admitted("h0063\t$word\n") }
        for (model in listOf("g9999", "g0118")) refused("stable-admitted.tsv has a model that is not declared") { admitted("$model\tadmitted\n") }
    }

    /** Betas are counted inside of one x.y.z, and a person raises it. Asked for each rule of the registry, with codes that are written out here. */
    @Test fun numbers() {
        val full = known(*(1..49).map { "x50-1.1.0-beta$it" }.toTypedArray(), model = "g0111")
        same(next("g0111", full.take(48)), "1.1.0-beta49")
        refused("1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1") { next("g0111", full) }
        refused("1.1.0-beta50 has no code") { next("g0111", full, "1.1.0") }
        for (made in listOf(null, "1.1.1-beta1")) same(next("g0111", full, "1.1.1", made), "1.1.1-beta1")
        // It can be raised before the last one too, and never by registry.toml alone.
        same(next("g0111", full.take(3), "1.2.0"), "1.2.0-beta1")
        refused("registry.toml allows 1.1.1-beta1 for g0111, and its next beta is 1.1.0-beta4. $RAISE 1.1.1") { next("g0111", full.take(3), made = "1.1.1-beta1") }
        refused("registry.toml allows 1.1.0-beta4 for g0111, and its next beta is 1.1.1-beta1") { next("g0111", full.take(3), "1.1.1", "1.1.0-beta4") }
        refused("registry.toml allows 1.1.0-beta3 for g0111, and its next beta is 1.1.0-beta4") { next("g0111", full.take(3), made = "1.1.0-beta3") }
        // The first release of a model takes the x.y.z that registry.toml allows. A neutral one has none.
        same(next("g0111", emptyList(), made = "1.1.0-beta1") to next("g0111", full, "2.0.0"), "1.1.0-beta1" to "2.0.0-beta1")
        same(next("g0111", emptyList()) to next("g0111", known("titan-1.0.10-beta5")), null to null) // the releases of another model say nothing
        refused("registry.toml allows 1.1.0-beta2 for g0111, and its next beta is 1.1.0-beta1") { next("g0111", emptyList(), made = "1.1.0-beta2") }

        // The newest is the one with the highest code: 1 after 49, in any order of the list. A withdrawn one keeps its number.
        val raised = full + known("x50-1.1.1-beta1", model = "g0111").map { it.copy(out = false) }
        for (out in listOf(raised, raised.reversed())) same(next("g0111", out), "1.1.1-beta2")
        refused("1.0.9-beta1 has the code 1000901, and 1010101 is known: an installed system would not see it. $RAISE 1.1.2") { next("g0111", raised, "1.0.9") }
        refused("1.0.100-beta1 is no version of a release. $RAISE 1.1.2") { next("g0111", raised, "1.0.100") }
        // A Stable closes its number for every beta.
        refused("1.1.0 has the code 1010099, and 1010101 is known: an installed system would not see it. $RAISE 1.1.2") { next("g0111", raised, "1.1.0", kind = Kind.STABLE) }
        same(next("g0111", raised, "1.1.1", kind = Kind.STABLE), "1.1.1")
        val closed = raised + known("x50-1.1.1", model = "g0111")
        refused("Stable 1.1.1 is known, and a beta after it needs a higher number. $RAISE 1.1.2") { next("g0111", closed) }
        refused("Stable 1.1.1 is known, and a beta after it needs a higher number. $RAISE 1.2.0") { next("g0111", closed, made = "1.2.0-beta1") }
        refused("Stable 1.1.1 is known, and a beta after it needs a higher number") { next("g0111", closed, "1.1.1") }
        refused("Stable 1.1.1 is known, a new one has to be newer") { next("g0111", closed, "1.1.1", kind = Kind.STABLE) }
        same(next("g0111", closed, "1.1.2"), "1.1.2-beta1")
        same(next("g0111", closed + known("x50-1.1.2-beta1", model = "g0111")), "1.1.2-beta2")

        // The Z9X, whose first releases had small codes. A number that went out with one of them is not made again.
        val early = known("z9x-1.0.10", "z9x-1.0.11-beta1", model = "g0082")
        same(next("g0082", early), "1.0.11-beta2")
        same(next("g0082", early + known("z9x-1.0.11-beta49", model = "g0082"), "1.0.12"), "1.0.12-beta1")
        refused("1.0.11-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.0.12") { next("g0082", early + known("z9x-1.0.11-beta49", model = "g0082")) }
        refused("g0082 had the code 10013 for 1.0.11-beta1, and an image that is made now has 1001101. $RAISE 1.0.12") { next("g0082", early.take(1), "1.0.11") }

        // On the Play 6 a beta has the code of its release, so nothing can follow it inside of its x.y.z, neither a beta nor the Stable.
        val play = known("play6-1.0.10-beta1", model = "g0058")
        refused("1.0.10-beta2 has the code 10010, and 10010 is known: an installed system would not see it. $RAISE 1.0.11") { next("g0058", play) }
        refused("1.0.10 has the code 10010, and 10010 is known: an installed system would not see it. $RAISE 1.0.11") { next("g0058", play, "1.0.10", kind = Kind.STABLE) }
        same(next("g0058", play, "1.0.11") to next("g0058", play, "1.0.11", kind = Kind.STABLE), "1.0.11-beta1" to "1.0.11")

        // What a trial tries: what registry.toml allows if that is not out yet, else the next beta, and behind a Stable or the 49th the first one of a higher number.
        fun tried(model: String, out: List<KnownRelease>, allowed: String? = null) = "${triedVersion(out, registry.profiles.getValue(model), allowed)}"
        same(tried("g0111", full.take(3)) to tried("g0111", full.take(3), "1.1.0-beta3"), "1.1.0-beta4" to "1.1.0-beta4")
        same(tried("g0111", full.take(3), "1.2.0-beta1") to tried("g0111", emptyList(), "1.0.10-beta1"), "1.2.0-beta1" to "1.0.10-beta1")
        same(tried("g0111", full) to tried("g0111", closed), "1.1.1-beta1" to "1.1.2-beta1")
        same(tried("g0082", known("z9x-1.0.10", model = "g0082")) to tried("g0058", play), "1.0.12-beta1" to "1.0.11-beta1")

        // Two models in one start: the one at its last beta is left out with its reason, the other one goes on. A raised number is for both.
        val (first, second) = "g0100" to "g0111"
        val given = inputs("numbers-two", mapOf(first to "arm64", second to "arm64"), listOf(release("x50max-1.0.10-beta3", "g0100"), release("x50-1.1.0-beta49", "g0111")))
        plan(form("family-x50-ultra", kind = "beta"), given).run {
            same(names(), setOf(first))
            same(left[second], "1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1")
        }
        same(plan(form("family-x50-ultra", kind = "beta", version = "1.1.1"), given).run { names() to version }, setOf(first, second) to "1.1.1")
        refused("$second: 1.1.0-beta50 has no code") { plan(form("g0111", "beta"), given) }
    }
}
