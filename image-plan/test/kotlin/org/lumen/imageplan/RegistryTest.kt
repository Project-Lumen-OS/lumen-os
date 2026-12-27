// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.imageplan.imageanswers.RecordVersion
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Decision
import org.lumen.models.ReleaseVersion
import org.lumen.models.Table
import org.lumen.models.TrialVersion
import org.lumen.models.Verdict
import org.lumen.models.VersionCode

internal fun rejects(reason: String, action: () -> Unit) {
    val failure = runCatching(action).exceptionOrNull()
    check(failure is IllegalArgumentException && failure.message == reason) { "expected rejection: $reason, got $failure" }
}

/** What the planner knows of a model is said by its files alone. What does not hold together there is refused with the file. */
class RegistryTest {
    private val registry get() = Here.planner.registry
    private val teaching get() = Here.teaching.registry

    private fun model(id: String, change: (String) -> String): Pair<String, (String) -> String> = "devices/$id/model.toml" to change
    private fun said(vararg change: Pair<String, (String) -> String>) = Registry.of(changed(Here.teachingCheckout, *change))
    /** The teaching models with this [change] are refused, and the message begins so. */
    private fun refused(message: String, vararg change: Pair<String, (String) -> String>) {
        val failure = runCatching { said(*change) }.exceptionOrNull()
        check(failure is IllegalArgumentException && failure.message.orEmpty().startsWith(message)) { "expected \"$message\", got $failure" }
    }
    /** The file of the teaching model [like] for a new one with the name [id]. */
    private fun sister(id: String, like: String) = Files.readString(Here.teachingCheckout.resolve("devices/$like/model.toml")).replace(like, id).replace(like.uppercase(), id.uppercase())

    // The decisions of the owner by name. Whoever changes one of them in the file of its model changes it here too.
    @Test fun decisions() {
        for (id in listOf("g0153", "kd11cn")) check(registry.model(id).boundary == Boundary.LIVE_ONLY) { id }
        check(registry.model("g0058").beta == Beta.OUTSIDE_WAVE && registry.betas().run { containsAll(setOf("g0082", "g0171", "g0153", "kd11cn")) && "g0058" !in this })
        for ((id, stock, verdict) in listOf(Triple("g0082", "v6.15.58", Verdict.LIVE), Triple("g0082", "v6.15.19", Verdict.DRY), Triple("g0130", "v6.16.24", Verdict.LIVE), Triple("g0171", "v1.2.11", Verdict.LIVE),
            Triple("g0171", "v1.1.78", Verdict.DRY), Triple("g0171", "v1.1.66", Verdict.DRY))) check(registry.model(id).verdict(stock) == verdict) { "$id $stock" }
        for (id in listOf("g0058", "g0104", "g0109", "g0110", "g0147", "g0153", "kd11cn")) registry.model(id).let { one -> check(one.versions.none { one.verdict(it) != Verdict.REFUSE }) { id } }
        // The versions of a stock are those of its own model, and a similar one is none of them.
        for ((id, foreign) in listOf("g0082" to "v1.2.11", "g0171" to "v6.15.58", "g0168" to "v1.2.11", "g0082" to "v6.15.59", "g0082" to "6.15.58", "g0082" to "")) check(registry.model(id).verdict(foreign) == Verdict.REFUSE) { "$id $foreign" }
        check(registry.described.containsAll(setOf("g0092", "kd21cn")) && registry.described.none(registry.profiles::containsKey))
        for (id in listOf("", "unknown", "g0118", "g0092", "G0171")) rejects("unknown model") { registry.model(id) }
        // No real model is on hold or never published today, and the teaching ones have one of each.
        check(teaching.betas() == setOf("eye000", "g0082", "g0171", "hb000", "line000", "twin000") && "held000" in teaching.profiles && teaching.planned().none { it.id == "held000" })
        // The maker of the firmware is not who sells the projector.
        check(registry.model("g0153").hardware.run { brand == "dangbei" && vendor == "xgimi" })
    }

    @Test fun whatDoesNotHoldTogether() {
        val one = "devices/g0082/model.toml"
        refused("$one: [release] has no decision", model("g0082") { it.planted("decision = 'OPEN'\n", "") })
        refused("$one: [release] the model is on hold, so", model("g0082") { it.planted("'OPEN'", "'HOLD'") })
        refused("$one: [release] install: no line for G0082 v6.15.19", model("g0082") { it.released("install", "G0082 v6.15.58 live", "G0082 v6.15.62 live") })
        refused("$one: [device] vendor_firmware has latest, which is no version of a stock", model("g0082") { it.planted("v6.15.58 v6.15.62 v6.15.19'", "latest'").released("install", "G0082 latest live") })
        // A build of the Projector for another vendor interface, the app without one, and one without the app.
        refused("devices/g0171/model.toml: [image] projector is g0082, the build of g0082 for vendors/xgimi/hal/hidl-gmpf, and this model has vendors/xgimi/hal/mt9681-aidl", model("g0171") { it.planted("'mt9681-rs30-flagship'", "'g0082'") })
        refused("$one: [image] projector names the build", model("g0082") { it.planted("projector = 'g0082'\n", "") })
        val first = "vendors/xgimi/lines/first/first.toml"
        refused("$one: [image] projector names the build", first to { it.planted("LumenProjector ", "") })
        refused("$first: [device] apps has LumenHome twice", first to { it.planted("LumenHome", "LumenHome LumenHome") })
        for (app in listOf("LumenHome", "LumenStore")) refused("$first: [device] apps has no $app", first to { it.planted("$app ", "") })
        val fourth = "devices/ext4000/model.toml"
        refused("$fourth: [image] test_apps has LumenNone", model("ext4000") { it.planted("test_apps = 'LumenUpdater'", "test_apps = 'LumenNone'") })
        // Whether the rule is the one of the texts of the recipe is asked by the contract of the layer.
        refused("$fourth: [image] version_code is ", model("ext4000") { it.planted("'UNMARKED'", "'NONE'") })
        refused("$fourth: neither this file nor a family of it has [image] recipe", model("ext4000") { it.planted("recipe = 'play6'\n", "") })
        // One code for two models, also if the other one has no image.
        for (code in listOf("G0171", "GONE000")) refused("devices/twin000/model.toml: its code ${code.lowercase()} is that of ${code.lowercase()} too", model("twin000") { it.planted("[device]\n", "[device]\nmodels = '{code} $code'\n")
            .released("install", *listOf("TWIN000", code).flatMap { one -> listOf("v1.2.11", "v1.1.78").map { stock -> "$one $stock live" } }.toTypedArray()) })
        refused("vendors/xgimi/xgimi.toml: [device] models has noname, which is no name of a model", model("noname") { sister("noname", "line000") })
    }

    // Who listens hears of each model that is wrong, and has the others.
    @Test fun oneOfMany() {
        val heard = mutableListOf<Pair<String, String?>>()
        val rest = Registry.of(changed(Here.teachingCheckout, model("g0082") { it.released("install") }, model("hb000") { it.planted("'OPEN'", "'SHUT'") })) { id, refused -> heard += id to refused.message }
        check(heard.map { it.first } == listOf("g0082", "hb000") && heard.all { (id, message) -> message.orEmpty().startsWith("devices/$id/model.toml: ") } && rest.profiles.keys == teaching.profiles.keys - setOf("g0082", "hb000")) { "$heard" }
    }

    // A model of a brand that is new here needs its files and nothing else.
    @Test fun newModel() {
        val more = said(model("ab7x2") { sister("ab7x2", "other000").planted("NEVER_PUBLISHED", "OPEN") })
        check(more.planned().size == teaching.planned().size + 1 && "ab7x2" in more.betas() && more.model("ab7x2").boundary == Boundary.DECLARATION_ONLY)
    }

    /** The version of a release needs an entry of its model with the version and the decision. */
    @Test fun candidates() {
        fun with(id: String, vararg entries: String) = model(id) { it.released("candidates", *entries) }
        for ((id, decision) in listOf("ext4000" to Decision.OUTSIDE_WAVE, "other000" to Decision.NEVER_PUBLISHED, "held000" to Decision.HOLD))
            refused("devices/$id/model.toml: [release] candidates: a model with the decision $decision has none", with(id, "1.0.12 10-NEUTRAL"))
        // One that is only for Lumen Live has its betas too.
        check(said(with("g0171", "1.0.12 10-NEUTRAL", "1.0.12-beta1 the words of a decision")).model("g0171").candidates == listOf(Candidate("1.0.12", "10-NEUTRAL"), Candidate("1.0.12-beta1", "the words of a decision")))
        fun wrong(what: String, vararg entries: String) = refused("devices/eye000/model.toml: [release] candidates: $what", with("eye000", *entries))
        wrong("1.0.12 is there twice", "1.0.12 10-NEUTRAL", "1.0.12 10-OTHER")
        for (short in listOf("1.0.12", "1.0.12 ", "1.0.12 -", "1.0.12  10-NEUTRAL")) wrong("\"$short\" is no version with its decision behind it", short)
        for (version in listOf("0.0.0", "0.0.0-beta1", "1.0", "01.0.12", "v1.0.12", "1.0.12-beta", "1.0.12-r2")) wrong("$version is no version of a release", "$version 10-NEUTRAL")
        for (version in listOf("1.0.12-beta50", "1.0.12-rc49")) wrong("$version has no code: a beta goes to 49 and a candidate to 48", "$version 10-NEUTRAL")
    }

    /**
     * The numbers stand here as they were published or refused, not worked out again. The layer has its own calculation of the ones that it writes
     * into an image, and a case of LayerEditsTest holds it to the same numbers.
     */
    @Test fun versionCodes() {
        // The only model whose first releases had other numbers. Whatever comes later begins with the rule of its recipe.
        check(registry.profiles.filterValues { it.versionCode == VersionCode.ORDERED_LATE }.keys == setOf("g0082"))
        check(registry.profiles.values.all { (it.versionCode == VersionCode.UNMARKED) == (it.recipe == "play6") })
        fun version(name: String) = checkNotNull(ReleaseVersion.read(name)) { name }
        check(VersionCode.ORDERED.inside(version("999.99.99")) == 999999999)
        for ((name, code) in mapOf("0.0.0" to 0, "1.0.10" to 10010, "1.0.10-beta5" to 10010, "1.0.10-beta50" to 10010)) check(VersionCode.UNMARKED.inside(version(name)) == code) { name }
        val early = mapOf("1.0.7" to 10008, "1.0.9" to 10011, "1.0.10" to 10012, "1.0.10-beta1" to 10012, "1.0.11-beta1" to 10013, "1.0.11-beta2" to null, "1.0.11" to null, "2.0.0" to null)
        for ((name, code) in early) check(VersionCode.entries.map { it.before(version(name)) } == listOf(null, code, null)) { name }
        // An image that is made now under such a name would have another number than the release that has it.
        fun said(model: String, name: String) = RecordVersion.uncounted(name, model, registry.model(model).versionCode)
        check(said("g0082", "1.0.10") == "g0082 had the code 10012 for 1.0.10, and an image that is made now has 1001099" && said("g0082", "1.0.11-beta1") != null)
        check(listOf("g0082" to "1.0.11-beta2", "g0111" to "1.0.10", "g0058" to "1.0.10-beta50").all { (model, name) -> said(model, name) == null } && "has no code" in said("g0111", "1.0.10-beta50").orEmpty())
        // A trial takes no number of a release away, so no model can allow one.
        check("no version of a release" in said("g0082", "1.1.0-beta21-trial1").orEmpty())
        fun untried(model: String, name: String) = RecordVersion.untried(checkNotNull(TrialVersion.read(name)) { name }, model, registry.model(model).versionCode)
        check(listOf("g0082" to "1.1.0-beta21-trial1", "g0111" to "1.0.11-trial1", "g0058" to "1.0.11-beta1-trial3").all { (model, name) -> untried(model, name) == null } && "has no code" in untried("g0111", "1.0.10-beta50-trial1").orEmpty())
        for (wrong in listOf("", "1.0", "1.0.10-test", "1.0.10-beta", "1.0.10-beta0", "1.0.10-beta100", "1000.0.0", "v1.0.10", "1.0.10 ")) check(ReleaseVersion.read(wrong) == null) { wrong }
        // The table that every program with a rule for the code of a version is held to. "-" stands for a version that has none.
        val examples = Files.readAllLines(Here.module.resolve("contracts/version_codes.tsv")).filterNot { it.startsWith("#") }.map { it.split('\t') }
        check(examples.size > 15 && examples.all { it.size == 2 })
        for ((name, code) in examples) for (rule in listOf(VersionCode.ORDERED, VersionCode.ORDERED_LATE)) check(rule.inside(name) == code.takeIf { it != "-" }?.toInt()) { "$rule $name" }
    }

    @Test fun layouts() {
        for (planner in listOf(Here.planner, Here.teaching)) planner.registry.planned().map { model -> AppLayout.resolve(planner, model.id).also { check(it.profile == model && it.required == model.apps.placed(ImageVariant.PUBLIC)) } }
            .let { all -> check(all.distinctBy { it.identity }.size == all.size) }
        rejects("held profile") { AppLayout.resolve(Here.teaching, "held000") }
        fun paths(id: String, variant: ImageVariant = ImageVariant.PUBLIC) = AppLayout.resolve(Here.planner, id, variant).entries.associate { it.app to it.path }
        check(paths("g0058").run { this["LumenKeyboard"] == "product/app/LeanbackIME/LeanbackIME.apk" && this["LumenFrameworkOverlay"] == "product/overlay/LumenFrameworkOverlay.apk" && this["LumenProjector"] == "app/LumenProjector/LumenProjector.apk" })
        // One recipe for two makers: the projector of the other one has none of the apps for the parts of XGIMI.
        val own = setOf("LumenEyeGuard", "LumenPowerOverlay", "LumenDsuInstall", "LumenUpdater")
        check(paths("g0100").keys.containsAll(own) && paths("kd11cn").keys.none(own::contains) && registry.model("g0100").recipe == registry.model("kd11cn").recipe)
        // The updater of the Play 6 stands in its test images only: the public image takes no update over the network.
        val (open, test) = ImageVariant.entries.map { AppLayout.resolve(Here.planner, "g0058", it) }
        check("LumenUpdater" !in open.required && test.entries.filterNot { it.app == "LumenUpdater" } == open.entries && test.required.size == open.required.size + 1 && test.identity != open.identity)
        rejects("no test image") { paths("g0082", ImageVariant.TEST) }
    }

    @Test fun places() {
        fun places(vararg rows: String) = AppPlaces(Table.read(AppPlaces.TABLE, (listOf("app\trecipe\tpath") + rows).joinToString("\n"), "app", "recipe", "path"))
        val two = places("A\t*\tapp/A/A.apk", "A\tx,y\tpriv-app/A/A.apk", "B\t*\tproduct/overlay/B.apk")
        check(listOf("x", "y", "z").map { two.of("A", it) } == listOf("priv-app/A/A.apk", "priv-app/A/A.apk", "app/A/A.apk"))
        rejects("image-plan/apps/places.tsv has no place for C") { two.of("C", "x") }
        rejects("apps/places.tsv:3: A has a place for x already, app/A/A.apk") { places("A\tx\tapp/A/A.apk", "A\ty,x\tpriv-app/A/A.apk") }
        for (path in listOf("app/A.apk", "app/A/B.apk", "etc/A/A.apk", "app/../A.apk", "/app/A/A.apk", "product/overlay/A/A.apk", "app/A/A.apk/")) check(runCatching { places("A\t*\t$path") }.exceptionOrNull()?.message.orEmpty().startsWith("apps/places.tsv:2: $path is no place of a package")) { path }
        val same = Planner(teaching, AppPlaces(Table.read(AppPlaces.TABLE, Files.readString(Here.module.resolve(AppPlaces.TABLE)).planted("priv-app/LumenSetup/LumenSetup.apk", "priv-app/LumenHome/LumenHome.apk"), "app", "recipe", "path")))
        rejects("LumenHome and LumenSetup lie both at priv-app/LumenHome/LumenHome.apk") { AppLayout.resolve(same, "g0082") }
    }
}
