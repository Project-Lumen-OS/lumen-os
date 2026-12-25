// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

// This file, LayerTerm.kt and LayerModels.kt are compiled into packaging-tasks too, so they use nothing but the Kotlin library and the JDK.

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
internal enum class LayerIssue {
    // the tables of the module
    FILE, TEXT, HEAD, HEADER, CELLS, VALUE, DUPLICATE, EDITS, TYPE_UNUSED, INPUT_DIFFERENT, ROWS,
    MODEL, WORD, INPUT_UNKNOWN, INCLUDE, UNUSED, CONTRACT, REVIEWED,
    // the files that its rows name
    OBJECT_MISSING, OBJECT_KIND,
    // the change of one base
    APP_PATH, PARENT_MISSING, PARENT_REMOVED, NODE_MISSING, NODE_REMOVED, NOT_A_FILE, NOT_A_DIRECTORY, ALREADY_THERE, CAPABILITY, LABEL, REMOVAL,
    BASE_FILE, EDIT, PRIVILEGED, STATISTICS, CONDITION,
    // what no image may be, see policy/
    POLICY,
}

/**
 * [where] is a document and its line, so the text alone leads to the place. A path of the base can be sensitive: it is not in
 * the default text, only in [relativePath].
 */
internal class LayerRefused(val issue: LayerIssue, val where: String, val relativePath: String? = null, cause: Throwable? = null) :
    IllegalArgumentException("BLOCKED: layer: $issue $where", cause)

internal fun layerNeed(ok: Boolean, issue: LayerIssue, where: String, path: String? = null) {
    if (!ok) throw LayerRefused(issue, where, path)
}
