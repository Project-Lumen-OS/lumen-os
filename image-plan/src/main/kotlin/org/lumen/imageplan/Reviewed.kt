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
        "registry.toml" to "166a6d13d6d2f21aba5f6152d4cbeba84e394a77f855febaf613dd7c6ac16af1",
        "app-operations.tsv" to "94e6784d12fe96a28f444fe780d8d75eb5856390553da5b2828bf8d8ef6763e2",
        "revisions.tsv" to "b350e3a800ea61ff79581a455d677a2768c06752f09fb7ffac24f56944531075",
        "app-labels.tsv" to "b5783fd6dfb37c870dd3406168535e99c6a85898475875f7324c3fbc1ec6403b",
        // The reports of planRegistry.
        "apps.tsv" to "7bd9accf351c50dc16644f3b3800d33fdd59773e345c94549418e3c7eb9be509",
        "hardware.tsv" to "30b3f804dfb4cc00fd3529f13bd892be2c2982177b43920276328107a1ca1dbd",
        "installer-review.tsv" to "82994f22bdb3867299482ecc4c946dc3f4a576ee2d0b347a672e622284d5c52c",
        "live-rules.tsv" to "581df5598b971fdd11e5182f95c0ee325ccbd11b9c27f664a32d500e53696e36",
        "trace.tsv" to "f0bf2db90d29fb8e01f7e1f72c89971eaddbaacd77efedcde00f0a85335fab43",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "6f432ebd51b9394bf4ce8d76f36f6ee6c700c0b3c357cd787b8eee8810cf02b8",
    )
}
