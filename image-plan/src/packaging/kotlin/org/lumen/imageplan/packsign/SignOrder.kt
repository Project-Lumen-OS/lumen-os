// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import org.lumen.imageplan.digest

/** One file that gets another signature. [role] names its key, and [inner] the ones of the packages in a module, by their place in its payload. */
internal class SignOrderRow(val path: String, val kind: String, val role: String, val sha256: String, val size: Long, val inner: Map<String, String>)

/**
 * What the signing computer is asked for: ORDER/<model>/order.tsv beside ORDER/objects/<SHA-256 of the unsigned file>. It names no key, only the role of one and the public certificate that comes out.
 *
 *     lumen-sign-order   1
 *     model version buildId commit baseSha256 reviewSha256     one row each
 *     certificate   role   SHA-256 of the certificate          for each role that a row below has
 *     path   kind   role   sha256   size   inner               then one row for each file, sorted by the path
 *
 * One image serves every stock of a model, so there is one order for all of them. reviewSha256 is the digest of delta.tsv, which reviewDraft writes: every path that differs from the base.
 */
internal class SignOrder(val model: String, head: List<Pair<String, String>>, certificates: Map<String, SignCertificate>, val rows: List<SignOrderRow>) {
    val certificates: Map<String, SignCertificate> = rows.flatMap { row -> row.inner.values + listOfNotNull(row.role.takeIf { row.kind == SignSeen.APK }) }.toSortedSet().associateWith(certificates::getValue)
    val text: String = (listOf(listOf(KIND, VERSION), listOf("model", model)) + head.map { listOf(it.first, it.second) } + this.certificates.map { (role, one) -> listOf("certificate", role, one.sha256) } + listOf(header) +
        rows.map { row -> listOf(row.path, row.kind, row.role, row.sha256, "${row.size}", row.inner.entries.joinToString(",") { "${it.key}=${it.value}" }.ifEmpty { NONE }) }).joinToString("") { it.joinToString("\t", postfix = "\n") }
    val sha256 = digest(text)

    companion object {
        const val KIND = "lumen-sign-order"
        const val VERSION = "1"
        const val NAME = "order.tsv"
        /** The directory with the files, each by its SHA-256. */ const val OBJECTS = "objects"
        const val NONE = "-"
        val header = listOf("path", "kind", "role", "sha256", "size", "inner")
    }
}
