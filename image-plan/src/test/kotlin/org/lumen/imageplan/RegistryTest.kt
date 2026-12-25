// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path

internal fun rejects(reason: String, action: () -> Unit) {
    val failure = runCatching(action).exceptionOrNull()
    check(failure is IllegalArgumentException && failure.message == reason) { "expected rejection: $reason" }
}

/** The registry and all or some of its cases by name. An unknown, an empty or a repeated name is refused before any of them runs. */
fun main(args: Array<String>) {
    require(args.size == 2)
    val cases = registryCases(Path.of(args[0]))
    val names = if (args[1] == "all") cases.keys.toList() else args[1].split(',')
    require(names.isNotEmpty() && names.distinct().size == names.size && names.all(cases::containsKey)) { "BLOCKED: no matching plan cases" }
    for (name in names) {
        cases.getValue(name)()
        println("PLAN CASE $name OK")
    }
    println("PLAN CASES ${names.size}/${cases.size}")
}

/**
 * The teaching tables beside the registry [input]. They have a model for each decision of the owner, so a word that no real model has today is still asked, and
 * the next model that gets it finds its rules.
 */
internal fun teachingTables(input: Path): Path = input.resolveSibling("src/test/fixtures/registry/registry.toml")

/** What holds for the matrix whichever models it has. Nothing here counts them. planRegistry holds what the tables give to the reviewed digests, row by row. */
private fun matrixCases(planner: Planner, teaching: Planner): Map<String, () -> Unit> {
    val registry = planner.registry
    return linkedMapOf(
        "coverage" to {
            val rows = registry.matrix()
            check(rows.map { it.profile.id to it.stock }.distinct().size == rows.size)
            check(rows.all { it.profile.apps.build.isNotEmpty() })
            fun stocks(model: String) = rows.filter { it.profile.id == model }.map { it.stock }
            check(stocks("g0082").containsAll(listOf("v6.15.58", "v6.15.62", "v6.15.19")) && stocks("g0058").containsAll(listOf("v1.7.116", "v1.8.127")))
            check("1.1.52.6" in stocks("kd11cn"))
            check(listOf("g0058", "kd11cn").all { registry.profiles.getValue(it).hardware.line == null })
        },
        "order" to {
            val same = registry.profiles.filterValues { it.apps.build.sorted() == it.apps.device.sorted() }
            // Only a decision makes the two lists differ in more than their order.
            check(registry.profiles.filterValues { it.decision == Decision.HOLD || it.decision == Decision.OUTSIDE_WAVE }.keys == registry.profiles.keys - same.keys)
            check("g0058" !in same)
            check(registry.profiles.getValue("g0058").apps.device.isEmpty())
            val swapped = same.filterValues { it.apps.build != it.apps.device }
            check(swapped.keys.containsAll(setOf("g0100", "g0111", "h0061", "h0062", "h0063")))
            check(swapped.values.map { it.origins["buildApps"] }.containsAll(setOf("layer_x50_ultra", "layer_titan")))
            check(registry.profiles.getValue("g0082").apps.build.size == 16)
            check(registry.profiles.getValue("g0171").apps.build.size == 16)
            // A model that is only for Lumen Live and has no way of updates has neither the installer nor the updater.
            check(registry.profiles.getValue("g0153").run { apps.build.size == 14 && apps.build == apps.device && routes.flow == "live" && routes.engine == "none" })
            val hold = teaching.registry.profiles.getValue("held000")
            check(hold.apps.build.size == 15 && hold.apps.device.size == 13)
            check(hold.apps.build.filterNot { it == "LumenDsuInstall" || it == "LumenUpdater" } == hold.apps.device)
            check(hold.routes.image == "none" && hold.routes.flow == "live" && hold.routes.engine == "none")
            val plan = teaching.plan(hold.id, hold.versions.single())
            check(plan.events.map { it.action } == listOf("select", "target", "component", "review", "store", "hold"))
        },
        "limits" to {
            val rows = registry.matrix()
            // The decisions of the owner by name.
            check(rows.any { it.profile.id == "g0171" } && rows.any { it.profile.id == "g0153" } && rows.any { it.profile.id == "kd11cn" })
            check(registry.planned() == rows - rows.filter { it.boundary == Boundary.HOLD }.toSet())
            check(teaching.registry.run { matrix().any { it.profile.id == "held000" } && planned().none { it.profile.id == "held000" } })
            for (r in rows) {
                if (r.profile.id in setOf("g0153", "kd11cn")) check(r.boundary == Boundary.LIVE_ONLY)
                rejects("unknown stock") { planner.plan(r.profile.id, "v0.0.0") }
                rejects("unknown stock") { planner.plan(r.profile.id, r.stock + " ") }
            }
            for (id in listOf("", "unknown", "g0118", "g0148", "g0092", "G0171")) {
                rejects("unknown model") { planner.plan(id, rows.first().stock) }
            }
            rejects("unknown stock") { planner.plan("kd11cn", "v1.1.52.6") }
        },
        "live" to { planner.liveChecks() },
        "architectures" to { planner.architectureChecks() },
        "components" to { planner.componentChecks() },
        "beta" to { registry.betaChecks(teaching.registry) },
        "store" to { planner.storeChecks() },
        "operations" to { planner.operationChecks() },
        "stock-ownership" to { planner.stockOwnershipRegression() },
        "brand-component" to { planner.brandComponentRegression() },
        "hold-app-order" to { teaching.heldAppOrderRegression() },
        "brand-boundary" to { registry.brandBoundaryChecks() },
        "shared-layout" to { planner.sharedLayoutChecks() },
        "layout-abi" to { planner.layoutAbiChecks(); planner.layoutAbiRegression() },
        "foreign-stock" to { planner.foreignStockChecks() },
        "outside-wave-layout" to { planner.outsideWaveLayoutChecks() },
        "jmgo-layout" to { planner.jmgoLayoutChecks() },
    )
}

// The program above is planCases. The gate for the same cases is the JUnit lane planTest.
fun registryCases(input: Path): Map<String, () -> Unit> {
    val planner = Planner.load(input)
    val teaching = Planner.unreviewed(teachingTables(input))
    val matrix = matrixCases(planner, teaching)
    return matrix + linkedMapOf(
        "beta" to {
            matrix.getValue("beta").invoke()
            versionCodeTable(input.toAbsolutePath().parent.resolveSibling("release/ota/version_codes.tsv"))
        },
        "inheritance" to {
            val words = Files.readString(teachingTables(input))
            registryFactChecks(Files.readString(input), words)
            candidateChecks(Files.readString(input), words)
            for ((name, case) in matrixCases(sisters(input), teaching)) runCatching(case).onFailure { throw IllegalStateException("$name wants to know every model by its name", it) }
            val base = """
                [layer_base]
                vendor = 'vendor'
                platform = 'platform'
                line = 'family'
                abi = 'arm64'
                fs = 'fs'
                hal = 'hal'
                transport = 'transport'
                slots = 'slots'
                flow = 'live'
                engine = 'none'
                deviceApps = 'First Second'
                buildApps = 'Second First'
                [model_g9999]
                parent = 'layer_base'
                brand = 'test'
                revision = 'unmapped'
                members = 'g9999'
                recipe = 'test'
                beta = 'REVIEW_ONLY'
                stock = 'v1.2.3'
                deviceApps = 'Third Second'
            """.trimIndent()
            val profile = Registry.parse(base).plan("g9999", "v1.2.3").profile
            check(profile.hardware.family == null && profile.hardware.line == "family")
            check(profile.apps == AppLists(listOf("Second", "First"), listOf("Third", "Second")))
            check(profile.origins["deviceApps"] == "model_g9999" && profile.origins["buildApps"] == "layer_base")
            rejects("missing layer") { Registry.parse(base.replace("'layer_base'", "'layer_other'")) }
            rejects("inheritance cycle") { Registry.parse(base.replace("[layer_base]", "[layer_base]\nparent = 'layer_base'")) }
            rejects("missing field") { Registry.parse(base.replace("fs = 'fs'", "")) }
            rejects("invalid list") { Registry.parse(base.replace("Third Second", "Third Third")) }
            rejects("invalid stock") { Registry.parse(base.replace("v1.2.3", "latest")) }
            val tested = Registry.parse(base.replace("[layer_base]", "[layer_base]\ntestApps = 'First'")).plan("g9999", "v1.2.3").profile
            check(tested.apps.placed(ImageVariant.PUBLIC) == listOf("Second") && tested.apps.placed(ImageVariant.TEST) == listOf("Second", "First"))
            check(profile.apps.placed(ImageVariant.PUBLIC) == profile.apps.build && tested.origins["testApps"] == "layer_base")
            rejects("unknown test app") { Registry.parse(base.replace("[layer_base]", "[layer_base]\ntestApps = 'Third'")) }
            rejects("unknown or duplicate field") { Registry.parse(base + "\nstock = 'v1.0.0'") }
            rejects("duplicate or malformed table") { Registry.parse(base + "\n[model_g9999]") }
            rejects("empty selection or unused layer") { Registry.parse("") }
            rejects("inherited policy") { Registry.parse(base.replace("[layer_base]", "[layer_base]\nbeta = 'HOLD'")) }
            rejects("unsafe beta policy") { Registry.parse(words.replace("DENY_BETA", "REVIEW_ONLY")) }
            rejects("unknown target") { Registry.parse(base.replace("arm64", "cpu")) }
        },
        "held-app-order" to { heldAppOrderChecks(teachingTables(input)) },
        "excluded-model-ingress" to { excludedModelIngressChecks(input) },
        "public-image" to { planner.publicImageChecks() }
    )
}
