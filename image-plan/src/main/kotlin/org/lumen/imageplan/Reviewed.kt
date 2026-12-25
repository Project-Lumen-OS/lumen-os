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
        "registry.toml" to "c470cdc1275213f8162ac741b78bef0e6e41e27640102ff11ff97da5fe00b4d2",
        "app-operations.tsv" to "94e6784d12fe96a28f444fe780d8d75eb5856390553da5b2828bf8d8ef6763e2",
        "revisions.tsv" to "27566b162b9c810b1d4b4783934965a0d3a77a8b8d623498278ecdbf942574cc",
        // The reports of planRegistry.
        "apps.tsv" to "78ed441716a960213334328dd43f8692262d92ef34181f5df7b2eb2559876343",
        "hardware.tsv" to "4d4c0d0be28000eb563214e4b5f0a4db3f6a6040c8cd73c6986d573441575c58",
        "installer-review.tsv" to "97dde2ea12f25d7e2d6960de4d5518bf294fee69d1f4a59c10dee98309d746fa",
        "live-rules.tsv" to "eb50766f3e13720d4355df02c5202aa3a1f5d1a7f96f4811b1917852062793ad",
        "trace.tsv" to "ba64fdaea45d005675d7a36a014521528663db64182cb4ad453d4410570f273d",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "7f711c67bebe17de69766106645653a2d36ed40505785399b46cefd0a332b536",
    )
}
