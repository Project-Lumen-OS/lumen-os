// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.lumen.ci.outcomes.Status
import org.lumen.ci.pool.Demand
import org.lumen.ci.pool.PoolPlanner
import org.lumen.ci.pool.Reason
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.ModelStock
import org.lumen.ci.releasepick.StableVersion
import org.lumen.ci.releasepick.StartSource
import org.lumen.ci.sourcesOf
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.digest
import org.lumen.models.Boundary
import org.lumen.models.Decision
import org.lumen.models.Mark
import org.lumen.models.ReleaseVersion
import org.lumen.models.Verdict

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
private fun form(target: String, kind: String = "check", delivery: String = "as_allowed", version: String = "auto", models: String = "", repeat: String = "") =
    """{"target":"$target","models":"$models","kind":"$kind","delivery":"$delivery","version":"$version","revision":"main","repeat":"$repeat"}"""
private fun read(raw: String) = ImageForm.read(raw, registry)
/** The planner of a registry with [entries] as `candidates` of [model], and none of any other. The reviewed one has only what the owner allows. */
private fun allowing(model: String, vararg entries: String): Planner {
    val text = Files.readAllLines(module.resolve("registry.toml")).filterNot { it.startsWith("candidates = ") }
        .joinToString("\n") { if (it == "[model_$model]" && entries.isNotEmpty()) "$it\ncandidates = [${entries.joinToString { entry -> "'$entry'" }}]" else it }
    return Planner.parse(text, Files.readString(module.resolve("revisions.tsv")), Files.readString(module.resolve("app-operations.tsv"))).also { check(it.registry.profiles.getValue(model).candidates.size == entries.size) }
}

/** Neutral inputs for every model that is not held, so that only the rules decide. */
private val everything by lazy {
    registry.planned().associate { model ->
        model.id to if (model.capabilities.abi.system == "arm64") "arm64" else if (model.recipe == "play6") "arm32-legacy" else "arm32"
    }
}
private fun inputs(name: String, models: Map<String, String> = everything, releases: List<String> = emptyList(), disk: Long = 100_000) =
    NeutralInputs(LocalRunner.neutralInputs(place(name), models, releases, disk), emptyMap())
/** The checkout as the input of real images, on one neutral computer. [by] says which releases the registry allows, and [known] has the releases that went out. */
private fun checkout(by: Planner = planner, recipes: Map<String, Recipe> = recipesOf(module.resolve("layer")), known: List<String> = emptyList()): CheckoutInputs {
    val root = Files.createTempDirectory(work, "checkout-")
    return CheckoutInputs(checkoutEnv(root, known), by.registry, recipes)
}
private fun checkoutEnv(root: Path, known: List<String>): Map<String, String> {
    val pool = Files.createDirectories(root.resolve("pool"))
    Files.writeString(pool.resolve("r_1.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\nr_1\t${Instant.now().epochSecond}\t1\t16000\t100000\t100000\t-\n")
    val releases = root.resolve("releases.tsv")
    if (Files.notExists(releases)) Files.writeString(releases, (listOf("tag\tmodel\tversion\tstate") + known).joinToString("") { "$it\n" })
    return mapOf("LUMEN_IMAGE_POOL" to "$pool", "LUMEN_KNOWN_RELEASES" to "$releases")
}
private fun rules(admitted: Set<String> = emptySet()) = Rules(planner, emptyMap(), admitted, starts)
/** The stocks that the registry has for a model today. A case says what holds for the ones that it is about, and one more changes nothing. */
private fun stocks(model: String) = registry.profiles.getValue(model).versions
/** The same ones by their row in live-starts.tsv: with one, and without. */
private fun live(model: String) = stocks(model).partition { Way.LIVE in waysOf(planner, starts, registry.model(model), it) }
/** One version as releaseKnown has it. */
private fun release(tag: String, model: String, state: String = "out") = listOf(tag, model, Regex("[0-9]+\\.[0-9]+\\.[0-9]+.*").find(tag)!!.value, state).joinToString("\t")
private fun plan(raw: String, given: NeutralInputs, admitted: Set<String> = emptySet()) = planImages(rules(admitted), read(raw), given, run)
private fun ImagePlan.names() = images.map { it.model }.toSet()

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
    // The buttons of the public repository have the same fields and words, and their list is the one of the registry. One is for a check alone, the other for all that is signed.
    for (name in ImageCaller.BUTTONS) check(ImageCaller.button(source, registry, name) == Files.readString(source.resolve(name))) { "the list of the models in $name is another one, write it with :image-plan:imageForms -PimageFormsWrite=true" }
    val release = Workflow(releaseText, setOf("workflow_dispatch"))
    same(images.fields.keys.toList(), listOf("target", "models", "revision", "repeat"))
    same(release.fields.keys.toList(), ImageForm.defaults.keys.toList() - "repeat" + Button.IMAGES)
    for (button in listOf(images, release)) for ((name, field) in button.fields) if (name !in setOf("kind", Button.IMAGES)) same(field["options"] to field["default"], caller.fields.getValue(name)["options"] to caller.fields.getValue(name)["default"])
    same(release.fields.getValue("kind").let { it["options"] to it["default"] }, listOf("beta", "stable", "trial") to "beta")
    same(stages.fields.getValue("stage")["options"], Button.STAGES)
    // The fields and their words are those that the plan reads. The last one is written by a button, and no button has it.
    same(caller.defaults, ImageForm.defaults + (ImageForm.APPROVAL to ""))
    fun words(name: String) = caller.fields.getValue(name)["options"]
    same(words("target"), Choice.words(registry))
    same(words("kind"), listOf("check", "trial", "beta", "stable"))
    same(words("delivery"), ImageForm.ways.keys.toList())
    // Nobody starts an image by pressing the button alone, and nothing but a check is the default.
    refused("choose a model, a family, a brand or all") { read("""{"target":"choose"}""") }
    same(read("""{"models":"g0111"}"""), ImageForm(Choice.Model("g0111"), Kind.CHECK, null, null)) // so a fork needs only some of the fields
    same(listOf("auto", "trial12").map { read(form("g0111", kind = "trial", version = it)) }, listOf(1, 12).map { ImageForm(Choice.Model("g0111"), Kind.TRIAL, null, null, trial = it) })
    // From the public button to the private one: the same images, and nothing of a list that may be behind there.
    for (asked in listOf(form("g0111"), form("all"), form("choose", models = "g0111 g0063"), form("family-titan", kind = "beta", delivery = "live"))) {
        val handed = ImageForm.handOn(asked, REVISION)
        same(read(handed), read(asked))
        check("\"target\":\"choose\"" in handed && "\"revision\":\"$REVISION\"" in handed && '\n' !in handed) { handed } // the commit, not the word main
    }
    // The number of the run that has started it, and nothing else in its place.
    same(read(form("g0111").dropLast(1) + ""","approval":"9700001"}""").approval, 9_700_001L)
    refused("approval is the number of a run") { read(form("g0111").dropLast(1) + ""","approval":"g0111"}""") }
    // Images that are there already have no form.
    same(read(form("g0111").dropLast(1) + ""","images":""}"""), read(form("g0111")))
    refused("nothing is left to make") { read(form("g0111").dropLast(1) + ""","images":"9001.${"0".repeat(40)}"}""") }
    // Several of them at a time, each one built once.
    same(read(form("choose", models = "g0111, g0063 family-titan")).choice, Choice.Several(listOf(Choice.Model("g0111"), Choice.Model("g0063"), Choice.Family("titan"))))
    val several = read(form("choose", models = "h0063 family-titan")).declared(registry).map { it.id }
    same(several to several.distinct().size, read(form("family-titan")).declared(registry).map { it.id } to several.size)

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
    val good = form("g0111")
    val wrong = listOf(
        form("g9999") to "unknown model or family", form("") to "choose a model", form("choose", models = " , ") to "choose a model", form("G0111") to "unknown model or family", form("family-rs99") to "unknown model or family",
        form("family-rs20,family-rs30") to "belong into the field models", form("family-rs20 family-rs30") to "belong into the field models", form("choose", models = "g0111;g0100") to "belong into the field models",
        form("g0111", models = "g0100") to "both filled in", form("choose", models = "g0111 g0111") to "names something twice", form("choose", models = "g0111 g0092") to "g0092 is excluded",
        good.replace("{", "{\"where\":\"github\",") to "other fields", good.replace("{", "{\"where\":\"lumen\",") to "other fields",
        form("g0111", repeat = "77") to "repeat takes its images from the earlier run", form("choose", repeat = "last") to "repeat is the number", form("choose", repeat = "77") to "nobody gave the plan",
        good.replace("\"main\"", "\"--upload-pack=x\"") to "revision is main, a tag or a commit", good.replace("\"main\"", "\"a..b\"") to "revision is main, a tag or a commit",
        form("g0092") to "g0092 is excluded", form("g0118") to "g0118 runs the image of g0130, choose g0130", form("g0148") to "choose g0130",
        form("g0111", kind = "live") to "Lumen Live is a way to deliver", form("g0111", kind = "test") to "kind is check, trial, beta or stable", form("g0111", kind = "Beta") to "kind is check",
        form("g0111", delivery = "live") to "a check build is not delivered", form("g0111", kind = "beta", delivery = "usb") to "delivery is as_allowed, live, ota",
        form("g0111", kind = "stable") to "a stable needs its version", form("g0111", kind = "stable", version = "1.0") to "version is auto, three numbers",
        form("g0111", kind = "beta", version = "1.1.1-beta1") to "version is auto, three numbers", form("g0111", version = "1.0.10") to "only a stable takes a version",
        form("g0111", kind = "trial", version = "1.0.10") to "only a stable takes a version", form("g0111", kind = "beta", version = "trial2") to "only a trial has the number of a trial", form("g0111", kind = "trial", version = "trial0") to "version is auto",
        form("g0111", kind = "trial", delivery = "live") to "a trial build is not delivered",
        good.replace("{", "{\"kind\":\"beta\",") to "each field once", good.replace("{", "{\"k\\u0069nd\":\"beta\",") to "each field once", good.replace("{", "{\"publish\":\"yes\",") to "other fields",
        good.replace("\"check\"", "true") to "kind is not a text", good + "x" to "not one flat object", "" to "empty or too long", "{}" to "choose a model")
    for ((raw, reason) in wrong) refused(reason) { read(raw) }
    same(read(form("family-titan")).declared(registry).map { it.id }, listOf("h0061", "h0062", "h0063"))
    // The form of the private repository may be an older one, with a field for the stock. An image is for every stock of its model, so nobody can choose one.
    fun former(stock: String) = good.replace("{", "{\"stock\":\"$stock\",")
    same(read(former("all")) to ImageForm.handOn(former("all"), REVISION), read(good) to ImageForm.handOn(good, REVISION))
    refused("a model has one image for all of its stocks") { read(former("v1.3.38")) }
    // Nothing of what was typed comes back in a refusal.
    check(wrong.none { (raw, _) -> "9999" in runCatching { read(raw) }.exceptionOrNull()?.message.orEmpty() })
}

private fun answers() {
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

/** A model on hold and one that is never published, on the teaching tables: the first has no image at all, and the image of the second goes nowhere. */
private fun closedModels() {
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

/** Which stocks Live may start is one question and what may be written for good another one. What its lists offer in the end is asked by `releaseOffersCheck`. */
private fun liveStarts() {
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

private fun known(vararg tags: String, model: String = "h0063") = tags.map { KnownRelease(it, model, Regex("[0-9]+\\.[0-9]+\\.[0-9]+.*").find(it)!!.value, true) }
/** What [model] gets next. [asked] is the version of the form, [made] the one that the image has inside, null for a neutral one. */
private fun next(model: String, out: List<KnownRelease>, asked: String? = null, made: String? = null, kind: Kind = Kind.BETA) =
    nextVersion(out, registry.profiles.getValue(model), kind, asked?.let { StableVersion.parse(it) }, made)
private const val RAISE = "Name a higher number in the field version of the form, such as"

private fun channels() {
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
private fun numbers() {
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

private fun room() {
    val given = inputs("room-inputs", mapOf("g0111" to "arm64"))
    val root = place("room-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }
    val model = "g0111"
    val now = Instant.parse("2026-01-01T00:00:00Z")
    fun host(slots: Int) = HostRoom(PoolPlanner(planner), HostState(root, given), given.pool.first().copy(slots = slots))
    fun free(memory: Long, disk: Long) = HostNow(Demand(32_000, 400_000), memory, disk)
    val roomy = mutableListOf<String>()
    val two = host(2)
    same(two.take("a", model, now, free(20_000, 30_000)), null)
    same(two.take("a", model, now, free(20_000, 30_000)), null) // the same job again is not a second one
    same(two.take("b", model, now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 20 GB are free, 14 of them are promised to a
    same(two.take("b", model, now, free(5_000, 90_000)), Reason.INSUFFICIENT_MEMORY)
    same(two.take("b", model, now, free(20_000, 30_000)), null)
    same(two.take("c", model, now, free(30_000, 390_000)), Reason.SLOTS_EXHAUSTED)
    same(two.giveBack("a") to two.giveBack("a"), true to false)
    same(two.take("c", model, now, free(30_000, 390_000)), null)
    same(two.take("d", model, now.plus(HostRoom.HOLD).plusSeconds(1), free(30_000, 390_000)), null) // a host that went down keeps no place for ever
    same(host(1).take("e", model, now, HostNow(Demand(2_000, 400_000), 2_000, 390_000)), Reason.EXCEEDS_TOTAL_CAPACITY)
    refused("not a name of a job") { two.giveBack("../a") }
    // The packages of a plan need less room than an image, and each place counts with its own.
    val three = HostRoom(PoolPlanner(planner), HostState(place("room-shared").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, given), given.pool.first().copy(slots = 3))
    same(three.take("shared", model, now, free(20_000, 7_000), SHARED_DEMAND), null)
    same(three.take("a", model, now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 6 of the 20 GB are promised to the packages
    same(three.take("a", model, now, free(20_000, 21_000)), null)
    same(three.take("more", model, now, free(20_000, 26_000), SHARED_DEMAND), Reason.INSUFFICIENT_DISK) // 6 and 14
    same(three.take("more", model, now, free(20_000, 27_000), SHARED_DEMAND), null)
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
    host.start(form("g0111"))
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
    // Images are made in the memory of a computer that has enough of it, as many at a time as fit, and else one after the other on its disk. The ext4 one always stands there.
    val many = OneHost("room-many", real = true)
    val models = "g0111 g0063 g0155 g0058"
    many.start(form("choose", models = models))
    for (abi in listOf("arm64", "arm32")) makeCommon(many.planned, abi, null, LocalRunner.neutralPackage(many.root.resolve("packages-$abi/neutral/Neutral.apk"), "neutral").parent.parent, many.hand.resolve("common/common-$abi.tsv"))
    val tmpfs = place("room-memory")
    fun host(memory: Long, inTmpfs: Long, disk: Long = 100_000) = HostNow(Demand(64_000, 400_000), memory, disk, tmpfs, inTmpfs)
    for ((now, together, disk) in listOf(Triple(host(30_000, 30_000), 3, 14_336L), Triple(host(30_000, 15_000), 2, 14_336L), Triple(host(13_000, 30_000), 1, 14_336L), Triple(host(11_000, 30_000), 0, 14_336L), Triple(host(30_000, 5_000), 0, 14_336L),
        Triple(free(20_000, 100_000), 0, 14_336L))) {
        Files.createDirectories(tmpfs.resolve("lumen-images-of-somebody")) // not ours, so it stays
        many.free = now
        many.job("imageInputs", "imageModels" to models, "imageBatch" to "1")
        val calls = (1..2).map { Files.readAllLines(many.root.resolve("work/calls/$it/image.args")) }.associateBy { call -> call.single { it.startsWith("-Pmodels=") }.substringAfter('=') }
        val shop = calls.getValue("g0111,g0063,g0155").run { check("-PimagesTogether=${maxOf(1, together)}" in this) { "$this" }; singleOrNull { it.startsWith("-PimagesIn=") }?.substringAfter('=')?.let(Path::of) }
        check((shop != null) == (together > 0) && shop?.let { it.parent == tmpfs && Files.getPosixFilePermissions(it).size == 3 } != false) { "$now: $shop" }
        check(calls.getValue("g0058").let { call -> "-PimagesTogether=1" in call && call.none { it.startsWith("-PimagesIn=") } }) { "$calls" }
        same(Table.read("hostroom-v2", many.state.resolve("room/77.1.tsv")).run { one("memory").toLong() to one("disk").toLong() }, (if (together > 0) inMemory(together).memoryMib else IMAGE_DEMAND.memoryMib) to disk)
        shop?.let { Files.writeString(it.resolve("left"), "x") }
        // What the job has left there goes with its room, and if it was killed the next one takes it away.
        if (together == 2) many.job("imageInputs", "imageModels" to models, "imageBatch" to "1") else many.job("imageRoomBack", "imageBatch" to "1")
        check(shop == null || Files.notExists(shop.resolve("left"))) { "something is left in memory" }
        check(Files.exists(tmpfs.resolve("lumen-images-of-somebody")))
        LocalRunner.wipe(many.root.resolve("work"))
        many.job("imageRoomBack", "imageBatch" to "1")
    }
    many.free = free(20_000, 5_000)
    refused("no room for g0111 g0063 on r_1: INSUFFICIENT_DISK. 5000 MiB of disk and 20000 MiB of memory are free before what other jobs there hold, 14336 and 3072 are needed") { many.job("imageInputs", "imageModels" to "g0111 g0063", "imageBatch" to "1") }
}

private val MADE = MadeOn("r_1", 1, 90, "store")

/** A plan of two models with their common part and results, as the jobs leave them. */
private class Handed(name: String, models: Map<String, String> = mapOf("g0111" to "arm64", "g0155" to "arm32")) {
    val given = inputs("$name-inputs", models)
    val root = place(name)
    val planned: Planned
    val commons = root.resolve("common")
    val results = root.resolve("results")
    init {
        val plan = planImages(rules(), read(form(models.keys.singleOrNull() ?: "all")), given, run)
        val file = plan.table.write(root.resolve("plan.tsv"))
        planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
        same(planned.plan.table.text, plan.table.text)
        for (abi in plan.abis) makeCommon(planned, abi, given, given.packages, commons.resolve("common-$abi.tsv"))
        for (image in plan.images) {
            compare(image, given)
            takeResult(planned, image, true, common(image), left(image, "neutral ${image.model}"), MADE, results.resolve("image-${image.model}"))
        }
    }
    fun left(image: PlannedImage): Path = root.resolve("images/${image.model}")
    /** What the stand-in leaves for [image], with this [text] in the place of the image. */
    private fun left(image: PlannedImage, text: String): Path = left(image).also { place ->
        val bytes = Files.writeString(Files.createDirectories(place).resolve(IMAGE_FILE), text)
        Files.writeString(place.resolve("differences.tsv"), "neutral\n")
        Files.writeString(place.resolve("summary.tsv"), standInAnswer(image, look(bytes), REVISION))
    }
    fun compare(image: PlannedImage, own: NeutralInputs) = requireNeutral(planned, image, own, common(image))
    fun common(image: PlannedImage): Path = commons.resolve("common-${image.abi}.tsv")
    fun reasons() = checkResults(planned, commons, results).outcomes.models.mapValues { it.value.outcome }.filterValues { it.status != Status.PASS }.mapValues { "${it.value.status} ${it.value.reasons}" }
    fun facts(old: String, new: String): Path = given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).also { check(old in it) }.replace(old, new)) }
    fun change(name: String, old: String, new: String) { val file = root.resolve(name); val text = Files.readString(file); check(old in text); Files.writeString(file, text.replace(old, new)) }
}

private fun handover() {
    val good = Handed("handed-good")
    val checked = checkResults(good.planned, good.commons, good.results)
    same(checked.outcomes.outcome.status to checked.images.size, Status.PASS to 2)
    checked.table.write(good.root.resolve("accepted.tsv"))
    same(readAccepted(good.planned, good.root.resolve("accepted.tsv")).keys, setOf("g0111", "g0155"))
    check("may be a beta" in report(good.planned.plan, null))
    check("| g0111 | built | r_1 | 1.5 | ${checked.images.first { it[0] == "g0111" }[1]} | store |\n" in report(good.planned.plan, checked)) { report(good.planned.plan, checked) }

    // One spoiled thing, and exactly the images that it concerns are named. The other one stays good.
    fun spoiled(name: String, model: String?, reason: String, damage: Handed.() -> Unit) {
        val seen = Handed("handed-$name").run { damage(); reasons() }
        check(seen.keys == if (model == null) setOf("g0111", "g0155") else setOf(model)) { "$name: $seen" }
        check(seen.values.all { reason in it }) { "$name: $seen" }
    }
    val one = "results/image-g0111"
    spoiled("missing", "g0111", "no result from the image job") { LocalRunner.wipe(root.resolve(one)) }
    spoiled("digest", "g0111", "wrong digest") { change("$one/differences.tsv", "neutral", "changed") }
    spoiled("record", "g0111", "names another image") { change("$one/result.tsv", look(root.resolve("images/g0111/$IMAGE_FILE")).sha256, sha(1)) }
    spoiled("cut", "g0111", "not a whole imageresult-v3") { change("$one/result.tsv", "END\t", "EN") }
    spoiled("run", "g0111", "from another run or another plan") { change("$one/result.tsv", "run\t9001", "run\t9002") }
    spoiled("plan", "g0111", "from another run or another plan") { change("$one/result.tsv", planned.sha256, sha(2)) }
    spoiled("swapped", "g0111", "about another model") { change("$one/result.tsv", "model\tg0111", "model\tg0155") }
    spoiled("extra-file", "g0111", "wrong file") { Files.writeString(root.resolve("$one/more.txt"), "x") }
    spoiled("common", "g0111", "no common part") { change("common/common-arm64.tsv", "END\t", "EN") }
    val stranger = Handed("handed-stranger")
    LocalRunner.copy(stranger.root.resolve(one), stranger.results.resolve("image-g0082"))
    refused("a result that the plan does not have") { stranger.reasons() }
    // Each job leaves the results of its images in one artifact, and GitHub unpacks several of them into folders of their own. A result that is there twice is none.
    Handed("handed-jobs").run {
        for ((i, name) in listOf("image-g0111", "image-g0155").withIndex()) Files.move(results.resolve(name), Files.createDirectories(results.resolve("image-${i + 1}")).resolve(name))
        same(reasons(), emptyMap<String, String>())
        LocalRunner.copy(results.resolve("image-1/image-g0111"), results.resolve("image-2/image-g0111"))
        refused("two results of one image") { reasons() }
    }
    // The second attempt of a job takes over what the first one has made, but only for this plan and this common part, and only if the store has the image still.
    Handed("handed-earlier").run {
        val image = planned.plan.images.first()
        val store = ImageStore(root.resolve("store").also(Files::createDirectory), 1)
        fun earlier(store: ImageStore?) = earlierResult(planned, image, common(image), results, store)
        same(earlier(null) to earlier(store), null to null)
        val file = left(image).resolve(IMAGE_FILE)
        store.put(file, look(file), Kind.CHECK, image.model)
        same(earlier(store), results.resolve("image-${image.model}"))
        change("common/common-${image.abi}.tsv", "\nEND\t", "\nmore\tneutral\nEND\t")
        same(earlier(store), null)
    }
    // One that waits for its signature is told from one that failed, and a result that came later counts.
    Handed("handed-waits").run {
        val waits = Files.createDirectories(root.resolve("waits"))
        fun seen() = checkResults(planned, commons, results, waits)
        val question = digest("neutral").let { "files-g0111-${it.take(16)}" to it }
        Files.writeString(waits.resolve("g0111"), "${question.first}\t${question.second}\n")
        // Its question stays among those of this start, so the table of all of them stays the same one.
        seen().let { all -> same(Triple(all.outcomes.outcome.status, all.waits, all.asked), Triple(Status.PASS, emptySet<String>(), mapOf(question))) }
        LocalRunner.wipe(root.resolve(one))
        seen().let { left ->
            check(left.outcomes.models.getValue("g0111").outcome.reasons.single().endsWith(WAITS) && left.waits == setOf("g0111")) { "${left.outcomes.models}" }
            check("1 of them wait for their signature: g0111. Start `signer.jar`" in report(planned.plan, left)) { report(planned.plan, left) }
        }
    }
    refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), sha(1)) }
    refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), null) }

    // A runner whose copy differs from the common part makes no image.
    fun differs(name: String, reason: String, damage: Handed.() -> Unit) = Handed("handed-$name").run {
        val image = planned.plan.images.first()
        damage()
        refused(reason) { compare(image, NeutralInputs(given.root, emptyMap())) }
    }
    differs("base", "base arm64 of this runner has another SHA-256") { Files.writeString(given.base("arm64"), "neutral base arm65\n") }
    differs("layer", "layer input") { filesOf(given.layer).values.forEach { Files.writeString(it, "other") } }
    differs("package", "packages differ from the common part: neutral/Neutral.apk") { given.packages.resolve("neutral/Neutral.apk").let { apk -> Files.copy(LocalRunner.neutralPackage(root.resolve("other.apk"), "other"), apk, java.nio.file.StandardCopyOption.REPLACE_EXISTING) } }
    differs("package-more", "packages differ from the common part: more.apk") { LocalRunner.neutralPackage(given.packages.resolve("more.apk"), "more") }
    differs("package-less", "packages differ from the common part: neutral/Neutral.apk") { Files.move(given.packages.resolve("neutral/Neutral.apk"), given.packages.resolve("other.apk")) }
    differs("build-list", "build-list arm64 of this runner has another SHA-256") { Files.writeString(given.buildList("arm64"), "[ ]\n") }
    // One plan, one image: what the runner of the plan had is what every other one has to have.
    fun drifts(fact: String, damage: Handed.() -> Unit) = differs("drift-${fact.replace(' ', '-')}", "this runner has another $fact for g0111 than the plan", damage)
    drifts("epoch") { facts("1230768000", "1230768001") }
    drifts("uuid") { facts("-000000000001", "-000000000002") }
    drifts("build") { facts("\tneutral\t", "\tolder\t") }
    drifts("version") { facts("\t1.0.10-beta1\n", "\t1.0.10-beta2\n") }
    drifts("base") { facts(look(given.base("arm64")).sha256, sha(3)) }
    drifts("epoch and another uuid") { facts("1230768000", "1230768001"); facts("-000000000001", "-000000000002") }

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
        same(reasons().mapValues { reason in it.value }, mapOf(image.model to true))
    }
    for ((row, name, now) in facts) answer(row, "the answer names another $name for g0111 than the plan", now)
    answer("model\t", "the answer is about another image", "model\tg0155")
    answer("authorization\t", "the answer speaks of an authorization", "authorization\tGRANTED")
    answer("signed\t", "the answer is about an image without signed files that has the version of a release", null)
    for (now in listOf("layer-source-commit\t${REVISION.reversed()}", null)) answer("layer-source-commit\t", "the answer names another source commit than the one of these sources, or none for a release", now)
    answer("base\t", "the answer has a row twice", "note\tx")
    answer("container\t", "the answer is about an image with another file system", "container\text4")
    refused("a stand-in is no image") {
        Handed("handed-stand-in").run {
            val image = planned.plan.images.first()
            takeResult(planned, image, false, common(image), left(image), MADE, root.resolve("again"))
        }
    }
    // A real image is made by the task image of the checkout, with properties that its script knows, and lies where that script leaves it.
    val planOf = { kind: String -> allowing("g0111", "1.0.10-beta1 neutral").let { by -> planImages(Rules(by, mapOf("g0111" to Recipe("arm64")), emptySet(), starts), read(form("g0111", kind)), checkout(by), run) } }
    val calls = listOf("check", "trial", "beta").map { kind ->
        val root = place("handed-checkout-$kind")
        val file = planOf(kind).table.write(root.resolve("plan.tsv"))
        val planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
        val packages = LocalRunner.neutralPackage(root.resolve("packages/neutral/Neutral.apk"), "neutral").parent.parent
        makeCommon(planned, "arm64", null, packages, root.resolve("common.tsv"))
        readCommon(planned, "arm64", root.resolve("common.tsv"))
        checkoutImages(planned.plan.images, 3, Path.of("/tmpfs/of-this-job")) to orderCall(planned.plan.images, neutral = false)
    }
    // A check has no order. That of a trial or a beta is asked with the same words as its image, or the signed files would answer another order.
    val words = listOf("-Pmodels=g0111")
    val images = listOf(IMAGES_CALL, RESULTS_CALL, "--continue")
    val place = listOf("-PimagesTogether=3", "-PimagesIn=/tmpfs/of-this-job")
    same(calls, listOf(images + words + place to null) + listOf("1.0.10-beta1-trial1", "1.0.10-beta1").map { version -> (words + "-PimageVersion=$version").let { images + it + place to listOf(ORDER_CALL) + it } })
    val script = Files.readString(module.resolve("gradle/images.gradle.kts"))
    for (name in (calls.last().first.filter { it.startsWith("-P") } + "-PsignedFiles=x").map { it.substringBefore('=').removePrefix("-P") }) check("\"$name\"" in script) { "image does not know $name" }
    for (name in listOf(IMAGE_FILE, "summary.tsv", "differences.tsv", IMAGES.removePrefix("build/"))) check("\"$name\"" in script) { "image leaves no $name" }
    // The Play 6 has ext4, and its answer has to say so.
    Handed("handed-ext4", mapOf("g0058" to "arm32-legacy")).run {
        val image = planned.plan.images.single()
        same(image.container to reasons(), "ext4" to emptyMap<String, String>())
        left(image).resolve("summary.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("container\text4", "container\terofs")) }
        refused("the answer is about an image with another file system") { takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again")) }
    }
    // Without a time or a UUID of its own an image takes the ones of its recipe, and the answer has to say so.
    val named = Handed("handed-uuid").run {
        given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("00000000-0000-0000-0000-000000000001", "-").replace("1230768000", "-")) }
        val own = NeutralInputs(given.root, emptyMap())
        val image = planned.plan.images.first().let { it.copy(made = own.made(it.model)) }
        val left = left(image)
        fun said(source: String?) = runCatching {
            val seen = look(left.resolve(IMAGE_FILE))
            Files.writeString(left.resolve("summary.tsv"), standInAnswer(image, seen, REVISION).replace(STAND_IN, "x").replace("epoch\t-", "epoch\t1766534400").replace("uuid\t-", "uuid\t00000000-0000-0000-0000-000000000009" + source?.let { "\nuuid-source\t$it" }.orEmpty()))
            val place = root.resolve("uuid-${source.hashCode()}")
            takeResult(planned, image, false, common(image), left, MADE, place).one("made-by")
        }.fold({ it }, { it.message })
        listOf(said("made of lumen-x50:neutral"), said(null))
    }
    same(named, listOf("image", "BLOCKED: the answer names another uuid for g0111 than the plan"))
    val native = inputs("native", mapOf("g0111" to "arm64"))
    java.util.zip.ZipOutputStream(Files.newOutputStream(native.packages.resolve("neutral/Old.apk"))).use { it.putNextEntry(java.util.zip.ZipEntry("lib/armeabi-v7a/libneutral.so")); it.closeEntry() }
    same(org.lumen.imageplan.Target.entries.associateWith { packagesOf(native.packages, it).keys.map { name -> name.substringAfter('/') } },
        mapOf(org.lumen.imageplan.Target.ARM32 to listOf("Neutral.apk", "Old.apk"), org.lumen.imageplan.Target.ARM64 to listOf("Neutral.apk")))
}

/** The rows of three answers of real images in their order: a 32 bit one, a 64 bit one, and one with ext4. */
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
    val head = "image-summary|1\nnote|local, unsigned, no permission to install, sign or release\nmodel|{model}\nbase|{base}\nbase-file|{sha}\nstage|{sha}\n"
    val tail = "package|LumenHome|Home|{sha}|110\npackage|LumenStore|Store|{sha}|2\nsigned|{sha}|{sha}\nsigned-by|platform|{sha}\nsigned-file|system/a.apk|{sha}|{sha}\nbuild|{build}\nrelease-candidate|neutral\nauthorization|NOT_GRANTED\n"
    val erofs = "${head}origin|BUILD_STAGE|{sha}\ncommit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|erofs\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5359\ncompressed|1891\ncapabilities|2\nlinks-in-own-block|4\ncleared-paddings|0|0\n$layer" +
        "mkfs.erofs|1.9|{sha}\nfsck.erofs|1.9|{sha}\nepoch|1797500940\nuuid|00000000-0000-0000-0000-000000000009\nuuid-source|neutral:{version}:{base}\n$tail"
    val ext4 = "${head}origin|BUILD_STAGE|{sha}\ncommit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|ext4\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5314\ncapabilities|2\n$layer" +
        "mke2fs|1.47.2|{sha}\ndebugfs|1.47.2|{sha}\ne2fsck|1.47.2|{sha}\nlibext2fs.so.2|1.47.2|{sha}\nepoch|1797500940\nuuid|{uuid}\nhash-seed|00000000-0000-0000-0000-000000000007\nreserve|67108864\nfree-blocks|15872\n$tail"
    val answers = listOf(Triple("g0171", "arm32", erofs), Triple("g0111", "arm64", erofs), Triple("g0058", "arm32-legacy", ext4))
    fun taken(name: String, model: String, base: String, answer: String): String = Handed(name, mapOf(model to base)).run {
        given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("1230768000", "-").let { if (base == "arm32-legacy") it else it.replace("00000000-0000-0000-0000-000000000001", "-") }) }
        val own = NeutralInputs(given.root, emptyMap())
        val image = planned.plan.images.single().let { it.copy(made = own.made(model)) }
        val left = left(image)
        val seen = look(left.resolve(IMAGE_FILE))
        val words = image.made + mapOf("model" to model, "revision" to REVISION, "sha" to sha(7), "image" to seen.sha256, "size" to "${seen.size}")
        Files.writeString(left.resolve("summary.tsv"), answer.lines().map(String::trim).filter(String::isNotEmpty).joinToString("") { "$it\n" }.replace(Regex("\\{([a-z]+)}")) { words.getValue(it.groupValues[1]) }.replace('|', '\t'))
        takeResult(planned, image, false, common(image), left, MADE, root.resolve("again")).one("made-by")
    }
    for ((model, base, answer) in answers) same(taken("answer-$model", model, base, answer), "image")
    // The same answer about a base that somebody built for himself is his alone.
    answers[1].let { (model, base, answer) -> refused("the answer is about an image on an own base") { taken("answer-own-base", model, base, answer.replace("BUILD_STAGE", "SELF_BUILD")) } }
    // A row that may stand once is still refused twice, and so is one that no writer has.
    val (model, base, answer) = answers.first()
    refused("the answer has a row twice: origin") { taken("answer-twice", model, base, answer + "origin|BUILD_STAGE|{sha}\n") }
    refused("the answer names a version of a release without its decision") { taken("answer-undecided", model, base, answer.replace("release-candidate|neutral\n", "")) }
    refused("without signed files that has the version of a release") { taken("answer-unsigned", model, base, answer.replace("signed|{sha}|{sha}\n", "unsigned|neutral\n")) }
    refused("the answer has a row that nobody knows") { taken("answer-unknown", model, base, answer + "neutral-note|neutral\n") }
}

/** Every task that a job starts is one of this build, under the name with which the job starts it. A rehearsal with neutral files would not see that: it starts no Gradle. */
private fun calls() {
    val scripts = Files.list(module.resolve("ci")).use { it.toList() }.filter { "$it".endsWith(".sh") }.joinToString("") { file -> Files.readAllLines(file).filterNot { it.startsWith("#") }.joinToString("\n", postfix = "\n") }
    val named = Regex("(?:step\\.sh |call=\\()(:[\\w:-]+)").findAll(workflowText + stageText + releaseText + scripts).map { it.groupValues[1] }.toSet()
    check(named.size > 5 && listOf(":release:releaseKnown", ":release:releaseStage", ":release:signedFiles").all(named::contains))
    val started = named + SHARED_CALL + IMAGES_CALL + RESULTS_CALL + ORDER_CALL
    val unknown = started - tasks
    check(unknown.isEmpty()) { "no task of this build: $unknown" }
    // And step.sh lets them through.
    val open = Regex("=~ (\\S+) ]]").find(Files.readString(module.resolve("ci/step.sh")))!!.groupValues[1].toRegex()
    check(started.all(open::matches)) { "step.sh refuses a task of the workflows" }
}

/** What the files have to be, and what a later change must not lose unseen. */
private fun workflowFile() {
    val (image, stage, release) = Triple(images, Workflow(stageText), Workflow(releaseText, setOf("workflow_dispatch")))
    same(image.jobs.map { it.name }, listOf("ask", "lumen", "plan", "common", "image", "report"))
    same(stage.jobs.map { it.name }, listOf("stage"))
    // The computer with the keys is no runner and never becomes one. No label of a job names another kind of computer than these.
    same(stage.inputs.keys, setOf("images", "stage", "approval", "publish_runner"))
    check("signing" !in workflowText + stageText + releaseText + formText + Files.readString(source.resolve(STAGE_FORM))) { "a workflow names a computer that signs" }
    same(release.jobs.map { it.name }, listOf("ask", "build", "publish", "offers", "report"))
    same(Files.readAllLines(module.resolve("ci/stable-admitted.tsv")), listOf("model\tdecision")) // no Stable is admitted
    val behind = listOf("lumen", "build", "publish") // an environment and its secret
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
            if (checkout == null) {
                // On the computers of the project one job asks GitHub for the history of main, and the others take the commit that it has named, out of the file that it has kept.
                val own = job.steps.filter { it["name"] in listOf("Only a commit of main", "Get the sources") }.map { it["name"] to (it["env"] as Map<*, *>)["REVISION"] }
                same(own, listOf(if (job.name == "plan") "Only a commit of main" to "\${{ fromJSON(inputs.form).revision }}" else "Get the sources" to "\${{ needs.plan.outputs.revision }}"))
                continue
            }
            same(checkout["persist-credentials"], "false")
            // The buttons take their own commit, a called workflow never the repository of its caller.
            val from = checkout["repository"] to checkout["ref"]
            same(from, when (job.name) {
                "ask", "offers", "report", in behind -> null to null
                else -> "\${{ job.workflow_repository }}" to "\${{ job.workflow_sha }}"
            })
        }
        // One secret, and only in a job behind an environment. The steps that have it start one script and nothing of Gradle, and beside them the job only hangs out what that script gives it.
        for (job in workflow.jobs) {
            val mine = job.steps.filter { "secrets." in "$it" }
            same(mine.isNotEmpty() to (job.environment != null), (job.name in behind).let { it to it })
            if (job.name !in behind) continue
            same(job.environment, if (job.name == "publish") "lumen-release" else "lumen-build")
            val steps = when (job.name) { "lumen" -> "images"; "build" -> "\$STEPS"; else -> "release ota live-catalogue" }
            for (step in mine) {
                same((step["env"] as Map<*, *>)["LUMEN_INFRA_TOKEN"], "\${{ secrets.LUMEN_INFRA_TOKEN }}")
                same("${step["run"]}".trim(), "./image-plan/ci/lumen.sh ${job.environment} $steps")
            }
            if (job.name == "lumen") { same(job.steps.size to job.steps.last(), 2 to mine.single()); continue }
            // Round after round: the script goes on, and what it has to ask is hung out before it goes on again.
            val rounds = job.steps.drop(1).dropLast(1).chunked(2)
            check(rounds.size >= 4) { "${job.name} has too few rounds" }
            rounds.forEachIndexed { i, (go, tell) ->
                same(go in mine, true)
                same(go["if"], if (i == 0) null else "steps.${rounds[i - 1][0]["id"]}.outputs.asked")
                same(tell["if"], "steps.${go["id"]}.outputs.asked")
                same((tell["with"] as Map<*, *>).let { it["name"] to it["path"] }, "\${{ steps.${go["id"]}.outputs.asked }}" to "\${{ runner.temp }}/lumen/asked.md")
            }
            check("lumen/made" in "${job.steps.last()["run"]}") { "${job.name} could end before its last step is done" }
        }
    }
    same(Regex("secrets\\.(\\w+)").findAll(workflowText + stageText + releaseText + formText).map { it.groupValues[1] }.toSet(), setOf("LUMEN_INFRA_TOKEN"))
    // The first job that is called lets only a commit of main through, and before that nothing of the checkout runs.
    image.jobs.single { it.name == "plan" }.steps.let { first ->
        val (main, history) = listOf("Only a commit of main", "Get the history of main").map { name -> first.indexOfFirst { it["name"] == name } }
        val lines = "${first[main]["run"]}".lines()
        fun line(text: String) = lines.indexOfFirst { text in it }
        check(first.first()["name"] == "Only the main form" && history == 1 && main == 2 && first.take(main).none { "checkout" in "$it" || ".sh" in "${it["run"]}" }) { "something of the sources could run before the question about their commit" }
        check(line("git merge-base --is-ancestor \"\$commit\" refs/remotes/origin/main ||") in 0 until line("git checkout") && line("git checkout") < line("revision=\$commit")) { "a commit beside main could run" }
    }
    // A stage asks for its approval before its one task, and an old commit brings no old rules with it.
    stage.jobs.single().steps.let { steps ->
        val names = steps.map { it["name"] }
        val order = listOf("Only the main form, and only once", "Ask GitHub which run made the images", "Read which images they are", "Only images of a commit of main", "Ask the public repository about the approval", "Lay the tables of main beside the programs", "Ask whether the stages before were done", "Let the stage in behind its approval", "Do the stage", "Give the approval back, because the stage has come to no end").map(names::indexOf)
        check(-1 !in order && order == order.sorted()) { "$order" }
        same(steps.mapNotNull { it["run"] as? String }.filter { "step.sh" in it || "release.sh" in it }.map { it.trim() }, listOf("./image-plan/ci/step.sh :image-plan:imageStage", "./image-plan/ci/release.sh", "./image-plan/ci/step.sh :image-plan:imageStageBack"))
        // The programs run behind the gate alone: without a condition of its own a step is left out when one before it has failed.
        same(steps.single { it["name"] == "Do the stage" }["if"], null)
    }
    // The order of a real release: an image is packed with its signed files, and they are asked for before it is made.
    image.jobs.single { it.name == "image" }.steps.mapNotNull { it["run"] as? String }.let { runs ->
        check(runs.indexOfFirst { "bases.sh" in it } < runs.indexOfFirst { "signed.sh" in it } && runs.indexOfFirst { "signed.sh" in it } in 0 until runs.indexOfFirst { "image.args" in it }) { "$runs" }
    }
    // The owner reads in the title what he approves, and in the name of the job from which commit or which images. The gate and the computer with the keys read the same names, see Button.
    for ((text, button) in listOf(workflowText to image, releaseText to release)) text.lines().single { it.startsWith("run-name: ") }.let { title -> check(button.fields.keys.all { "inputs.$it" in title }) { title } }
    same((image.jobs + release.jobs).filter { it.name in behind }.map { it.title }, listOf("lumen \${{ needs.ask.outputs.revision }}", "build \${{ inputs.images || needs.ask.outputs.revision }}", "publish \${{ needs.build.outputs.word }}"))
    // Whoever looks for his run over there finds it by the end of its title, see lumen.sh.
    check("format(' for {0}', inputs.approval)" in formText.lines().single { it.startsWith("run-name: ") })
    // Labels come from a call alone. A button is on a runner of GitHub, whatever somebody types, and there no image is made and none is handed out.
    fun on(label: String) = "\${{ fromJSON(format('[\"self-hosted\",\"{0}\"]', inputs.$label)) }}"
    same(image.jobs.associate { it.name to it.condition }.filterKeys { it in listOf("ask", "plan") }, mapOf("ask" to "\${{ !inputs.form }}", "plan" to "inputs.form"))
    val handed = image.jobs.flatMap { it.steps }.filter { "${it["uses"]}".startsWith("actions/upload-artifact@") }.map { "${(it["with"] as Map<*, *>)["path"]}" }
    check(handed.all { it.startsWith("image-plan/build/image-run/") } && listOf(".img", "github-hosted", "actions/cache").none { it in workflowText }) { "an image or a base could go to GitHub: $handed" }
    // The base of an image comes from the repository that has started the run, into the one job that needs it.
    same(image.jobs.filter { job -> job.steps.any { "bases.sh" in "${it["run"]}" } }.map { it.name }, listOf("image"))
    same(image.jobs.map { it.runsOn }.toSet(), setOf("ubuntu-26.04", on("runner"), on("common_runner")))
    // Two jobs alone write what the others trust, and they have a runner and an account for themselves. Both write in every step: what the first call of a job compiles is up to date for the next one,
    // which would not store it any more, and every later job would compile it again.
    val writers = image.jobs.filter { job -> "LUMEN_SHARED_CACHE_PUSH" in job.env || job.steps.any { "LUMEN_SHARED_CACHE_PUSH" in "$it" || "seed.sh keep" in "$it" } }
    same(image.jobs.filter { it.runsOn == on("common_runner") }.map { it.name } to writers.map { it.name }, listOf("plan", "common").let { it to it })
    check(writers.all { it.env["LUMEN_SHARED_CACHE_PUSH"] == "yes" }) { "a job keeps only a part of what it compiles" }
    same(image.jobs.filter { it.runsOn == "ubuntu-26.04" }.map { it.name } to release.jobs.map { it.runsOn }.toSet(), listOf("ask", "lumen") to setOf("ubuntu-26.04"))
    fun before(workflow: Workflow, name: String): Set<String> = workflow.jobs.single { it.name == name }.needs.let { needs -> needs.toSet() + needs.flatMap { before(workflow, it) } }
    check("build" in before(release, "publish") && "publish" in before(release, "offers") && listOf("build", "publish").all { "ask" in before(release, it) } && "ask" in before(image, "lumen"))
    same(release.jobs.associate { it.name to it.condition }.filterValues { it != null }, mapOf("publish" to "inputs.kind != 'trial'", "report" to "always()")) // a trial goes nowhere
    check("image" in before(image, "report") && "common" in before(image, "image"))
    same(Regex("-Pimage(\\w+)Minutes").findAll(workflowText).map { it.groupValues[1] }.toList(), listOf("Room", "Room")) // the common part and the images
    // Every task that a step names is registered, and every job of the script is used by a step or made for a person or a rehearsal.
    val named = Regex(":image-plan:(\\w+)").findAll(workflowText + stageText + releaseText).map { it.groupValues[1] }.toSet()
    val registered = Regex("^    \"(image\\w+)\" to ", RegexOption.MULTILINE).findAll(Files.readString(module.resolve("ci/image-run.gradle.kts"))).map { it.groupValues[1] }.toSet()
    same(registered - named, setOf("imageStandIn", "imageNothing", "imageCommon"))
    // The question about all tables stands in a script of its own, and the plan comes after it.
    same(named - registered, setOf("matrixCheck"))
    check(":image-plan:matrixCheck :image-plan:imagePlan" in workflowText)

    for (bad in listOf("a: 1\na: 2\n", "a:\n  b: 1\n    c: 2\n", "a: {b: 1}\n", "a: \"x\n", "a: b # c\n", "a: [b, {c}]\n", "a:\n", "- a: 1\n   b: 2\n", "a: &x 1\n")) refused("workflow") { Yaml.read(bad) }
    val scope = Scope(mapOf("a" to jsonOf(mapOf("b" to "x", "none" to ""))), mapOf("success" to false, "always" to true, "cancelled" to false, "failure" to true))
    for ((text, value) in listOf("a.b == 'x'" to true, "a.b != 'x' || a.b" to true, "!cancelled() && (a.none || a.b == 'y')" to false, "a.gone" to false, "always() && !a.none" to true,
        "a.none && fromJSON(a.none).x" to false, "a.none && fromJSON(a.none).x || a.b" to true, "fromJSON(format('[\"{0}\"]', a.b))" to true)) same(Expression.truth(Expression.eval(text, scope)), value)
    same(Expression.holds("a.b == 'x'", scope) to Expression.holds("always() && a.b == 'x'", scope), false to true)
    for (bad in listOf("b.c", "a.b ==", "(a.b", "a.b a.b", "hashFiles('x')", "a.b && fromJSON(a.none)")) check(runCatching { Expression.eval(bad, scope) }.isFailure) { "accepted $bad" }
}

// The whole graph below. bash and step.sh are the real ones, only Gradle is a small program that calls the same job at once.
private val small by lazy { listOf("g0111", "g0082", "g0155", "g0130").associateWith(everything::getValue) }
private val stub by lazy {
    val home = place("stub-gradle")
    val file = Files.createDirectory(home.resolve("bin")).resolve("gradle")
    Files.writeString(file, "#!/bin/sh\nexec \"\$JAVA_HOME/bin/java\" -Xmx128m -XX:TieredStopAtLevel=1 -cp '$classpath' org.lumen.ci.imagerun.GradleStandInKt \"\$@\"\n")
    file.toFile().setExecutable(true)
    home
}
/** Three hosts with room. If a job waits for some all the same, the log of the test says so at once and not only after the half hour of image.yml. */
private fun hosts(root: Path, given: Path, from: Path = source, signs: () -> Boolean = { true }, spoil: (String, Path) -> Unit = { _, _ -> }) =
    LocalRunner(from, root, stub, given, 3, say = { if ("IMAGE ROOM waits" in it) println(it) }, signs = signs, spoil = spoil)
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
    val made = Table.read("imageaccepted-v1", ran.artifacts.resolve("accepted/accepted.tsv")).all("image", 4).map { it[1] }.toSet()
    same(Files.list(work.resolve("graph-check/store")).use { all -> all.map { "${it.fileName}" }.toList() }.filter { it.endsWith(".img") }.map { it.removeSuffix(".img") }.toSet(), made)
}

/** The checkout is the input: the tasks of the root build make the packages and the image. */
private fun graphCheckout() {
    val own = LocalRunner(source, place("graph-checkout"), stub, null, 3, REHEARSED).start(LocalStart(mapOf("models" to "g0111 g0155"), 1), REVISION)
    own.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    own.said("IMAGE CHECK PASS images=2 published=nothing")
    check(own.log.count { "IMAGE COMMON " in it } == 2) // one record for each ABI
    same(own.results.filterValues { it == "skipped" }.keys, setOf("ask", "lumen"))
    // A package that is made in another way than in the common part is found where the image was made.
    val other = LocalRunner(source, place("graph-other"), stub, null, 2, REHEARSED) { job, artifacts ->
        if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}")) { row -> row.groupValues[1] + "00000000" }) }
    }.start(LocalStart(mapOf("target" to "g0111"), 1), REVISION)
    other.states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    other.said("packages differ from the common part")
}
private val REHEARSED = mapOf("LUMEN_IMAGE_REHEARSAL" to "yes")

/** Takes the result of [model] away from what its job has left. */
private fun lose(artifacts: Path, model: String) = Files.walk(artifacts, 2).use { it.toList() }.single { "${it.fileName}" == "image-$model" }.let(LocalRunner::wipe)

/** One image fails. The button of GitHub makes it again in the same run, and the field repeat does it in a new one. The good images are not made twice. */
private fun graphRepeat() {
    val root = place("graph-repeat")
    val given = LocalRunner.neutralInputs(place("graph-repeat-inputs"), small)
    val lost = "g0155"
    var broken = true
    val run = hosts(root, given, spoil = { job, artifacts -> if (job == "image" && broken) lose(artifacts, lost) }).images(LocalStart(mapOf("target" to "all"), 1), REVISION)
    run.upTo(null).states("plan" to "success", "common" to "success", "image" to "success", "report" to "failure")
    val next = graph("", LocalStart(mapOf("repeat" to "9001"), 2), given, root)
    next.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    same(next.hosts.keys.filter { it.startsWith("image ") }.map { it.split(' ')[2] }, listOf(lost))
    same(Table.read("imageresults-v1", next.artifacts.resolve("results/results.tsv")).all("result", 3).map { it.take(2) }, listOf(listOf(lost, "PASS")))
    broken = false
    val after = graph("", LocalStart(mapOf("repeat" to "9002"), 3), given, root)
    after.said("the earlier run has made every image of its plan")
    // A job that failed goes on from what the good ones have left.
    val spoiled = place("graph-again")
    var full = true
    val again = hosts(spoiled, LocalRunner.neutralInputs(place("graph-again-inputs"), small), spoil = { job, artifacts -> if (job == "common" && full) Files.move(artifacts.resolve("common"), spoiled.resolve("away")) }).images(LocalStart(mapOf("target" to "g0111"), 1), REVISION)
    again.upTo(null).states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    full = false
    Files.move(spoiled.resolve("away"), spoiled.resolve("artifacts-1/common"))
    again.again().states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    // Of the images of one job only the one that has failed is made again. That job begins with what its first attempt has left, wherever it runs.
    val part = place("graph-part")
    var bad = true
    val jobs = hosts(part, LocalRunner.neutralInputs(place("graph-part-inputs"), small), spoil = { job, artifacts ->
        if (job == "common" && bad) artifacts.resolve("common/common-arm32.tsv").let { Files.copy(it, part.resolve("good")); Files.writeString(it, "damaged\n") }
    }).images(LocalStart(mapOf("models" to "g0111 g0155"), 1), REVISION)
    val batches = part.resolve("artifacts-1")
    jobs.upTo(null).states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    same(Table.read("imageresults-v1", batches.resolve("results/results.tsv")).all("result", 3).associate { it[0] to it[1] }.getValue("g0111"), "PASS")
    bad = false
    Files.move(part.resolve("good"), batches.resolve("common/common-arm32.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    jobs.again().run { states("plan" to "success", "common" to "success", "image" to "success", "report" to "success"); check(log.count { "IMAGE BUILT g0111 " in it } == 1 && log.any { "1 made before" in it }) { "$log" } }
}

/** Which images a job makes: every one once, those of one version and one base together, and all jobs about as long as each other. */
private fun batches() {
    val given = inputs("batches-inputs")
    fun rows(models: List<String>, slots: Int, versions: Map<String, String> = emptyMap()): List<List<String>> {
        val plan = plan(form("choose", models = models.joinToString(" ")), given)
        val images = plan.images.map { image -> versions[image.model]?.let { image.copy(made = image.made + ("version" to it)) } ?: image }
        return ImagePlan(plan.run, plan.kind, plan.version, true, slots, plan.releases, images, emptyMap()).batches().map { batch -> batch.map { it.model } }
    }
    val all = registry.planned().map { it.id }
    rows(all, 3).let { jobs ->
        same(jobs.flatten().sorted(), all.sorted())
        same(jobs.size, (all.size + ImagePlan.MOST - 1) / ImagePlan.MOST)
        val long = jobs.map { job -> plan(form("choose", models = job.joinToString(" ")), given).images.sumOf { it.seconds } }
        check(long == long.sortedDescending() && long.first() < long.last() * 1.5) { "$long" }
    }
    // As many jobs as there are places, but none without an image.
    same(rows(listOf("g0111"), 3), listOf(listOf("g0111")))
    same(rows(listOf("g0111", "g0063", "g0155"), 3).map { it.size }, listOf(1, 1, 1))
    same(rows(listOf("g0111", "g0063", "g0155", "g0171"), 1).size, 1)
    // Images of one version stand together, because one call makes them.
    same(rows(listOf("g0063", "g0067", "g0070", "g0111"), 2, mapOf("g0063" to "1.0.10-beta2", "g0067" to "1.0.10-beta1", "g0070" to "1.0.10-beta2", "g0111" to "1.0.10-beta1")).map { it.toSet() }.toSet(), setOf(setOf("g0067", "g0111"), setOf("g0063", "g0070")))
    val handed = plan(form("choose", models = "g0111 g0155"), given).outputs(sha(1)).getValue("images")
    same(rowsOf(com.google.gson.JsonParser.parseString(handed)).map { it.keySet() }, List(2) { setOf("batch", "models") })
}

/** The lines of image.yml that bring the sources, with a GitHub that is a folder here: only a commit of main gets in, and only `plan` asks GitHub. */
private fun sources() {
    val root = place("sources")
    val hub = Files.createDirectories(root.resolve("hub/${ImageCaller.PUBLIC}"))
    val seed = Files.createDirectory(root.resolve("seed"))
    val quiet = mapOf("PATH" to "/usr/bin:/bin", "HOME" to "$root", "LUMEN_SEED" to "$seed", "REPOSITORY" to ImageCaller.PUBLIC, "GIT_AUTHOR_NAME" to "n", "GIT_AUTHOR_EMAIL" to "n@n", "GIT_COMMITTER_NAME" to "n", "GIT_COMMITTER_EMAIL" to "n@n", "GIT_CONFIG_NOSYSTEM" to "1")
    val reached = mapOf("GIT_CONFIG_COUNT" to "1", "GIT_CONFIG_KEY_0" to "url.file://$root/hub/.insteadOf", "GIT_CONFIG_VALUE_0" to "https://github.com/")
    val away = mapOf("GIT_ALLOW_PROTOCOL" to "file") // whoever asks GitHub now gets a refusal at once
    fun bash(place: Path, text: String, env: Map<String, String>): Pair<Int, String> {
        val builder = ProcessBuilder("/usr/bin/bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", text).directory(place.toFile()).redirectErrorStream(true)
        builder.environment().run { clear(); putAll(quiet + env) }
        return builder.start().let { process -> process.outputStream.close(); val said = String(process.inputStream.readAllBytes()); process.waitFor() to said }
    }
    fun git(place: Path, text: String) = bash(place, text, emptyMap()).let { (exit, said) -> check(exit == 0) { said }; said.trim() }
    for (name in listOf("seed.sh", "signed.sh")) Files.copy(module.resolve("ci/$name"), Files.createDirectories(hub.resolve("image-plan/ci")).resolve(name))
    for (name in listOf("gradle/wrapper/gradle-wrapper.properties", "gradle/libs.versions.toml", "gradle/verification-metadata.xml", "build-logic/build.gradle.kts")) hub.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "neutral\n") }
    git(hub, "git -c init.defaultBranch=main init --quiet . && git add . && git commit --quiet -m one && git tag good && git checkout --quiet -b side && git commit --quiet --allow-empty -m beside && git tag beside && git checkout --quiet main")
    val (one, beside) = listOf("main", "side").map { git(hub, "git rev-parse $it") }
    val steps = images.jobs.associate { job -> job.name to job.steps.filter { "git " in "${it["run"]}" }.associate { "${it["name"]}" to "${it["run"]}" } }
    var number = 0
    fun begin(revision: String, env: Map<String, String> = reached): Triple<Int, String, Path> {
        val place = Files.createDirectories(root.resolve("work-${number++}/checkout"))
        val own = env + mapOf("REVISION" to revision, "GITHUB_OUTPUT" to "${place.resolveSibling("output")}")
        for (name in listOf("Get the history of main", "Only a commit of main")) bash(place, steps.getValue("plan").getValue(name), own).let { (exit, said) -> if (exit != 0) return Triple(exit, said, place) }
        return Triple(0, Files.readString(place.resolveSibling("output")).trim(), place)
    }
    for (word in listOf("main", "good", one)) same(begin(word).run { first to second }, 0 to "revision=$one")
    for ((word, reason) in listOf("beside" to "this commit is not on main", beside to "this commit is not on main", "gone" to "main has no such commit", "--upload-pack=x" to "revision is main, a tag or a commit")) {
        val (exit, said, place) = begin(word)
        check(exit != 0 && reason in said && Files.notExists(place.resolve("image-plan"))) { "$word: $said" }
    }
    // What it keeps is enough for every other job, and nobody asks GitHub any more.
    fun keep(place: Path) = bash(place, "./image-plan/ci/seed.sh keep", mapOf("GRADLE_USER_HOME" to "$root/none")).let { (exit, said) -> check(exit == 0) { said } }
    keep(begin("main").third)
    fun get(job: String, revision: String, env: Map<String, String>): Pair<Int, Path> = Files.createDirectories(root.resolve("work-${number++}/checkout")).let { place -> bash(place, steps.getValue(job).getValue("Get the sources"), env + ("REVISION" to revision)).first to place }
    for (job in listOf("common", "image", "report")) get(job, one, away).let { (exit, place) -> same(listOf(exit, git(place, "git rev-parse HEAD"), git(place, "git status --porcelain")), listOf(0, one, "")) }
    // The next commit: only what is new comes from GitHub, and the kept files do not become more and more.
    val later = (1..6).map { n -> git(hub, "git commit --quiet --allow-empty -m $n && git rev-parse HEAD").also { begin("main").let { (exit, said, place) -> same(exit to said, 0 to "revision=$it"); keep(place) } } }
    same(Files.list(seed).use { all -> all.map { "${it.fileName}" }.toList() }.size, 4)
    get("image", later.last(), away).let { (exit, place) -> same(exit to git(place, "git rev-parse HEAD"), 0 to later.last()) }
    // A damaged file gives nothing, and neither does one with another commit under this name. Then GitHub is asked.
    val kept = seed.resolve("sources-${later.last()}.bundle")
    for (damage in listOf<() -> Unit>({ Files.write(kept, Files.readAllBytes(kept).also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }, { Files.delete(kept) })) {
        damage()
        check(get("image", later.last(), away).first != 0) { "a damaged history was taken" }
        get("image", later.last(), reached).let { (exit, place) -> same(exit to git(place, "git rev-parse HEAD"), 0 to later.last()) }
    }
    Files.copy(seed.resolve("sources-${later[4]}.bundle"), kept)
    check(get("image", later.last(), away).first != 0) { "another commit was taken for this one" }
}

private fun graphRefused() {
    for ((form, reason) in listOf(emptyMap<String, String>() to "choose a model, a family, a brand or all",
        mapOf("target" to "g0058", "kind" to "beta") to "no way of delivery", mapOf("models" to "g9999") to "unknown model or family")) {
        val ran = graph("graph-refused-${reason.hashCode()}", LocalStart(form, 1))
        ran.states("plan" to "failure")
        ran.said(reason)
        // The person who pressed the button reads the reason on the page of the run.
        check(reason in Files.readString(work.resolve("graph-refused-${reason.hashCode()}/r_1/summary-1.md")))
    }
    refused("target is not one of the words of the form") { graph("graph-word", LocalStart(mapOf("target" to "family-rs20,family-rs30"), 1)) }
}

/** The button of the public repository for a check: the form is asked first, the owner lets it go, and the form of the private repository gets the same fields. */
private fun graphButton() {
    val root = place("graph-button")
    // A check has the version of no release, so it asks nobody for a signature.
    val given = LocalRunner.neutralInputs(place("graph-button-inputs"), small)
    given.resolve("models.tsv").let { Files.writeString(it, Files.readString(it).replace("1.0.10-beta1", LOCAL)) }
    val host = hosts(root, given)
    val ran = host.start(LocalStart(mapOf("models" to "g0082"), 1, button = true), REVISION)
    ran.states("ask" to "success", "lumen" to "success")
    same(ran.results.filterValues { it == "skipped" }.keys, setOf("plan", "common", "image", "report")) // nothing is built on a runner of GitHub
    for (said in listOf("IMAGE PLAN kind=check images=", "IMAGE ASK check ")) ran.said("${said}1")
    // What comes back to the public page names no computer, and the private one does.
    val page = Files.readString(root.resolve("artifacts-2/public/public.md"))
    check("| g0082 | built |" in page && "word" !in page && "r_1" !in page) { page }
    check(Regex("\\| r_[123] \\|").containsMatchIn(Files.readString(root.resolve(ran.hosts.getValue("ask")).resolveSibling("r_1/summary-2.md"))))
    // A form that cannot be done asks nobody for an approval.
    val wrong = host.start(LocalStart(mapOf("models" to "g9999"), 3, button = true), REVISION)
    wrong.states("ask" to "failure")
    // What an earlier run has not finished is known there alone, and so is whether it left something open. The answer comes back.
    val again = host.start(LocalStart(mapOf("repeat" to "9002"), 4, button = true), REVISION)
    again.states("ask" to "success", "lumen" to "failure")
    check("the earlier run has made every image of its plan" in Files.readString(root.resolve("artifacts-5/public/public.md")))
}

private val WAY = arrayOf("ask" to "success", "build" to "success", "publish" to "success", "offers" to "success", "report" to "success")

/** The one button of a release, from the choice of the models to the report. The owner is asked twice, and nobody does anything else. */
private fun graphRelease() {
    val root = place("graph-release")
    val host = hosts(root, LocalRunner.neutralInputs(place("graph-release-inputs"), small))
    val beta = mapOf("models" to "g0082 g0155", "kind" to "beta")
    // Nobody lets it go. Nothing starts on the computers of the project.
    host.start(LocalRelease(beta, emptyList()), REVISION).run { states("ask" to "success", "build" to "failure", "report" to "success"); said("waits for the approval of lumen-build") }
    check(Files.list(root.resolve("store")).use { it.count() } == 0L && Files.list(root.resolve("releases")).use { it.count() } == 0L)
    // The owner lets only the build go. The images are made, signed and prepared, and nothing is published.
    val half = host.release(LocalRelease(beta, listOf("lumen-build")), REVISION)
    half.upTo(null).run {
        states("ask" to "success", "build" to "success", "publish" to "failure", "report" to "success")
        said("JOB build asks for lumen-build: build $REVISION")
        said("IMAGE APPROVED take by ${LocalRunner.OWNER.login}")
        said("STAGE take done: g0082 1.0.10-beta1 g0155 1.0.10-beta1, images g0082 g0155")
        check(log.none { "STAGE release" in it })
    }
    val word = half.reached
    val first = root.resolve("releases").let { all -> Files.list(all).use { it.toList() }.single() }
    same("${first.fileName}", word)
    // The release has the images that the report has accepted.
    val accepted = Files.list(root).use { all -> all.filter { "${it.fileName}".matches(Regex("artifacts-[0-9]+")) }.toList() }.single().resolve("accepted")
    same(filesOf(first.resolve("images")).mapValues { look(it.value).sha256 }, Table.read("imageaccepted-v1", accepted.resolve("accepted.tsv")).all("image", 4).flatMap { listOf("${it[0]}/$IMAGE_FILE" to it[1], "${it[0]}/summary.tsv" to it[3]) }.toMap().toSortedMap())
    // The next day he lets the rest go, for exactly these images.
    host.start(LocalRelease(mapOf("images" to word)), REVISION).run {
        states(*WAY)
        said("JOB build asks for lumen-build: build $word")
        said("JOB publish asks for lumen-release: publish $word")
        for (stage in Button.STAGES) said("STAGE $stage done: g0082 1.0.10-beta1")
        check(log.count { "IMAGE PLAN kind=" in it } == 1) { "the images were made twice" }
    }
    // All of it in one go.
    host.start(LocalRelease(mapOf("target" to "g0111")), REVISION).run {
        states(*WAY)
        said("STAGE live-catalogue done: g0111 1.0.10-beta1")
        same(Files.readString(artifacts.resolve("after-release/summary.md")), "neutral report of g0111, ask=success,build=success,publish=success,offers=success\n")
    }
    // A trial is signed and goes no further, and nobody is asked about a publication.
    host.start(LocalRelease(mapOf("target" to "g0111", "kind" to "trial")), REVISION).run {
        states("ask" to "success", "build" to "success", "report" to "success")
        said("IMAGE PLAN kind=trial images=1")
    }
    // One that only our computers can refuse comes back with its reason, and is not tried again.
    host.start(LocalRelease(mapOf("target" to "g0058")), REVISION).run {
        states("ask" to "success", "build" to "failure", "report" to "success")
        same(log.takeLastWhile { "JOB ask" !in it }.count { "JOB plan" in it && "failure" in it }, 1)
    }
}

/** The one gate behind the approval asks again, whoever has started a stage and whatever he says. */
private fun graphStages() {
    val root = place("graph-stages")
    val host = hosts(root, LocalRunner.neutralInputs(place("graph-stages-inputs"), small))
    for (number in 1L..2) host.start(LocalStart(mapOf("target" to "g0082", "kind" to "beta"), number), REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    fun stage(asked: LocalStage) = host.start(asked, REVISION).also { it.states("stage" to "failure") }
    stage(LocalStage(1, "ota", 1)).said("the stage take was not done for these images")
    stage(LocalStage(1, "take", 1, approved = false)).said("is not at work: waiting")
    host.start(LocalStage(1, "take", 2), REVISION).states("stage" to "success")
    stage(LocalStage(1, "take", 2)).said("this approval of lumen-build was used already for the stage take")
    host.start(LocalStage(1, "take", 2, again = 2), REVISION).states("stage" to "success") // the owner was asked again
    stage(LocalStage(1, "take", 3, attempt = 2)).said("this run is not started again")
    stage(LocalStage(1, "take", 4, word = "9001.${"0".repeat(40)}")).said("it has no job \"build 9001.")
    stage(LocalStage(1, "release", 5, job = "publish ${host.word(2)}")).said("so the approval is for something else")
    // The commit is enough only for the run that has made the images itself.
    stage(LocalStage(1, "take", 6, job = "build $REVISION")).said("so the approval is for something else")
    // The image of the one model with ext4 has another name. No way of delivery is open for it, so its image is only checked.
    val ext4 = hosts(place("graph-ext4"), LocalRunner.neutralInputs(place("graph-ext4-inputs"), mapOf("g0058" to "arm32-legacy")))
    ext4.start(LocalStart(mapOf("target" to "g0058"), 1), REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
}

/** A computer goes off in the middle of its job. Its images go to the others, and nobody presses anything. */
private fun graphAway() {
    val given = LocalRunner.neutralInputs(place("graph-away-inputs"), small)
    val ran = LocalRunner(source, place("graph-away"), stub, given, 3, away = { it == "r_2" }).start(LocalRelease(mapOf("target" to "all")), REVISION)
    ran.states(*WAY)
    ran.said("the runner has lost its contact with GitHub")
    check(ran.log.filter { " on r_2 " in it }.all { "failure" in it }) { "a computer that is off has made something" }
    same(ran.log.count { "IMAGE PLAN kind=" in it }, 1) // only what has failed is made again
}

/** The computer with the keys is off, or refuses. The run ends instead of waiting on a runner, says who waits, and goes on where it stopped. */
private fun graphWaits() {
    val root = place("graph-waits")
    val given = LocalRunner.neutralInputs(place("graph-waits-inputs"), small)
    var signs = false
    val host = hosts(root, given, signs = { signs })
    // Started by a person over there: nobody could prove an approval, so a person answers.
    val run = host.images(LocalStart(mapOf("models" to "g0082 g0155", "kind" to "beta"), 1), REVISION)
    val first = run.upTo(null)
    first.states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
    for (model in listOf("g0082", "g0155")) first.said("$model waits for its signature")
    first.said("2 of 2 images wait for their signature")
    check("2 of them wait for their signature: g0082 g0155. Start `signer.jar`" in Files.readString(root.resolve("artifacts-1/public/public.md")))
    // Each model asks one question, and no image was made without its answer.
    val asked = { Files.list(root.resolve("handover")).use { all -> all.map { "${it.fileName}" }.sorted().toList() } }
    same(asked().map { it.substringBeforeLast('-') }, listOf("files-g0082", "files-g0155"))
    same(Files.list(root.resolve("store")).use { it.count() }, 0L)
    // The person at that computer has answered, and the failed jobs start again. The question is the same one, so nobody is asked twice.
    val before = asked()
    LocalRunner.neutralSigner(root.resolve("handover"))
    run.again().states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    same(asked(), before)

    // Started by the button: the questions become one table, whose name the public run hangs out. Without an answer it stops, and its own button goes on with the same images.
    val button = place("graph-waits-button")
    val waiting = hosts(button, given, signs = { signs }).release(LocalRelease(mapOf("models" to "g0082 g0155")), REVISION)
    val stopped = waiting.upTo(null)
    stopped.states("ask" to "success", "build" to "failure", "report" to "success")
    stopped.said("the computer with the keys does not answer asked-")
    val name = Files.list(stopped.artifacts).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith("asked-") }.toList() }.single()
    val table = button.resolve("handover/$name.tsv").let { Asked.read("${it.fileName}", Files.readString(it)) }
    same(listOf(table.commit, table.images, table.stage, table.questions.size), listOf(REVISION, null, "images", 2))
    for ((question, sha256) in table.questions) same(look(button.resolve("handover/$question/job.tsv")).sha256, sha256)
    check("The computer with the keys is asked for it as `$name`" in Files.readString(stopped.artifacts.resolve("$name/asked.md")) && "It has never looked here by itself" in Files.readString(stopped.artifacts.resolve("$name/asked.md")))
    LocalRunner.neutralSigner(button.resolve("handover"), table.questions.keys)
    signs = true
    // Two stages wait for a signature too. Each gives its approval back, and the same one is good again.
    for (stage in listOf("take", "live-catalogue")) Files.createFile(button.resolve("releases/waits-$stage"))
    waiting.again().run {
        states(*WAY)
        for (stage in listOf("take", "live-catalogue")) { said("STAGE $stage waits"); said("IMAGE APPROVAL of $stage given back"); said("STAGE $stage done") }
        said("IMAGE ASKED 1 questions as asked-")
        same(log.count { "IMAGE PLAN kind=" in it }, 1)
    }

    // An answer that somebody has changed is found by whoever takes it.
    val spoiled = place("graph-waits-spoiled")
    signs = false
    val other = hosts(spoiled, given, signs = { signs }).images(LocalStart(mapOf("models" to "g0155", "kind" to "beta"), 1), REVISION)
    other.upTo(null)
    LocalRunner.neutralSigner(spoiled.resolve("handover"))
    val object1 = Files.walk(spoiled.resolve("handover")).use { all -> all.filter { "/answer/objects/" in "$it" }.toList() }.single()
    Files.writeString(object1, "something else\n")
    other.again().run { states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure"); said("the signed files of g0155 are refused") }
}

/** One model of a start is at its last beta and the other one is not. Then its number is raised by the form. */
private fun graphRaised() {
    val root = place("graph-raised")
    val given = LocalRunner.neutralInputs(place("graph-raised-inputs"), small, listOf(release("z9x-1.1.0-beta49", "g0082"), release("x50-1.0.10-beta3", "g0111")))
    val host = hosts(root, given)
    fun start(number: Long, vararg form: Pair<String, String>) = host.start(LocalStart(mapOf("kind" to "beta", *form), number), REVISION)
    start(1, "target" to "brand-xgimi", "delivery" to "ota").said("IMAGE LEFT OUT g0082: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1")
    val stopped = start(2, "target" to "g0082")
    stopped.states("plan" to "failure")
    check("$RAISE 1.1.1" in Files.readString(root.resolve("r_1/summary-2.md")))
    start(3, "target" to "g0082", "version" to "1.1.1").states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
}

/** What GitHub has to say about the public run before a stage goes on, each way with its refusal. */
private fun approvals() {
    val accepted = Files.writeString(work.resolve("approved.tsv"), "neutral\n")
    val word = Approval.word("9001", accepted)
    check(word.matches(Button.word) && "release $word".length < 70) { "GitHub may cut the title: $word" }
    val people = listOf(LocalRunner.OWNER, Approver("Second", 2))
    fun plan(approval: Long?) = ImagePlan(run, Kind.BETA, "auto", true, 1, "0".repeat(64), emptyList(), emptyMap(), approval)
    var number = 0
    fun by(env: Map<String, String> = emptyMap(), stage: String = "take", approved: Boolean = true, now: Instant = Instant.now(), job: String? = null, by: Long? = null, damage: (Path) -> Unit = {}, change: (com.google.gson.JsonObject) -> Unit = {}): String {
        val answers = LocalRunner.answers(place("approval-${number++}"), LocalStage(1, stage, 7, approved, job = job), REVISION, word, change).also(damage)
        return Approval(mapOf("LUMEN_APPROVAL" to "7", "LUMEN_APPROVAL_PLACE" to "$answers") + env, people) { now }.by(stage, plan(by), accepted)
    }
    fun set(name: String, value: Any) = { run: com.google.gson.JsonObject -> run.add(name, com.google.gson.Gson().toJsonTree(value)) }
    fun answer(name: String, text: String) = { place: Path -> Files.writeString(place.resolve(name), text); Unit }
    fun replaced(name: String, old: String, new: String) = { place: Path -> place.resolve(name).let { file -> Files.readString(file).let { check(old in it) { it }; Files.writeString(file, it.replace(old, new)) } }; Unit }
    fun review(login: String, state: String = "approved", place: String = "lumen-build", id: Long = if (login == LocalRunner.OWNER.login) LocalRunner.OWNER.id else 2) = """{"state":"$state","environments":[{"name":"$place"}],"user":{"login":"$login","id":$id}}"""
    same(Button.STAGES.map { by(stage = it) }.toSet(), setOf(LocalRunner.OWNER.login))
    same(by(damage = answer("reviews.json", "[${review("SECOND")}]")), "Second")
    // The run that has made the images is known by them. Any other one has to name them, and for a publication every one has to.
    same(by(job = "build $REVISION", by = 7), LocalRunner.OWNER.login)
    for ((made, stage) in listOf(8L to "take", null to "take", 7L to "release")) refused("so the approval is for something else") { by(stage = stage, job = if (stage == "take") "build $REVISION" else "publish $REVISION", by = made) }
    refused("GitHub has answered about another run") { by(mapOf("LUMEN_APPROVAL" to "8")) }
    refused("nobody has asked GitHub") { by(mapOf("LUMEN_APPROVAL_PLACE" to "")) }
    refused("is not at work: waiting") { by(approved = false) }
    val fork = mapOf("full_name" to "somebody/lumen-os")
    for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("repository", fork, "from another repository"), Triple("head_repository", fork, "from another repository"),
        Triple("path", ".github/workflows/image.yml", "of another workflow"), Triple("event", "push", "not started by hand on main"), Triple("head_branch", "other", "not started by hand on main"),
        Triple("run_attempt", 0, "which attempt"), Triple("conclusion", "cancelled", "has ended with cancelled"), Triple("conclusion", "success", "has ended with success"), Triple("conclusion", "failure", "has ended with failure"),
        Triple("head_sha", "main", "names no commit"))) refused(reason) { by(change = set(name, value)) }
    // The job that was let go has these very images in its name and is at work.
    for ((old, new, reason) in listOf(Triple("build $word", "build 9001.${"0".repeat(40)}", "something else"), Triple("build $word", "build $word and more", "something else"), Triple("build $word", "publish $word", "something else"),
        Triple("in_progress", "completed", "is not at work: completed"), Triple("in_progress", "queued", "is not at work: queued"))) refused(reason) { by(damage = replaced("jobs.json", old, new)) }
    refused("began more than 24 hours ago") { by(now = Instant.now().plus(Duration.ofHours(25))) }
    refused("began more than 24 hours ago") { by(now = Instant.now().minus(Duration.ofHours(1))) } // a clock that is far behind
    refused("does not say when its job began") { by(damage = replaced("jobs.json", "\"started_at\"", "\"begun\"")) }
    for (text in listOf("""{"status":"diverged","merge_base_commit":{"sha":"$REVISION"}}""", """{"status":"ahead","merge_base_commit":{"sha":"${REVISION.reversed()}"}}""", """{"message":"Not Found"}""", "[]"))
        refused("its commit is not on main") { by(damage = answer("main.json", text)) }
    for (reviews in listOf("[]", "[${review(LocalRunner.OWNER.login, place = "lumen-release")}]", """{"message":"Not Found"}""")) refused("nobody has approved lumen-build") { by(damage = answer("reviews.json", reviews)) }
    refused("nobody has approved lumen-release") { by(stage = "ota", damage = answer("reviews.json", "[${review(LocalRunner.OWNER.login)}]")) } // the build alone publishes nothing
    refused("lumen-build was refused") { by(damage = answer("reviews.json", "[${review(LocalRunner.OWNER.login)},${review(LocalRunner.OWNER.login, "rejected")}]")) }
    for (other in listOf(review("somebody", id = 9), review(LocalRunner.OWNER.login, id = 9), review("somebody", id = LocalRunner.OWNER.id))) refused("approved by nobody who may do that") { by(damage = answer("reviews.json", "[$other]")) }
    refused("cannot be read: run.json") { by(damage = answer("run.json", "<html>")) }
    for (name in listOf("reviews.json", "jobs.json", "main.json")) refused("cannot be read: $name") { by(damage = { Files.delete(it.resolve(name)) }) }
    // Once for each stage, and once more when the owner was asked again. Another stage of the same run has an approval of its own.
    val state = HostState(place("approval-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, inputs("approval-inputs", mapOf("g0111" to "arm64")))
    fun of(run: String, again: Int = 1) = Approval(mapOf("LUMEN_APPROVAL" to run, "LUMEN_APPROVAL_PLACE" to "${LocalRunner.answers(place("approval-${number++}"), LocalStage(1, "take", run.toLongOrNull() ?: 0, again = again), REVISION, word)}"))
    of("7").use("take", state); of("7").use("release", state); of("8").use("take", state); of("7", 2).use("take", state)
    refused("this approval of lumen-build was used already for the stage take") { of("7").use("take", state) }
    refused("LUMEN_APPROVAL is the number of a run") { of("../7").use("take", state) }
    // Given back it is good once more, and nobody gives back what was not taken.
    of("7").back("take", state)
    of("7").use("take", state)
    refused("this approval of lumen-release was not in use for the stage ota") { of("7").back("ota", state) }
    // What may stand on a public page.
    same(publicText("made on r_12, for ur_1\n"), "made on a computer, for ur_1\n")
    for (secret in listOf("see /home" + "/me/x", "at 192.168" + ".8.1")) check(publicText("one\n$secret\n").let { secret !in it && "It is in the private run" in it })
}

/** The table of all questions of one run: its name is its digest, so whoever changes one of them has another table. And what the builds see of the computer that answers. */
private fun questions() {
    val sha256 = listOf("one", "two").map { digest(it) }
    val asked = sha256.associateBy { "files-g0111-${it.take(16)}" }
    val table = Asked(7, REVISION, null, Button.IMAGES, asked)
    same(Asked.read("${table.name}.tsv", table.text).run { listOf(approval, commit, images, stage, questions) }, listOf(7L, REVISION, null, "images", asked.toSortedMap()))
    val word = "9001.${"ab".repeat(20)}"
    same(Asked.read(Asked(7, REVISION, word, "take", asked).name + ".tsv", Asked(7, REVISION, word, "take", asked).text).images, word)
    fun wrong(block: () -> Any?) = check(runCatching(block).exceptionOrNull() is IllegalArgumentException) { "accepted" }
    for ((old, new) in listOf("approval\t7" to "approval\t8", sha256[0] to sha256[1], "END\t2" to "END\t1", "stage\timages" to "stage\ttake", "lumen-asked\t1" to "lumen-asked\t2")) wrong { Asked.read("${table.name}.tsv", table.text.replace(old, new).also { check(it != table.text) }) }
    for (short in listOf(table.text.dropLast(1), "", table.text.lines().take(4).joinToString("\n"))) wrong { Asked.read("${table.name}.tsv", short) }
    for (made in listOf({ Asked(0, REVISION, null, "images", asked) }, { Asked(7, "main", null, "images", asked) }, { Asked(7, REVISION, null, "take", asked) }, { Asked(7, REVISION, word, "images", asked) }, { Asked(7, REVISION, word, "sign", asked) },
        { Asked(7, REVISION, null, "images", emptyMap()) }, { Asked(7, REVISION, null, "images", mapOf("files-g0111-${"0".repeat(16)}" to sha256[0])) })) wrong(made)

    val folder = place("questions")
    val now = Instant.now()
    val questions = Questions(mapOf("LUMEN_HANDOVER" to "$folder")) { now }
    check(questions.lay(table).let { "as `${table.name}`" in it && "It has never looked here by itself" in it })
    same(Files.readString(folder.resolve("${table.name}.tsv")), table.text)
    val seen = Files.createFile(folder.resolve(Questions.SEEN))
    fun after(minutes: Long): String { Files.setLastModifiedTime(seen, java.nio.file.attribute.FileTime.from(now.minus(Duration.ofMinutes(minutes)))); return questions.lay(table).substringAfter("answered. ") }
    same(listOf(1L, 40, 300).map(::after), listOf("It is at work and looks every minute.", "It has not looked here for 40 minutes: is it on?", "It has not looked here for 5 hours: is it on?"))
    same(Files.list(folder).use { it.count() }, 2L) // laid down once, and no draft is left
    for (env in listOf(emptyMap(), mapOf("LUMEN_HANDOVER" to "${folder.resolve("nothing")}"))) refused("this runner names no LUMEN_HANDOVER") { Questions(env) }
    val waits = Files.writeString(work.resolve("waits-g0111"), asked.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    same(Questions.read(listOf(waits)), asked)
    refused("a file about the questions is damaged") { Questions.read(listOf(Files.writeString(waits, "1.0.10-beta1\n"))) }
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
          */actions/runs/7/jobs*) answer jobs ;;
          */workflows/*.yml/runs\?event=workflow_dispatch*) if [[ -e ${'$'}FAKE/found ]]; then cat "${'$'}FAKE/found"; else echo '{"workflow_runs":[]}'; fi ;;
          */compare/*...main*) answer main ;;
          */workflows/stage.yml/runs*) answer stages ;;
          */workflows/check.yml/runs*) answer checks ;;
          */dispatches) if [[ -e ${'$'}FAKE/refuse ]]; then echo '{"message":"Bad credentials"}'; exit 22; fi; touch "${'$'}FAKE/next"; echo '{"workflow_run_id":42,"run_url":"x","html_url":"y"}' ;;
          */runs/42/rerun-failed-jobs) touch "${'$'}FAKE/next" ;;
          */runs/42) if [[ -e ${'$'}FAKE/next ]]; then rm "${'$'}FAKE/next"; echo x >> "${'$'}FAKE/tries"; echo '{"run_attempt":1,"status":"in_progress","conclusion":null}'
            else n=${'$'}(wc -l < "${'$'}FAKE/tries"); printf '{"run_attempt":%s,"status":"completed","conclusion":"%s"}' "${'$'}n" "${'$'}(sed -n "${'$'}{n}p" "${'$'}FAKE/ends")"; fi ;;
          */runs/42/artifacts*) echo '{"artifacts":[{"id":5}]}' ;;
          */artifacts/5/zip) cp "${'$'}FAKE/zip-${'$'}(wc -l < "${'$'}FAKE/tries" | tr -d ' ')" "${'$'}out" ;;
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
    val answers = mapOf("run" to json(mapOf("id" to 7, "head_sha" to REVISION)), "reviews" to "[]", "jobs" to "{}", "main" to "{}")
    ask(answers, mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").let { (exit, text, here) ->
        check(exit == 0 && Files.readAllLines(here.resolve("env")) == listOf("LUMEN_APPROVAL_PLACE=${here.resolve("approval")}", "LUMEN_TABLES_COMMIT=$REVISION")) { text }
        same(filesOf(here.resolve("approval")).keys, setOf("run.json", "reviews.json", "jobs.json", "main.json"))
        check(Files.readAllLines(here.resolve("asked")).all { it.startsWith("https://api.github.com/repos/${ImageCaller.PUBLIC}/") })
    }
    check(ask(answers + ("run" to """{"id":7,"head_sha":"x...y"}"""), mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").first != 0)
    check(ask(answers, mapOf("LUMEN_APPROVAL" to "7/../8"), "approval.sh").first != 0)
    // Only a run that ended well, with the whole title.
    val stage = made + mapOf("path" to ".github/workflows/stage.yml", "run_attempt" to 1, "referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@$REVISION", "sha" to REVISION)))
    fun stages(vararg runs: Map<String, Any>) = mapOf("stages" to json(mapOf("workflow_runs" to runs.map { stage + it })))
    fun run(id: Int, title: String) = mapOf<String, Any>("id" to id, "display_title" to title)
    val done = stages(run(5, "take $word"), run(4, "release $word"), run(3, "take $word"))
    fun output(files: Map<String, String>, stage: String, commit: String = REVISION) = ask(files, mapOf("LUMEN_STAGE" to stage, "COMMIT" to commit), "before.sh").second
    same(Button.STAGES.map { output(done, it) }, listOf("", "take was done in run 5\n", "take was done in run 5\nrelease was done in run 4\n", "take was done in run 5\nrelease was done in run 4\n"))
    // The title alone is no stage: whatever else GitHub says about that run has to be right too, and the same commit has judged there.
    val take = run(5, "take $word")
    for (other in listOf(null, run(5, "take ${word}c"), run(5, "take 9001.${"cd".repeat(20)}"), take + ("conclusion" to "failure"), take + ("status" to "in_progress"), take + ("run_attempt" to 2), take + ("event" to "push"), take + ("head_branch" to "other"),
        take + ("path" to ".github/workflows/other.yml"), take + ("repository" to mapOf("full_name" to "a/b")), take + ("head_repository" to mapOf("full_name" to "a/b")), take + ("referenced_workflows" to emptyList<Any>()),
        take + ("referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@main", "sha" to REVISION))), take + ("referenced_workflows" to listOf(mapOf("path" to "somebody/lumen-os/$STAGE@$REVISION", "sha" to REVISION)))))
        check("the stage take was not done for these images" in output(if (other == null) stages() else stages(other), "release")) { "$other" }
    check("by the rules of ${REVISION.reversed()}" in output(done, "release", REVISION.reversed()))
    check("no such stage" in output(done, "everything"))
    // A beta or a stable is made of a commit that main has asked everything. A run of a pull request is no such run, whatever it says about the same commit.
    val checked = mapOf("id" to 11, "head_sha" to REVISION, "event" to "push", "head_branch" to "main", "path" to ".github/workflows/check.yml", "status" to "completed", "conclusion" to "success", "head_repository" to mapOf("full_name" to ImageCaller.PUBLIC))
    fun asked(vararg runs: Map<String, Any>) = ask(mapOf("checks" to json(mapOf("workflow_runs" to runs.toList()))), mapOf("REPOSITORY" to ImageCaller.PUBLIC, "COMMIT" to REVISION), "checked.sh")
    asked(checked + ("conclusion" to "failure"), checked).let { (exit, text, here) -> check(exit == 0 && "in run 11" in text && "head_sha=$REVISION" in Files.readString(here.resolve("asked"))) { text } }
    for (other in listOf(null, checked + ("conclusion" to "failure"), checked + ("status" to "in_progress"), checked + ("event" to "pull_request"), checked + ("head_branch" to "other"), checked + ("head_sha" to REVISION.reversed()),
        checked + ("path" to ".github/workflows/other.yml"), checked + ("head_repository" to mapOf("full_name" to "a/b"))))
        (if (other == null) asked() else asked(other)).let { (exit, text, _) -> check(exit == 1 && "check has not ended well" in text) { "$other: $exit $text" } }
    // A stage of a release takes nothing that another job has written, whatever the computer offers. Every other job does.
    val gradle = Files.createDirectories(root.resolve("gradle/bin")).resolve("gradle").also { Files.writeString(it, "#!/usr/bin/bash\nenv; echo \"CALL $*\"\n"); it.toFile().setExecutable(true) }
    val offers = mapOf("LUMEN_SEED" to "$root", "LUMEN_SHARED_CACHE" to "/shared", "LUMEN_SHARED_CACHE_PUSH" to "yes", "LUMEN_BUILD_CACHE" to "/kept", "LUMEN_GRADLE_USER_HOME" to "${root.resolve("home")}")
    fun step(task: String) = ask(emptyMap(), offers + mapOf("LUMEN_GRADLE_HOME" to "${gradle.parent.parent}", "JAVA_HOME" to System.getProperty("java.home"), "LUMEN_REVISION" to REVISION), "step.sh", task).let { (exit, text, _) -> check(exit == 0) { text }; text.lines() }
    step(":image-plan:imageStage").let { said ->
        check(offers.keys.none { name -> said.any { it.startsWith("$name=") } } && said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it } && "--no-build-cache" in said.last { it.startsWith("CALL ") }) { "$said" }
    }
    step(":image-plan:imagePlan").let { said -> check(offers.all { (name, value) -> "$name=$value" in said } && "--build-cache" in said.last { it.startsWith("CALL ") }) { "$said" } }
    step(":image-plan:imageStageBack").let { said -> check(said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it }) }
    // One home gives its downloads and its compiled scripts, another empty one gets them. What a job has left beside them, such as a script for every build, does not go along.
    val (giver, taker, seed) = listOf("giver", "taker", "seed").map { Files.createDirectory(root.resolve(it)) }
    val goes = setOf("caches/modules-2/files/a.jar", "wrapper/dists/gradle/ok", "caches/9.8.0/generated-gradle-jars/api.jar", "caches/9.8.0/kotlin-dsl/scripts/x", "caches/9.8.0/transforms/y", "caches/jars-9/z")
    for (name in goes + listOf("caches/modules-2/modules-2.lock", "caches/build-cache-1/x", "caches/9.8.0/workerMain/x", "init.d/evil.gradle", "gradle.properties")) giver.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "x") }
    fun seed(what: String, home: Path, revision: String = REVISION) = ask(emptyMap(), mapOf("LUMEN_SEED" to "$seed", "GRADLE_USER_HOME" to "$home", "LUMEN_REVISION" to revision), "seed.sh", what).let { (exit, text, _) -> check(exit == 0) { text } }
    fun kept(kind: String) = Files.list(seed).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith(kind) }.toList() }
    seed("keep", giver); seed("give", taker)
    same(filesOf(taker).keys, goes)
    check(Files.list(seed).use { all -> all.toList() }.let { all -> all.size == 2 && all.all { Files.getPosixFilePermissions(it).size == 4 } }) { "others could not read it" }
    // The scripts of another commit help too. The kept files do not become more and more.
    for (n in 1..6) { seed("keep", giver, sha(n).takeLast(40)); Thread.sleep(20) }
    same(kept("scripts-").size, 4)
    Files.createDirectory(root.resolve("later")).let { later -> seed("give", later, sha(9).takeLast(40)); same(filesOf(later).keys, goes) }
    // A damaged one leaves nothing half unpacked.
    seed.resolve(kept("scripts-").max()).let { file -> Files.write(file, ByteArray(20_000) { 7 }) }
    Files.createDirectory(root.resolve("empty")).let { empty -> seed("give", empty, kept("scripts-").max().removePrefix("scripts-").removeSuffix(".tar")); same(filesOf(empty).keys, emptySet<String>()) }
}

/** The script that has the token: it starts, waits, starts again what a person would start again, and says what the computer with the keys has to know. */
private fun token() {
    val root = place("token")
    val fake = fakeCurl(root)
    val neutral = "neutral-token"
    var number = 0
    val (asked, word) = "asked-${"ab".repeat(32)}" to "42.${"cd".repeat(20)}"
    /** One job on a runner of GitHub, whose script is called as often as it has something to say. [tries] has the end and the report of each run over there. */
    class Job(private val tries: List<Pair<String, String>>, private val environment: String = "lumen-build", private val token: String = neutral, private val reviewed: String = environment, private val images: String = "", found: String? = null, refuse: Boolean = false) {
        private val here = Files.createDirectory(root.resolve("run-${number++}"))
        fun file(name: String): Path = here.resolve(name)
        fun read(name: String) = file(name).let { if (Files.exists(it)) Files.readString(it) else "" }
        var text = ""
        init {
            Files.writeString(file("reviews"), if (reviewed.isEmpty()) "[]" else """[{"state":"approved","environments":[{"name":"$reviewed"}],"user":{"login":"owner"}}]""")
            Files.writeString(file("ends"), tries.joinToString("") { "${it.first}\n" })
            tries.forEachIndexed { i, (_, page) -> java.util.zip.ZipOutputStream(Files.newOutputStream(file("zip-${i + 1}"))).use { it.putNextEntry(java.util.zip.ZipEntry("public.md")); it.write("$page\n".toByteArray()); it.closeEntry() } }
            found?.let { Files.writeString(file("found"), it) }
            if (refuse) Files.createFile(file("refuse"))
        }
        fun go(vararg steps: String): Int {
            Files.deleteIfExists(file("output"))
            val (exit, said) = script(fake, here, mapOf("GITHUB_REPOSITORY" to ImageCaller.PUBLIC, "GITHUB_RUN_ID" to "1", "GITHUB_STEP_SUMMARY" to "${file("page")}", "GITHUB_OUTPUT" to "${file("output")}", "LUMEN_INFRA_TOKEN" to token,
                "LUMEN_START" to """{"models":"g0111"}""", "IMAGES" to images, "LUMEN_POLL" to "0"), "lumen.sh", environment, *steps)
            check(listOf(said, read("page"), read("asked"), read("data"), read("lumen/made")).none { neutral in it }) { "the token is in a command line or on a page" }
            text = said
            return exit
        }
        fun count(address: String) = read("asked").lines().count { address in it }
    }
    // From the images to the last thing that the build has to leave.
    val good = Job(listOf("success" to "| neutral |\nThe word of these images is `$word`.", "success" to "* g0111 1.0.10-beta4: done\n* g0063 1.0.10-beta2: done"))
    check(good.go("images", "take") == 0) { good.text }
    same(good.read("data").lines().filter { it.isNotEmpty() }, listOf("""{"ref":"main","inputs":{"models":"g0111","approval":"1"}}""", """{"ref":"main","inputs":{"images":"$word","stage":"take","approval":"1"}}"""))
    same(good.read("header").trim(), "Authorization: Bearer $neutral")
    check(listOf("workflows/image.yml/dispatches", "workflows/stage.yml/dispatches").all { good.count(it) == 1 } && "/lumen-infra/" in good.read("asked") && listOf("| neutral |", "actions/runs/42").all { it in good.read("page") }) { good.text }
    same(good.read("lumen/made"), "word=$word\nmodels=g0111,g0063\n")
    same(good.read("output"), "")
    // It ends to say what is asked. The next call starts the same run again, and what is asked already is not said twice.
    val waits = Job(listOf("failure" to "waits, asked as `$asked`", "failure" to "waits, asked as `$asked`", "success" to "`$word`", "failure" to "a line broke", "success" to "* g0111 1.0.10: done"))
    check(waits.go("images", "take") == 0) { waits.text }
    same(waits.read("output"), "asked=$asked\n")
    check("$asked" in waits.read("lumen/asked.md") && !Files.exists(waits.file("lumen/made")))
    Files.writeString(waits.file("found"), """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"completed","conclusion":"failure","display_title":"beta g0111 for 1"},{"id":41,"run_attempt":1,"status":"completed","conclusion":"success","display_title":"beta g0111 for 11"}]}""")
    check(waits.go("images", "take") == 0) { waits.text }
    same(listOf("rerun-failed-jobs", "image.yml/dispatches", "stage.yml/dispatches").map(waits::count), listOf(2, 1, 2))
    same(waits.read("output") to waits.read("lumen/made"), "" to "word=$word\nmodels=g0111\n")
    // A run that an attempt before has started is found by the end of its title, and only one of this very number.
    fun title(title: String, end: String = "success") = """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"completed","conclusion":"$end","display_title":"$title"}]}"""
    Job(listOf("success" to "`$word`"), found = title("beta g0111 for 1")).let { found ->
        Files.writeString(found.file("tries"), "x\n")
        check(found.go("images") == 0 && found.count("dispatches") == 0) { found.text }
        same(found.read("lumen/made"), "word=$word\nmodels=\n")
    }
    Job(listOf("success" to "`$word`"), found = title("beta g0111 for 11")).let { other -> check(other.go("images") == 0 && other.count("dispatches") == 1) { other.text } }
    // Images that somebody names are not made.
    Job(listOf("success" to "* g0111 1.0.10-beta4: done"), images = word).let { named -> check(named.go("images", "take") == 0 && named.count("image.yml") == 0 && named.count("stage.yml/dispatches") == 1) { named.text } }
    // A stage that fails is tried three times. A refusal gets the same answer each time, so it is asked once.
    val lost = Job(List(3) { "failure" to "| neutral |" }, "lumen-release", images = word)
    check(lost.go("release", "ota") == 1 && lost.count("stage.yml/dispatches") == 3 && "run 42 ended with failure" in lost.text && "Re-run failed jobs of this run goes on" in lost.text && "| neutral |" in lost.read("page")) { lost.text }
    val refused = Job(List(3) { "failure" to "### Lumen images: release refused\nBLOCKED: neutral" }, "lumen-release", images = word)
    check(refused.go("release", "ota") == 1 && refused.count("dispatches") == 1 && "BLOCKED: neutral" in refused.read("page")) { refused.text }
    // Without the secret, without a review, with a review of another environment and with a token that is over nothing starts, and one line says why.
    for ((job, reason) in listOf(Job(emptyList(), token = "") to "has no secret LUMEN_INFRA_TOKEN", Job(emptyList(), reviewed = "") to "nobody has approved the environment lumen-build",
        Job(emptyList(), "lumen-release", reviewed = "lumen-build", images = word) to "nobody has approved the environment lumen-release", Job(emptyList(), refuse = true) to "Bad credentials", Job(emptyList(), "lumen-release") to "there are no images for the stage release")) {
        val exit = job.go(if (job.read("reviews").contains("lumen-build") || "LUMEN_INFRA" in reason) "images" else "release")
        check(exit == 1 && job.text.trim().lines().size == 1 && reason in job.text && "runs/42" !in job.read("asked")) { "$reason: ${job.text}" }
    }
    // It knows how long GitHub lets a job run, and leaves what it has started at work.
    Job(listOf("success" to "")).let { late -> Files.createDirectories(late.file("lumen")); Files.writeString(late.file("lumen/began"), "${Instant.now().epochSecond - 21_000}\n"); check(late.go("images") == 1 && "at the end of its time" in late.text && late.count("cancel") == 0) { late.text } }
}

/** The images of all hosts under their digests, on a clock and with a limit of the case. */
private fun store() {
    val root = place("store")
    var now = Instant.parse("2026-01-01T00:00:00Z")
    val store = ImageStore(root, 1) { now } // one MiB
    fun image(name: String, size: Int) = Files.write(work.resolve("store-$name"), ByteArray(size) { name.hashCode().toByte() }).let { it to look(it) }
    fun ImageStore.put(image: Pair<Path, Seen>, kind: Kind) = put(image.first, image.second, kind, "g0111").also { now = now.plusSeconds(60) }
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
    fun host(id: String, minutes: Long, free: Long, slots: Int = 1, bases: String = "arm64,arm32-legacy") = Files.writeString(pool.resolve("$id.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\n$id\t${Instant.now().minusSeconds(minutes * 60).epochSecond}\t$slots\t60000\t400000\t$free\t$bases\n")
    fun seen() = CheckoutInputs(mapOf("LUMEN_IMAGE_POOL" to "$pool"), registry, emptyMap())
    refused("no computer of the pool has said anything for 15 minutes: none is listed") { seen().slots }
    host("r_1", 2, 90_000, slots = 2)
    host("r_2", 3, 9_000, bases = "-")
    host("r_3", 60, 300_000)
    same(seen().run { hosts.map { it.runner.id to it.bases } to slots }, listOf("r_1" to listOf("arm64", "arm32-legacy"), "r_2" to emptyList<String>()) to 2) // r_3 is off, and r_2 has no room
    Files.move(pool.resolve("r_2.tsv"), pool.resolve("r_4.tsv"))
    refused("the list of the computers has a damaged row") { seen().hosts }
    Files.delete(pool.resolve("r_4.tsv"))
    host("r_1", 60, 90_000)
    refused("no computer of the pool") { seen().hosts }
    // Alone, as in a fork, it is this computer.
    same(CheckoutInputs(mapOf("LUMEN_IMAGE_SLOTS" to "4"), registry, emptyMap()).hosts.map { it.runner.id to it.runner.slots }, listOf("r_1" to 4))
    for (env in listOf(emptyMap(), mapOf("LUMEN_KNOWN_RELEASES" to "${pool.resolve("releases.tsv")}"))) refused("nobody has asked GitHub what is out") { CheckoutInputs(env, registry, emptyMap()).releases(registry, Kind.BETA) }
    same(CheckoutInputs(emptyMap(), registry, emptyMap()).releases(registry), emptyList())
}

/** One job after the other on one host, as a runner starts them: [real] with the checkout as the input, or with the neutral files of a rehearsal. */
private class OneHost(name: String, var real: Boolean, val target: String = "g0111") {
    val root = place(name)
    val given = LocalRunner.neutralInputs(Files.createDirectory(root.resolve("inputs")), mapOf(target to "arm64"))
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
    private val allowed get() = allowing(target, "$version neutral")
    /** One more release that went out. */
    fun known(row: String) = given.resolve("releases.tsv").let { Files.writeString(it, Files.readString(it) + row + "\n") }

    /** Takes an image of these bytes for each model of the plan as accepted, and gives the first one. */
    fun accept(): Pair<Path, Seen> {
        val files = planned.plan.images.map { Files.writeString(root.resolve("accepted-${it.model}.img"), "x") }
        val answers = planned.plan.images.map { Files.writeString(Files.createDirectories(hand.resolve("accepted")).resolve("${it.model}.tsv"), "neutral answer of ${it.model}\n") }
        Table("imageaccepted-v1", planned.head + planned.plan.images.mapIndexed { i, it -> listOf("image", it.model, look(files[i]).sha256, "${look(files[i]).size}", look(answers[i]).sha256) }).write(hand.resolve("accepted/accepted.tsv"))
        return files.first() to look(files.first())
    }
    val releases: Path = Files.createDirectory(root.resolve("releases"))
    val handover: Path = Files.createDirectory(root.resolve("questions"))
    /** Where somebody has put the token that may publish. Nobody has. */
    var token: Path? = null

    fun job(command: String, vararg options: Pair<String, String>, form: String = "", number: Int = 1, more: Map<String, String> = emptyMap()) {
        val env = more + own + mapOf("LUMEN_IMAGE_STORE" to "$images", "LUMEN_IMAGE_STATE" to "$state", "LUMEN_IMAGE_RUNNER" to "r_1", "LUMEN_IMAGE_HANDOVER" to "$hand", "LUMEN_IMAGE_FORM" to form, "LUMEN_IMAGE_PLAN" to plan,
            "GITHUB_RUN_ID" to "77", "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "1", "LUMEN_REVISION" to REVISION)
        ImageJob(module, root.resolve("work"), options.toMap(), env, { said += it }, reviewed = { planner ?: allowing(target) }, host = { free }).run(command)
    }

    /** One stage with a new approval of the owner, the one of this [approval], or none. */
    fun stage(stage: String, approval: Int = this.approval + 1, approved: Boolean = true, word: String = Approval.word("77", hand.resolve("accepted/accepted.tsv")), command: String = "imageStage") {
        this.approval = approval
        val answers = LocalRunner.answers(Files.createDirectories(root.resolve("approval")), LocalStage(1, stage, approval.toLong(), approved), REVISION, word)
        job(command, more = mapOf("LUMEN_STAGE" to stage, "LUMEN_HANDOVER" to "$handover", "LUMEN_APPROVAL" to "$approval", "LUMEN_APPROVAL_PLACE" to "$answers", "LUMEN_RELEASES" to "$releases", "LUMEN_PUBLISH_TOKEN_FILE" to "${token ?: ""}"))
    }

    /** From here on the registry of this host allows its [version]. Until then it allows none, whatever the reviewed one allows today. */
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
}

private fun gates() {
    val beta = form("g0111", "beta")
    val host = OneHost("gates-real", real = true)
    refused("g0111: registry.toml gives its image the version") { host.job("imagePlan", form = beta) } // as the reviewed registry is
    host.start(beta)
    refused("missing or linked file accepted.tsv") { host.stage("take", word = "9.${"0".repeat(40)}") }
    val (file, image) = host.accept()
    // Without an approval nobody even learns whether the images are right.
    for (stage in Button.STAGES) refused("is not at work: waiting") { host.stage(stage, approved = false) }
    // Images may be older than their release. What the registry allows today counts.
    refused("g0111 may not go out by the rules of today: registry.toml gives its image the version") { host.stage("take") }
    host.allow()
    refused("the image of g0111 is not in the store any more") { host.stage("take") }
    check(ImageStore(host.images, 1).put(file, image, Kind.BETA, "g0111"))
    val refused = host.approval
    host.stage("take", approval = refused) // whatever was refused has not used the approval up
    same(host.said.takeLast(2), listOf("IMAGE STAGE 1 images are the accepted ones", "IMAGE APPROVED take by ${LocalRunner.OWNER.login}"))
    refused("this approval of lumen-build was used already") { host.stage("take", approval = refused) }
    // Its programs miss a signature. The approval is good once more, and what they ask is on the page with its name.
    val question = digest("neutral").let { "sums-g0111-${it.take(16)}\t$it" }
    Files.writeString(host.root.resolve("work/stage.waits"), "$question\n")
    host.stage("take", approval = refused, command = "imageStageBack")
    val asked = Files.list(host.handover).use { it.toList() }.single().let { Asked.read("${it.fileName}", Files.readString(it)) }
    same(listOf(asked.approval, asked.commit, asked.images, asked.stage, asked.questions.entries.single().toPair()), listOf(refused.toLong(), REVISION, Approval.word("77", host.hand.resolve("accepted/accepted.tsv")), "take", question.split('\t').let { it[0] to it[1] }))
    check(listOf("summary.md", "public.md").all { asked.name in Files.readString(host.root.resolve("work/$it")) })
    Files.delete(host.root.resolve("work/stage.waits"))
    host.stage("take", approval = refused)
    refused("was not in use for the stage release") { host.stage("release", command = "imageStageBack") }
    val laid = host.releases.resolve(Approval.word("77", host.hand.resolve("accepted/accepted.tsv")))
    same(filesOf(laid).mapValues { Files.readString(it.value) }, mapOf("images/g0111/summary.tsv" to "neutral answer of g0111\n", "images/g0111/$IMAGE_FILE" to "x", "models.tsv" to "g0111\t1.0.10-beta1\n"))
    // Nothing goes out from a computer that nobody has connected, however good the approval is, and the approval stays unused.
    for (stage in Button.STAGES.drop(1)) refused("publication is not connected: this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out") { host.stage(stage) }
    check("### Lumen images: live-catalogue refused\nBLOCKED: publication is not connected" in Files.readString(host.root.resolve("work/public.md")))
    host.token = Files.writeString(host.root.resolve("token"), "neutral\n")
    host.stage("release", approval = host.approval)
    // The stage behind it finds its own release out by now. A newer one speaks against it, whoever has published that.
    host.known(release("x50-1.0.10-beta1", "g0111"))
    host.stage("ota")
    host.known(release("x50-1.0.10-beta2", "g0111"))
    refused("may not go out by the rules of today: registry.toml allows 1.0.10-beta1 for g0111, and its next beta is 1.0.10-beta3") { host.stage("live-catalogue") }
    // What somebody has changed since is found: in the folder of the release it is put right, in the store and beside the record it is refused.
    val again = OneHost("gates-again", real = true)
    again.start(beta)
    again.allow()
    refused("the stage take has left nothing about these images on this computer") { again.accept(); again.token = host.token; again.stage("release") }
    ImageStore(again.images, 1).put(file, image, Kind.BETA, "g0111")
    again.stage("take")
    val there = Files.list(again.releases).use { it.toList() }.single().resolve("images/g0111/$IMAGE_FILE")
    Files.writeString(there, "y")
    again.stage("take")
    same(Files.readString(there), "x")
    Files.writeString(again.hand.resolve("accepted/g0111.tsv"), "another answer\n")
    refused("the summary of g0111 is not the accepted one") { again.stage("take") }
    // A model whose first releases had smaller codes: the beta after the last of them has the code of its image, by the rule of today.
    val late = OneHost("gates-late", real = true, "g0082")
    late.version = "1.0.11-beta2"
    late.known(release("z9x-1.0.11-beta1", "g0082"))
    late.start(form("g0082", "beta"))
    // After the last beta of an x.y.z the form names the next one, and registry.toml has to allow it.
    val raised = OneHost("gates-raised", real = true)
    raised.version = "1.1.1-beta1"
    raised.known(release("x50-1.1.0-beta49", "g0111"))
    refused("g0111: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. Name a higher number in the field version of the form, such as 1.1.1") { raised.start(beta) }
    refused("registry.toml gives its image the version 1.1.1-beta1, not a beta of 1.1.2") { raised.start(form("g0111", "beta", version = "1.1.2")) }
    raised.start(form("g0111", "beta", version = "1.1.1"))
    refused("a stand-in only in a rehearsal") { host.job("imageStandIn", "imageModels" to "g0111") }

    // A plan of a rehearsal on a real runner, and a real plan on one with neutral inputs.
    for (real in listOf(true, false)) {
        val mixed = OneHost("gates-mixed-$real", real)
        mixed.start(beta)
        mixed.state.resolve(NeutralInputs.MARK).let { if (real) Files.createFile(it) else Files.delete(it) }
        mixed.real = !real
        for (job in listOf("imageStage", "imageCheck")) refused("the plan and this runner are not both for a rehearsal or both real") { mixed.job(job, more = mapOf("LUMEN_STAGE" to "take")) }
        refused("the plan and this runner are not both") { mixed.job("imageInputs", "imageModels" to "g0111", "imageBatch" to "1") }
    }
    // What is known today counts, not what the plan knew.
    val list = OneHost("gates-releases", real = false)
    list.start(beta)
    list.accept().let { (file, seen) -> ImageStore(list.images, 1).put(file, seen, Kind.BETA, "g0111") }
    list.stage("take")
    for (tag in listOf("x50-1.0.10-beta2", "x50-1.0.10")) list.known(release(tag, "g0111"))
    refused("may not go out by the rules of today: Stable 1.0.10 is known, and a beta after it needs a higher number") { list.stage("take") }
}

private fun graphSpoiled() {
    val beta = LocalStart(mapOf("target" to "g0111", "kind" to "beta"), 1)
    val before = arrayOf("plan" to "success", "common" to "success")
    val missing = graph("spoil-missing", beta) { job, artifacts -> if (job == "image") lose(artifacts, "g0111") }
    missing.states(*before, "image" to "success", "report" to "failure")
    missing.said("no result from the image job")
    val common = graph("spoil-common", beta) { job, artifacts -> if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}"), "$1ffffffff")) } }
    common.states(*before, "image" to "failure", "report" to "failure")
    common.said("packages differ from the common part")
    val plan = graph("spoil-plan", beta) { job, artifacts -> if (job == "plan") Files.writeString(artifacts.resolve("plan/plan.tsv"), Files.readString(artifacts.resolve("plan/plan.tsv")).replace("BETA", "CHECK")) }
    plan.states("plan" to "success", "common" to "failure")
    plan.said("the plan is not the one of the plan job")
    // What somebody changes in the store between the report and the release is found by the gate.
    val root = place("spoil-bytes")
    val given = LocalRunner.neutralInputs(place("spoil-bytes-inputs"), small)
    graph("", beta, given, root).states(*before, "image" to "success", "report" to "success")
    val image = Files.list(root.resolve("store")).use { all -> all.filter { "$it".endsWith(".img") }.toList() }.single()
    Files.writeString(image, "neutral bytes for g0112\n")
    val again = hosts(root, given)
    val bytes = again.start(LocalRelease(mapOf("images" to again.word(1))), REVISION)
    bytes.states("ask" to "success", "build" to "failure", "report" to "success")
    bytes.said("another SHA-256 than the accepted one")
}

private val cases: Map<String, () -> Unit> = linkedMapOf("form" to ::formIsOne, "form-refusals" to ::formRefuses, "answers" to ::answers, "live-starts" to ::liveStarts, "channels" to ::channels,
    "numbers" to ::numbers, "room" to ::room, "handover" to ::handover, "real-answers" to ::realAnswers, "gates" to ::gates, "approvals" to ::approvals, "questions" to ::questions, "scripts" to ::scripts, "token" to ::token, "store" to ::store, "hosts" to ::hostsNow, "workflow-file" to ::workflowFile, "calls" to ::calls, "graph-check" to ::graphCheck, "graph-checkout" to ::graphCheckout, "graph-repeat" to ::graphRepeat, "graph-button" to ::graphButton, "graph-refused" to ::graphRefused,
    "graph-release" to ::graphRelease, "graph-stages" to ::graphStages, "graph-away" to ::graphAway, "graph-waits" to ::graphWaits, "graph-raised" to ::graphRaised, "batches" to ::batches, "sources" to ::sources, "graph-spoiled" to ::graphSpoiled)

/** CHECKOUT WORK, the cases to run or all, and the tasks of this build. */
fun main(args: Array<String>) {
    source = Path.of(args[0]).toRealPath()
    work = Path.of(args[1]).toRealPath()
    classpath = System.getProperty("java.class.path")
    tasks = args[3].split(',').toSet()
    val asked = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(asked.isNotEmpty() && cases.keys.containsAll(asked)) { "BLOCKED: unknown case, there are ${cases.keys}" }
    for ((name, case) in cases.filterKeys(asked::contains)) {
        val start = System.nanoTime()
        case()
        println("CASE $name OK ${(System.nanoTime() - start) / 1_000_000} ms")
    }
    println("IMAGERUN PASS cases=${asked.size}/${cases.size}")
}
