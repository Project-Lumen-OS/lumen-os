// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.lumen.ci.sourcesOf
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Decision
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.Mark
import org.lumen.imageplan.Planner
import org.lumen.imageplan.ReleaseVersion
import org.lumen.imageplan.Verdict
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.live.ClientView
import org.lumen.tracks.live.LiveStep
import org.lumen.tracks.otastable.*
import org.lumen.tracks.outcomes.Status
import org.lumen.tracks.pool.Demand
import org.lumen.tracks.pool.PoolPlanner
import org.lumen.tracks.pool.Reason
import org.lumen.tracks.pool.ModelStock as PoolPair
import org.lumen.tracks.readback.SignatureCheck
import org.lumen.tracks.releasepick.LiveStarts
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.releasepick.StartSource
import org.lumen.tracks.releasepick.codeOf
import org.lumen.tracks.releasepick.hasTrial

private lateinit var source: Path
private lateinit var work: Path
private lateinit var classpath: String
private lateinit var tasks: Set<String>
private val module get() = source.resolve("image-plan")
private val planner by lazy { Planner.load(module.resolve("registry.toml")) }
private val registry get() = planner.registry
/** The teaching tables. They have a model for each decision of the owner, also for one that no real model has today. */
private val teaching by lazy { Planner.unreviewed(module.resolve("src/test/fixtures/registry/registry.toml")) }
private val starts by lazy { LiveStarts.load(module.resolve("registry.toml"), registry) }
private val workflowText by lazy { Files.readString(source.resolve(JOBS)) }
private val releaseText by lazy { Files.readString(source.resolve(RELEASE)) }
private val stageText by lazy { Files.readString(source.resolve(STAGE)) }
private val formText by lazy { Files.readString(source.resolve(FORM)) }
private val images get() = Workflow(workflowText, Workflow.BOTH)
private const val REVISION = LocalRunner.REVISION
private val run = Run("9001", 1, 1, REVISION)
private val sha = { n: Int -> "%064x".format(n) }

private fun place(name: String): Path = Files.createDirectory(work.resolve(name))
private fun <T> same(seen: T, expected: T) = check(seen == expected) { "seen $seen, expected $expected" }
private fun refused(reason: String, block: () -> Any?) {
    val error = runCatching(block).exceptionOrNull()
    check(error is ImageRefused && reason in error.message.orEmpty()) { "expected \"$reason\", seen $error" }
}
private fun form(target: String, stock: String = "all", kind: String = "check", delivery: String = "as_allowed", version: String = "auto", models: String = "", repeat: String = "") =
    """{"target":"$target","models":"$models","stock":"$stock","kind":"$kind","delivery":"$delivery","version":"$version","revision":"main","repeat":"$repeat"}"""
private fun read(raw: String) = ImageForm.read(raw, registry)
/** The planner of a registry with [entries] as `candidates` of [model], and none of any other. The reviewed one has only what the owner allows. */
private fun allowing(model: String, vararg entries: String): Planner {
    val text = Files.readAllLines(module.resolve("registry.toml")).filterNot { it.startsWith("candidates = ") }
        .joinToString("\n") { if (it == "[model_$model]" && entries.isNotEmpty()) "$it\ncandidates = [${entries.joinToString { entry -> "'$entry'" }}]" else it }
    return Planner.parse(text, Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv"))).also { check(it.registry.profiles.getValue(model).candidates.size == entries.size) }
}
private fun inside(model: String, name: String?) = ImageVersion(registry.profiles.getValue(model), name)

/** Neutral inputs for every pair that is not held, so that only the rules decide. */
private val everything by lazy {
    registry.planned().associate { row ->
        row.key.name to if (row.profile.capabilities.abi.system == "arm64") "arm64" else if (row.profile.recipe in setOf("hb", "play6")) "arm32" else "g0155"
    }
}
private fun inputs(name: String, pairs: Map<String, String> = everything, releases: List<String> = emptyList(), disk: Long = 100_000) =
    NeutralInputs(LocalRunner.neutralInputs(place(name), pairs, releases, disk), emptyMap())
/** The checkout as the input of real images, on one neutral computer. [by] says which releases the registry allows, and [known] has the releases that went out. */
private fun checkout(by: Planner = planner, recipes: Map<String, Recipe> = recipesOf(module.resolve("layer")), known: List<String> = emptyList()): CheckoutInputs {
    val root = Files.createTempDirectory(work, "checkout-")
    return CheckoutInputs(checkoutEnv(root, known), by.registry, recipes)
}
private fun checkoutEnv(root: Path, known: List<String>): Map<String, String> {
    val pool = Files.createDirectories(root.resolve("pool"))
    Files.writeString(pool.resolve("r_1.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\nr_1\t${Instant.now().epochSecond}\t1\t16000\t100000\t100000\t-\n")
    val releases = root.resolve("releases.tsv")
    if (Files.notExists(releases)) Files.writeString(releases, (listOf("tag\tmodel\tstock\tkind\tversion\tcode\tstate") + known).joinToString("") { "$it\n" })
    return mapOf("LUMEN_IMAGE_POOL" to "$pool", "LUMEN_IMAGE_RELEASES" to "$releases")
}
private fun rules(admitted: Set<ModelStock> = emptySet()) = Rules(planner, emptyMap(), admitted, starts)
/** The stocks that the registry has for a model today. A case says what holds for the ones that it is about, and one more changes nothing. */
private fun stocks(model: String) = registry.profiles.getValue(model).versions
/** The same ones by their row in live-starts.tsv: with one, and without. */
private fun live(model: String) = stocks(model).partition { Way.LIVE in waysOf(planner, starts, registry.plan(model, it)) }
private fun release(tag: String, pair: String, kind: String, version: String, code: String = "-", state: String = "PUBLISHED") =
    listOf(tag, pair.substringBefore('-'), pair.substringAfter('-'), kind, version, code, state).joinToString("\t")
private fun plan(raw: String, given: NeutralInputs, admitted: Set<ModelStock> = emptySet()) = planImages(rules(admitted), read(raw), given, run)
private fun ImagePlan.names() = images.map { it.pair.name }.toSet()

private fun formIsOne() {
    val forms = ImageCaller.forms(source, registry)
    same(forms.keys, setOf("image.yml", "stage.yml"))
    val caller = ImageCaller(forms.getValue("image.yml"))
    caller.fits(images, JOBS)
    // Nobody has looked at a commit yet, so the form of a stage names none. A name that can be moved is refused.
    val stages = ImageCaller(forms.getValue("stage.yml")).also { it.fits(Workflow(stageText), STAGE) }
    val pinned = ImageCaller.forms(source, registry, REVISION).getValue("stage.yml")
    same(ImageCaller.pin(forms.getValue("stage.yml")) to ImageCaller.pin(pinned), null to REVISION)
    for (loose in listOf("main", "v1", REVISION.take(12))) refused("something else than $STAGE of one full commit") { ImageCaller(pinned.replace(REVISION, loose)).fits(Workflow(stageText), STAGE) }
    // The button of the public repository has the same fields and words, and its list is the one of the registry.
    check(ImageCaller.button(source, registry) == workflowText) { "the list of the models in image.yml is another one, write it with :image-plan:imageForms -PimageFormsWrite=true" }
    val button = images.fields
    same(button.keys.toList(), ImageForm.defaults.keys.toList())
    for (name in ImageForm.defaults.keys) same(button.getValue(name)["options"] to button.getValue(name)["default"], caller.fields.getValue(name)["options"] to caller.fields.getValue(name)["default"])
    val release = Workflow(releaseText, setOf("workflow_dispatch"))
    same(release.fields.getValue("from")["options"] to stages.fields.getValue("stage")["options"], Approval.STAGES to Approval.STAGES)
    // The fields and their words are those that the plan reads.
    same(caller.defaults, ImageForm.defaults)
    fun words(name: String) = caller.fields.getValue(name)["options"]
    same(words("target"), Choice.words(registry))
    same(words("kind"), listOf("check", "beta", "stable"))
    same(words("delivery"), ImageForm.ways.keys.toList())
    // Nobody starts an image by pressing the button alone, and nothing but a check is the default.
    refused("choose a model, a family, a brand or all") { read("""{"target":"choose"}""") }
    same(read("""{"models":"g0111"}"""), ImageForm(Choice.Model("g0111"), "all", Kind.CHECK, null, null)) // so a fork needs only some of the fields
    // From the public button to the private one: the same images, and nothing of a list that may be behind there.
    for (asked in listOf(form("g0111", "v1.3.38"), form("all"), form("choose", models = "g0111 g0063"), form("family-titan", kind = "beta", delivery = "live"))) {
        val handed = ImageForm.handOn(asked, REVISION)
        same(read(handed), read(asked))
        check("\"target\":\"choose\"" in handed && "\"revision\":\"$REVISION\"" in handed && '\n' !in handed) { handed } // the commit, not the word main
    }
    // Several of them at a time, each one built once.
    same(read(form("choose", models = "g0111, g0063 family-titan")).choice, Choice.Several(listOf(Choice.Model("g0111"), Choice.Model("g0063"), Choice.Family("titan"))))
    val several = read(form("choose", models = "h0063 family-titan")).declared(registry).map { it.key.name }
    same(several to several.distinct().size, read(form("family-titan")).declared(registry).map { it.key.name } to several.size)

    fun fits(old: String, new: String) = check(old in formText).let { ImageCaller(formText.replace(old, new)).fits(images, JOBS) }
    refused("the form has to give form runner") { fits("      runner: lumen-infra\n", "") }
    refused("two are the same") { fits("common_runner: lumen-infra-common", "common_runner: lumen-infra") }
    refused("not one plain word") { fits("runner: lumen-infra", "runner: ubuntu-26.04") }
    refused("something else than to call the workflow") { fits("    with:\n", "    secrets: inherit\n    with:\n") }
    refused("the triggers have to be workflow_dispatch") { fits("  workflow_dispatch:\n", "  push:\n    branches: [main]\n  workflow_dispatch:\n") }
    refused("calls something else than $JOBS of main") { fits("image.yml@main", "image.yml@other") }
    refused("asks for more than it needs") { fits("  contents: read\n", "  contents: write\n") }
}

private fun formRefuses() {
    val good = form("g0111", "v1.3.38")
    val wrong = listOf(
        form("g9999") to "unknown model or family", form("") to "choose a model", form("choose", models = " , ") to "choose a model", form("G0111") to "unknown model or family", form("family-rs99") to "unknown model or family",
        form("family-rs20,family-rs30") to "belong into the field models", form("family-rs20 family-rs30") to "belong into the field models", form("choose", models = "g0111;g0100") to "belong into the field models",
        form("g0111", models = "g0100") to "both filled in", form("choose", models = "g0111 g0111") to "names something twice", form("choose", models = "g0111 g0092") to "g0092 is excluded",
        good.replace("{", "{\"where\":\"github\",") to "other fields", good.replace("{", "{\"where\":\"lumen\",") to "other fields",
        form("g0111", repeat = "77") to "repeat takes its images from the earlier run", form("choose", repeat = "last") to "repeat is the number", form("choose", repeat = "77") to "nobody gave the plan",
        good.replace("\"main\"", "\"--upload-pack=x\"") to "revision is main, a tag or a commit", good.replace("\"main\"", "\"a..b\"") to "revision is main, a tag or a commit",
        form("g0092") to "g0092 is excluded", form("g0118") to "g0118 runs the image of g0130, choose g0130", form("g0148") to "choose g0130",
        form("g0111", kind = "live") to "Lumen Live is a way to deliver", form("g0111", kind = "test") to "kind is check, beta or stable", form("g0111", kind = "Beta") to "kind is check",
        form("g0111", delivery = "live") to "a check build is not delivered", form("g0111", kind = "beta", delivery = "usb") to "delivery is as_allowed, computer, live, ota",
        form("g0111", kind = "stable") to "a stable needs its version", form("g0111", kind = "stable", version = "1.0") to "version is auto or three numbers",
        form("g0111", kind = "beta", version = "1.1.1-beta1") to "version is auto or three numbers", form("g0111", version = "1.0.10") to "only a stable takes a version",
        good.replace("{", "{\"kind\":\"beta\",") to "each field once", good.replace("{", "{\"k\\u0069nd\":\"beta\",") to "each field once", good.replace("{", "{\"publish\":\"yes\",") to "other fields",
        good.replace("\"check\"", "true") to "kind is not a text", good + "x" to "not one flat object", "" to "empty or too long", "{}" to "choose a model")
    for ((raw, reason) in wrong) refused(reason) { read(raw) }
    for ((target, stock, reason) in listOf(Triple("g0111", "v9.9.9", "declared are ${stocks("g0111").joinToString(" ")}"), Triple("g0111", "1.3.38", "not declared for g0111"),
        Triple("kd11cn", "v1.1.52", "declared are ${stocks("kd11cn").joinToString(" ")}"), Triple("family-rs20", "v1.6.52", "not for g0070 g0086"), Triple("all", "v1.3.38", "choose one model, or stock all")))
        refused(reason) { read(form(target, stock)).declared(registry) }
    same(read(form("family-titan", "v1.3.38")).declared(registry).map { it.key.name }, listOf("h0061-v1.3.38", "h0062-v1.3.38", "h0063-v1.3.38"))
    // Nothing of what was typed comes back in a refusal.
    check(wrong.none { (raw, _) -> "9999" in runCatching { read(raw) }.exceptionOrNull()?.message.orEmpty() })
}

private fun answers() {
    val given = inputs("answers")
    val all = plan(form("all"), given)
    val held = registry.matrix().filter { it.boundary == Boundary.HOLD }.associate { it.key.name to "on hold" }
    same(all.images.size to all.left.mapKeys { it.key.name }, registry.planned().size to held)
    check("g0153-v6.9.26" in held)
    fun row(pair: String) = all.images.single { it.pair.name == pair }
    // Buildable is not publishable. A check says both and publishes nothing.
    same(row("g0058-v1.7.116").beta, "no: outside of the betas")
    same(row("kd11cn-1.1.52.6").run { beta to stable.startsWith("no: ") }, "yes" to true)
    same(row("g0111-v1.3.38").run { beta to stable }, "yes" to "no: no confirmed Stable policy, no published beta of this pair that a Stable could follow")
    check(all.images.all { it.ways.isEmpty() && it.stable.startsWith("no: ") })
    // A beta of all is every pair but those outside of the betas, those that are never published and those without a way of delivery.
    val betas = registry.planned().filter { it.profile.decision != Decision.OUTSIDE_WAVE && it.profile.decision != Decision.NEVER_PUBLISHED && waysOf(planner, starts, it).isNotEmpty() }
    same(plan(form("all", kind = "beta"), given).names(), betas.map { it.key.name }.toSet())

    fun ways(pair: String) = registry.matrix().single { it.key.name == pair }.let { waysOf(planner, starts, it) }
    same(ways("g0111-v1.3.38"), setOf(Way.INSTALL, Way.OTA, Way.LIVE))
    same(ways("g0111-v1.2.64"), setOf(Way.LIVE)) // DRY: a trial, and nothing for good
    for (model in listOf("g0104", "g0109", "g0110")) same(ways("$model-v1.3.1"), setOf(Way.LIVE))
    for (pair in listOf("g0171-v1.2.11", "g0171-v1.1.78", "g0171-v1.1.66", "kd11cn-1.1.52.6")) same(ways(pair), setOf(Way.LIVE))
    same(ways("g0058-v1.8.127"), setOf(Way.INSTALL, Way.OTA)) // one slot: no trial, and a computer installs it
    same(ways("g0153-v6.9.26"), emptySet())

    for (kind in listOf("check", "beta")) refused("g0153-v6.9.26: on hold") { plan(form("g0153", kind = kind), given) }
    // A brand with nobody left is refused with the reason. As soon as one of its models is open, the others are left out with theirs.
    for ((brand, kind, pair, reason) in listOf(listOf("dangbei", "check", "g0153-v6.9.26", "on hold"))) {
        val open = all.images.any { registry.profiles.getValue(it.pair.model).hardware.brand == brand && (kind == "check" || it.beta == "yes") }
        if (!open) refused("$pair: $reason") { plan(form("brand-$brand", kind = kind), given) }
        else check(plan(form("brand-$brand", kind = kind), given).left.any { (left, why) -> left.name == pair && reason in why }) { "$pair is not left out" }
    }
    closedModels()
    same(plan(form("brand-jmgo", kind = "beta"), given).images.map { it.pair.name to it.ways }, live("kd11cn").first.map { "kd11cn-$it" to setOf(Way.LIVE) })
    refused("delivery ota is not open for this pair, only live") { plan(form("kd11cn", kind = "beta", delivery = "ota"), given) }
    refused("g0058-v1.7.116: outside of the betas") { plan(form("g0058", kind = "beta"), given) }
    refused("delivery ota is not open for this pair, only live") { plan(form("g0171", "v1.2.11", "beta", "ota"), given) }
    refused("delivery ota is not open for this pair, only live") { plan(form("g0104", "v1.3.1", "beta", "ota"), given) }
    live("g0171").let { (open, shut) -> same(plan(form("g0171", kind = "beta"), given).run { names() to left.keys.map { it.stock } }, open.map { "g0171-$it" }.toSet() to shut) }
    live("g0082").let { (open, shut) ->
        check(open.containsAll(listOf("v6.15.58", "v6.15.62", "v6.15.19")))
        same(plan(form("g0082", kind = "beta", delivery = "live"), given).run { images.map { it.pair.stock } to left.keys.map { it.stock } }, open to shut)
        same(plan(form("g0082", kind = "beta", delivery = "ota"), given).left.mapKeys { it.key.stock }, mapOf("v6.15.19" to "delivery ota is not open for this pair, only live"))
    }
    same(plan(form("g0171", "v1.2.11", "beta"), given).images.single().ways, setOf(Way.LIVE))
    same(plan(form("g0111", "v1.3.38", "beta", "live"), given).images.single().ways, setOf(Way.LIVE))
    refused("no confirmed Stable policy") { plan(form("all", kind = "stable", version = "1.0.10"), given) }

    // Real images are made from the checkout. A model needs its recipe there, and a rehearsal its neutral files.
    val recipes = mapOf("g0111" to Recipe("arm64"), "g0100" to Recipe("g0155"))
    fun real(raw: String, by: Planner = allowing("g0111"), known: Map<String, Recipe> = recipes, admitted: Set<ModelStock> = emptySet()) =
        planImages(Rules(by, known, admitted, starts), read(raw), checkout(by, known), run)
    same(real(form("g0111", "v1.3.38")).images.single().run { listOf(pair.name, base, made["base"], made["version"]) }, listOf("g0111-v1.3.38", "arm64", LATER, LOCAL))
    refused("g0082-v6.15.58: no recipe of its system layer in the sources") { real(form("g0082", "v6.15.58")) }
    same(real(form("all")).run { images.map { it.pair.model }.toSet() to (images.size + left.size) }, recipes.keys to registry.matrix().size)
    refused("g0100-v1.3.38: no inputs of this pair here") { planImages(Rules(planner, recipes, emptySet(), starts), read(form("g0100", "v1.3.38")), inputs("answers-one", mapOf("g0111-v1.3.38" to "arm64")), run) }
    // Every pair that can be built has its place in the tables of today.
    same(real(form("all"), planner, recipesOf(module.resolve("layer"))).images.size, registry.planned().size)
    // A checking build is always 0.0.0. A release has the version that registry.toml allows for this stock, and nothing else can give it one.
    val admitted = setOf(ModelStock("g0111", "v1.3.38"))
    fun says(kind: String, vararg entries: String, number: String = "auto") = real(form("g0111", "v1.3.38", kind, version = number), allowing("g0111", *entries), admitted = admitted)
    same(says("check", "v1.3.38 1.0.10-beta4 neutral").images.single().made["version"], LOCAL)
    for (entries in listOf(emptyArray(), arrayOf("v1.2.64 1.0.10-beta4 neutral"))) refused("registry.toml gives its image the version 0.0.0, not a beta") { says("beta", *entries) }
    same(says("beta", "v1.3.38 1.0.10-beta4 neutral").images.single().run { made["version"] to beta }, "1.0.10-beta4" to "yes")
    for (version in listOf("1.0.10", "1.0.10-rc1")) refused("registry.toml gives its image the version $version, not a beta") { says("beta", "v1.3.38 $version neutral") }
    refused("registry.toml gives its image the version 1.0.9, not 1.0.10") { says("stable", "v1.3.38 1.0.9 neutral", number = "1.0.10") }
    check("g0111-v1.3.38 has the version 1.0.10-beta4 inside, as a candidate" in report(says("beta", "v1.3.38 1.0.10-beta4 neutral"), null) && "as a candidate" !in report(says("check"), null) && "local and unsigned" in report(says("check"), null))
    val real2 = recipesOf(module.resolve("layer"))
    check(real2["g0111"]?.run { base == "arm64" && uuid == null } == true && real2["g0058"]?.uuid != null && registry.profiles.keys.containsAll(real2.keys)) { "recipes of models that are not declared: ${real2.keys}" }
    val models = place("models").resolve("models.tsv")
    fun tables(vararg rows: String) = recipesOf(Files.writeString(models, (listOf("layer-models\t2", "model\tkey\tvalue") + rows).joinToString("\n")).parent)
    same(tables("g0082\trecipe\tz9x", "g0082\tbase\tarm64", "g0082\tflag\tota", "g0100\tlike\tg0082", "g0100\tbase\tarm32"), mapOf("g0082" to Recipe("arm64"), "g0100" to Recipe("arm32")))
    same(tables("g0082\trecipe\tz9x", "g0082\tbase\tarm64", "g0082\tuuid\tneutral:{v}", "g0100\tlike\tg0082", "g0100\tuuid\t${"0".repeat(8)}-0000-0000-0000-000000000001").map { it.value.uuid }, listOf(null, "00000000-0000-0000-0000-000000000001"))
    refused("no recipe or no base of g0082") { tables("g0082\trecipe\tz9x") }
    refused("from a model that is not there") { tables("g0100\tlike\tg0082") }
    refused("another format than 2") { recipesOf(Files.writeString(models, "layer-models\t3\n").parent) }
    refused("no runner of the pool can hold g0111-v1.3.38: EXCEEDS_TOTAL_CAPACITY") { plan(form("g0111", "v1.3.38"), inputs("small-pool", disk = 5000)) }
    refused("inputs of a rehearsal in GitHub Actions") { NeutralInputs(given.root, mapOf("GITHUB_ACTIONS" to "true")) }
    refused("LUMEN_IMAGE_INPUTS names no inputs of a rehearsal. A real image is made from the checkout alone") { Files.delete(given.root.resolve(NeutralInputs.MARK)); ImageInputs.of(mapOf("LUMEN_IMAGE_INPUTS" to "${given.root}"), { registry }, { emptyMap() }) }
}

/** A model on hold and one that is never published, on the teaching tables: the first has no image at all, and the image of the second goes nowhere. */
private fun closedModels() {
    val rows = teaching.registry.planned().associate { it.key.name to "arm64" }
    val given = inputs("answers-closed", rows)
    val none = LiveStarts.parse(LiveStarts.HEAD, teaching.registry)
    fun ask(raw: String, admitted: Set<ModelStock> = emptySet()) = planImages(Rules(teaching, emptyMap(), admitted, none), ImageForm.read(raw, teaching.registry), given, run)
    val own = ModelStock("other000", "1.0.0.1")
    same(ask(form(own.model)).images.single().run { listOf(beta, stable) }.all { it.startsWith("no: never published") }, true)
    refused("${own.name}: never published") { ask(form(own.model, kind = "beta")) }
    refused("${own.name}: never published") { ask(form(own.model, kind = "stable", version = "1.0.10"), setOf(own)) }
    for (kind in listOf("check", "beta")) refused("held000-v1.0.1: on hold") { ask(form("held000", kind = kind)) }
    // The two are the whole brand. What can be built of it is built, and the other one is left out with its reason.
    same(ask(form("brand-other")).run { names() to left.mapKeys { it.key.name } }, setOf(own.name) to mapOf("held000-v1.0.1" to "on hold"))
    for ((row, reason) in listOf("held000\tv1.0.1\tneutral" to "the model is on hold", "${own.model}\t${own.stock}\tneutral" to "the model is never published")) {
        val error = runCatching { LiveStarts.parse("${LiveStarts.HEAD}\n$row", teaching.registry) }.exceptionOrNull()
        check(error is IllegalArgumentException && error.message.orEmpty().run { startsWith("live-starts.tsv line 2: ") && reason in this }) { "expected \"$reason\", seen $error" }
    }
}

/**
 * Which stocks Live may start is one question and what may be written for good another one. The list is a copy of what the signed catalog, serial
 * 1797691916, offers for every pair: a trial or an installation by a computer, and whether the trial may install it for good.
 */
private fun liveStarts() {
    fun verdict(row: Declaration, model: String = row.profile.id) = planner.policy.review(row.profile, model, row.stock).verdict
    val published = listed(module.resolve("ci/live-published.tsv"), "model", "stock", "way", "install")
    same(published.groupingBy { it.getValue("way") }.eachCount(), mapOf("computer" to 2, "trial" to 62))
    for (offer in published) {
        // A member has the image and the ways of its model, and a start and a verdict of its own.
        val pair = ModelStock(offer.getValue("model"), offer.getValue("stock"))
        val row = registry.plan(registry.profiles.values.single { pair.model in it.members }.id, pair.stock)
        val ways = waysOf(planner, starts, row)
        val trial = offer.getValue("way") == "trial"
        check(starts.open(pair) == trial && (Way.LIVE in ways) == trial) { "${pair.name} has the ways $ways" }
        check(if (trial) Way.INSTALL !in ways || verdict(row, pair.model) == Verdict.LIVE else Way.INSTALL in ways) { "${pair.name} has the ways $ways" }
        check(offer.getValue("install") == "no" || Way.INSTALL in ways) { "${pair.name} has the ways $ways" }
    }
    // DRY leaves the trial alone. Without a row no verdict opens anything, because an installation begins in a trial. Only a computer goes on.
    val none = LiveStarts.parse(LiveStarts.HEAD, registry)
    for (row in registry.matrix()) {
        val open = waysOf(planner, starts, row)
        check(verdict(row) != Verdict.DRY || (open - Way.LIVE).isEmpty()) { row.key.name }
        same(waysOf(planner, none, row), if (row.profile.hasTrial) emptySet() else open)
    }

    // G0147 was never started on a projector. Its image can be built, and one row with its source opens its beta for Live and for nothing else.
    val given = inputs("live-starts")
    fun table(vararg rows: String) = LiveStarts.parse((listOf(LiveStarts.HEAD) + rows).joinToString("\n"), registry)
    fun beta(by: LiveStarts, delivery: String = "as_allowed") = planImages(Rules(planner, emptyMap(), emptySet(), by), read(form("g0147", "v3.2.1", "beta", delivery)), given, run)
    val missing = "live-starts.tsv has no record that this stock was ever started on a projector, or that the owner accepts a beta without that"
    same(plan(form("g0147", "v3.2.1"), given).names(), setOf("g0147-v3.2.1"))
    refused("g0147-v3.2.1: only for Lumen Live, and $missing") { beta(none) }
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
    refused("delivery ota is not open for this pair, only live") { beta(opened, "ota") }
    refused("delivery live is not open for this pair, only install ota, and a projector with a single slot has no Lumen Live") { plan(form("g0058", "v1.8.127", "beta", "live"), given) }
    refused("g0063-v1.6.52: no way of delivery, and $missing") { planImages(Rules(planner, emptyMap(), emptySet(), none), read(form("g0063", "v1.6.52", "beta")), given, run) }

    // A new model has no row yet, and hears the same.
    val more = Planner.parse(Files.readString(module.resolve("registry.toml")) + "\n[model_g9998]\nparent = 'layer_mira'\nbrand = 'xgimi'\nmembers = 'g9998'\nrecipe = 'rs30'\nrevision = 'refused'\nbeta = 'REVIEW_ONLY'\n",
        Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv")))
    val rules = Rules(more, emptyMap(), emptySet(), LiveStarts.load(module.resolve("registry.toml"), more.registry))
    refused("no way of delivery, and $missing") { planImages(rules, ImageForm.read(form("g9998", kind = "beta"), more.registry), given, run) }

    // A decision of the owner is above every row, and a row has its source.
    for ((row, reason) in listOf("g9999\tv1.3.38\tneutral" to "line 2: g9999 v1.3.38 is not declared", "h0063\t1.3.38\tneutral" to "is not declared", "g0092\tv1.6.52\tneutral" to "is not declared",
        "g0153\tv6.9.26\tneutral" to "the model is on hold", "g0058\tv1.8.127\tneutral" to "a projector with a single slot has no Lumen Live",
        "g0147\tv3.2.1" to "3 cells are needed", "g0147\tv3.2.1\t" to "has no source", "g0147\tv3.2.1\t-" to "has no source", "g0147\tv3.2.1\tcatalog 1, 1.0.0\ng0147\tv3.2.1\tcatalog 2, 1.0.0" to "line 3: g0147 v3.2.1 is there twice")) {
        val error = runCatching { table(row) }.exceptionOrNull()
        check(error is IllegalArgumentException && error.message.orEmpty().run { startsWith("live-starts.tsv line ") && reason in this }) { "expected \"$reason\", seen $error" }
    }
}

private fun channels() {
    val pair = ModelStock("h0063", "v1.3.38")
    val beta = release("h0063-beta25", pair.name, "beta", "25", "125")
    val stable = release("h0063-1.0.10", pair.name, "stable", "1.0.10", "126")
    val word = form("h0063", "v1.3.38", "stable", version = "1.0.10")
    refused("no confirmed Stable policy") { plan(word, inputs("stable-closed", releases = listOf(beta))) }
    refused("no published beta of this pair") { plan(word, inputs("stable-first"), setOf(pair)) }
    refused("no published beta of this pair") { plan(word, inputs("stable-draft", releases = listOf(beta.replace("PUBLISHED", "DRAFT"))), setOf(pair)) }
    same(plan(word, inputs("stable-good", releases = listOf(beta)), setOf(pair)).run { version to images.single().stable }, "1.0.10" to "yes")
    refused("Stable 1.0.10 is known") { plan(word, inputs("stable-again", releases = listOf(beta, stable)), setOf(pair)) }
    refused("Stable 1.0.10 is known") { plan(word.replace("1.0.10", "1.0.9"), inputs("stable-older", releases = listOf(beta, stable)), setOf(pair)) }
    val after = inputs("beta-after-stable", releases = listOf(beta, stable))
    refused("Stable 1.0.10 of this pair is published, a beta after it would take its place") { plan(form("h0063", "v1.3.38", "beta"), after) }
    same(plan(form("h0063", "v1.3.44", "beta"), after).images.size, 1) // another stock has its own line
    refused("releases.tsv has a damaged row") { plan(form("h0063", "v1.3.38", "beta"), inputs("bad-releases", releases = listOf(beta.replace("\t25\t", "\t025\t")))) }

    // The code of a release is above every known one, so an installed beta sees the Stable, with its beta channel on or off.
    val known = inputs("codes", releases = listOf(beta, release("h0063-beta26", pair.name, "beta", "26", "127"), release("h0063-beta27", pair.name, "beta", "27", "140", "REVOKED"))).releases(registry)
    val next = nextNumbers(known, "h0063", Kind.STABLE, StableVersion.parse("1.0.10"))
    same(next, NextNumbers("1.0.10", 141))
    same(nextNumbers(known, "h0063", Kind.BETA, null), NextNumbers("28", 141)) // the number of the withdrawn one stays taken
    refused("no recorded code of h0063-beta25") { nextNumbers(known.map { it.copy(code = null) }.take(1), "h0063", Kind.BETA, null) }
    fun coverage(code: Int): CoverageVerdict {
        val builds = known.map { PublicBuild(it.tag, ReleaseKind.BETA, BuildCode.Recorded(it.code!!, it.tag), InstalledClient.FIXED_CONTRACT) }
        fun manifest(channel: String, own: Int) = ChannelRead("r", "r", ChannelState.Published(Manifest(channel, own, SignatureCheck.VERIFIED, listOf(OtaPackage.Full(pair, true, known.map { it.code!! }.toSet())))))
        return assessCoverage(registry, pair, LineHistory(pair, Origin.SYNTHETIC, true, builds, emptySet()),
            ReleaseIndex(pair, Origin.SYNTHETIC, "r", "r", known.map { IndexedRelease(it.tag, ReleaseKind.BETA, it.code!!) }), Feed(Origin.SYNTHETIC, manifest("stable", code), manifest("beta", 127)))
    }
    same(coverage(next.code), CoverageVerdict.RulesHoldOnTestData(141, known.map { it.tag }.toSet()))
    check(coverage(126) is CoverageVerdict.Refused && coverage(127) is CoverageVerdict.Refused && coverage(130) is CoverageVerdict.Refused)

    // Every row counts for the numbers or is refused. None is read and then passed over.
    fun next(name: String, vararg rows: String) = nextNumbers(inputs("rows-$name", releases = rows.toList()).releases(registry), "g0130", Kind.BETA, null)
    fun hb(owner: String, code: String = "10020", state: String = "PUBLISHED", tag: String = "hb-1.0.8") = release(tag, owner, "stable", "1.0.8", code, state)
    same(next("own", hb("g0130-v6.16.24")), NextNumbers("1", 10021))
    refused("releases.tsv names g0118 for hb-1.0.8, which runs the image of g0130: write g0130") { next("member", hb("g0118-v6.16.24")) }
    refused("a pair for hb-1.0.8 that is not declared") { next("model", hb("g9999-v6.16.24")) }
    refused("a pair for hb-1.0.8 that is not declared") { next("stock", hb("g0130-v9.9.9")) }
    refused("two different releases hb-1.0.8") { next("two-codes", hb("g0130-v6.16.24"), hb("g0130-v6.17.12", "10019")) }
    refused("releases.tsv has a damaged row") { next("tag", hb("g0130-v6.16.24", tag = "hb 1.0.8")) }
    for (state in listOf("PUBLISHED", "REVOKED", "HOLD")) {
        refused("no recorded code of hb-1.0.8") { next("no-code-$state", hb("g0130-v6.16.24", "-", state)) }
        // The form says it before anything is built, and only for this model.
        val given = inputs("no-code-plan-$state", releases = listOf(hb("g0130-v6.16.24", "-", state)))
        refused("g0130-v6.17.12: no recorded code of hb-1.0.8") { plan(form("g0130", "v6.17.12", "beta"), given) }
        same(plan(form("g0111", "v1.3.38", "beta"), given).images.size to plan(form("g0130", "v6.17.12"), given).images.size, 1 to 1)
    }
    same(next("draft", hb("g0130-v6.16.24", "-", "DRAFT")), NextNumbers("1", 1)) // nobody ever had it

    // The codes that the images of the old recipes have. Only the model is named here, its rule is a fact of the registry.
    fun releaseCode(model: String, name: String) = inside(model, name).code
    for ((name, code) in mapOf("1.0.10" to 1001099, "1.0.10-beta1" to 1001001, "1.0.10-beta49" to 1001049, "1.0.10-rc1" to 1001051, "1.0.10-rc48" to 1001098, "2.13.4" to 2130499)) same(releaseCode("g0111", name), code)
    for ((name, code) in mapOf("1.0.11-beta2" to 1001102, "1.0.11" to 1001199)) same(releaseCode("g0082", name), code)
    same(listOf("1.0.10-beta5", "1.0.10").map { releaseCode("g0058", it) }, listOf(10010, 10010))
    refused("a beta goes to 49") { releaseCode("g0111", "1.0.10-beta50") }
    for (name in listOf("0.0.0-test", "1.0", "1.0.10-beta0", "beta4")) refused("$name is no version of a release") { releaseCode("g0111", name) }
    // The image has its code inside. A release with another one, or below a known one, does not begin.
    val out = listOf(KnownRelease("x50-beta3", ModelStock("g0111", "v1.3.38"), Kind.BETA, "3", 1001003, PublicationState.PUBLISHED))
    fun inside(kind: Kind, name: String, more: List<KnownRelease> = emptyList()) = nextNumbers(out + more, "g0111", kind, StableVersion.parse(name), inside("g0111", name))
    same(inside(Kind.BETA, "1.0.10-beta4") to inside(Kind.STABLE, "1.0.10"), NextNumbers("1.0.10-beta4", 1001004) to NextNumbers("1.0.10", 1001099))
    refused("registry.toml allows 1.0.10-beta3 for g0111, and its next beta has the number 4") { inside(Kind.BETA, "1.0.10-beta3") }
    refused("a version of g0058 for a release of g0111") { nextNumbers(out, "g0111", Kind.BETA, null, inside("g0058", "1.0.10-beta4")) }
    refused("1.0.9 has the code 1000999, and 1001003 is known: an installed system would not see it") { inside(Kind.STABLE, "1.0.9") }

    // Only the word of the owner opens the Stable.
    val list = place("admitted").resolve("stable-admitted.tsv")
    fun admitted(row: String) = admittedPairs(Files.writeString(list, "model\tstock\tdecision\n$row"), registry)
    same(admitted("") to admitted("h0063\tv1.3.38\tadmitted\n"), emptySet<ModelStock>() to setOf(pair))
    for (word in listOf("refused", "not admitted, wait for the owner", "Admitted", "yes")) refused("another word than admitted for h0063-v1.3.38") { admitted("h0063\tv1.3.38\t$word\n") }
    for (row in listOf("g9999\tv1.3.38", "h0063\tv9.9.9", "g0118\tv6.16.24")) refused("stable-admitted.tsv has a pair that is not declared") { admitted("$row\tadmitted\n") }
}

private val LIVE = setOf(Way.OTA, Way.LIVE)

/** A release of the first stock of [model] as a list has it now: the full name, and the code that it went out with. */
private fun known(model: String, name: String, code: Int = checkNotNull(registry.profiles.getValue(model).codeOf(name)), state: PublicationState = PublicationState.PUBLISHED) =
    KnownRelease("$model-$name", ModelStock(model, stocks(model).first()), if ("-beta" in name) Kind.BETA else Kind.STABLE, name, code, state)
/** What [model] gets next. [version] is the one of the form, [made] the version that the image has inside, null for a neutral one. */
private fun next(model: String, out: List<KnownRelease>, version: String? = null, made: String? = null, kind: Kind = Kind.BETA) =
    nextNumbers(out, model, kind, version?.let { StableVersion.parse(it) }, inside(model, made))
private const val RAISE = "Name a higher number in the field version of the form, such as"

/** Betas are counted inside of one x.y.z, and a person raises it. Asked for each rule of the registry, with codes that are written out here. */
private fun numbers() {
    val full = (1..49).map { known("g0111", "1.1.0-beta$it") }
    same(next("g0111", full.take(48)), NextNumbers("1.1.0-beta49", 1010049))
    refused("1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1") { next("g0111", full) }
    refused("1.1.0-beta50 has no code") { next("g0111", full, "1.1.0") }
    for (made in listOf(null, "1.1.1-beta1")) same(next("g0111", full, "1.1.1", made), NextNumbers("1.1.1-beta1", 1010101))
    // It can be raised before the last one too, and never by registry.toml alone.
    same(next("g0111", full.take(3), "1.2.0"), NextNumbers("1.2.0-beta1", 1020001))
    refused("registry.toml allows 1.1.1-beta1 for g0111, and its next beta has the number 4: 1.1.0-beta4. $RAISE 1.1.1") { next("g0111", full.take(3), made = "1.1.1-beta1") }
    refused("registry.toml allows 1.1.0-beta4 for g0111, and its next beta has the number 1: 1.1.1-beta1") { next("g0111", full.take(3), "1.1.1", "1.1.0-beta4") }
    // The first release of a model takes the x.y.z that registry.toml allows.
    same(next("g0111", emptyList(), made = "1.1.0-beta1"), NextNumbers("1.1.0-beta1", 1010001))
    refused("registry.toml allows 1.1.0-beta2 for g0111, and its next beta has the number 1: 1.1.0-beta1") { next("g0111", emptyList(), made = "1.1.0-beta2") }

    // The newest is the one with the highest code: 1 after 49, in any order of the list. A withdrawn one keeps its number.
    val raised = full + known("g0111", "1.1.1-beta1", state = PublicationState.REVOKED)
    for (out in listOf(raised, raised.reversed())) same(next("g0111", out), NextNumbers("1.1.1-beta2", 1010102))
    refused("1.0.9-beta1 has the code 1000901, and 1010101 is known: an installed system would not see it. $RAISE 1.1.2") { next("g0111", raised, "1.0.9") }
    refused("1.0.100-beta1 is no version of a release. $RAISE 1.1.2") { next("g0111", raised, "1.0.100") }
    // The Stable after raised betas is the one of the raised number. It closes that number for every beta.
    refused("1.1.0 has the code 1010099, and 1010101 is known: an installed system would not see it. $RAISE 1.1.2") { next("g0111", raised, "1.1.0", kind = Kind.STABLE) }
    same(next("g0111", raised, "1.1.1", kind = Kind.STABLE), NextNumbers("1.1.1", 1010199))
    val closed = raised + known("g0111", "1.1.1")
    refused("Stable 1.1.1 is known, and a beta after it needs a higher number. $RAISE 1.1.2") { next("g0111", closed) }
    refused("Stable 1.1.1 is known, and a beta after it needs a higher number. $RAISE 1.2.0") { next("g0111", closed, made = "1.2.0-beta1") }
    refused("1.1.1-beta2 has the code 1010102, and 1010199 is known") { next("g0111", closed, "1.1.1") }
    same(next("g0111", closed, "1.1.2"), NextNumbers("1.1.2-beta1", 1010201))
    same(next("g0111", closed + known("g0111", "1.1.2-beta1")), NextNumbers("1.1.2-beta2", 1010202))

    // The Z9X, whose first releases had small codes. A number that went out with one of them is not made again.
    val early = listOf(known("g0082", "1.0.10"), known("g0082", "1.0.11-beta1"))
    same(early.map { it.code }, listOf(10012, 10013))
    same(next("g0082", early), NextNumbers("1.0.11-beta2", 1001102))
    refused("1.0.11-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.0.12") { next("g0082", early + known("g0082", "1.0.11-beta49")) }
    same(next("g0082", early + known("g0082", "1.0.11-beta49"), "1.0.12"), NextNumbers("1.0.12-beta1", 1001201))
    refused("g0082 had the code 10013 for 1.0.11-beta1, and an image that is made now has 1001101. $RAISE 1.0.12") { next("g0082", early.take(1), "1.0.11") }

    // On the Play 6 a beta has the code of its release, so nothing can follow it inside of its x.y.z, neither a beta nor the Stable.
    val play = listOf(known("g0058", "1.0.10-beta1"))
    refused("1.0.10-beta2 has the code 10010, and 10010 is known: an installed system would not see it. $RAISE 1.0.11") { next("g0058", play) }
    refused("1.0.10 has the code 10010, and 10010 is known: an installed system would not see it. $RAISE 1.0.11") { next("g0058", play, "1.0.10", kind = Kind.STABLE) }
    same(next("g0058", play, "1.0.11"), NextNumbers("1.0.11-beta1", 10011))
    same(next("g0058", play, "1.0.11", kind = Kind.STABLE), NextNumbers("1.0.11", 10011))

    // The lists and the tags that are out have the number of a beta alone, and the numbers go on as they did.
    fun old(name: String, vararg rows: String) = inputs("numbers-$name", releases = rows.toList()).releases(registry)
    val named = old("named", release("z9x-1.0.10", "g0082-v6.15.58", "stable", "1.0.10", "10012"), release("z9x-1.0.11-beta15", "g0082-v6.15.58", "beta", "15", "1001115"), release("z9x-1.1.0-beta19", "g0082-v6.15.58", "beta", "19", "1010019"))
    same(next("g0082", named), NextNumbers("1.1.0-beta20", 1010020))
    val alone = old("alone", *(1..3).map { release("x50-beta$it", "g0111-v1.3.38", "beta", "$it", "${1001000 + it}") }.toTypedArray())
    same(next("g0111", alone, made = "1.0.10-beta4"), NextNumbers("1.0.10-beta4", 1001004))
    same(next("g0111", alone + known("g0111", "1.0.10-beta4")), NextNumbers("1.0.10-beta5", 1001005))
    for ((version, name) in listOf("1.0.10" to "1.0.10-beta4", "1.0.11" to "1.0.11-beta1")) same(next("g0111", alone, version).version, name)
    refused("no version has a code for a beta50. ${RAISE.substringBefore(',')}") { next("g0111", listOf(known("g0111", "1.0.10-beta49").copy(tag = "x50-beta49", version = "49"))) }
    for ((tag, version) in listOf("z9x-1.1.0-beta19" to "18", "z9x-1.1.0-beta19" to "1.1.0-beta18", "z9x-1.1.0-beta19" to "1.0.11-beta19", "x" to "1.1.0-rc1", "x" to "1.1.0", "x" to "01.1.0-beta1", "x" to "1.1.0-beta0", "x" to "1.1.0-beta", "x" to "-1"))
        refused("releases.tsv has a damaged row") { old("bad-$tag-$version", release(tag, "g0082-v6.15.58", "beta", version, "1010019")) }

    // Two models in one start: the one at its last beta is left out with its reason, the other one goes on. A raised number is for both.
    val (first, second) = "g0100-${stocks("g0100").first()}" to "g0111-v1.3.38"
    val given = inputs("numbers-two", mapOf(first to "arm64", second to "arm64"), listOf(release("x50max-1.0.10-beta3", first, "beta", "1.0.10-beta3", "1001003"), release("x50-1.1.0-beta49", second, "beta", "1.1.0-beta49", "1010049")))
    plan(form("family-x50-ultra", kind = "beta"), given).run {
        same(names(), setOf(first))
        same(left.mapKeys { it.key.name }[second], "1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1")
    }
    same(plan(form("family-x50-ultra", kind = "beta", version = "1.1.1"), given).run { names() to version }, setOf(first, second) to "1.1.1")
    refused("$second: 1.1.0-beta50 has no code") { plan(form("g0111", "v1.3.38", "beta"), given) }

    // Two starts at the same time get two numbers of the raised x.y.z, and the next form needs to name it no more.
    fun OtaQueue.beta(number: Long, version: String? = null) = enqueue(number, sha(number.toInt()), Kind.BETA, version?.let { StableVersion.parse(it) }, LIVE, listOf("v1.3.38"), full, inside("g0111", null))
    val two = OtaQueue("g0111").beta(5, "1.1.1").beta(6, "1.1.1").beta(7)
    same(two.tickets.map { two.tag(it) to it.code }, (1..3).map { "g0111-1.1.1-beta$it" to 1010100 + it })
    same(OtaQueue("g0111", two.events).tickets, two.tickets)
    check(two.beta(5, "1.1.1") === two) { "a repeated form took a second place" }
    refused("start 5 has a place in the queue of g0111 for another form") { two.beta(5, "1.1.2") }
    // Behind a Stable that is still waiting only a raised beta takes a place.
    val line = two.out(5).out(6).out(7).enqueue(8, sha(8), Kind.STABLE, StableVersion(1, 1, 1), LIVE, listOf("v1.3.38"), full, inside("g0111", null))
    same(line.ticket(8).run { version to code }, "1.1.1" to 1010199)
    refused("Stable 1.1.1 of this pair is published, a beta after it would take its place. $RAISE 1.1.2") { line.beta(9) }
    refused("a beta after it would take its place") { line.beta(9, "1.1.1") }
    same(line.beta(9, "1.1.2").beta(10).run { tag(ticket(10)) to ticket(10).code }, "g0111-1.1.2-beta2" to 1010202)
}

private fun OtaQueue.beta(number: Long, stocks: List<String> = listOf("v1.3.38", "v1.3.44"), plan: String = sha(number.toInt()), releases: List<KnownRelease> = emptyList()) =
    enqueue(number, plan, Kind.BETA, null, LIVE, stocks, releases)
private fun OtaQueue.out(number: Long) = start(number).confirm(number, sha(900 + number.toInt()), ticket(number).stocks.associateWith { sha(number.toInt()) })

private fun queue() {
    val two = OtaQueue("h0063").beta(5).beta(7)
    same(two.tickets.map { Triple(it.number, it.version, it.code) }, listOf(Triple(5L, "1", 1), Triple(7L, "2", 2)))
    check(two.beta(7) === two) { "a repeated form took a second place" }
    refused("has a place in the queue of h0063 for another form") { two.beta(7, plan = sha(1)) }
    refused("a later form of h0063 came first, start 7") { two.beta(6) }
    // The later form is ready sooner and still waits.
    same((runCatching { two.start(7) }.exceptionOrNull() as? EarlierOpen)?.number, 5L)
    refused("a confirmation for a form that is waiting") { two.confirm(5, sha(1), mapOf("v1.3.38" to sha(5), "v1.3.44" to sha(5))) }
    val started = two.start(5)
    // After a start with an unknown end nothing is repeated, passed by or closed by a machine.
    refused("unknown result") { started.start(5) }
    check(runCatching { started.start(7) }.exceptionOrNull() is EarlierOpen)
    refused("a person has to look") { started.close(5) }
    same(started.close(5, looked = true).start(7).turn(7), Turn.STARTED)
    val first = two.out(5)
    check(first.out(5) === first) { "a repeated confirmation changed the queue" }
    refused("confirmed with another receipt") { first.confirm(5, sha(1), mapOf("v1.3.38" to sha(5), "v1.3.44" to sha(5))) }
    refused("not a complete confirmation") { started.confirm(5, sha(1), mapOf("v1.3.38" to sha(5))) }
    check(first.close(5) === first && first.start(5) === first)
    val closed = two.close(5)
    refused("is closed") { closed.start(5) }
    refused("a form that is closed") { closed.confirm(5, sha(1), mapOf("v1.3.38" to sha(5), "v1.3.44" to sha(5))) }
    same(closed.beta(8).ticket(8).version, "3") // the numbers of a form that came to nothing are not given again
    // A repeat of the whole run is told so at its ticket, before an image is made again.
    refused("the place of start 5 is closed: begin a new form") { closed.beta(5) }
    refused("the images of start 5 are published already") { first.beta(5) }
    refused("the images of start 5 are handed in already") { started.beta(5) }

    // A form that is ready too early stays in the queue with its images. Nobody passes by and nobody has to wait for it.
    fun images(number: Int) = mapOf("v1.3.38" to sha(number), "v1.3.44" to sha(number))
    val early = two.ready(7, images(7))
    same(early.turn(7) to early.first()?.number, Turn.READY to 5L)
    check(early.ready(7, images(7)) === early && early.close(7) === early) { "a repeat or the end of its run changed a form that is handed in" }
    refused("handed in with other images") { early.ready(7, images(8)) }
    refused("not an image for every stock") { two.ready(7, mapOf("v1.3.38" to sha(7))) }
    refused("the images of start 7 are handed in already") { early.beta(7) }
    refused("is closed") { closed.ready(5, images(5)) }
    check(runCatching { early.start(7) }.exceptionOrNull() is EarlierOpen)
    val turn = early.close(5).start(7)
    refused("other images than those that were handed in") { turn.confirm(7, sha(1), images(8)) }
    same(turn.confirm(7, sha(1), images(7)).run { turn(7) to first() }, Turn.CONFIRMED to null)
    same(early.close(7, looked = true).turn(7), Turn.CLOSED)
    same(early.foreseen().turn(7), Turn.CONFIRMED)
    refused("start 9 has no place") { two.start(9) }

    // Beta after Stable, also while the Stable is only waiting. A Stable needs a beta that is out.
    val ten = StableVersion.parse("1.0.10")
    fun OtaQueue.stable(number: Long) = enqueue(number, sha(number.toInt()), Kind.STABLE, ten, LIVE, listOf("v1.3.38", "v1.3.44"), emptyList())
    refused("no published beta") { two.stable(8) }
    val line = first.out(7).stable(8)
    same(line.ticket(8).run { version to code }, "1.0.10" to 3)
    refused("a beta after it would take its place") { line.beta(9) }
    refused("Stable 1.0.10 is known") { line.stable(9) }
    same(line.close(8).beta(9).ticket(9).version, "3")
    // The code of a ticket is the one inside of its image, for each way to count. No form lets the Play 6 into a beta, so only the queue is asked.
    for ((model, name, code) in listOf(Triple("g0058", "1.0.10-beta1", 10010), Triple("g0111", "1.0.10-beta1", 1001001), Triple("g0082", "1.0.12-beta1", 1001201)))
        same(OtaQueue(model).enqueue(1, sha(1), Kind.BETA, null, setOf(Way.INSTALL), listOf(registry.profiles.getValue(model).versions.first()), emptyList(), inside(model, name)).ticket(1).code, code)

    // The file is read back by the same rules, and one model does not wait for the other.
    val given = inputs("queue-inputs", mapOf("g0111-v1.3.38" to "arm64"))
    val root = place("queue-state")
    refused("not both for a rehearsal or both real") { HostState(root, given) }
    Files.createFile(root.resolve(NeutralInputs.MARK))
    val state = HostState(root, given)
    OtaQueue.change(state, "h0063") { it.beta(5) }
    OtaQueue.change(state, "h0063") { it.beta(6).start(5) }
    same(OtaQueue.change(state, "h0062") { it.beta(6).start(6) }.turn(6), Turn.STARTED)
    same(OtaQueue.change(state, "h0063") { it }.run { turn(5) to turn(6) }, Turn.STARTED to Turn.WAITING)
    val file = root.resolve("queue/h0063.tsv")
    val text = Files.readString(file)
    for (bad in listOf(text.replace("END\t3", "ready\t6\tv1.3.38=${sha(1)}\nclose\t5\tx\nstart\t6\nconfirm\t6\t${sha(1)}\tv1.3.38=${sha(2)}\nEND\t7"), text.dropLast(3), text.replace("start\t5", "start\t6\nstart\t6").replace("END\t3", "END\t4"), text.replace("start\t5", "confirm\t5\tx\ty"))) {
        Files.writeString(file, bad)
        check(runCatching { OtaQueue.change(state, "h0063") { it } }.exceptionOrNull() is ImageRefused) { "a damaged queue was read" }
    }
}

private fun catalog() {
    val pairs = listOf("v1.3.38", "v1.3.44").map { ModelStock("h0063", it) }
    val sync = LiveSync(rules(pairs.toSet()))
    val none = ClientView(emptyMap(), emptyMap())
    val writes = mutableListOf<ClientView>()
    fun LiveSync.bring(view: ClientView, queue: OtaQueue) = run(view, queue) { writes += it; it }
    fun kinds(result: LiveSync.Result) = result.steps.map { it.javaClass.simpleName }
    val betas = OtaQueue("h0063").beta(5).beta(6)
    same(sync.bring(none, betas).view, none) // nothing is confirmed yet
    val first = betas.out(5)
    val one = sync.bring(none, first)
    same(kinds(one) to one.view.beta.values.map { it.version }, listOf("OfferBeta", "OfferBeta") to listOf(1L, 1L))
    val both = first.out(6)
    val two = sync.bring(one.view, both)
    same(two.view.beta.values.map { it.version to it.image }.toSet(), setOf(2L to sha(6)))
    // A repeated and a late event look at the same publications again and find nothing to write.
    writes.clear()
    same(kinds(sync.bring(two.view, both)), emptyList())
    check(writes.isEmpty())
    // Stable is offered first and read back, the beta goes after that: never a catalog without an offer.
    val stable = both.enqueue(7, sha(7), Kind.STABLE, StableVersion.parse("1.0.10"), LIVE, listOf("v1.3.38", "v1.3.44"), emptyList()).out(7)
    val last = sync.bring(two.view, stable)
    same(kinds(last), listOf("OfferStable", "OfferStable", "RetireBeta", "RetireBeta"))
    same(writes.map { it.beta.size to it.stable!!.size }, listOf(2 to 2, 0 to 2))
    // A beta of a higher number goes out after the Stable. It is offered beside it, until the Stable of its own number ends it.
    fun OtaQueue.named(number: Long, kind: Kind, version: String?) = enqueue(number, sha(number.toInt()), kind, version?.let { StableVersion.parse(it) }, LIVE, listOf("v1.3.38", "v1.3.44"), emptyList(), inside("h0063", null)).out(number)
    val raised = stable.named(8, Kind.BETA, "1.0.11")
    val beside = sync.bring(last.view, raised)
    same(kinds(beside) to beside.view.beta.values.map { it.version }, listOf("OfferBeta", "OfferBeta") to listOf(1001101L, 1001101L))
    same(beside.view.stable, last.view.stable)
    val further = sync.bring(beside.view, raised.named(9, Kind.BETA, null))
    same(further.view.beta.values.map { it.version to it.image }.toSet(), setOf(1001102L to sha(9)))
    val ended = sync.bring(further.view, raised.named(9, Kind.BETA, null).named(10, Kind.STABLE, "1.0.11"))
    same(kinds(ended) to ended.view.stable!!.values.map { "${it.version}" }.toSet(), listOf("OfferStable", "OfferStable", "RetireBeta", "RetireBeta") to setOf("1.0.11"))
    // Without the decision about Stable the beta stays as it is. The other stocks of the model are in no release here and wait for one.
    same(LiveSync(rules()).run(two.view, stable) { it }.run { view to open.mapValues { "${it.value}" } },
        two.view to live("h0063").first.map { ModelStock("h0063", it) }.associateWith { if (it in pairs) "STABLE_NOT_ADMITTED" else "NO_COMPATIBLE_RELEASE" })
    // One stock alone would give the model two betas at a time. That is seen before the image is made.
    val alone = both.beta(8, listOf("v1.3.38"))
    refused("choose stock all") { sync.run(two.view, alone.foreseen()) { it } }
    // What goes out as an update only never comes into the catalog.
    val ota = OtaQueue("h0063").enqueue(5, sha(5), Kind.BETA, null, setOf(Way.OTA), listOf("v1.3.38"), emptyList()).out(5)
    same(sync.run(none, ota) { it }.view, none)
    refused("reads back other") { sync.run(none, first) { none } }
    val folder = place("catalog")
    same(LiveSync.write(folder, two.view.copy(stable = last.view.stable)), two.view.copy(stable = last.view.stable))
    check(last.steps.filterIsInstance<LiveStep.RetireBeta>().size == 2)
}

private fun room() {
    val given = inputs("room-inputs", mapOf("g0111-v1.3.38" to "arm64"))
    val root = place("room-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }
    val pair = PoolPair("g0111", "v1.3.38")
    val now = Instant.parse("2026-01-01T00:00:00Z")
    fun host(slots: Int) = HostRoom(PoolPlanner(planner), HostState(root, given), given.pool.first().copy(slots = slots))
    fun free(memory: Long, disk: Long) = HostNow(Demand(32_000, 400_000), memory, disk)
    val roomy = mutableListOf<String>()
    val two = host(2)
    same(two.take("a", pair, now, free(20_000, 30_000)), null)
    same(two.take("a", pair, now, free(20_000, 30_000)), null) // the same job again is not a second one
    same(two.take("b", pair, now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 20 GB are free, 14 of them are promised to a
    same(two.take("b", pair, now, free(5_000, 90_000)), Reason.INSUFFICIENT_MEMORY)
    same(two.take("b", pair, now, free(20_000, 30_000)), null)
    same(two.take("c", pair, now, free(30_000, 390_000)), Reason.SLOTS_EXHAUSTED)
    same(two.giveBack("a") to two.giveBack("a"), true to false)
    same(two.take("c", pair, now, free(30_000, 390_000)), null)
    same(two.take("d", pair, now.plus(HostRoom.HOLD).plusSeconds(1), free(30_000, 390_000)), null) // a host that went down keeps no place for ever
    same(host(1).take("e", pair, now, HostNow(Demand(2_000, 400_000), 2_000, 390_000)), Reason.EXCEEDS_TOTAL_CAPACITY)
    refused("not a name of a job") { two.giveBack("../a") }
    // The packages of a plan need less room than an image, and each place counts with its own.
    val three = HostRoom(PoolPlanner(planner), HostState(place("room-shared").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, given), given.pool.first().copy(slots = 3))
    same(three.take("shared", pair, now, free(20_000, 7_000), SHARED_DEMAND), null)
    same(three.take("a", pair, now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 6 of the 20 GB are promised to the packages
    same(three.take("a", pair, now, free(20_000, 21_000)), null)
    same(three.take("more", pair, now, free(20_000, 26_000), SHARED_DEMAND), Reason.INSUFFICIENT_DISK) // 6 and 14
    same(three.take("more", pair, now, free(20_000, 27_000), SHARED_DEMAND), null)
    check(hostNow(root).run { diskMib in 1..total.diskMib && memoryMib in 1..total.memoryMib })
    for (job in images.jobs) if (job.steps.any { "-PimageRoomMinutes" in "${it["run"]}" }) {
        check(job.minutes < HostRoom.HOLD.toMinutes()) { "a place could be given away under a running job" }
        // Whoever takes room gives it back in the last step, however the job ends.
        check(job.steps.last().let { it["if"] == "always()" && "Back" in "${it["run"]}" }) { "the job ${job.name} keeps its room" }
        roomy += job.name
    }
    same(roomy, listOf("common", "image"))
    // The job of the packages asks for the room itself, and gives back what it has taken.
    val host = OneHost("room-one", real = true)
    host.start(form("g0111", "v1.3.38"))
    host.free = free(20_000, 5_000)
    refused("no room for what 1 images share on r_1: INSUFFICIENT_DISK") { host.job("imageShared") }
    refused("INSUFFICIENT_DISK. 5000 MiB of disk and 20000 MiB of memory are free before what other jobs there hold, 6144 and 3072 are needed") { host.job("imageShared") }
    host.free = free(20_000, 7_000)
    host.job("imageShared")
    val lease = host.state.resolve("room/77.shared.tsv")
    check(Files.exists(lease) && Files.readAllLines(host.root.resolve("work/shared.args")) == SHARED_CALL)
    host.job("imageSharedBack")
    check(Files.notExists(lease)) { "the room of the packages stays taken" }
    check(Duration.ofMinutes(100) == HostRoom.HOLD)
}

private val MADE = MadeOn("r_1", 1, 90, TaskCounts(3, 2, 1), "store")

/** A plan of two pairs with their common part and results, as the jobs leave them. */
private class Handed(name: String, pairs: Map<String, String> = mapOf("g0111-v1.3.38" to "arm64", "g0155-v1.1.78" to "g0155")) {
    val given = inputs("$name-inputs", pairs)
    val root = place(name)
    val planned: Planned
    val commons = root.resolve("common")
    val results = root.resolve("results")
    init {
        val plan = planImages(rules(), read(if (pairs.size == 1) pairs.keys.single().let { form(it.substringBefore('-'), it.substringAfter('-')) } else form("all")), given, run)
        val file = plan.table.write(root.resolve("plan.tsv"))
        planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
        same(planned.plan.table.text, plan.table.text)
        for (abi in plan.abis) makeCommon(planned, abi, given, given.packages, commons.resolve("common-$abi.tsv"))
        for (image in plan.images) {
            same(call(image, given), listOf(":image-plan:imageStandIn", "-PimagePair=${image.pair.name}"))
            takeResult(planned, image, true, common(image), left(image, "neutral ${image.pair.name}"), MADE, results.resolve("image-${image.pair.name}"))
        }
    }
    fun left(image: PlannedImage): Path = root.resolve("images/${image.pair.name}")
    /** What the stand-in leaves for [image], with this [text] in the place of the image. */
    private fun left(image: PlannedImage, text: String): Path = left(image).also { place ->
        val bytes = Files.writeString(Files.createDirectories(place).resolve(IMAGE_FILE), text)
        Files.writeString(place.resolve("differences.tsv"), "neutral\n")
        Files.writeString(place.resolve("summary.tsv"), standInAnswer(image, look(bytes), REVISION))
    }
    fun call(image: PlannedImage, own: NeutralInputs) = standInImage(planned, image, own, common(image))
    fun common(image: PlannedImage): Path = commons.resolve("common-${image.abi}.tsv")
    fun reasons() = checkResults(planned, commons, results).outcomes.models.mapValues { it.value.outcome }.filterValues { it.status != Status.PASS }.mapValues { "${it.value.status} ${it.value.reasons}" }
    fun pairs(old: String, new: String): Path = given.root.resolve("pairs.tsv").let { file -> Files.writeString(file, Files.readString(file).also { check(old in it) }.replace(old, new)) }
    fun change(name: String, old: String, new: String) { val file = root.resolve(name); val text = Files.readString(file); check(old in text); Files.writeString(file, text.replace(old, new)) }
}

private fun handover() {
    val good = Handed("handed-good")
    val checked = checkResults(good.planned, good.commons, good.results)
    same(checked.outcomes.outcome.status to checked.images.size, Status.PASS to 2)
    checked.table.write(good.root.resolve("accepted.tsv"))
    same(readAccepted(good.planned, good.root.resolve("accepted.tsv")).keys, setOf("g0111-v1.3.38", "g0155-v1.1.78"))
    check("may be a beta" in report(good.planned.plan, null))
    check("| g0111-v1.3.38 | built | r_1 | 1.5 | 3 / 2 | ${checked.images.first { it[0] == "g0111-v1.3.38" }[1]} | store |\n" in report(good.planned.plan, checked)) { report(good.planned.plan, checked) }

    // Two stocks of a model in Live need one image. As an update only they may differ.
    fun beta(delivery: String) = plan(form("g0082", "all", "beta", delivery), inputs("one-live-$delivery"))
    val shown = beta("live")
    requireOneLiveImage(shown, shown.images.map { listOf(it.pair.name, sha(1), "1") })
    refused("one image for all stocks of g0082, and ${shown.images.joinToString(" ") { it.pair.stock }} have different ones") { requireOneLiveImage(shown, shown.images.mapIndexed { i, it -> listOf(it.pair.name, sha(i), "1") }) }
    beta("ota").let { ota -> requireOneLiveImage(ota, ota.images.mapIndexed { i, it -> listOf(it.pair.name, sha(i), "1") }) }

    // One spoiled thing, and exactly the images that it concerns are named. The other one stays good.
    fun spoiled(name: String, pair: String?, reason: String, damage: Handed.() -> Unit) {
        val seen = Handed("handed-$name").run { damage(); reasons() }
        check(seen.keys == if (pair == null) setOf("g0111-v1.3.38", "g0155-v1.1.78") else setOf(pair)) { "$name: $seen" }
        check(seen.values.all { reason in it }) { "$name: $seen" }
    }
    val one = "results/image-g0111-v1.3.38"
    spoiled("missing", "g0111-v1.3.38", "no result from the image job") { LocalRunner.wipe(root.resolve(one)) }
    spoiled("digest", "g0111-v1.3.38", "wrong digest") { change("$one/differences.tsv", "neutral", "changed") }
    spoiled("record", "g0111-v1.3.38", "names another image") { change("$one/result.tsv", look(root.resolve("images/g0111-v1.3.38/$IMAGE_FILE")).sha256, sha(1)) }
    spoiled("cut", "g0111-v1.3.38", "not a whole imageresult-v1") { change("$one/result.tsv", "END\t", "EN") }
    spoiled("run", "g0111-v1.3.38", "from another run or another plan") { change("$one/result.tsv", "run\t9001", "run\t9002") }
    spoiled("plan", "g0111-v1.3.38", "from another run or another plan") { change("$one/result.tsv", planned.sha256, sha(2)) }
    spoiled("swapped", "g0111-v1.3.38", "about another pair") { change("$one/result.tsv", "pair\tg0111-v1.3.38", "pair\tg0155-v1.1.78") }
    spoiled("extra-file", "g0111-v1.3.38", "wrong file") { Files.writeString(root.resolve("$one/more.txt"), "x") }
    spoiled("common", "g0111-v1.3.38", "no common part") { change("common/common-arm64.tsv", "END\t", "EN") }
    val stranger = Handed("handed-stranger")
    LocalRunner.copy(stranger.root.resolve(one), stranger.results.resolve("image-g0082-v6.15.58"))
    refused("a result that the plan does not have") { stranger.reasons() }
    refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), sha(1)) }
    refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), null) }

    // A runner whose copy differs from the common part makes no image.
    fun differs(name: String, reason: String, damage: Handed.() -> Unit) = Handed("handed-$name").run {
        val image = planned.plan.images.first()
        damage()
        refused(reason) { call(image, NeutralInputs(given.root, emptyMap())) }
    }
    differs("base", "base arm64 of this runner has another SHA-256") { Files.writeString(given.base("arm64"), "neutral base arm65\n") }
    differs("layer", "layer input") { filesOf(given.layer).values.forEach { Files.writeString(it, "other") } }
    differs("package", "packages differ from the common part: neutral/Neutral.apk") { given.packages.resolve("neutral/Neutral.apk").let { apk -> Files.copy(LocalRunner.neutralPackage(root.resolve("other.apk"), "other"), apk, java.nio.file.StandardCopyOption.REPLACE_EXISTING) } }
    differs("package-more", "packages differ from the common part: more.apk") { LocalRunner.neutralPackage(given.packages.resolve("more.apk"), "more") }
    differs("package-less", "packages differ from the common part: neutral/Neutral.apk") { Files.move(given.packages.resolve("neutral/Neutral.apk"), given.packages.resolve("other.apk")) }
    differs("build-list", "build-list arm64 of this runner has another SHA-256") { Files.writeString(given.buildList("arm64"), "[ ]\n") }
    // One plan, one image: what the runner of the plan had is what every other one has to have.
    fun drifts(fact: String, damage: Handed.() -> Unit) = differs("drift-${fact.replace(' ', '-')}", "this runner has another $fact for g0111-v1.3.38 than the plan", damage)
    drifts("epoch") { pairs("1230768000", "1230768001") }
    drifts("uuid") { pairs("-000000000001", "-000000000002") }
    drifts("build") { pairs("\tneutral\t", "\tolder\t") }
    drifts("version") { pairs("\t1.0.10-beta1\n", "\t1.0.10-beta2\n") }
    drifts("base") { pairs(look(given.base("arm64")).sha256, sha(3)) }
    drifts("epoch and another uuid") { pairs("1230768000", "1230768001"); pairs("-000000000001", "-000000000002") }

    // And what the answer says about its image is compared where it is made and again where all of them are checked.
    val facts = listOf(Triple("epoch\t", "epoch", "epoch\t-"), Triple("base\t", "base", "base\t${sha(3)}"), Triple("epoch\t", "epoch", "epoch\t1"), Triple("uuid\t", "uuid", "uuid\t0"), Triple("build\t", "build", "build\tolder"),
        Triple("layer\t", "layer and another version", "layer\tnone"), Triple("layer-version\t", "version", "layer-version\t0.0.0\t202601010000"), Triple("layer\t", "layer", null))
    fun answer(row: String, reason: String, now: String?) = Handed("handed-answer-${reason.hashCode()}-${now.hashCode()}").run {
        fun edit(file: Path) = Files.writeString(file, Files.readAllLines(file).also { all -> check(all.count { it.startsWith(row) } == 1) }.mapNotNull { if (it.startsWith(row)) now else it }.joinToString("") { "$it\n" })
        val image = planned.plan.images.first()
        edit(left(image).resolve("summary.tsv"))
        refused(reason) { takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again")) }
        val old = look(root.resolve("$one/summary.tsv")).sha256
        edit(root.resolve("$one/summary.tsv"))
        change("$one/result.tsv", old, look(root.resolve("$one/summary.tsv")).sha256)
        same(reasons().mapValues { reason in it.value }, mapOf(image.pair.name to true))
    }
    for ((row, name, now) in facts) answer(row, "the answer names another $name for g0111-v1.3.38 than the plan", now)
    answer("pair\t", "the answer is about another image", "pair\tg0155-v1.1.78")
    answer("authorization\t", "the answer speaks of an authorization", "authorization\tGRANTED")
    for (now in listOf("layer-source-commit\t${REVISION.reversed()}", null)) answer("layer-source-commit\t", "the answer names another source commit than the one of these sources, or none for a release", now)
    answer("base\t", "the answer has a row twice", "note\tx")
    // An image of a restored base says for each kind of ground and for each lost document what became of it.
    Handed("handed-restored").run {
        val image = planned.plan.images.first()
        left(image).resolve("summary.tsv").let { file -> Files.writeString(file, Files.readString(file) + "restored-ground\tdirectory\t343\nrestored-ground\trun\t5350\nrestored-without\tone\tx\nrestored-without\ttwo\ty\n") }
        takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again"))
    }
    answer("container\t", "the answer is about an image with another file system", "container\text4")
    refused("a stand-in is no image") {
        Handed("handed-stand-in").run {
            val image = planned.plan.images.first()
            takeResult(planned, image, false, common(image), left(image), MADE, root.resolve("again"))
        }
    }
    // A real image is made by the task image of the checkout, with properties that its script knows, and lies where that script leaves it.
    val planOf = { kind: String -> allowing("g0111", "v1.3.38 1.0.10-beta4 neutral").let { by -> planImages(Rules(by, mapOf("g0111" to Recipe("arm64")), emptySet(), starts), read(form("g0111", "v1.3.38", kind)), checkout(by), run) } }
    val calls = listOf("check", "beta").map { kind ->
        val root = place("handed-checkout-$kind")
        val file = planOf(kind).table.write(root.resolve("plan.tsv"))
        val planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
        val packages = LocalRunner.neutralPackage(root.resolve("packages/neutral/Neutral.apk"), "neutral").parent.parent
        makeCommon(planned, "arm64", null, packages, root.resolve("common.tsv"))
        checkoutImage(planned, planned.plan.images.single(), root.resolve("common.tsv"))
    }
    same(calls, listOf(emptyList(), listOf("-PimageVersion=1.0.10-beta4")).map { listOf(IMAGE_CALL, "-Pmodel=g0111", "-Pstock=v1.3.38") + it })
    val script = Files.readString(module.resolve("gradle/images.gradle.kts"))
    for (name in calls.last().drop(1).map { it.substringBefore('=').removePrefix("-P") }) check("\"$name\"" in script) { "image does not know $name" }
    for (name in listOf(IMAGE_FILE, "summary.tsv", "differences.tsv", IMAGES.removePrefix("build/"))) check("\"$name\"" in script) { "image leaves no $name" }
    // The Play 6 has ext4, and its answer has to say so.
    Handed("handed-ext4", mapOf("g0058-v1.7.116" to "arm32")).run {
        val image = planned.plan.images.single()
        same(image.container to reasons(), "ext4" to emptyMap<String, String>())
        left(image).resolve("summary.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("container\text4", "container\terofs")) }
        refused("the answer is about an image with another file system") { takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again")) }
    }
    // Without a time or a UUID of its own an image takes the ones of its recipe, and the answer has to say so.
    val named = Handed("handed-uuid").run {
        given.root.resolve("pairs.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("00000000-0000-0000-0000-000000000001", "-").replace("1230768000", "-")) }
        val own = NeutralInputs(given.root, emptyMap())
        val image = planned.plan.images.first().let { it.copy(made = own.made(it.pair.name)) }
        val left = left(image)
        fun said(source: String?) = runCatching {
            val seen = look(left.resolve(IMAGE_FILE))
            Files.writeString(left.resolve("summary.tsv"), standInAnswer(image, seen, REVISION).replace(STAND_IN, "x").replace("epoch\t-", "epoch\t1766534400").replace("uuid\t-", "uuid\t00000000-0000-0000-0000-000000000009" + source?.let { "\nuuid-source\t$it" }.orEmpty()))
            val place = root.resolve("uuid-${source.hashCode()}")
            takeResult(planned, image, false, common(image), left, MADE, place).one("made-by")
        }.fold({ it }, { it.message })
        listOf(said("made of lumen-x50:neutral"), said(null))
    }
    same(named, listOf("image", "BLOCKED: the answer names another uuid for g0111-v1.3.38 than the plan"))
    val native = inputs("native", mapOf("g0111-v1.3.38" to "arm64"))
    java.util.zip.ZipOutputStream(Files.newOutputStream(native.packages.resolve("neutral/Old.apk"))).use { it.putNextEntry(java.util.zip.ZipEntry("lib/armeabi-v7a/libneutral.so")); it.closeEntry() }
    same(org.lumen.imageplan.Target.entries.associateWith { packagesOf(native.packages, it).keys.map { name -> name.substringAfter('/') } },
        mapOf(org.lumen.imageplan.Target.ARM32 to listOf("Neutral.apk", "Old.apk"), org.lumen.imageplan.Target.ARM64 to listOf("Neutral.apk")))
}

/** The rows of three answers of real images in their order: an image on the restored base, one on a base with its build list, and one with ext4. */
private fun realAnswers() {
    val layer = """
        layer|neutral|{sha}
        layer-version|{version}|202612170949
        layer-source-commit|{revision}
        layer-added-files|86
        layer-removed-files|90
        layer-edited-files|5
        layer-added-directories|5
        layer-removed-directories|63
        layer-edited-directories|0
        layer-unchanged-rows|0
        layer-changes|{sha}
        layer-key-rows|3
        layer-stock-data-rows|1
        layer-input-missing-rows|0
        layer-in-part-rows|0
        layer-open-rows|0
    """
    val restored = """
        restored-by-decision|10-NEUTRAL
        restored-names-of-the-run|5606
        restored-ground|directory|343
        restored-ground|run|5350
        restored-ground|run-unread|2
        restored-ground|rewritten|20
        restored-ground|made-again|255
        restored-ground|packer|1
        restored-without|installed-files.json|written over by a later build
        restored-without|system_image_info.txt|written over by the same later build
    """
    val head = "image-summary|1\nnote|local, unsigned, no permission to install, sign or release\npair|{pair}\nbase|{base}\nbase-file|{sha}\nstage|{sha}\n"
    val tail = "package|LumenHome|Home|{sha}|110\npackage|LumenStore|Store|{sha}|2\nunsigned|neutral\nbuild|{build}\nrelease-candidate|neutral\nauthorization|NOT_GRANTED\n"
    fun erofs(origin: String) = "$head${origin}commit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|erofs\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5359\ncompressed|1891\ncapabilities|2\nlinks-in-own-block|4\ncleared-paddings|0|0\n$layer" +
        "mkfs.erofs|1.9|{sha}\nfsck.erofs|1.9|{sha}\nepoch|1797500940\nuuid|00000000-0000-0000-0000-000000000009\nuuid-source|neutral:{version}:{base}\n$tail"
    val ext4 = "${head}origin|BUILD_STAGE|{sha}\ncommit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|ext4\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5314\ncapabilities|2\n$layer" +
        "mke2fs|1.47.2|{sha}\ndebugfs|1.47.2|{sha}\ne2fsck|1.47.2|{sha}\nlibext2fs.so.2|1.47.2|{sha}\nepoch|1797500940\nuuid|{uuid}\nhash-seed|00000000-0000-0000-0000-000000000007\nreserve|67108864\nfree-blocks|15872\n$tail"
    val answers = listOf(Triple("g0171-v1.2.11", "g0155", erofs("origin|RESTORED_STAGE|{sha}\n$restored")), Triple("g0111-v1.3.38", "arm64", erofs("origin|BUILD_STAGE|{sha}\n")), Triple("g0058-v1.8.127", "arm32", ext4))
    fun taken(name: String, pair: String, base: String, answer: String): String = Handed(name, mapOf(pair to base)).run {
        given.root.resolve("pairs.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("1230768000", "-").let { if (base == "arm32") it else it.replace("00000000-0000-0000-0000-000000000001", "-") }) }
        val own = NeutralInputs(given.root, emptyMap())
        val image = planned.plan.images.single().let { it.copy(made = own.made(pair)) }
        val left = left(image)
        val seen = look(left.resolve(IMAGE_FILE))
        val words = image.made + mapOf("pair" to pair, "revision" to REVISION, "sha" to sha(7), "image" to seen.sha256, "size" to "${seen.size}")
        Files.writeString(left.resolve("summary.tsv"), answer.lines().map(String::trim).filter(String::isNotEmpty).joinToString("") { "$it\n" }.replace(Regex("\\{([a-z]+)}")) { words.getValue(it.groupValues[1]) }.replace('|', '\t'))
        takeResult(planned, image, false, common(image), left, MADE, root.resolve("again")).one("made-by")
    }
    for ((pair, base, answer) in answers) same(taken("answer-$pair", pair, base, answer), "image")
    // The same answer about a base that somebody built for himself is his alone.
    answers[1].let { (pair, base, answer) -> refused("the answer is about an image on an own base") { taken("answer-own-base", pair, base, answer.replace("BUILD_STAGE", "SELF_BUILD")) } }
    // A row that may stand once is still refused twice, and so is one that no writer has.
    val (pair, base, answer) = answers.first()
    refused("the answer has a row twice: restored-by-decision") { taken("answer-twice", pair, base, answer + "restored-by-decision|10-OTHER\n") }
    refused("the answer names a version of a release without its decision") { taken("answer-undecided", pair, base, answer.replace("release-candidate|neutral\n", "")) }
    refused("the answer has a row that nobody knows") { taken("answer-unknown", pair, base, answer + "restored-note|neutral\n") }
}

/** Every task that a job starts is one of this build, under the name with which the job starts it. A rehearsal with neutral files would not see that: it starts no Gradle. */
private fun calls() {
    val named = Regex("step\\.sh (:[\\w:-]+)").findAll(workflowText + stageText + releaseText).map { it.groupValues[1] }.toSet()
    check(named.size > 5)
    val unknown = named + SHARED_CALL + IMAGE_CALL - tasks
    check(unknown.isEmpty()) { "no task of this build: $unknown" }
    // And step.sh lets them through.
    val open = Regex("=~ (\\S+) ]]").find(Files.readString(module.resolve("ci/step.sh")))!!.groupValues[1].toRegex()
    check((named + SHARED_CALL + IMAGE_CALL).all(open::matches)) { "step.sh refuses a task of the workflows" }
}

/** What the files have to be, and what a later change must not lose unseen. */
private fun workflowFile() {
    val (image, stage, release) = Triple(images, Workflow(stageText), Workflow(releaseText, setOf("workflow_dispatch")))
    same(image.jobs.map { it.name }, listOf("ask", "lumen", "plan", "common", "image", "report"))
    same(stage.jobs.map { it.name }, listOf("stage"))
    same(release.jobs.map { it.name }, listOf("ask") + Approval.STAGES)
    same(Files.readAllLines(module.resolve("ci/stable-admitted.tsv")), listOf("model\tstock\tdecision")) // no Stable is admitted
    val behind = listOf("lumen") + Approval.STAGES // an environment and its secret
    for ((text, workflow) in listOf(workflowText to image, stageText to stage, releaseText to release)) {
        same(workflow.top["permissions"], mapOf("contents" to "read") + if (workflow == release) emptyMap() else mapOf("actions" to "read"))
        // Nothing written, no pull request that would bring its own code to a runner of somebody.
        check(listOf("secrets: ", ": write", "pull_request", "concurrency:", "wget", "gh api").none { it in text.lines().filterNot { line -> line.trim().startsWith("#") }.joinToString("\n") }) { "a workflow asks for more than it needs" }
        val steps = workflow.jobs.flatMap { it.steps }
        check(steps.none { "\${{" in "${it["run"]}" }) { "a value in a command" } // it reaches a job as data, whoever wrote it
        // GitHub reads the artifacts of another run with it, and asks it about earlier stages and the approval.
        same(Regex("github\\.token").findAll(text).count(), steps.count { (it["with"] as? Map<*, *>)?.containsKey("run-id") == true || (it["env"] as? Map<*, *>)?.containsKey("TOKEN") == true })
        for (job in workflow.jobs) {
            check(job.minutes in 1..350)
            val checkout = job.steps.singleOrNull { "${it["uses"]}".startsWith("actions/checkout@") }?.get("with") as Map<*, *>?
            if (checkout == null) { same(workflow to job.name, release to "ask"); continue }
            same(checkout["persist-credentials"], "false")
            // The buttons take their own commit, a called workflow never the repository of its caller.
            val from = checkout["repository"] to checkout["ref"]
            same(from, when (job.name) {
                "ask", in behind -> null to null
                "plan" -> "\${{ job.workflow_repository }}" to "\${{ fromJSON(inputs.form).revision }}"
                "stage" -> "\${{ job.workflow_repository }}" to "\${{ job.workflow_sha }}"
                else -> "\${{ job.workflow_repository }}" to "\${{ needs.plan.outputs.revision }}"
            })
        }
        // One secret, and only in a job behind an environment, which starts one script and nothing of Gradle.
        for (job in workflow.jobs) {
            val mine = job.steps.filter { "secrets." in "$it" }
            same(mine.size to (job.environment != null), if (job.name in behind) 1 to true else 0 to false)
            if (job.name !in behind) continue
            same((mine.single()["env"] as Map<*, *>)["LUMEN_INFRA_TOKEN"], "\${{ secrets.LUMEN_INFRA_TOKEN }}")
            same(job.steps.size to job.steps.last(), 2 to mine.single())
            val file = if (job.name == "lumen") "image.yml" else "stage.yml"
            check("${mine.single()["run"]}".trim().let { it.startsWith("./image-plan/ci/lumen.sh $file ${job.environment}") && it.lines().size == 1 }) { "${job.name} does something else with the token" }
            same(job.environment, if (job.name == "lumen") "lumen-build" else Approval.environment(job.name))
        }
    }
    same(Regex("secrets\\.(\\w+)").findAll(workflowText + stageText + releaseText + formText).map { it.groupValues[1] }.toSet(), setOf("LUMEN_INFRA_TOKEN"))
    // The first job that is called lets only a commit of main through, and before that nothing of the checkout runs.
    image.jobs.single { it.name == "plan" }.steps.let { first ->
        val names = first.map { it["name"] ?: it["uses"] }
        val (out, main) = names.indexOfFirst { "$it".startsWith("actions/checkout@") } to names.indexOf("Only a commit of main")
        check(main == out + 1 && "Only the main form" in names.take(out) && "git merge-base --is-ancestor HEAD refs/remotes/origin/main" in "${first[main]["run"]}" && first.take(main).none { ".sh" in "${it["run"]}" }) { "a commit beside main could run" }
    }
    // A stage asks for its approval before its one task, and an old commit brings no old rules with it.
    stage.jobs.single().steps.let { steps ->
        val names = steps.map { it["name"] }
        val order = listOf("Only the main form, and only once", "Ask GitHub which run made the images", "Read which images they are", "Only images of a commit of main", "Ask the public repository about the approval", "Find what the stages before have left", "Do the stage behind its approval").map(names::indexOf)
        check(-1 !in order && order == order.sorted()) { "$order" }
        same(steps.mapNotNull { it["run"] as? String }.filter { "step.sh" in it }.map { it.trim() }, listOf("./image-plan/ci/step.sh :image-plan:imageStage"))
    }
    // The owner reads in the title what he approves, and in the name of the job from which commit.
    val title = workflowText.lines().single { it.startsWith("run-name: ") }
    check(image.fields.keys.all { "inputs.$it" in title } && "name: lumen \${{ needs.ask.outputs.revision }}" in workflowText) { title }
    // Labels come from a call alone. A button is on a runner of GitHub, whatever somebody types, and there no image is made and none is handed out.
    fun on(label: String) = "\${{ fromJSON(format('[\"self-hosted\",\"{0}\"]', inputs.$label)) }}"
    same(image.jobs.associate { it.name to it.condition }.filterKeys { it in listOf("ask", "plan") }, mapOf("ask" to "\${{ !inputs.form }}", "plan" to "inputs.form"))
    val handed = image.jobs.flatMap { it.steps }.filter { "${it["uses"]}".startsWith("actions/upload-artifact@") }.map { "${(it["with"] as Map<*, *>)["path"]}" }
    check(handed.all { it.startsWith("image-plan/build/image-run/") } && listOf(".img", "github-hosted", "actions/cache").none { it in workflowText }) { "an image or a base could go to GitHub: $handed" }
    // The base of an image comes from the repository that has started the run, into the one job that needs it.
    same(image.jobs.filter { job -> job.steps.any { "bases.sh" in "${it["run"]}" } }.map { it.name }, listOf("image"))
    same(image.jobs.map { it.runsOn }.toSet(), setOf("ubuntu-26.04", on("runner"), on("common_runner")))
    // One job alone writes what the others trust, and it has a runner and an account for itself.
    same(image.jobs.filter { it.runsOn == on("common_runner") }.map { it.name } to image.jobs.filter { job -> job.steps.any { "LUMEN_SHARED_CACHE_PUSH" in "$it" || "seed.sh keep" in "$it" } }.map { it.name }, listOf("common") to listOf("common"))
    same(image.jobs.filter { it.runsOn == "ubuntu-26.04" }.map { it.name } to release.jobs.map { it.runsOn }.toSet(), listOf("ask", "lumen") to setOf("ubuntu-26.04"))
    fun before(workflow: Workflow, name: String): Set<String> = workflow.jobs.single { it.name == name }.needs.let { needs -> needs.toSet() + needs.flatMap { before(workflow, it) } }
    check("sign" in before(release, "release") && "release" in before(release, "ota") && "ota" in before(release, "live-catalogue") && Approval.STAGES.all { "ask" in before(release, it) } && "ask" in before(image, "lumen"))
    check("image" in before(image, "report") && "common" in before(image, "image"))
    same(Regex("-Pimage(\\w+)Minutes").findAll(workflowText).map { it.groupValues[1] }.toList(), listOf("Room", "Room")) // the common part and the images
    // Every task that a step names is registered, and every job of the script is used by a step or made for a person or a rehearsal.
    val named = Regex(":image-plan:(\\w+)").findAll(workflowText + stageText + releaseText).map { it.groupValues[1] }.toSet()
    val registered = Regex("^    \"(image\\w+)\" to ", RegexOption.MULTILINE).findAll(Files.readString(module.resolve("ci/image-run.gradle.kts"))).map { it.groupValues[1] }.toSet()
    same(registered - named, setOf("imageStandIn", "imageNothing", "imageQueueClose"))
    // The question about all tables stands in a script of its own, and the plan comes after it.
    same(named - registered, setOf("matrixCheck"))
    check("tasks.register<SuiteRun>(\"matrixCheck\")" in Files.readString(module.resolve("gradle/matrix.gradle.kts")))
    check(image.jobs.single { it.name == "plan" }.steps.mapNotNull { it["run"] as? String }.let { runs -> runs.indexOfFirst { "matrixCheck" in it } in 0 until runs.indexOfFirst { "imagePlan" in it } })

    for (bad in listOf("a: 1\na: 2\n", "a:\n  b: 1\n    c: 2\n", "a: {b: 1}\n", "a: \"x\n", "a: b # c\n", "a: [b, {c}]\n", "a:\n", "- a: 1\n   b: 2\n", "a: &x 1\n")) refused("workflow") { Yaml.read(bad) }
    val scope = Scope(mapOf("a" to jsonOf(mapOf("b" to "x", "none" to ""))), mapOf("success" to false, "always" to true, "cancelled" to false, "failure" to true))
    for ((text, value) in listOf("a.b == 'x'" to true, "a.b != 'x' || a.b" to true, "!cancelled() && (a.none || a.b == 'y')" to false, "a.gone" to false, "always() && !a.none" to true,
        "a.none && fromJSON(a.none).x" to false, "a.none && fromJSON(a.none).x || a.b" to true, "fromJSON(format('[\"{0}\"]', a.b))" to true)) same(Expression.truth(Expression.eval(text, scope)), value)
    same(Expression.holds("a.b == 'x'", scope) to Expression.holds("always() && a.b == 'x'", scope), false to true)
    for (bad in listOf("b.c", "a.b ==", "(a.b", "a.b a.b", "hashFiles('x')", "a.b && fromJSON(a.none)")) check(runCatching { Expression.eval(bad, scope) }.isFailure) { "accepted $bad" }
}

// The whole graph below. bash and step.sh are the real ones, only Gradle is a small program that calls the same job at once.
private val small by lazy { (listOf("g0111-v1.3.38") + stocks("g0082").map { "g0082-$it" } + listOf("g0155-v1.1.78", "g0130-v6.16.24")).associateWith(everything::getValue) }
private val stub by lazy {
    val home = place("stub-gradle")
    val file = Files.createDirectory(home.resolve("bin")).resolve("gradle")
    Files.writeString(file, "#!/bin/sh\nexec \"\$JAVA_HOME/bin/java\" -Xmx128m -XX:TieredStopAtLevel=1 -cp '$classpath' org.lumen.tracks.imagerun.GradleStandInKt \"\$@\"\n")
    file.toFile().setExecutable(true)
    home
}
/** Three hosts with room. If a job waits for some all the same, the log of the test says so at once and not only after the half hour of image.yml. */
private fun hosts(root: Path, given: Path, from: Path = source, spoil: (String, Path) -> Unit = { _, _ -> }) =
    LocalRunner(from, root, stub, given, 3, say = { if ("IMAGE ROOM waits" in it) println(it) }, spoil = spoil)
private fun graph(name: String, start: LocalStart, given: Path = LocalRunner.neutralInputs(place("$name-inputs"), small), root: Path = place(name), spoil: (String, Path) -> Unit = { _, _ -> }) =
    hosts(root, given, spoil = spoil).start(start, REVISION)
private fun LocalRunner.Ran.states(vararg states: Pair<String, String>) = results.filterValues { it != "skipped" }.let { seen -> check(seen == states.toMap()) { "seen $seen, expected ${states.toMap()}, ${log.takeLast(12)}" } }
private fun LocalRunner.Ran.good() = states(*results.keys.map { it to "success" }.toTypedArray())
private fun LocalRunner.Ran.said(text: String) = check(log.any { text in it }) { "\"$text\" not in ${log.takeLast(12)}" }

private fun graphCheck() {
    val ran = graph("graph-check", LocalStart(mapOf("target" to "all"), 1))
    ran.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    ran.said("IMAGE NOTHING to do in this step")
    ran.said("IMAGE CHECK PASS images=${small.size} published=nothing")
    same(ran.hosts.filterKeys { it.startsWith("image ") }.values.toSet(), setOf("r_1", "r_2", "r_3"))
    // Nothing large stays behind on a host, and no place is held there.
    for (host in listOf("r_1", "r_2", "r_3").map(work.resolve("graph-check")::resolve)) {
        check(listOf("images", "tmp").none { Files.exists(host.resolve("checkout/image-plan/build/$it")) }) { "trees are left on $host" }
        same(Files.list(host.resolve("state/room")).use { all -> all.map { "${it.fileName}" }.toList() }, listOf(".lock"))
    }
    // GitHub gets the records alone. The images are in the store of these hosts, each one under its digest.
    val large = filesOf(ran.artifacts).filterValues { Files.size(it) > 100_000 || "${it.fileName}" == IMAGE_FILE }.keys
    check(large.isEmpty()) { "too large for an artifact: $large" }
    val made = Table.read("imageaccepted-v1", ran.artifacts.resolve("accepted/accepted.tsv")).all("image", 3).map { it[1] }.toSet()
    same(Files.list(work.resolve("graph-check/store")).use { all -> all.map { "${it.fileName}" }.toList() }.filter { it.endsWith(".img") }.map { it.removeSuffix(".img") }.toSet(), made)
}

/** The checkout is the input: the tasks of the root build make the packages and the image. */
private fun graphCheckout() {
    val own = LocalRunner(source, place("graph-checkout"), stub, null, 3, REHEARSED).start(LocalStart(mapOf("models" to "g0111 g0155", "stock" to "all"), 1), REVISION)
    own.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    val all = stocks("g0111").size + stocks("g0155").size
    own.said("IMAGE CHECK PASS images=$all published=nothing")
    check(own.log.none { "imageCommon" in it } && own.log.count { "IMAGE COMMON " in it } == 2) // one record for each ABI
    same(own.results.filterValues { it == "skipped" }.keys, setOf("ask", "lumen"))
    // A package that is made in another way than in the common part is found where the image was made.
    val other = LocalRunner(source, place("graph-other"), stub, null, 2, REHEARSED) { job, artifacts ->
        if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}")) { row -> row.groupValues[1] + "00000000" }) }
    }.start(LocalStart(mapOf("target" to "g0111", "stock" to "v1.3.38"), 1), REVISION)
    other.states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    other.said("packages differ from the common part")
}
private val REHEARSED = mapOf("LUMEN_IMAGE_REHEARSAL" to "yes")

/** One image fails. The button of GitHub makes it again in the same run, and the field repeat does it in a new one. The good images are not made twice. */
private fun graphRepeat() {
    val root = place("graph-repeat")
    val given = LocalRunner.neutralInputs(place("graph-repeat-inputs"), small)
    val lost = "g0155-v1.1.78"
    var broken = true
    val run = hosts(root, given, spoil = { job, artifacts -> if (job == "image" && broken) LocalRunner.wipe(artifacts.resolve("image-$lost")) }).images(LocalStart(mapOf("target" to "all"), 1), REVISION)
    run.upTo(null).states("plan" to "success", "common" to "success", "image" to "success", "report" to "failure")
    val next = graph("", LocalStart(mapOf("repeat" to "9001"), 2), given, root)
    next.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    same(next.hosts.keys.filter { it.startsWith("image ") }.map { it.split(' ')[1] }, listOf(lost))
    same(Table.read("imageresults-v1", next.artifacts.resolve("results/results.tsv")).all("result", 3).map { it.take(2) }, listOf(listOf(lost, "PASS")))
    broken = false
    val after = graph("", LocalStart(mapOf("repeat" to "9002"), 3), given, root)
    after.said("the earlier run has made every image of its plan")
    // A job that failed goes on from what the good ones have left.
    val spoiled = place("graph-again")
    var full = true
    val again = hosts(spoiled, LocalRunner.neutralInputs(place("graph-again-inputs"), small), spoil = { job, artifacts -> if (job == "common" && full) Files.move(artifacts.resolve("common"), spoiled.resolve("away")) }).images(LocalStart(mapOf("target" to "g0111", "stock" to "v1.3.38"), 1), REVISION)
    again.upTo(null).states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    full = false
    Files.move(spoiled.resolve("away"), spoiled.resolve("artifacts-1/common"))
    again.again().states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
}

private fun graphRefused() {
    for ((form, reason) in listOf(emptyMap<String, String>() to "choose a model, a family, a brand or all", mapOf("target" to "g0153") to "on hold",
        mapOf("target" to "g0058", "kind" to "beta") to "outside of the betas", mapOf("target" to "g0111", "stock" to "v1") to "not declared for g0111")) {
        val ran = graph("graph-refused-${reason.hashCode()}", LocalStart(form, 1))
        ran.states("plan" to "failure")
        ran.said(reason)
        // The person who pressed the button reads the reason on the page of the run.
        check(reason in Files.readString(work.resolve("graph-refused-${reason.hashCode()}/r_1/summary-1.md")))
    }
    refused("target is not one of the words of the form") { graph("graph-word", LocalStart(mapOf("target" to "family-rs20,family-rs30"), 1)) }
}

/** The button of the public repository: the form is asked first, the owner lets it go, and the form of the private repository gets the same fields. */
private fun graphButton() {
    val root = place("graph-button")
    val host = hosts(root, LocalRunner.neutralInputs(place("graph-button-inputs"), small))
    val asked = mapOf("models" to "g0082", "kind" to "beta")
    val ran = host.start(LocalStart(asked, 1, button = true), REVISION)
    ran.states("ask" to "success", "lumen" to "success")
    same(ran.results.filterValues { it == "skipped" }.keys, setOf("plan", "common", "image", "report")) // nothing is built on a runner of GitHub
    for (said in listOf("IMAGE PLAN kind=beta images=", "IMAGE ASK beta ")) ran.said("$said${stocks("g0082").size}")
    // What comes back to the public page names no computer, and the private one does.
    val page = Files.readString(root.resolve("artifacts-2/public/public.md"))
    check("| g0082-v6.15.58 | built |" in page && "start `release` in the public repository with the word `9002." in page && "r_1" !in page) { page }
    check(Regex("\\| r_[123] \\|").containsMatchIn(Files.readString(root.resolve(ran.hosts.getValue("ask")).resolveSibling("r_1/summary-2.md"))))
    // A form that cannot be done asks nobody for an approval. One that only our computers can refuse comes back with its reason.
    val wrong = host.start(LocalStart(mapOf("models" to "g9999"), 3, button = true), REVISION)
    wrong.states("ask" to "failure")
    val held = host.start(LocalStart(mapOf("target" to "g0153"), 4, button = true), REVISION)
    held.states("ask" to "success", "lumen" to "failure")
    check("on hold" in Files.readString(root.resolve("artifacts-5/public/public.md")))
    // What an earlier run has not finished is known there alone, and so is whether it left something open.
    val again = host.start(LocalStart(mapOf("repeat" to "9002"), 6, button = true), REVISION)
    again.states("ask" to "success", "lumen" to "failure")
    check("the earlier run has made every image of its plan" in Files.readString(root.resolve("artifacts-7/public/public.md")))
}

private val good = (listOf("ask") + Approval.STAGES).map { it to "success" }.toTypedArray()

private fun graphRelease() {
    val root = place("graph-release")
    val host = hosts(root, LocalRunner.neutralInputs(place("graph-release-inputs"), small))
    val beta = mapOf("target" to "g0082", "kind" to "beta")
    fun images(number: Long, form: Map<String, String> = beta) = host.start(LocalStart(form, number), REVISION).also { it.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success") }
    images(1)
    // Nobody lets it go, or only the first stage. Nothing starts on the computers of the project, and no place in the queue is taken.
    host.start(LocalRelease(1, emptyList()), REVISION).run { states("ask" to "success", "sign" to "failure"); said("waits for the approval of lumen-sign") }
    host.start(LocalRelease(1, listOf("sign")), REVISION).run { states("ask" to "success", "sign" to "success", "release" to "failure"); said("waits for the approval of lumen-release") }
    check(Files.notExists(root.resolve("lumen-infra-publish")))
    // It goes on later where it stood still, and a stage before the first one has to be done for the same images.
    host.start(LocalRelease(1, from = "ota"), REVISION).run { states("ask" to "success", "ota" to "failure"); said("the stage release was not done for these images") }
    val out = host.start(LocalRelease(1, from = "release"), REVISION)
    out.states("ask" to "success", "release" to "success", "ota" to "success", "live-catalogue" to "success")
    out.said("IMAGE APPROVED ota by ${LocalRunner.OWNER.login}")
    out.said("IMAGE FORESEEN g0082 beta g0082-beta1 code=1 WAITING")
    out.said("IMAGE OTA g0082 beta g0082-beta1 code=1 CONFIRMED rehearsal only")
    out.said("IMAGE CATALOG g0082 ${live("g0082").first.map { "OfferBeta" }}")
    host.start(LocalRelease(1), REVISION).said("the images of start 1 are published already")
    // The one task behind the approval asks again, whoever has started it and whatever he says.
    fun stage(asked: LocalStage) = host.start(asked, REVISION).also { it.states("stage" to "failure") }
    images(2)
    stage(LocalStage(2, "sign", 1, approved = false)).said("nobody has approved lumen-sign")
    host.start(LocalStage(2, "sign", 2), REVISION).states("stage" to "success")
    stage(LocalStage(2, "sign", 2)).said("this approval of lumen-sign was used already")
    stage(LocalStage(2, "sign", 3, attempt = 2)).said("a stage is not repeated: it needs a new approval")
    stage(LocalStage(2, "sign", 4, word = "9002.${"0".repeat(40)}")).said("the approval is for other images")
    // One stock alone is refused: Live would show two betas for the model.
    images(3, beta + ("stock" to "v6.15.58"))
    host.start(LocalRelease(3), REVISION).run { states("ask" to "success", "sign" to "success", "release" to "failure"); said("choose stock all") }
    // Older images that come in after newer ones are late.
    images(4)
    host.start(LocalRelease(4), REVISION).run { states(*good); said("g0082-beta2 code=2 CONFIRMED") }
    host.start(LocalRelease(2, from = "release"), REVISION).said("a later form of g0082 came first, start 4")
    // The image of the one model with ext4 has another name, which the image job and the gate before the signature have to agree about. No release of it is
    // open in the reviewed sources, so a copy of them admits its Stable.
    val admitting = place("graph-ext4-source")
    for (name in sourcesOf(source)) Files.copy(source.resolve(name), admitting.resolve(name).also { Files.createDirectories(it.parent) })
    Files.writeString(admitting.resolve("image-plan/ci/stable-admitted.tsv"), "model\tstock\tdecision\ng0058\tv1.8.127\tadmitted\n")
    val stable = LocalStart(mapOf("target" to "g0058", "stock" to "v1.8.127", "kind" to "stable", "version" to "1.0.10"), 1)
    val ext4 = hosts(place("graph-ext4"), LocalRunner.neutralInputs(place("graph-ext4-inputs"), mapOf("g0058-v1.8.127" to "arm32"),
        listOf(release("g0058-beta1", "g0058-v1.8.127", "beta", "1", "1"))), from = admitting)
    ext4.start(stable, REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    ext4.start(LocalRelease(1), REVISION).states(*good)
}

/** A publication of one model whose result nobody knows, and a later release that is ready behind it. */
private fun graphOverlap() {
    val root = place("graph-overlap")
    val given = LocalRunner.neutralInputs(place("graph-overlap-inputs"), small)
    val host = hosts(root, given)
    for (number in 1L..2L) host.start(LocalStart(mapOf("target" to "g0082", "kind" to "beta"), number), REVISION)
    host.start(LocalRelease(1, listOf("sign", "release")), REVISION)
    val state = root.resolve("lumen-infra-publish/state")
    val open = HostState(state, NeutralInputs(given, emptyMap()))
    val stocks = stocks("g0082").let { all -> live("g0082").first.let { shown -> all.filter { it in shown } } }
    OtaQueue.change(open, "g0082") { it.enqueue(1, sha(1), Kind.BETA, null, LIVE, stocks, emptyList()).start(1) }
    val two = host.start(LocalRelease(2), REVISION)
    two.states(*good)
    two.said("IMAGE OTA g0082 beta g0082-beta2 code=2 READY, it goes out after start 1")
    two.said("IMAGE CATALOG the catalogue of g0082 stays as it is, start 2 is not published yet")
    check(Files.notExists(state.resolve("publications")) && Files.notExists(state.resolve("catalog/catalog.tsv"))) { "the second release passed the first" }
    check("it goes out after start 1" in Files.readString(root.resolve("artifacts-stage-5/public/public.md")))
    // A person has looked, and what waits behind it goes on at once.
    val said = mutableListOf<String>()
    val env = mapOf("LUMEN_IMAGE_INPUTS" to "$given", "LUMEN_IMAGE_STATE" to "$state")
    ImageJob(module, place("graph-overlap-work"), mapOf("imageModel" to "g0082", "imageTicket" to "1", "imageLooked" to "nothing-published"), env, { said += it }).run("imageQueueClose")
    check("IMAGE OTA g0082 beta g0082-beta2 code=2 CONFIRMED rehearsal only" in said) { "$said" }
    same(Files.readAllLines(state.resolve("catalog/catalog.tsv")).filter { it.startsWith("beta") }.map { it.split('\t')[3] }.toSet(), setOf("2"))
}

/** One model of a start is at its last beta and the other one is not. Then its number is raised by the form, twice. */
private fun graphRaised() {
    val root = place("graph-raised")
    val given = LocalRunner.neutralInputs(place("graph-raised-inputs"), small, listOf(release("z9x-1.1.0-beta49", "g0082-v6.15.58", "beta", "1.1.0-beta49", "1010049"), release("x50-1.0.10-beta3", "g0111-v1.3.38", "beta", "1.0.10-beta3", "1001003")))
    val host = hosts(root, given)
    fun start(number: Long, vararg form: Pair<String, String>) = host.start(LocalStart(mapOf("kind" to "beta", *form), number), REVISION)
    val both = start(1, "target" to "brand-xgimi", "delivery" to "ota")
    both.said("IMAGE LEFT OUT g0082-v6.15.58: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1")
    host.start(LocalRelease(1, listOf("sign", "release", "ota")), REVISION).said("IMAGE OTA g0111 beta g0111-1.0.10-beta4 code=1001004 CONFIRMED rehearsal only")
    val stopped = start(2, "target" to "g0082")
    stopped.states("plan" to "failure")
    check("$RAISE 1.1.1" in Files.readString(root.resolve("r_1/summary-2.md")))
    for ((number, name, code) in listOf(Triple(3L, "g0082-1.1.1-beta1", 1010101), Triple(4L, "g0082-1.1.1-beta2", 1010102))) {
        start(number, "target" to "g0082", "version" to "1.1.1")
        val out = host.start(LocalRelease(number), REVISION)
        out.states(*good)
        out.said("IMAGE OTA g0082 beta $name code=$code CONFIRMED rehearsal only")
        out.said("IMAGE CATALOG g0082 ${live("g0082").first.map { "OfferBeta" }}")
        same(Files.readAllLines(root.resolve("lumen-infra-publish/state/catalog/catalog.tsv")).filter { it.startsWith("beta\tg0082\t") }.map { it.split('\t')[3] }.toSet(), setOf("$code"))
    }
}

/** What GitHub has to say about the public run before a stage goes on, each way with its refusal. */
private fun approvals() {
    val accepted = Files.writeString(work.resolve("approved.tsv"), "neutral\n")
    val word = Approval.word("9001", accepted)
    check(word.matches(Regex("9001\\.[0-9a-f]{40}")) && "release $word".length < 70) { "GitHub may cut the title: $word" }
    var number = 0
    fun by(env: Map<String, String> = emptyMap(), stage: String = "sign", approved: Boolean = true, now: Instant = Instant.now(), damage: (Path) -> Unit = {}, change: (com.google.gson.JsonObject) -> Unit = {}): String {
        val answers = LocalRunner.answers(place("approval-${number++}"), LocalStage(1, "sign", 7, approved), REVISION, word, change).also(damage)
        return Approval(mapOf("LUMEN_APPROVAL" to "7", "LUMEN_APPROVAL_PLACE" to "$answers") + env, listOf(LocalRunner.OWNER, Approver("Second", 2))) { now }.by(stage, "9001", accepted)
    }
    fun set(name: String, value: Any) = { run: com.google.gson.JsonObject -> run.add(name, com.google.gson.Gson().toJsonTree(value)) }
    fun answer(name: String, text: String) = { place: Path -> Files.writeString(place.resolve(name), text); Unit }
    fun review(login: String, state: String = "approved", place: String = "lumen-sign", id: Long = if (login == LocalRunner.OWNER.login) LocalRunner.OWNER.id else 2) = """{"state":"$state","environments":[{"name":"$place"}],"user":{"login":"$login","id":$id}}"""
    same(by(), LocalRunner.OWNER.login)
    same(by(change = set("conclusion", "failure")), LocalRunner.OWNER.login) // the job that let it go may have no token, and then a person starts the stage
    same(by(damage = answer("reviews.json", "[${review("SECOND")}]")), "Second")
    refused("GitHub has answered about another run") { by(mapOf("LUMEN_APPROVAL" to "8")) }
    refused("nobody has asked GitHub") { by(mapOf("LUMEN_APPROVAL_PLACE" to "")) }
    refused("nobody has approved lumen-ota") { by(stage = "ota") }
    refused("nobody has approved lumen-sign") { by(approved = false) }
    val fork = mapOf("full_name" to "somebody/lumen-os")
    for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("repository", fork, "from another repository"), Triple("head_repository", fork, "from another repository"),
        Triple("path", ".github/workflows/image.yml", "of another workflow"), Triple("event", "push", "no start of release by hand on main"), Triple("head_branch", "other", "no start of release by hand on main"),
        Triple("run_attempt", 2, "a repeated run"), Triple("conclusion", "cancelled", "has ended with cancelled"), Triple("conclusion", "success", "has ended with success"),
        Triple("display_title", "release 9001.${"0".repeat(40)}", "for other images"), Triple("display_title", "release 9002.${word.substringAfter('.')}", "for other images"),
        Triple("display_title", "release $word and more", "for other images"), Triple("run_started_at", "soon", "does not say when"))) refused(reason) { by(change = set(name, value)) }
    refused("older than 24 hours") { by(now = Instant.now().plus(Duration.ofHours(25))) }
    refused("older than 24 hours") { by(now = Instant.now().minus(Duration.ofHours(1))) } // a clock that is far behind
    for (text in listOf("""{"status":"diverged","merge_base_commit":{"sha":"$REVISION"}}""", """{"status":"ahead","merge_base_commit":{"sha":"${REVISION.reversed()}"}}""", """{"message":"Not Found"}""", "[]"))
        refused("the commit of the approval is not on main") { by(damage = answer("main.json", text)) }
    for (reviews in listOf("[]", "[${review(LocalRunner.OWNER.login, place = "lumen-build")}]", """{"message":"Not Found"}""")) refused("nobody has approved lumen-sign") { by(damage = answer("reviews.json", reviews)) }
    refused("lumen-sign was refused") { by(damage = answer("reviews.json", "[${review(LocalRunner.OWNER.login)},${review(LocalRunner.OWNER.login, "rejected")}]")) }
    for (other in listOf(review("somebody", id = 9), review(LocalRunner.OWNER.login, id = 9), review("somebody", id = LocalRunner.OWNER.id))) refused("approved by nobody who may do that") { by(damage = answer("reviews.json", "[$other]")) }
    refused("cannot be read: run.json") { by(damage = answer("run.json", "<html>")) }
    refused("cannot be read: reviews.json") { by(damage = { Files.delete(it.resolve("reviews.json")) }) }
    // Once for a stage. Another stage of the same run has an approval of its own.
    val state = HostState(place("approval-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, inputs("approval-inputs", mapOf("g0111-v1.3.38" to "arm64")))
    fun use(stage: String, run: String = "7") = Approval(mapOf("LUMEN_APPROVAL" to run)).use(stage, state)
    use("sign"); use("release"); use("sign", "8")
    refused("this approval of lumen-sign was used already") { use("sign") }
    refused("LUMEN_APPROVAL is the number of a run") { use("sign", "../7") }
    // What may stand on a public page.
    same(publicText("made on r_12, for ur_1\n"), "made on a computer, for ur_1\n")
    for (secret in listOf("see /home" + "/me/x", "at 192.168" + ".8.1")) check(publicText("one\n$secret\n").let { secret !in it && "It is in the private run" in it })
}

/** A program in the place of curl that answers as GitHub does out of the files in FAKE, and writes down there what it was asked. */
private fun fakeCurl(root: Path): Path {
    val fake = Files.createDirectory(root.resolve("bin"))
    Files.writeString(fake.resolve("curl"), """
        #!/usr/bin/bash
        address=; out=; words=()
        while [[ ${'$'}# -gt 0 ]]; do case ${'$'}1 in --output) out=${'$'}2; shift ;; --data) echo "${'$'}2" >> "${'$'}FAKE/data"; shift ;; --header) [[ ${'$'}2 == @- ]] && head -n 1 > "${'$'}FAKE/header"; shift ;; --max-time|--retry|--request) shift ;; http*) address=${'$'}1 ;; esac; words+=("${'$'}1"); shift; done
        echo "${'$'}address ${'$'}{words[*]}" >> "${'$'}FAKE/asked"
        answer() { if [[ -n ${'$'}out ]]; then cp "${'$'}FAKE/${'$'}1" "${'$'}out"; else cat "${'$'}FAKE/${'$'}1"; fi; }
        case ${'$'}address in
          */runs/1/approvals|*/runs/7/approvals*) answer reviews ;;
          */actions/runs/9001) answer made ;;
          */actions/runs/7) answer run ;;
          */compare/*...main*) answer main ;;
          */workflows/stage.yml/runs*) answer stages ;;
          */dispatches) if [[ -e ${'$'}FAKE/refuse ]]; then echo '{"message":"Bad credentials"}'; exit 22; fi; echo '{"workflow_run_id":42,"run_url":"x","html_url":"y"}' ;;
          */runs/42) if [[ -e ${'$'}FAKE/once ]]; then printf '{"status":"completed","conclusion":"%s"}' "${'$'}(cat "${'$'}FAKE/end")"; else touch "${'$'}FAKE/once"; echo '{"status":"in_progress","conclusion":null}'; fi ;;
          */runs/42/artifacts*) echo '{"artifacts":[{"id":5}]}' ;;
          */artifacts/5/zip) cp "${'$'}FAKE/zip" "${'$'}out" ;;
          *) exit 22 ;;
        esac
    """.trimIndent().trim() + "\n")
    fake.resolve("curl").toFile().setExecutable(true)
    return fake
}

/** One script of ci/ behind [fake], with the exit and everything that it said. */
private fun script(fake: Path, here: Path, env: Map<String, String>, vararg words: String): Pair<Int, String> {
    val process = ProcessBuilder(listOf("/usr/bin/bash", "${module.resolve("ci/${words[0]}")}") + words.drop(1)).redirectErrorStream(true)
    process.environment().run { clear(); putAll(mapOf("PATH" to "$fake:/usr/bin:/bin", "FAKE" to "$here", "GITHUB_API_URL" to "https://api.github.com", "GITHUB_SERVER_URL" to "https://github.com", "RUNNER_TEMP" to "$here") + env) }
    val run = process.start()
    val text = run.inputStream.bufferedReader().readText()
    return run.waitFor() to text
}

/** The scripts that ask GitHub about a release: which run made the images, what the approval is, and which stages were done. And the one that hands downloads on. */
private fun scripts() {
    val root = place("scripts")
    val fake = fakeCurl(root)
    var number = 0
    val word = "9001.${"ab".repeat(20)}"
    val private = "Project-Lumen-OS/lumen-infra"
    fun ask(files: Map<String, String>, env: Map<String, String>, vararg words: String): Triple<Int, String, Path> {
        val here = Files.createDirectory(root.resolve("run-${number++}"))
        for ((name, text) in files) Files.writeString(here.resolve(name), text)
        return script(fake, here, mapOf("TOKEN" to "neutral", "GITHUB_REPOSITORY" to private, "IMAGES" to word, "GITHUB_OUTPUT" to "${here.resolve("output")}", "GITHUB_ENV" to "${here.resolve("env")}") + env, *words).let { (exit, text) -> Triple(exit, text, here) }
    }
    val own = mapOf("full_name" to private)
    val call = mapOf("path" to "${ImageCaller.PUBLIC}/$JOBS@main", "sha" to REVISION, "ref" to "refs/heads/main")
    val made = mapOf("id" to 9001, "repository" to own, "head_repository" to own, "path" to ".github/workflows/image.yml", "event" to "workflow_dispatch", "head_branch" to "main", "status" to "completed", "conclusion" to "success", "referenced_workflows" to listOf(call))
    fun json(value: Any) = com.google.gson.Gson().toJson(value)
    ask(mapOf("made" to json(made)), emptyMap(), "made.sh").let { (exit, text, _) -> check(exit == 0) { text } }
    for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("id", 9002, "another run"), Triple("repository", mapOf("full_name" to "a/b"), "another repository"), Triple("path", ".github/workflows/other.yml", "another workflow than image.yml"),
        Triple("event", "push", "no start by hand"), Triple("head_branch", "other", "not from main"), Triple("conclusion", "failure", "did not end well"), Triple("status", "in_progress", "did not end well"),
        Triple("referenced_workflows", emptyList<Any>(), "did not call image.yml"), Triple("referenced_workflows", listOf(call + ("ref" to "refs/heads/other")), "did not call image.yml"),
        Triple("referenced_workflows", listOf(call + ("path" to "somebody/lumen-os/$JOBS@main")), "did not call image.yml"))) {
        val (exit, text, _) = ask(mapOf("made" to json(made + (name to value))), emptyMap(), "made.sh")
        check(exit == 1 && reason in text) { "$name $value: $exit $text" }
    }
    // The approval is asked in the public repository, whatever repository this one is.
    val answers = mapOf("run" to json(mapOf("id" to 7, "head_sha" to REVISION)), "reviews" to "[]", "main" to "{}")
    ask(answers, mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").let { (exit, text, here) ->
        check(exit == 0 && Files.readString(here.resolve("env")).trim() == "LUMEN_APPROVAL_PLACE=${here.resolve("approval")}") { text }
        same(filesOf(here.resolve("approval")).keys, setOf("run.json", "reviews.json", "main.json"))
        check(Files.readAllLines(here.resolve("asked")).all { it.startsWith("https://api.github.com/repos/${ImageCaller.PUBLIC}/") })
    }
    check(ask(answers + ("run" to """{"id":7,"head_sha":"x...y"}"""), mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").first != 0)
    check(ask(answers, mapOf("LUMEN_APPROVAL" to "7/../8"), "approval.sh").first != 0)
    // Only a run that ended well, with the whole title.
    val stage = made + mapOf("path" to ".github/workflows/stage.yml", "run_attempt" to 1, "referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@$REVISION", "sha" to REVISION)))
    fun stages(vararg runs: Map<String, Any>) = mapOf("stages" to json(mapOf("workflow_runs" to runs.map { stage + it })))
    fun run(id: Int, title: String) = mapOf<String, Any>("id" to id, "display_title" to title)
    val done = stages(run(5, "sign $word"), run(4, "release $word"), run(3, "sign $word"))
    fun output(files: Map<String, String>, stage: String, commit: String = REVISION) = ask(files, mapOf("LUMEN_STAGE" to stage, "COMMIT" to commit), "before.sh").let { (exit, text, here) -> if (exit == 0) here.resolve("output").let { if (Files.exists(it)) Files.readString(it) else "" } else text }
    same(listOf("sign", "release", "ota", "live-catalogue").map { output(done, it) }, listOf("", "signed=5\n", "signed=5\nreleased=4\n", "signed=5\nreleased=4\n"))
    // The title alone is no stage: whatever else GitHub says about that run has to be right too, and the same commit has judged there.
    val sign = run(5, "sign $word")
    for (other in listOf(null, run(5, "sign ${word}c"), run(5, "sign 9001.${"cd".repeat(20)}"), sign + ("conclusion" to "failure"), sign + ("status" to "in_progress"), sign + ("run_attempt" to 2), sign + ("event" to "push"), sign + ("head_branch" to "other"),
        sign + ("path" to ".github/workflows/other.yml"), sign + ("repository" to mapOf("full_name" to "a/b")), sign + ("head_repository" to mapOf("full_name" to "a/b")), sign + ("referenced_workflows" to emptyList<Any>()),
        sign + ("referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@main", "sha" to REVISION))), sign + ("referenced_workflows" to listOf(mapOf("path" to "somebody/lumen-os/$STAGE@$REVISION", "sha" to REVISION)))))
        check("the stage sign was not done for these images" in output(if (other == null) stages() else stages(other), "release")) { "$other" }
    check("by the rules of ${REVISION.reversed()}" in output(done, "release", REVISION.reversed()))
    check("no such stage" in output(done, "everything"))
    // A stage of a release takes nothing that another job has written, whatever the computer offers. Every other job does.
    val gradle = Files.createDirectories(root.resolve("gradle/bin")).resolve("gradle").also { Files.writeString(it, "#!/usr/bin/bash\nenv; echo \"CALL $*\"\n"); it.toFile().setExecutable(true) }
    val offers = mapOf("LUMEN_SEED" to "$root", "LUMEN_SHARED_CACHE" to "/shared", "LUMEN_SHARED_CACHE_PUSH" to "yes", "LUMEN_BUILD_CACHE" to "/kept", "LUMEN_GRADLE_USER_HOME" to "${root.resolve("home")}")
    fun step(task: String) = ask(emptyMap(), offers + mapOf("LUMEN_GRADLE_HOME" to "${gradle.parent.parent}", "JAVA_HOME" to System.getProperty("java.home"), "LUMEN_REVISION" to REVISION), "step.sh", task).let { (exit, text, _) -> check(exit == 0) { text }; text.lines() }
    step(":image-plan:imageStage").let { said ->
        check(offers.keys.none { name -> said.any { it.startsWith("$name=") } } && said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it } && "--no-build-cache" in said.last { it.startsWith("CALL ") }) { "$said" }
    }
    step(":image-plan:imagePlan").let { said -> check(offers.all { (name, value) -> "$name=$value" in said } && "--build-cache" in said.last { it.startsWith("CALL ") }) { "$said" } }
    // One home gives its downloads, another empty one gets them. What a job has left beside them, such as a script for every build, does not go along.
    val (giver, taker, seed) = listOf("giver", "taker", "seed").map { Files.createDirectory(root.resolve(it)) }
    for (name in listOf("caches/modules-2/files/a.jar", "caches/modules-2/modules-2.lock", "caches/build-cache-1/x", "wrapper/dists/gradle/ok", "init.d/evil.gradle", "gradle.properties")) giver.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "x") }
    fun seed(what: String, home: Path) = ask(emptyMap(), mapOf("LUMEN_SEED" to "$seed", "GRADLE_USER_HOME" to "$home"), "seed.sh", what).let { (exit, text, _) -> check(exit == 0) { text } }
    seed("keep", giver); seed("give", taker)
    same(filesOf(taker).keys, setOf("caches/modules-2/files/a.jar", "wrapper/dists/gradle/ok"))
    same(Files.list(seed).use { all -> all.map { Files.getPosixFilePermissions(it).size to "${it.fileName}".endsWith(".tar") }.toList() }, listOf(4 to true))
}

/** The script that has the token. */
private fun token() {
    val root = place("token")
    val fake = fakeCurl(root)
    val neutral = "neutral-token"
    var number = 0
    class Said(val exit: Int, val text: String, val page: String, val asked: String, val data: String, val header: String)
    fun ask(reviews: String, end: String = "success", refuse: Boolean = false, token: String = neutral, vararg words: String): Said {
        val here = Files.createDirectory(root.resolve("run-${number++}"))
        fun file(name: String) = here.resolve(name)
        Files.writeString(file("reviews"), reviews)
        Files.writeString(file("end"), end)
        if (refuse) Files.createFile(file("refuse"))
        java.util.zip.ZipOutputStream(Files.newOutputStream(file("zip"))).use { it.putNextEntry(java.util.zip.ZipEntry("public.md")); it.write("| neutral |\n".toByteArray()); it.closeEntry() }
        val (exit, text) = script(fake, here, mapOf("GITHUB_REPOSITORY" to ImageCaller.PUBLIC, "GITHUB_RUN_ID" to "1", "GITHUB_STEP_SUMMARY" to "${file("page")}", "LUMEN_INFRA_TOKEN" to token, "LUMEN_START" to """{"models":"g0111"}""", "LUMEN_POLL" to "0"), "lumen.sh", *words)
        fun read(name: String) = file(name).let { if (Files.exists(it)) Files.readString(it) else "" }
        return Said(exit, text, read("page"), read("asked"), read("data"), read("header"))
    }
    val yes = """[{"state":"approved","environments":[{"name":"lumen-build"}],"user":{"login":"owner"}}]"""
    val good = ask(yes, words = arrayOf("image.yml", "lumen-build"))
    check(good.exit == 0 && "| neutral |" in good.page && "actions/runs/42" in good.page) { good.text + good.asked }
    same(good.data.trim(), """{"ref":"main","inputs":{"models":"g0111"}}""")
    same(good.header.trim(), "Authorization: Bearer $neutral")
    check("workflows/image.yml/dispatches" in good.asked && good.asked.lines().count { "dispatches" in it } == 1 && "/lumen-infra/" in good.asked)
    val stage = ask(yes.replace("lumen-build", "lumen-sign"), "failure", words = arrayOf("stage.yml", "lumen-sign", "images=9001.ab", "stage=sign", "approval=1"))
    check(stage.exit == 1 && "run 42 ended with failure" in stage.text && "| neutral |" in stage.page) { stage.text }
    same(stage.data.trim(), """{"ref":"main","inputs":{"images":"9001.ab","stage":"sign","approval":"1"}}""")
    // Without the secret, without a review, with a review of another environment and with a token that is over nothing starts, and one line says why.
    for ((said, reason) in listOf(ask(yes, token = "", words = arrayOf("image.yml", "lumen-build")) to "has no secret LUMEN_INFRA_TOKEN", ask("[]", words = arrayOf("image.yml", "lumen-build")) to "nobody has approved the environment lumen-build",
        ask(yes, words = arrayOf("stage.yml", "lumen-sign", "stage=sign")) to "nobody has approved the environment lumen-sign", ask(yes, refuse = true, words = arrayOf("image.yml", "lumen-build")) to "Bad credentials")) {
        check(said.exit == 1 && said.text.trim().lines().size == 1 && reason in said.text && "runs/42" !in said.asked) { "$reason: ${said.text}" }
    }
    for (said in listOf(good, stage)) check(listOf(said.text, said.page, said.asked, said.data).none { neutral in it }) { "the token is in a command line or on a page" }
}

/** The images of all hosts under their digests, on a clock and with a limit of the case. */
private fun store() {
    val root = place("store")
    var now = Instant.parse("2026-01-01T00:00:00Z")
    val store = ImageStore(root, 1) { now } // one MiB
    fun image(name: String, size: Int) = Files.write(work.resolve("store-$name"), ByteArray(size) { name.hashCode().toByte() }).let { it to look(it) }
    fun ImageStore.put(image: Pair<Path, Seen>, kind: Kind) = put(image.first, image.second, kind, "g0111-v1.3.38").also { now = now.plusSeconds(60) }
    fun has(image: Pair<Path, Seen>) = Files.exists(store.file(image.second.sha256))
    val (one, two, beta, large) = listOf(image("one", 400_000), image("two", 400_000), image("beta", 400_000), image("large", 2_000_000))
    check(store.put(one, Kind.CHECK) && store.put(two, Kind.CHECK) && store.put(two, Kind.CHECK) && has(one) && has(two))
    check(store.put(beta, Kind.BETA) && !has(one) && has(two)) { "the oldest check did not make room" }
    check(!store.put(large, Kind.BETA) && has(two)) { "what never fits took something away" }
    check(store.put(two, Kind.BETA) && !store.put(one, Kind.CHECK) && has(two) && has(beta)) { "a check took the place of a release" }
    now = now.plus(ImageStore.KEEP).plusSeconds(1)
    check(store.put(one, Kind.CHECK) && !has(beta) && has(two)) { "an old release did not make room" }
    // A damaged file is not taken for the image, and is put right by the next one.
    Files.writeString(store.file(two.second.sha256), "x")
    check(store.put(two, Kind.BETA) && look(store.file(two.second.sha256)) == two.second)
    same(Files.list(root).use { all -> all.filter { "${it.fileName}".startsWith(".") }.count() }, 0L)
    refused("not a digest") { store.file("../x") }
    // What a stopped job has left is cleaned without going through a link, wherever that leads to.
    val (kept, left) = place("wipe-kept") to place("wipe-left")
    Files.writeString(kept.resolve("source"), "x")
    for (link in listOf(left.resolve("inside"), Files.createDirectory(left.resolve("deep")).resolve("deeper"))) Files.createSymbolicLink(link, kept)
    val alone = Files.createSymbolicLink(work.resolve("wipe-link"), kept)
    for (root in listOf(left, alone)) LocalRunner.wipe(root)
    check(Files.exists(kept.resolve("source")) && Files.notExists(left) && !Files.isSymbolicLink(alone)) { "cleaning went through a link" }
}

/** What the computers say about themselves, on the clock of now. */
private fun hostsNow() {
    val pool = place("pool")
    fun host(id: String, minutes: Long, free: Long, slots: Int = 1, bases: String = "arm64,g0155") = Files.writeString(pool.resolve("$id.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\n$id\t${Instant.now().minusSeconds(minutes * 60).epochSecond}\t$slots\t60000\t400000\t$free\t$bases\n")
    fun seen() = CheckoutInputs(mapOf("LUMEN_IMAGE_POOL" to "$pool"), registry, emptyMap())
    refused("no computer of the pool has said anything for 15 minutes: none is listed") { seen().slots }
    host("r_1", 2, 90_000, slots = 2)
    host("r_2", 3, 9_000, bases = "-")
    host("r_3", 60, 300_000)
    same(seen().run { hosts.map { it.runner.id to it.bases } to slots }, listOf("r_1" to listOf("arm64", "g0155"), "r_2" to emptyList<String>()) to 2) // r_3 is off, and r_2 has no room
    Files.move(pool.resolve("r_2.tsv"), pool.resolve("r_4.tsv"))
    refused("the list of the computers has a damaged row") { seen().hosts }
    Files.delete(pool.resolve("r_4.tsv"))
    host("r_1", 60, 90_000)
    refused("no computer of the pool") { seen().hosts }
    // Alone, as in a fork, it is this computer.
    same(CheckoutInputs(mapOf("LUMEN_IMAGE_SLOTS" to "4"), registry, emptyMap()).hosts.map { it.runner.id to it.runner.slots }, listOf("r_1" to 4))
    for (env in listOf(emptyMap(), mapOf("LUMEN_IMAGE_RELEASES" to "${pool.resolve("releases.tsv")}"))) refused("nobody gave the list of the known releases") { CheckoutInputs(env, registry, emptyMap()).releases(registry, Kind.BETA) }
    same(CheckoutInputs(emptyMap(), registry, emptyMap()).releases(registry), emptyList())
}

/** One job after the other on one host, as a runner starts them: [real] with the checkout as the input, or with the neutral files of a rehearsal. */
private class OneHost(name: String, var real: Boolean, val target: String = "g0111", val stocks: List<String> = listOf("v1.3.38"), inputs: Map<String, String> = stocks.associate { "$target-$it" to "arm64" }) {
    val root = place(name)
    val given = LocalRunner.neutralInputs(Files.createDirectory(root.resolve("inputs")), inputs)
    val state: Path = Files.createDirectory(root.resolve("state"))
    val hand: Path = Files.createDirectory(root.resolve("handover"))
    val images: Path = Files.createDirectory(root.resolve("images"))
    val said = mutableListOf<String>()
    var approval = 0
    private var planner: Planner? = null
    /** The version that the registry allows for the real images here. */
    var version = "1.0.10-beta1"
    var free = NEUTRAL_HOST
    var plan = ""
    val planned get() = Planned(ImagePlan.read(hand.resolve("plan/plan.tsv"), plan), plan)

    init { if (!real) Files.createFile(state.resolve(NeutralInputs.MARK)) }

    /** What this computer gives its jobs. */
    private val own get() = if (real) checkoutEnv(given, emptyList()) else mapOf("LUMEN_IMAGE_INPUTS" to "$given")
    private val allowed get() = allowing(target, *stocks.map { "$it $version neutral" }.toTypedArray())
    /** One more release that went out. */
    fun known(row: String) = given.resolve("releases.tsv").let { Files.writeString(it, Files.readString(it) + row + "\n") }

    /** Takes an image of these bytes for each pair of the plan as accepted, and gives the first one. */
    fun accept(): Pair<Path, Seen> {
        val file = Files.writeString(root.resolve("accepted.img"), "x")
        Table("imageaccepted-v1", planned.head + planned.plan.images.map { listOf("image", it.pair.name, look(file).sha256, "${look(file).size}") }).write(hand.resolve("accepted/accepted.tsv"))
        return file to look(file)
    }

    fun job(command: String, vararg options: Pair<String, String>, form: String = "", number: Int = 1, more: Map<String, String> = emptyMap()) {
        val env = more + own + mapOf("LUMEN_IMAGE_STORE" to "$images", "LUMEN_IMAGE_STATE" to "$state", "LUMEN_IMAGE_RUNNER" to "r_1", "LUMEN_IMAGE_HANDOVER" to "$hand", "LUMEN_IMAGE_FORM" to form, "LUMEN_IMAGE_PLAN" to plan,
            "GITHUB_RUN_ID" to "77", "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "1", "LUMEN_REVISION" to REVISION)
        ImageJob(module, root.resolve("work"), options.toMap(), env, { said += it }, { planner ?: Planner.load(module.resolve("registry.toml")) }, { free }).run(command)
    }

    /** One stage with a new approval of the owner, the one of this [approval], or none. */
    fun stage(stage: String, approval: Int = this.approval + 1, approved: Boolean = true, word: String = Approval.word("77", hand.resolve("accepted/accepted.tsv"))) {
        this.approval = approval
        val answers = LocalRunner.answers(Files.createDirectories(root.resolve("approval")), LocalStage(1, stage, approval.toLong(), approved), REVISION, word)
        job("imageStage", more = mapOf("LUMEN_STAGE" to stage, "LUMEN_APPROVAL" to "$approval", "LUMEN_APPROVAL_PLACE" to "$answers"))
    }

    /** From here on the registry of this host allows its [version], which the reviewed one does not. */
    fun allow() { planner = allowed }
    /**
     * The plan of a form, with which the later jobs go on. They get the digest that the job names in outputs.txt, as the workflow gives it to them. For
     * a real image the plan is made as the job makes it, with a registry that allows [version]: what the reviewed one allows is no part of a case.
     */
    fun start(form: String, number: Int = 1) {
        LocalRunner.wipe(hand.resolve("plan"))
        if (real) allowed.let { by ->
            val recipes = recipesOf(module.resolve("layer"))
            plan = look(planImages(Rules(by, recipes, emptySet(), starts), read(form), CheckoutInputs(own, by.registry, recipes), Run("77", number.toLong(), 1, REVISION)).table.write(hand.resolve("plan/plan.tsv"))).sha256
        } else {
            job("imagePlan", form = form, number = number)
            LocalRunner.copy(root.resolve("work/plan"), hand.resolve("plan"))
            plan = Files.readAllLines(root.resolve("work/outputs.txt")).single { it.startsWith("plan=") }.substringAfter('=')
        }
    }
    fun queue(model: String = "g0111") = change(model) { it }
    fun change(model: String, event: (OtaQueue) -> OtaQueue) = OtaQueue.change(HostState(state, if (real) CheckoutInputs(own, registry, emptyMap()) else NeutralInputs(given, emptyMap())), model, event)
}

private fun gates() {
    val beta = form("g0111", "v1.3.38", "beta")
    val host = OneHost("gates-real", real = true)
    refused("g0111-v1.3.38: registry.toml gives its image the version") { host.job("imagePlan", form = beta) } // as the reviewed registry is
    host.start(beta)
    refused("missing or linked file accepted.tsv") { host.stage("sign", word = "9.${"0".repeat(40)}") }
    val (file, image) = host.accept()
    // Without an approval nobody even learns whether the images are right, and it is used up by the first stage that has one.
    for (stage in Approval.STAGES) refused("nobody has approved lumen-$stage") { host.stage(stage, approved = false) }
    refused("the image of g0111-v1.3.38 is not in the store any more") { host.stage("sign") }
    check(ImageStore(host.images, 1).put(file, image, Kind.BETA, "g0111-v1.3.38"))
    // Images may be older than their release. What the registry allows today counts.
    refused("g0111-v1.3.38 may not go out by the rules of today: registry.toml gives its image the version") { host.stage("sign") }
    host.allow()
    refused("signing is not connected yet, it needs its own acceptance: no key is connected, nothing is signed and nothing is published") { host.stage("sign") }
    same(host.said.takeLast(3), listOf("IMAGE APPROVED sign by ${LocalRunner.OWNER.login}", "IMAGE SIGN 1 images are the accepted ones", "IMAGE FORESEEN g0111 beta g0111-1.0.10-beta1 code=1001001 WAITING")) // the code that 1.0.10-beta1 has inside
    check("### Lumen images: sign refused\nBLOCKED: signing is not connected yet" in Files.readString(host.root.resolve("work/public.md")))
    check(Files.notExists(host.root.resolve("work/signed")) && Files.notExists(host.state.resolve("queue/g0111.tsv"))) { "a refused stage has left something" }
    refused("this approval of lumen-sign was used already") { host.stage("sign", approval = host.approval) }
    // A model whose first releases had smaller codes: the beta after the last of them has the code of its image, by the rule of today.
    val late = OneHost("gates-late", real = true, "g0082", listOf("v6.15.58"))
    late.version = "1.0.11-beta2"
    late.known(release("z9x-1.0.11-beta1", "g0082-v6.15.58", "beta", "1", "10013"))
    late.start(form("g0082", "v6.15.58", "beta"))
    late.allow()
    late.accept().let { (file, seen) -> ImageStore(late.images, 1).put(file, seen, Kind.BETA, "g0082-v6.15.58") }
    refused("signing is not connected yet") { late.stage("sign") }
    same(late.said.last(), "IMAGE FORESEEN g0082 beta g0082-1.0.11-beta2 code=1001102 WAITING")
    // After the last beta of an x.y.z the form names the next one, and registry.toml has to allow it.
    val raised = OneHost("gates-raised", real = true)
    raised.version = "1.1.1-beta1"
    raised.known(release("x50-1.1.0-beta49", "g0111-v1.3.38", "beta", "1.1.0-beta49", "1010049"))
    refused("g0111-v1.3.38: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. Name a higher number in the field version of the form, such as 1.1.1") { raised.start(beta) }
    refused("registry.toml gives its image the version 1.1.1-beta1, not a beta of 1.1.2") { raised.start(form("g0111", "v1.3.38", "beta", version = "1.1.2")) }
    raised.start(form("g0111", "v1.3.38", "beta", version = "1.1.1"))
    raised.allow()
    raised.accept().let { (file, seen) -> ImageStore(raised.images, 1).put(file, seen, Kind.BETA, "g0111-v1.3.38") }
    refused("signing is not connected yet") { raised.stage("sign") }
    same(raised.said.last(), "IMAGE FORESEEN g0111 beta g0111-1.1.1-beta1 code=1010101 WAITING")
    // Records of the stages before, written by hand, open none of the later ones.
    for (origin in listOf(NeutralInputs.MARK, "RUNNER")) {
        for (kind in listOf("signed", "released")) Table("image$kind-v1", host.planned.head + listOf(listOf("origin", origin), listOf(kind, "g0111-v1.3.38", image.sha256))).write(host.hand.resolve("$kind/$kind.tsv"))
        for (stage in Approval.STAGES.drop(1)) refused("publication is not connected yet, it needs its own acceptance: nothing is connected that could publish") { host.stage(stage) }
    }
    refused("a stand-in only in a rehearsal") { host.job("imageStandIn", "imagePair" to "g0111-v1.3.38") }
    // Not even a queue that was written by hand makes a job publish.
    fun queue(event: (OtaQueue) -> OtaQueue) = host.change("g0111", event)
    val inside = inside("g0111", "1.0.10-beta1")
    queue { it.enqueue(1, sha(1), Kind.BETA, null, LIVE, listOf("v1.3.38"), emptyList(), inside) }
    refused("-PimageLooked=nothing-published says") { host.job("imageQueueClose", "imageModel" to "g0111", "imageTicket" to "1") }
    host.job("imageQueueClose", "imageModel" to "g0111", "imageTicket" to "1", "imageLooked" to "nothing-published")
    queue { it.enqueue(2, sha(2), Kind.BETA, null, LIVE, listOf("v1.3.38"), emptyList(), inside("g0111", "1.0.10-beta2")).ready(2, mapOf("v1.3.38" to image.sha256)) }
    refused("publication is not connected yet") { host.job("imageQueueClose", "imageModel" to "g0111", "imageTicket" to "1", "imageLooked" to "nothing-published") }
    same(host.queue().turn(2), Turn.READY)
    check(listOf("publications", "catalog").none { Files.exists(host.state.resolve(it)) }) { "something was written about a publication" }

    // A plan of a rehearsal on a real runner, and a real plan on one with neutral inputs.
    for (real in listOf(true, false)) {
        val mixed = OneHost("gates-mixed-$real", real)
        mixed.start(beta)
        mixed.state.resolve(NeutralInputs.MARK).let { if (real) Files.createFile(it) else Files.delete(it) }
        mixed.real = !real
        for (job in listOf("imageStage", "imageCheck")) refused("the plan and this runner are not both for a rehearsal or both real") { mixed.job(job, more = mapOf("LUMEN_STAGE" to "sign")) }
        refused("the plan and this runner are not both") { mixed.job("imageInputs", "imagePair" to "g0111-v1.3.38") }
    }
    // The numbers are taken from the releases that are known today, not from those of the plan.
    val list = OneHost("gates-releases", real = false)
    list.start(beta)
    list.accept().let { (file, seen) -> ImageStore(list.images, 1).put(file, seen, Kind.BETA, "g0111-v1.3.38") }
    list.known(release("x50-beta1", "g0111-v1.3.38", "beta", "1", "5"))
    list.stage("sign")
    check("IMAGE FORESEEN g0111 beta g0111-beta2 code=6 WAITING" in list.said) { "${list.said}" }
    list.known(release("x50-1.0.10", "g0111-v1.3.38", "stable", "1.0.10", "7"))
    refused("may not go out by the rules of today: Stable 1.0.10 of this pair is published") { list.stage("sign") }

    // The job that checks all images asks for one image in Live, not only the function behind it.
    val live = OneHost("gates-live", real = false, "g0082", stocks("g0082"))
    live.start(form("g0082", kind = "beta", delivery = "live"))
    val given = NeutralInputs(live.given, emptyMap())
    val common = live.hand.resolve("common/common-arm64.tsv").also { makeCommon(live.planned, "arm64", given, given.packages, it) }
    fun results(different: Boolean) {
        LocalRunner.wipe(live.hand.resolve("results"))
        for (one in live.planned.plan.images) {
            val left = live.root.resolve("images-$different/${one.pair.name}")
            val bytes = Files.writeString(Files.createDirectories(left).resolve(IMAGE_FILE), if (different) one.pair.name else "same")
            Files.writeString(left.resolve("differences.tsv"), "neutral\n")
            Files.writeString(left.resolve("summary.tsv"), standInAnswer(one, look(bytes), REVISION))
            takeResult(live.planned, one, true, common, left, MADE, live.hand.resolve("results/image-${one.pair.name}"))
        }
    }
    results(different = true)
    refused("Lumen Live shows one image for all stocks of g0082, and ${live.planned.plan.images.joinToString(" ") { it.pair.stock }} have different ones") { live.job("imageCheck") }
    check(Files.notExists(live.root.resolve("work/accepted")))
    results(different = false)
    live.job("imageCheck")
    same(live.said.last(), "IMAGE CHECK PASS images=${live.planned.plan.images.size} published=nothing")
}

private fun graphSpoiled() {
    val beta = LocalStart(mapOf("target" to "g0111", "stock" to "v1.3.38", "kind" to "beta"), 1)
    val before = arrayOf("plan" to "success", "common" to "success")
    val missing = graph("spoil-missing", beta) { job, artifacts -> if (job == "image") LocalRunner.wipe(artifacts.resolve("image-g0111-v1.3.38")) }
    missing.states(*before, "image" to "success", "report" to "failure")
    missing.said("no result from the image job")
    val common = graph("spoil-common", beta) { job, artifacts -> if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}"), "$1ffffffff")) } }
    common.states(*before, "image" to "failure", "report" to "failure")
    common.said("packages differ from the common part")
    val plan = graph("spoil-plan", beta) { job, artifacts -> if (job == "plan") Files.writeString(artifacts.resolve("plan/plan.tsv"), Files.readString(artifacts.resolve("plan/plan.tsv")).replace("BETA", "CHECK")) }
    plan.states("plan" to "success", "common" to "failure")
    plan.said("the plan is not the one of the plan job")
    // What somebody changes in the store between the report and the signature is found by the gate.
    val root = place("spoil-bytes")
    val given = LocalRunner.neutralInputs(place("spoil-bytes-inputs"), small)
    graph("", beta, given, root).states(*before, "image" to "success", "report" to "success")
    val image = Files.list(root.resolve("store")).use { all -> all.filter { "$it".endsWith(".img") }.toList() }.single()
    Files.writeString(image, "neutral bytes for g0112\n")
    val bytes = hosts(root, given).start(LocalRelease(1), REVISION)
    bytes.states("ask" to "success", "sign" to "failure")
    bytes.said("another SHA-256 than the accepted one")
}

private val cases: Map<String, () -> Unit> = linkedMapOf("form" to ::formIsOne, "form-refusals" to ::formRefuses, "answers" to ::answers, "live-starts" to ::liveStarts, "channels" to ::channels,
    "numbers" to ::numbers, "queue" to ::queue, "catalog" to ::catalog, "room" to ::room, "handover" to ::handover, "real-answers" to ::realAnswers, "gates" to ::gates, "approvals" to ::approvals, "scripts" to ::scripts, "token" to ::token, "store" to ::store, "hosts" to ::hostsNow, "workflow-file" to ::workflowFile, "calls" to ::calls, "graph-check" to ::graphCheck, "graph-checkout" to ::graphCheckout, "graph-repeat" to ::graphRepeat, "graph-button" to ::graphButton, "graph-refused" to ::graphRefused,
    "graph-release" to ::graphRelease, "graph-overlap" to ::graphOverlap, "graph-raised" to ::graphRaised, "graph-spoiled" to ::graphSpoiled)

/** CHECKOUT WORK CLASSPATH, the cases to run or all, and the tasks of this build. */
fun main(args: Array<String>) {
    source = Path.of(args[0]).toRealPath()
    work = Path.of(args[1]).toRealPath()
    classpath = args[2]
    tasks = args[4].split(',').toSet()
    val asked = if (args[3] == "all") cases.keys else args[3].split(',').toSet()
    require(asked.isNotEmpty() && cases.keys.containsAll(asked)) { "BLOCKED: unknown case, there are ${cases.keys}" }
    for ((name, case) in cases.filterKeys(asked::contains)) {
        val start = System.nanoTime()
        case()
        println("CASE $name OK ${(System.nanoTime() - start) / 1_000_000} ms")
    }
    GateReceipt.asked()?.write(cases.keys, asked)
    println("IMAGERUN PASS cases=${asked.size}/${cases.size}")
}
