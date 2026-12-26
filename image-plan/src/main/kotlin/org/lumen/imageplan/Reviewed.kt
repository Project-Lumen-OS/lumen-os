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
        "registry.toml" to "5b46f52660039cd73efb68a2842f978b0c5395cbb6cbca699fdf41bf0a3d65ba",
        "app-operations.tsv" to "94e6784d12fe96a28f444fe780d8d75eb5856390553da5b2828bf8d8ef6763e2",
        "revisions.tsv" to "b277bd0e1b8bd45e643bcc6793d73afd2db9a9511afa4cdbe6d08c262d199f65",
        "app-labels.tsv" to "0964f8f2e7e4f360d1d54a9bb40c0edeb2214e81f99c8511de2d0562e0e5e896",
        // The reports of planRegistry.
        "apps.tsv" to "4d178305dccb1543cad56e4ed8c376ece9ebf4cb76c67f53ebbef71912b5d9d8",
        "hardware.tsv" to "cc8ce37005b5e66a2855cc5a9881a8d03d583137f48b3060f9f0ff1b05f94593",
        "installer-review.tsv" to "bc8816d7e13f7830c70868f137e2ddb0e423064ddd6ca22188e2700e3d19c36a",
        "live-rules.tsv" to "01571d9de3538ff1edd371adf020362ef37f5117447ed48c204d5206113f052b",
        "trace.tsv" to "fb704d81ad2e900d6ac957f2e0068afa0171ffb982d315d9066fe60c4da9ea3e",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "7f711c67bebe17de69766106645653a2d36ed40505785399b46cefd0a332b536",
    )
}
