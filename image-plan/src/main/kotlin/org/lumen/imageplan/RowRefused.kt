// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/**
 * A row that is wrong in one of the tables beside the registry that have rows for every model. [line] is the one in the table, and its header is
 * the first. A build ends there. The check of the matrix leaves the row out and goes on, see MatrixRegistry.
 */
internal class RowRefused(val table: String, val line: Int, val what: String) : IllegalArgumentException("$table line $line: $what")

/** What [read] makes of the row in this [line]. Whatever it refuses gets the table and the line. */
internal fun <T> atRow(table: String, line: Int, read: () -> T): T =
    try { read() } catch (refused: IllegalArgumentException) { throw RowRefused(table, line, "${refused.message}") }
