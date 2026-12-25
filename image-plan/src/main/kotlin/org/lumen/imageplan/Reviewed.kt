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
        "registry.toml" to "653124be805926621a5bfb4e373df000b111ac4bc0565c04d3f3b18835c66935",
        "app-operations.tsv" to "94e6784d12fe96a28f444fe780d8d75eb5856390553da5b2828bf8d8ef6763e2",
        "revisions.tsv" to "f6d0174f28b32a68ff5766ef1754b34665edfe548e3a471d260514b7b460a162",
        "app-labels.tsv" to "4a4824ebe775d0cf208757da09c28ec13fc8fcf7afdded5e96abc2b63a2f4e46",
        // The reports of planRegistry.
        "apps.tsv" to "7eb82854410208e7f4a754747cd0944b0f536015832be577dc98239a778e9fba",
        "hardware.tsv" to "689fc504977dcf9f6f94d155af126710369ed674974bcf08ea22307e6df71d62",
        "installer-review.tsv" to "28c796cad0160f30717a1b2622182dabbb7f9ec67b52e0ea7d3754c105fa9d4c",
        "live-rules.tsv" to "5000d1cd872647f80663444db261ebbdaf4720ae5518f801ac232695176ce660",
        "trace.tsv" to "ba64fdaea45d005675d7a36a014521528663db64182cb4ad453d4410570f273d",
        // What verifyTreeControls stages for every pair. It says the new one itself, because its contents are of the tests.
        "tree-controls" to "7f711c67bebe17de69766106645653a2d36ed40505785399b46cefd0a332b536",
    )
}
