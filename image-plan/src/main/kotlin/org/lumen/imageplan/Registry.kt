// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.tracks.imageanswers.RecordVersion

internal fun reviewed(path: Path, label: String, pin: String): String {
    require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "$label missing or linked" }
    val bytes = Files.readAllBytes(path)
    val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    require(digest == pin) { "unreviewed $label" }
    return bytes.decodeToString(throwOnInvalidSequence = true)
}

// A review ceiling and an independent beta policy. Neither is installation authority.
enum class Boundary { DECLARATION_ONLY, LIVE_ONLY, HOLD }
enum class Beta { REVIEW_ONLY, OUTSIDE_WAVE, DENY_BETA, HOLD }

/**
 * What the owner has decided about a model. registry.toml says it with `beta`, and with `boundary` where it is not OPEN: the two have to
 * agree, so one edit lifts no decision about betas. Everything else asks the words that follow from it and no model by its name.
 */
enum class Decision(val boundary: Boundary, val beta: Beta) {
    OPEN(Boundary.DECLARATION_ONLY, Beta.REVIEW_ONLY),
    /** Only for Lumen Live, never installed. */
    LIVE_ONLY(Boundary.LIVE_ONLY, Beta.REVIEW_ONLY),
    /** Built, and in no beta. The device lists are for the wave, so it has none. */
    OUTSIDE_WAVE(Boundary.DECLARATION_ONLY, Beta.OUTSIDE_WAVE),
    /** Built, and published nowhere. */
    NEVER_PUBLISHED(Boundary.DECLARATION_ONLY, Beta.DENY_BETA),
    /** Neither built nor planned until its reference is approved. */
    HOLD(Boundary.HOLD, Beta.HOLD)
}

// Which image a plan is for. A test image is never the default, and only a model with apps of its own for it has one.
enum class ImageVariant { PUBLIC, TEST }

data class Hardware(val brand: String, val vendor: String, val platform: String, val line: String?, val family: String?)
data class Component(val hal: String, val transport: String)
data class Capabilities(val abi: Target, val fs: String, val component: Component, val slots: String)
data class DeclaredRoutes(val flow: String, val engine: String, val revision: String, val image: String?)
/** The apps that a model builds. [test] are those of them that only a test image has, as the flag info of the old lists says. */
data class AppLists(val build: List<String>, val device: List<String>, val test: List<String> = emptyList()) {
    init {
        require(build.containsAll(test)) { "unknown test app" }
    }

    /** What stands in an image of [variant], in the order of the declaration. */
    fun placed(variant: ImageVariant): List<String> = if (variant == ImageVariant.TEST) build else build - test.toSet()
}
/**
 * What a model takes of the parts that exist in several variants, and what its recipe does in a way of its own. A part of an app that
 * the model does not build is not there.
 */
data class Parts(
    val projector: ProjectorCase? = null, val versionCode: VersionCode = VersionCode.ORDERED
)

/**
 * What the owner allows: an image of [stock] with the [version] of a release inside. use.tsv of its records has to name the same [decision].
 * The image stays local and unsigned, and nothing here is a permission to publish it.
 */
data class Candidate(val stock: String, val version: String, val decision: String)

data class Profile(
    val id: String, val hardware: Hardware, val capabilities: Capabilities,
    val routes: DeclaredRoutes, val versions: List<String>, val apps: AppLists,
    val members: List<String>, val recipe: String, val beta: Beta, val origins: Map<String, String>,
    val decision: Decision = Decision.OPEN, val parts: Parts = Parts(), val candidates: List<Candidate> = emptyList()
)

data class Declaration(val profile: Profile, val stock: String, val boundary: Boundary)

/** [excluded] are models that the project does not take at all, under any other name either. */
class Registry private constructor(val profiles: Map<String, Profile>, val excluded: Set<String>) {
    fun plan(model: String, stock: String): Declaration {
        val profile = requireNotNull(profiles[model]) { "unknown model" }
        require(stock in profile.versions) { "unknown stock" }
        return Declaration(profile, stock, profile.decision.boundary)
    }

    fun matrix(): List<Declaration> = profiles.values.flatMap { p -> p.versions.map { plan(p.id, it) } }

    /** The pairs that get apps and an image: all but those of a held model. */
    fun planned(): List<Declaration> = matrix().filter { it.boundary != Boundary.HOLD }

    /** The same one without these pairs of model and stock, for a check that goes on with the others. No build asks for it. */
    internal fun without(pairs: Set<Pair<String, String>>) =
        Registry(profiles.mapValues { (id, p) -> p.copy(versions = p.versions.filter { id to it !in pairs }) }.filterValues { it.versions.isNotEmpty() }, excluded)

    companion object {
        private val model = Regex("model_${ModelId.FORM}")
        private val layer = Regex("layer_[a-z0-9_]+")
        private val recipe = Regex("recipe_[a-z0-9_]+")
        private const val EXCLUDED = "excluded"
        private const val CANDIDATES = "candidates"
        private val word = Regex("[a-zA-Z0-9._-]+")
        private val perModel = setOf("brand", "members", "revision", "beta", "boundary", "image", "versionCode", CANDIDATES)
        private val shared = setOf("parent", "vendor", "platform", "line", "family", "abi", "fs", "hal", "transport", "slots", "flow", "engine",
            "stock", "buildApps", "deviceApps", "testApps", "recipe", "projector")
        private val perRecipe = setOf("versionCode")
        private val lists = setOf("buildApps", "deviceApps", "testApps", "members")

        fun load(input: Path): Registry = parse(reviewed(input, "registry", Reviewed.digests.getValue("registry.toml")))

        /** The fields that a table may have, or null for a table of no known kind. */
        private fun fieldsOf(table: String): Set<String>? = when {
            model.matches(table) -> perModel + shared
            layer.matches(table) -> shared
            recipe.matches(table) -> perRecipe
            table == EXCLUDED -> setOf("members")
            else -> null
        }

        private inline fun <reified T : Enum<T>> named(value: String, what: String): T =
            requireNotNull(enumValues<T>().singleOrNull { it.name == value }) { "unknown $what" }

        // The narrow schema rejects duplicate assignments even if the TOML reader would coalesce them.
        internal fun parse(text: String): Registry {
            val headers = mutableSetOf<String>()
            val keys = mutableSetOf<String>()
            val fields = perModel + shared + perRecipe
            for (line in text.lineSequence().filter { it.isNotBlank() }) {
                if (line.startsWith('[')) {
                    require(line.endsWith(']') && headers.add(line)) { "duplicate or malformed table" }
                    keys.clear()
                } else {
                    val name = line.substringBefore(" = ")
                    require(name in fields && keys.add(name)) { "unknown or duplicate field" }
                }
            }
            val doc = Toml.parse(text, "registry.toml")
            require(doc.top.isEmpty() && doc.tables.size == headers.size) { "invalid registry" }
            val tables = doc.tables.mapValues { (id, entries) ->
                val own = fieldsOf(id)
                require(own != null && entries.isNotEmpty()) { "invalid table" }
                require(model.matches(id) || entries.keys.none { it in perModel - own }) { "inherited policy" }
                (entries - CANDIDATES).mapValues { (key, node) ->
                    require(node is TomlValue.Str && key in own) { "invalid value type" }
                    val words = PyText.words(node.value)
                    require(words.isNotEmpty() && words.toSet().size == words.size && words.all(word::matches)) { "invalid list" }
                    require(words.joinToString(" ") == node.value) { "invalid spacing" }
                    when (key) {
                        "parent" -> require(layer.matches(node.value)) { "invalid parent" }
                        "stock" -> require(words.all { Stock.read(it) != null }) { "invalid stock" }
                        !in lists -> require(words.size == 1) { "invalid scalar" }
                    }
                    node.value
                }
            }
            val excluded = tables[EXCLUDED]?.getValue("members")?.let(PyText::words).orEmpty().toSet()
            require(excluded.all { ModelId.read(it) != null }) { "invalid list" }
            val resolved = mutableMapOf<String, Map<String, Pair<String, String>>>()
            fun resolve(id: String, visiting: Set<String>): Map<String, Pair<String, String>> {
                resolved[id]?.let { return it }
                require(id !in visiting) { "inheritance cycle" }
                val own = requireNotNull(tables[id]) { "missing layer" }
                val base = own["parent"]?.let { resolve(it, visiting + id) }.orEmpty()
                val merged = base + (own - "parent").mapValues { it.value to id }
                return merged.also { resolved[id] = it }
            }
            val profiles = sortedMapOf<String, Profile>()
            val seen = mutableSetOf<String>()
            for (key in tables.keys.filter(model::matches)) {
                val p = resolve(key, emptySet())
                fun field(name: String) = requireNotNull(p[name]?.first) { "missing field" }
                fun words(name: String) = p[name]?.first?.let(PyText::words).orEmpty()
                val id = key.removePrefix("model_")
                require(id !in excluded) { "excluded model" }
                val hardware = Hardware(field("brand"), field("vendor"), field("platform"), p["line"]?.first, p["family"]?.first)
                val capabilities = Capabilities(Target.of(field("abi")), field("fs"), Component(field("hal"), field("transport")), field("slots"))
                val routes = DeclaredRoutes(field("flow"), field("engine"), field("revision"), p["image"]?.first)
                val beta = named<Beta>(field("beta"), "beta policy")
                val decision = p["boundary"]?.let { named<Decision>(it.first, "boundary") } ?: Decision.entries.first { it.beta == beta }
                require(beta == decision.beta) { "unsafe beta policy" }
                val device = if (decision == Decision.OUTSIDE_WAVE) {
                    require("deviceApps" !in p) { "unexpected device list" }; emptyList()
                } else PyText.words(field("deviceApps"))
                val apps = AppLists(PyText.words(field("buildApps")), device, words("testApps"))
                val members = PyText.words(field("members"))
                require(id in members && members.all { ModelId.read(it) != null && it !in excluded && seen.add(it) }) { "conflicting member" }
                if (decision == Decision.HOLD) {
                    require(routes.image == "none" && routes.flow == "live" && routes.engine == "none" &&
                        apps.build.filterNot { it in setOf("LumenDsuInstall", "LumenUpdater") } == device) { "hold contract" }
                } else require(routes.image == null) { "unknown image policy" }
                val rules = tables["recipe_${field("recipe")}"].orEmpty()
                val parts = Parts(p["projector"]?.let { ProjectorCase.of(it.first) }, versionCode(rules["versionCode"], p["versionCode"]?.first))
                requireParts(apps, capabilities, parts)
                val stocks = PyText.words(field("stock"))
                val candidates = doc.tables.getValue(key)[CANDIDATES]?.let { candidates(it, id, decision, stocks, parts.versionCode) }.orEmpty()
                profiles[id] = Profile(id, hardware, capabilities, routes, stocks, apps,
                    members, field("recipe"), beta, p.mapValues { it.value.second }, decision, parts, candidates)
            }
            val used = resolved.keys + profiles.values.map { "recipe_${it.recipe}" } + EXCLUDED
            require(profiles.isNotEmpty() && used.containsAll(tables.keys)) { "empty selection or unused layer" }
            return Registry(profiles, excluded)
        }

        /** Each one is "<stock> <version> <decision>". Only a model that can have a beta has any, and one that is only for Lumen Live can: its image is a release like every other. */
        private fun candidates(node: TomlValue, id: String, decision: Decision, stocks: List<String>, rule: VersionCode): List<Candidate> {
            require(node is TomlValue.Strings) { "invalid value type" }
            require(node.items.isNotEmpty()) { "invalid list" }
            require(decision.beta == Beta.REVIEW_ONLY) { "a candidate of a model with the decision $decision" }
            val all = node.items.map { text ->
                val cells = text.split(' ', limit = 3)
                require(cells.size == 3 && RecordVersion.stated(cells[2])) { "a candidate without its decision" }
                Candidate(cells[0], cells[1], cells[2])
            }
            for (one in all) {
                require(one.stock in stocks) { "a candidate for an unknown stock" }
                RecordVersion.uncounted(one.version, id, rule)?.let { throw IllegalArgumentException(it) }
            }
            require(all.distinctBy { it.stock to it.version }.size == all.size) { "two candidates for one stock and version" }
            return all
        }

        /** The recipe writes the number into its images, so it has the rule. A model can only add that its first releases had other numbers. */
        private fun versionCode(recipe: String?, model: String?): VersionCode {
            val rule = recipe?.let { named<VersionCode>(it, "version rule") } ?: VersionCode.ORDERED
            require(rule != VersionCode.ORDERED_LATE) { "the history of a model in its recipe" }
            val own = named<VersionCode>(model ?: return rule, "version rule")
            require(own == VersionCode.ORDERED_LATE && rule == VersionCode.ORDERED) { "another version rule than the one of the recipe" }
            return own
        }

        /** The Projector needs the name of its build, and a build that is named needs its app and its vendor interface. Which package a model gets of any other app is said by its recipes. */
        private fun requireParts(apps: AppLists, capabilities: Capabilities, parts: Parts) {
            require(("LumenProjector" in apps.build) == (parts.projector != null)) { "no Projector build named, or one without its app" }
            require(parts.projector == null || parts.projector.hal == capabilities.component.hal) { "Projector build for another vendor interface" }
        }
    }
}

fun main(args: Array<String>) {
    require(args.size == 2)
    Planner.load(Path.of(args[0])).render(Path.of(args[1]))
}
