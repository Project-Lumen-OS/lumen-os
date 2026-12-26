// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.StoredEntry
import org.lumen.imageplan.StoredZip

/**
 * The otacerts.zip of a system image: the certificates whose updates the system takes, [org.lumen.models.Model.certificates].
 */
internal object OtaCerts {
    /** A file with the [certificates], which are texts by the names of their files. */
    fun zip(certificates: List<Pair<String, String>>): ByteArray = StoredZip.bytes(certificates.map { (name, text) ->
        require("PRIVATE KEY" !in text) { "$name has a private key, only a certificate belongs here" }
        StoredEntry(name.substringAfterLast('/'), text.encodeToByteArray())
    })
}
