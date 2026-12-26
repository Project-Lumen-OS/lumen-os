// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/**
 * What a person has reviewed about the registry and the tables beside it: their digests and the digests of what they give. A new model or a new
 * stock changes these lines and no other ones in the code. The sources of an app and its version have no line here. After a change of a table run `:image-plan:reviewedReport`.
 * It names what is different and writes this file as it has to be to build/reviewed/Reviewed.kt. Look at both, then copy it: that is the
 * second edit on purpose.
 */
internal object Reviewed {
    // plan-conventions.gradle.kts reads these rows as text, before this file is compiled.
    val digests = mapOf(
        "registry.toml" to "99b306e34b655699c77459e443a137e549913044d42c3f591b8a8266fcc68ded",
        "app-operations.tsv" to "6e5049361255842006e5eb63560cc81753894b8bbf4c523f379d2439c704ef53",
        "revisions.tsv" to "c15f920d845c4f03cdad0ed964b16d38b129e84776ae13c85b40dccbb8999ebc",
        // The reports of planRegistry.
        "apps.tsv" to "9aebc85783ce9cb90f2fead9d0196408dce2b75af9b4c7ea68241947d329374f",
        "hardware.tsv" to "c0661a247e6054414c726c79459c29446591d5faac172552d8100570286c4270",
        "installer-review.tsv" to "549f2bfbbdb13313349ab9fcca6908afffcd3684b585d5fd714eca4e0a652281",
        "live-rules.tsv" to "4c80359bfffa19f9d7217f08c0a0c1a2389ccff4a6907f5be5be8e74be91fe7e",
        "trace.tsv" to "f3fa933b5199eea53daca8ce71ccad700f3348ac8ea1ed76475af531f17cf3a1",
        // What verifyTreeControls stages for every model. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "bf3e6c42a4a37a930402928b0b28c860b3a80e4d20c1bd35d965c80d31b36a6a",
    )
}
