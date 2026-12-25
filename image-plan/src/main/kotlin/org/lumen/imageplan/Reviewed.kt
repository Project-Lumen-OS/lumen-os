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
        "registry.toml" to "5cd15df04cd92b8498cd2706105a2d25d50eca381e5a53baa560d9ac0781a227",
        "app-operations.tsv" to "81e8ae94b53d445f4a37a0e1b5849bd425bb25d3a26ef2c9d998f040f647ae30",
        "revisions.tsv" to "b350e3a800ea61ff79581a455d677a2768c06752f09fb7ffac24f56944531075",
        "app-labels.tsv" to "b5783fd6dfb37c870dd3406168535e99c6a85898475875f7324c3fbc1ec6403b",
        // The reports of planRegistry.
        "apps.tsv" to "2e5c873151d471b4e03ed907b760d180678b3adf0bbec312fe94d1ed15f43ca2",
        "hardware.tsv" to "30b3f804dfb4cc00fd3529f13bd892be2c2982177b43920276328107a1ca1dbd",
        "installer-review.tsv" to "2eb9b59b61cca931fe7fb431badd38e11a78f343e0eea86937c31b10e1990ecb",
        "live-rules.tsv" to "581df5598b971fdd11e5182f95c0ee325ccbd11b9c27f664a32d500e53696e36",
        "trace.tsv" to "da68daee1f5d38ff72cc1812c462dc014769c725eccce09d9e89e254595e7afc",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "6f432ebd51b9394bf4ce8d76f36f6ee6c700c0b3c357cd787b8eee8810cf02b8",
    )
}
