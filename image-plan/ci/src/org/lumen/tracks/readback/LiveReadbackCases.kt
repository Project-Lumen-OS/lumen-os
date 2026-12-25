// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.readback

import org.lumen.imageplan.Declaration
import org.lumen.imageplan.Registry
import org.lumen.tracks.readback.ReadbackIssue.*
import org.lumen.tracks.readback.SignatureCheck.*

internal fun liveReadbackCases(registry: Registry): Map<String, () -> Unit> {
    val declared = registry.plan("h0063", "v1.2.99")
    val image = ImageIdentity("synthetic-live.img", 128, "a".repeat(64))
    val entry = LiveEntry("h0063", "beta26", image)
    val facts = ReadbackFacts(
        entry, image, "erofs", StockCompatibility("h0063", declared.stock, true),
        VERIFIED, VERIFIED, OtaReadback.Present(VERIFIED),
    )
    val liveOnly = registry.plan("kd11cn", "1.1.52.6")
    val liveEntry = entry.copy(model = "kd11cn")
    val liveFacts = facts.copy(
        catalog = liveEntry, stock = StockCompatibility("kd11cn", liveOnly.stock, true), ota = OtaReadback.Absent,
    )
    fun checkIssues(
        observed: ReadbackFacts,
        vararg wanted: ReadbackIssue,
        row: Declaration = declared,
        expected: LiveEntry = entry,
        expectsOta: Boolean = true,
    ) {
        val actual = compareLiveReadback(row, expected, expectsOta, observed)
        check(actual == wanted.toSet()) { "expected ${wanted.toSet()}, got $actual" }
    }
    return linkedMapOf(
        "exact" to { checkIssues(facts) },
        "live-without-ota" to {
            checkIssues(liveFacts, row = liveOnly, expected = liveEntry, expectsOta = false)
        },
        "shared-image" to {
            val primary = registry.profiles.getValue("g0130")
            val row = registry.plan(primary.id, primary.versions.first())
            val member = entry.copy(model = "g0148")
            val observed = facts.copy(catalog = member, stock = StockCompatibility("g0148", row.stock, true))
            checkIssues(observed, row = row, expected = member)
            checkIssues(observed.copy(catalog = member.copy(model = primary.id)), MODEL, row = row, expected = member)
        },
        "foreign-image" to {
            checkIssues(facts.copy(image = image.copy(sha256 = "b".repeat(64))), IMAGE_SHA256)
            checkIssues(facts.copy(catalog = entry.copy(model = "g0063")), MODEL)
        },
        "partial-cdn-update" to {
            checkIssues(facts.copy(image = image.copy(name = "old.img", size = 127)), IMAGE_NAME, IMAGE_SIZE)
            checkIssues(facts.copy(catalog = entry.copy(version = "beta25", image = image.copy(size = 127))),
                VERSION, CATALOG_IMAGE)
            checkIssues(facts.copy(metadataSignature = INVALID), METADATA_SIGNATURE)
            checkIssues(facts.copy(liveSignature = INVALID), LIVE_SIGNATURE)
        },
        "unknown-evidence" to {
            checkIssues(ReadbackFacts(null, null, null, null, UNKNOWN, UNKNOWN, null), MODEL, VERSION,
                CATALOG_IMAGE, IMAGE_NAME, IMAGE_SIZE, IMAGE_SHA256, EROFS, STOCK,
                METADATA_SIGNATURE, LIVE_SIGNATURE, OTA_PRESENCE)
            checkIssues(facts.copy(image = ImageIdentity(null, null, null)), IMAGE_NAME, IMAGE_SIZE, IMAGE_SHA256)
            checkIssues(facts.copy(stock = facts.stock?.copy(compatible = null)), STOCK)
        },
        "filesystem-stock" to {
            checkIssues(facts.copy(filesystem = "ext4"), EROFS)
            checkIssues(facts.copy(stock = StockCompatibility("h0063", declared.stock, false)), STOCK)
            checkIssues(facts.copy(stock = StockCompatibility("h0063", "v99.0.0", true)), STOCK)
            checkIssues(facts.copy(stock = StockCompatibility("g0063", declared.stock, true)), STOCK)
            val wrongStock = declared.copy(stock = "v99.0.0")
            checkIssues(facts.copy(stock = StockCompatibility("h0063", wrongStock.stock, true)), EXPECTED_CONTEXT,
                row = wrongStock)
        },
        "ota-evidence" to {
            checkIssues(facts.copy(ota = OtaReadback.Absent), OTA_PRESENCE)
            for (status in listOf(INVALID, UNKNOWN)) {
                checkIssues(facts.copy(ota = OtaReadback.Present(status)), OTA_SIGNATURE)
            }
            checkIssues(liveFacts.copy(ota = null), OTA_PRESENCE,
                row = liveOnly, expected = liveEntry, expectsOta = false)
            checkIssues(liveFacts.copy(ota = OtaReadback.Present(VERIFIED)), OTA_PRESENCE,
                row = liveOnly, expected = liveEntry, expectsOta = false)
            checkIssues(liveFacts.copy(ota = OtaReadback.Present(VERIFIED)), EXPECTED_CONTEXT,
                row = liveOnly, expected = liveEntry)
        },
        "invalid-expected" to {
            for (invalid in listOf(image.copy(sha256 = "a"), image.copy(size = 0), image.copy(name = "../image"))) {
                val bad = entry.copy(image = invalid)
                checkIssues(facts.copy(catalog = bad, image = invalid), EXPECTED_IDENTITY, expected = bad)
            }
            val unknownModel = entry.copy(model = "g0092")
            checkIssues(facts.copy(catalog = unknownModel, stock = StockCompatibility("g0092", declared.stock, true)),
                EXPECTED_CONTEXT, expected = unknownModel)
            for (model in listOf("g0153", "g0058", "kd11cn")) {
                val row = registry.plan(model, registry.profiles.getValue(model).versions.first())
                val ineligible = entry.copy(model = model)
                checkIssues(facts.copy(catalog = ineligible, stock = StockCompatibility(model, row.stock, true)),
                    EXPECTED_CONTEXT, row = row, expected = ineligible)
            }
        },
    )
}
