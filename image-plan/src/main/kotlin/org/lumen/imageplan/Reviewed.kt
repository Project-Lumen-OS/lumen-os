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
        "registry.toml" to "0e937dfd13c61bf708dc87a4de49ab444dd8e1c171f2b080568f525a7d96e2e5",
        "app-operations.tsv" to "6e5049361255842006e5eb63560cc81753894b8bbf4c523f379d2439c704ef53",
        "revisions.tsv" to "27566b162b9c810b1d4b4783934965a0d3a77a8b8d623498278ecdbf942574cc",
        // The reports of planRegistry.
        "apps.tsv" to "9aebc85783ce9cb90f2fead9d0196408dce2b75af9b4c7ea68241947d329374f",
        "hardware.tsv" to "a293b31ae132501b3696326a5b0e413c9f7a4f2a60bce3792636c5f9f5427b5b",
        "installer-review.tsv" to "97dde2ea12f25d7e2d6960de4d5518bf294fee69d1f4a59c10dee98309d746fa",
        "live-rules.tsv" to "eb50766f3e13720d4355df02c5202aa3a1f5d1a7f96f4811b1917852062793ad",
        "trace.tsv" to "f3fa933b5199eea53daca8ce71ccad700f3348ac8ea1ed76475af531f17cf3a1",
        // What verifyTreeControls stages for every model. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "bf3e6c42a4a37a930402928b0b28c860b3a80e4d20c1bd35d965c80d31b36a6a",
    )
}
