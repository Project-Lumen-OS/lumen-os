// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.MessageDigestSpi
import java.security.Provider
import java.security.Security
import java.util.HexFormat

/** What assembleApps says about the teaching models. A real module has it in its build directory. */
internal const val PACKAGES = "packages.tsv"

/**
 * Where the tests find their files. A suite about packaging takes the teaching tables, see the README beside them, and a suite about the models the real ones: so a model that somebody is adding turns no suite
 * about packaging red. What of the checkout the tests read is said in build.gradle.kts, and a file that is missing there would leave an old answer standing.
 */
internal object Here {
    val checkout: Path = Path.of(System.getProperty("lumen.tree")).toRealPath()
    /** image-plan with the tables of the real models. */
    val module: Path = checkout.resolve("image-plan")
    private val fixtures = module.resolve("test/fixtures")
    private val teachingDirectory = fixtures.resolve("registry")
    /** The teaching tables. They have a model for each decision of the owner, also for one that no real model has today. */
    val teachingTables: Path = teachingDirectory.resolve("registry.toml")
    /** Images of the pinned mkfs.erofs, all of synthetic trees. */
    val erofs: Path = fixtures.resolve("erofs-lz4")
    /** Small ext4 file systems. */
    val ext4: Path = fixtures.resolve("ext4")
    /** What a synthetic Android build leaves. */
    val buildout: Path = fixtures.resolve("buildout")
    /** The neutral base of [org.lumen.gradle.imagetasks.NeutralCheckout]. */
    val base: Path = fixtures.resolve("base")

    val planner: Planner by lazy { Planner.load(module.resolve("registry.toml")) }
    val teaching: Planner by lazy { Planner.unreviewed(teachingTables) }

    /**
     * A module below [parent] with the teaching tables in the places of the real ones. [StandIns] answers the SHA-256 of each of them with the reviewed one. So every program that takes reviewed tables alone
     * reads them as a build would. A table that a test changes has its own digest again.
     */
    fun teachingModule(parent: Path): Path {
        StandIns.use()
        val module = Files.createTempDirectory(parent.toRealPath(), "teaching-")
        Files.copy(teachingDirectory.resolve(PACKAGES), module.resolve(PACKAGES))
        for (name in listOf("registry.toml", Planner.TABLE, LivePolicy.TABLE)) {
            val text = Files.readString(teachingDirectory.resolve(name))
            Files.writeString(module.resolve(name), text)
            StandIns.pins[HexFormat.of().formatHex(StandIns.real().digest(text.encodeToByteArray()))] = Reviewed.digests.getValue(name)
        }
        return module
    }
}

/** The digests of the teaching tables are answered with the reviewed ones, see [Here.teachingModule]. All others are real. */
internal object StandIns : Provider("LumenStandIns", "1", "teaching tables, test JVM only") {
    val pins = mutableMapOf<String, String>()

    init {
        putService(object : Service(this, "MessageDigest", "SHA-256", Sha256::class.java.name, null, null) {
            override fun newInstance(parameter: Any?): Any = Sha256()
        })
    }

    /** From now on in this JVM. */
    fun use() { Security.insertProviderAt(this, 1) }

    fun real(): MessageDigest = MessageDigest.getInstance("SHA-256", "SUN")

    class Sha256 : MessageDigestSpi() {
        private val sha = real()
        override fun engineUpdate(input: Byte) = sha.update(input)
        override fun engineUpdate(input: ByteArray, offset: Int, len: Int) = sha.update(input, offset, len)
        override fun engineReset() = sha.reset()
        override fun engineDigest(): ByteArray {
            val sum = sha.digest()
            return pins[HexFormat.of().formatHex(sum)]?.let { HexFormat.of().parseHex(it) } ?: sum
        }
    }
}

/**
 * A table of packages for the real registry in [module], made of the published version codes: every row there is a package for its models, with the code that went out, the lower one
 * that waits, or the next one after a package of the Store. So the suites about the real tables need no sources of the apps, and `matrixCheck` asks the real packages.
 */
internal fun publishedPackages(module: Path, scratch: Path): Path {
    val codes = PublishedCodes.load(module)
    val places = Planner.load(module.resolve("registry.toml")).registry.planned().flatMap { profile -> profile.apps.build.map { Triple(profile, it, codes.of(profile, it)) } }
    val rows = places.groupBy { (profile, app, row) -> if (app == "LumenProjector") "Projector-${profile.id}" else "${app.removePrefix("Lumen")}-${(row?.line ?: "*").replace("*", "every")}" }.map { (key, own) ->
        val (_, app, row) = own.first()
        // An app that only test images have never went out and has no row.
        AppRow(key, app, PackageIdentity(row?.owner ?: "org.lumen.test", row?.waits ?: row?.least ?: 1, row?.version ?: "1.0"), own.map { it.first.id }.toSet())
    }
    return Files.writeString(Files.createTempDirectory(scratch.toRealPath(), "table-").resolve(PACKAGES), AppRows.text(rows))
}

/** The packages that [model] takes out of a neutral projection, as a stage gets them. */
internal fun AppProjection.taken(model: String): ModelPackages = jobs.getValue(model).let { (layout, apks) -> ModelPackages(layout, apks) }
