// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Path
import org.lumen.imageplan.imageanswers.RecordVersion
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Decision
import org.lumen.models.Model
import org.lumen.models.ModelRefused
import org.lumen.models.Models
import org.lumen.models.Release
import org.lumen.models.ReleaseLine
import org.lumen.models.Verdict
import org.lumen.models.VersionCode

// Which image a plan is for. A test image is never the default, and only a model with apps of its own for it has one.
enum class ImageVariant { PUBLIC, TEST }

/** Who sells the projector ([brand]), who made its firmware ([vendor]), its chip and its line, see [Model]. */
data class Hardware(val brand: String, val vendor: String, val platform: String, val line: String?)
data class Capabilities(val abi: Target, val fs: String)
data class DeclaredRoutes(val flow: String, val engine: String)
/** The apps that a model builds. [test] are those of them that only a test image has. */
data class AppLists(val build: List<String>, val test: List<String> = emptyList()) {
    /** What stands in an image of [variant], in the order of the declaration. */
    fun placed(variant: ImageVariant): List<String> = if (variant == ImageVariant.TEST) build else build - test.toSet()
}

/**
 * What the owner allows: an image of the model with the [version] of a release inside. use.tsv of its records has to name the same [decision].
 * The image stays local and unsigned, and nothing here is a permission to publish it.
 */
data class Candidate(val version: String, val decision: String)

/**
 * What the planner, the packers and the workflows ask about a model that gets an image. There is one image for all of its [members] and [versions]: a version of the stock says only where that image may be
 * started ([starts]) or installed for good ([verdicts], those of its main code). [projector] is its build of the Projector: the models with one build share their classes and resources and differ only in their assets.
 */
data class Profile(
    val id: String, val hardware: Hardware, val capabilities: Capabilities, val routes: DeclaredRoutes, val versions: List<String>, val apps: AppLists, val members: List<String>, val recipe: String,
    val decision: Decision = Decision.OPEN, val projector: String? = null, val versionCode: VersionCode = VersionCode.ORDERED, val candidates: List<Candidate> = emptyList(),
    val verdicts: Map<String, Verdict> = emptyMap(), val starts: List<ReleaseLine> = emptyList()
) {
    val beta: Beta get() = decision.beta
    val boundary: Boundary get() = decision.boundary

    /** May its image be written for good on this [stock]? What nobody has decided is refused. */
    fun verdict(stock: String): Verdict = verdicts[stock] ?: Verdict.REFUSE
}

/** The models of a checkout, each one as its model.toml and its families say it. Nothing of it is written down a second time. [described] are those that get no image. */
class Registry private constructor(val profiles: Map<String, Profile>, val described: Set<String>, private val sources: Map<String, Model>) {
    fun model(id: String): Profile = requireNotNull(profiles[id]) { "unknown model" }

    /** The models that get apps and an image: all but a held one. */
    fun planned(): List<Profile> = profiles.values.filter { it.boundary != Boundary.HOLD }

    /** The [planned] models with all that their files say. */
    fun models(): List<Model> = planned().map { sources.getValue(it.id) }

    /** Those that a beta may be made of. */
    fun betas(): Set<String> = profiles.filterValues { it.beta == Beta.REVIEW_ONLY }.keys

    companion object {
        const val RECIPE = "recipe"
        const val PROJECTOR = "projector"
        const val VERSION_CODE = "version_code"
        const val TEST_APPS = "test_apps"
        private const val PROJECTOR_APP = "LumenProjector"
        private const val CANDIDATES = "candidates"

        /** The models that lie beside [module], the folder image-plan of a checkout. */
        fun load(module: Path): Registry = of(Models.of(checkout(module)))

        /** The first model that is wrong ends it, unless [refused] hears of it. Then it is left out, and the others go on. */
        fun of(models: Models, refused: ((String, IllegalArgumentException) -> Unit)? = null): Registry {
            val (built, described) = models.all.partition { it.hasImage }
            val owners = described.flatMap { model -> model.codes.map { it.lowercase() to model } }.toMap().toMutableMap()
            /** The first model with each build of the Projector. */
            val builds = mutableMapOf<String, Model>()
            val profiles = sortedMapOf<String, Profile>()
            for (model in built) try {
                val profile = profile(model)
                for (member in profile.members) owners.put(member, model)?.let { throw ModelRefused(model.own.file, "its code $member is that of ${it.id} too") }
                if (profile.projector != null) builds.getOrPut(profile.projector) { model }.let { first ->
                    if (first.adapter != model.adapter) model.refuse(Model.IMAGE, PROJECTOR, "is ${profile.projector}, the build of ${first.id} for ${first.adapter}, and this model has ${model.adapter}")
                }
                profiles[model.id] = profile
            } catch (wrong: IllegalArgumentException) { if (refused == null) throw wrong else refused(model.id, wrong) }
            require(profiles.isNotEmpty()) { "there is no model with an image" }
            return Registry(profiles, described.map { it.id }.toSet(), built.associateBy { it.id })
        }

        private fun profile(model: Model): Profile {
            val release = model.release
            val codes = model.codes.map { it.lowercase() }
            if (model.id != codes.first()) throw ModelRefused(model.own.file, "the folder of a model has the name of its first code in small letters")
            codes.firstOrNull { ModelId.read(it) == null }?.let { model.refuse(Model.DEVICE, "models", "has $it, which is no name of a model") }
            model.stocks.firstOrNull { Stock.read(it) == null }?.let { model.refuse(Model.DEVICE, "vendor_firmware", "has $it, which is no version of a stock") }
            if (model.stocks.isEmpty()) model.refuse(Model.DEVICE, "vendor_firmware", "has no version of a stock")
            val apps = AppLists(model.apps, model.testApps)
            apps.build.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { model.refuse(Model.DEVICE, "apps", "has ${it[0]} twice") }
            // The Home that a projector starts with, and the Store, without which nothing could be added to it.
            for (app in listOf("LumenHome", "LumenStore")) if (app !in apps.placed(ImageVariant.PUBLIC)) model.refuse(Model.DEVICE, "apps", "has no $app, and every image needs it")
            (apps.test - apps.build.toSet()).firstOrNull()?.let { model.refuse(Model.IMAGE, TEST_APPS, "has $it, and [${Model.DEVICE}] apps has not") }
            val projector = model.image(PROJECTOR)
            if ((PROJECTOR_APP in apps.build) != (projector != null)) model.refuse(Model.IMAGE, PROJECTOR, "names the build of $PROJECTOR_APP, and it is there with the app alone")
            val code = model.image(VERSION_CODE)?.let { word -> VersionCode.entries.singleOrNull { it.name == word } ?: model.refuse(Model.IMAGE, VERSION_CODE, "is ${VersionCode.entries.joinToString(" or ")}, not $word") } ?: VersionCode.ORDERED
            return Profile(model.id, Hardware(model.brand, model.vendor, model.device("platform"), model.line), Capabilities(Target.of(model.abi.word), model.fileSystem.word), DeclaredRoutes(model.flow.word, model.engine.word),
                model.stocks, apps, codes, model.need(Model.IMAGE, RECIPE), release.decision, projector, code, candidates(model, release, code),
                release.install.filter { it.code == model.codes.first() }.associate { it.stock to it.verdict }, release.starts)
        }

        /** Each one is "<version> <decision>". Only a model that can have a beta has any, and one that is only for Lumen Live can: its image is a release like every other. */
        private fun candidates(model: Model, release: Release, rule: VersionCode): List<Candidate> {
            fun wrong(what: String): Nothing = throw ModelRefused(model.own.file, "[${Release.TABLE}] $CANDIDATES: $what")
            val all = release.candidates.map { text ->
                val cells = text.split(' ', limit = 2)
                if (cells.size != 2 || !RecordVersion.stated(cells[1])) wrong("\"$text\" is no version with its decision behind it")
                Candidate(cells[0], cells[1])
            }
            if (all.isNotEmpty() && release.decision.beta != Beta.REVIEW_ONLY) wrong("a model with the decision ${release.decision} has none")
            for (one in all) RecordVersion.uncounted(one.version, model.id, rule)?.let(::wrong)
            all.groupBy { it.version }.values.firstOrNull { it.size > 1 }?.let { wrong("${it[0].version} is there twice") }
            return all
        }
    }
}

/** The checkout around [module], which is its folder image-plan. */
internal fun checkout(module: Path): Path = requireNotNull(module.toRealPath().parent) { "$module lies in no checkout" }
