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
        "registry.toml" to "8b099bf57559e143c88841fe8c1a06d01e19c1019bdb4ec527058a7e089074f1",
        "app-operations.tsv" to "81e8ae94b53d445f4a37a0e1b5849bd425bb25d3a26ef2c9d998f040f647ae30",
        "revisions.tsv" to "b350e3a800ea61ff79581a455d677a2768c06752f09fb7ffac24f56944531075",
        "app-labels.tsv" to "9a9def6106bbde40d858430e19a34f50aa41b5d99e6299f5aa7055403342edf3",
        // The reports of planRegistry.
        "apps.tsv" to "f77b37973fcc5c195c535108cc408e4bee92d74ebf80c956482fab191932503c",
        "hardware.tsv" to "30b3f804dfb4cc00fd3529f13bd892be2c2982177b43920276328107a1ca1dbd",
        "installer-review.tsv" to "73bb42fb9505fa3f1d3d4792ab83e22b07327e78f6edda36759cdc4833e0b0d8",
        "live-rules.tsv" to "581df5598b971fdd11e5182f95c0ee325ccbd11b9c27f664a32d500e53696e36",
        "trace.tsv" to "336c56c54b9ac57d00e78568c4388393921d29edf1a9f970a084f53535afb8d5",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "ff6d452e08699e7b978e4240ecf728c017fcdacf86ffdc9fe4831b9156ba22c6",
    )
}
