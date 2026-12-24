// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

private fun exactSet(root: Path, names: Set<String>) {
    require(Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root &&
        Files.list(root).use { all -> all.map { it.fileName.toString() }.toList().toSet() == names }) {
        "unexpected projection entries"
    }
}

/** The layout of one pair and the key of the package of each app, in the order of [AppLayout.required]. */
internal class AppSelection(val layout: AppLayout, val producers: List<String>)

/**
 * Which package every app of every pair gets. The registry says which apps a model has and where they go, and [packages] which package each of them is. This is
 * the only place that joins the two, and no package is read. [refused] hears what is wrong with one pair, and the others go on.
 */
internal class AppAssignment(planner: Planner, private val packages: AppRows, refused: (Declaration, RuntimeException) -> Unit) {
    val pairs = linkedMapOf<String, AppSelection>()
    /** Models of the packages that the registry does not have or holds. Then the packages were made from other sources than these. */
    val strangers: Set<String> = packages.models - planner.registry.planned().map { it.profile.id }.toSet()

    init {
        for (pair in planner.registry.planned()) try {
            val layout = AppLayout.resolve(planner, pair.profile.id, pair.stock)
            require("LumenHome" in layout.required) { "missing Home binding" }
            require(pairs.put("${pair.profile.id}-${pair.stock}", AppSelection(layout, layout.required.map { packages.of(pair.profile.id, it).key })) == null)
        } catch (failure: RuntimeException) { refused(pair, failure) }
    }

    /** What the package [key] says about itself. */
    fun identity(key: String): PackageIdentity = packages.row(key).identity
}

/**
 * The finished packages of [bundle] at their places. [root] is a directory for the trees of the pairs, never in the bundle. Every package is read and has to be the
 * one of its line in apps.tsv. A bundle may have only the packages of some models, as after `app`. Then only their pairs are here, and [packages] names what another one lacks.
 */
internal class AppProjection private constructor(private val assigned: AppAssignment, packages: AppBundle, bundle: Path, val root: Path, private val lacking: Map<String, String>) {
    constructor(planner: Planner, bundle: Path, root: Path) : this(planner, AppBundle(bundle), bundle, root, mutableMapOf())
    private constructor(planner: Planner, packages: AppBundle, bundle: Path, root: Path, lacking: MutableMap<String, String>) :
        this(AppAssignment(planner, packages.rows) { pair, failure -> lacking["${pair.profile.id}-${pair.stock}"] = "${failure.message}" }.also { made ->
            require(made.strangers.isEmpty()) { "${AppBundle.INDEX} has packages for ${made.strangers.sorted().joinToString(", ")}, which this registry does not have. ./gradlew apps makes those of this checkout" }
        }, packages, bundle, root, lacking)

    constructor(module: Path, bundle: Path, root: Path) : this(Planner.load(module.resolve("registry.toml")), bundle, root)

    /** For a check that goes on: the pairs that [assigned] has, and [refused] hears of every package that is not the one of its line. */
    constructor(assigned: AppAssignment, bundle: Path, root: Path, refused: PackageRefused) : this(assigned, AppBundle(bundle, refused), bundle, root, emptyMap())

    val producers: Map<String, ReviewApk> = packages.packages
    val jobs = linkedMapOf<String, Pair<AppLayout, List<ReviewApk>>>()
    /** Every place of every pair with its attributes, its package and the SHA-256 of that. */
    val inventory: String

    init {
        require(root.isAbsolute && root.normalize() == root && root.parent?.toRealPath() == root.parent && !root.startsWith(bundle)) { "unsafe projection directory" }
        for ((pair, own) in assigned.pairs) jobs[pair] = own.layout to own.producers.map(producers::getValue)
        inventory = jobs.values.flatMap { (layout, apks) -> apks.associateBy { it.app }.let { own -> layout.entries.map { row(layout, it, own.getValue(it.app)) } } }.joinToString("") { it + "\n" }
    }

    private fun row(layout: AppLayout, p: Placement, apk: ReviewApk): String {
        val (row, a) = layout.declaration to p.attributes
        return listOf(row.profile.id, row.stock, layout.target.system, row.profile.capabilities.fs, p.origin, p.app, p.path, a.mode, a.uid ?: "-", a.gid ?: "-", a.label ?: "-", p.comparisons,
            row.boundary, "NOT_GRANTED", apk.recipe, apk.pin).joinToString("\t")
    }

    /** What the package [key] says about itself, by apps.tsv. */
    fun identity(key: String): PackageIdentity = assigned.identity(key)

    /** The packages of one [pair] in the order of its layout. */
    fun packages(pair: String): List<ReviewApk> = requireNotNull(jobs[pair]) { "the packages of $pair are not complete: ${lacking[pair] ?: "no such pair can be built"}" }.second

    /**
     * Accepts only the records that [jobs] already holds for this layout, and returns those records.
     * Nothing is opened here. Another variant of the same app is foreign even with its own valid pin.
     */
    fun validateBindings(layout: AppLayout, apks: List<ReviewApk>): List<ReviewApk> {
        require(apks.map { it.app } == layout.required) { "incomplete or unordered app inputs" }
        val reviewed = requireNotNull(jobs.values.singleOrNull { it.first.identity == layout.identity }) {
            "unreviewed app layout"
        }.second
        for ((given, expected) in apks.zip(reviewed)) {
            require(given.recipe == expected.recipe) { "wrong ${expected.app.removePrefix("Lumen")} variant" }
            // A pin is the unsigned reference. A signed or rebuilt file belongs to a later stage.
            require(given == expected) { "not the reviewed unsigned producer" }
        }
        return reviewed
    }

    /**
     * The unsigned [Content] of a complete selection, for any consumer that sees no recipe.
     * Binds the reviewed records, not the caller's list, which may change after the check.
     */
    fun contents(layout: AppLayout, apks: List<ReviewApk>): List<Content> = validateBindings(layout, apks).map { it.bind(layout) }

    fun tree(layout: AppLayout, apks: List<ReviewApk>): AppTree =
        AppTree(layout, contents(layout, apks), 946684800L)

    // The caller creates the root. The final audit refuses a wide or foreign one as well, but only after
    // the applications were written there. Refuse it before the first byte, and never repair it.
    private fun requirePrivateRoot() {
        val own = staging()
        val seen = Files.readAttributes(root, "unix:mode,uid,gid", NOFOLLOW_LINKS)
        fun demand(ok: Boolean, issue: ProjectionMetadataAudit.Issue) { if (!ok) throw ProjectionMetadataAudit.Mismatch(issue) }
        demand((seen.getValue("mode") as Int) and 0xfff == own.rootMode, ProjectionMetadataAudit.Issue.MODE)
        demand(seen["uid"] == own.uid && seen["gid"] == own.gid, ProjectionMetadataAudit.Issue.OWNER)
    }

    fun prepare() {
        exactSet(root, emptySet())
        requirePrivateRoot()
        val trees = createPrivateDirectory(root.resolve("trees"))
        for ((pair, job) in jobs) tree(job.first, job.second).prepare(trees.resolve(pair))
    }

    private fun verifyBytes() {
        val trees = root.resolve("trees")
        exactSet(trees, jobs.keys)
        val identities = mutableSetOf<String>()
        for ((pair, job) in jobs) {
            val tree = tree(job.first, job.second)
            require(identities.add(tree.identity)) { "projection identity collision" }
            tree.verify(trees.resolve(pair))
        }
    }

    // Linux private staging under any inherited umask. The root alone must arrive as 0700 from the caller.
    // Host process IDs are not Android declarations.
    fun staging(): ProjectionMetadataAudit.Staging {
        val ids = Files.readAttributes(Path.of("/proc/self"), "unix:uid,gid")
        return ProjectionMetadataAudit.Staging(ids["uid"] as Int, ids["gid"] as Int, 0x1c0, 0x1c0, 0x180)
    }

    private fun metadata(): ProjectionMetadataAudit.Result {
        val audit = ProjectionMetadataAudit.verify(root, digest(inventory), staging())
        require(audit.pairs == jobs.size && audit.files == jobs.values.sumOf { it.second.size }) { "projection metadata count" }
        return audit
    }

    // A read-only second pass must reject a modified inventory, never regenerate it.
    fun verifyExisting(): ProjectionMetadataAudit.Result {
        val audit = metadata()
        verifyBytes()
        return audit
    }

    /** The pairs whose trees agree with the declaration, their producers and the inventory. */
    fun verify(): Set<String> {
        exactSet(root, setOf("trees"))
        verifyBytes()
        val count = jobs.values.sumOf { it.second.size }
        val total = jobs.values.sumOf { it.first.required.size }
        require(count == total) { "incomplete unsigned application tree" }
        createPrivateFile(root.resolve("inventory.tsv")).use { it.write(inventory.encodeToByteArray()) }
        val audit = metadata()
        println("PROJECTION POSIX files=${audit.files} dirs=${audit.directories} rows=${audit.inventoryRows} image=${audit.imageInodes}")
        println("PROJECTION REVIEW_ONLY pairs=${jobs.size} packages=${producers.size} placed=$count NOT_GRANTED")
        return jobs.keys
    }
}
