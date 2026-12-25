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
        "registry.toml" to "9858382824d612425035ae73fd73470660daaa2e376ef134be108fdbe3a2d2f8",
        "app-operations.tsv" to "6e5049361255842006e5eb63560cc81753894b8bbf4c523f379d2439c704ef53",
        "revisions.tsv" to "27566b162b9c810b1d4b4783934965a0d3a77a8b8d623498278ecdbf942574cc",
        // The reports of planRegistry.
        "apps.tsv" to "8c3071055fa2d8e21cc2ba87c747fa91da1a37655e2a5cae08a9dbdfea7bcced",
        "hardware.tsv" to "4d4c0d0be28000eb563214e4b5f0a4db3f6a6040c8cd73c6986d573441575c58",
        "installer-review.tsv" to "97dde2ea12f25d7e2d6960de4d5518bf294fee69d1f4a59c10dee98309d746fa",
        "live-rules.tsv" to "eb50766f3e13720d4355df02c5202aa3a1f5d1a7f96f4811b1917852062793ad",
        "trace.tsv" to "5aef9f582ef471ae9926f5f80d79d4cf3ffb818ffbc1a4e8428e1106ea13df82",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "7f711c67bebe17de69766106645653a2d36ed40505785399b46cefd0a332b536",
    )
}
