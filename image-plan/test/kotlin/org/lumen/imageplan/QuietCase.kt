// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.ByteArrayOutputStream
import java.io.PrintStream

/** Runs a case of a suite. What it prints comes out only if it fails, because a planted fault reads like a real one. */
internal fun <T> quietly(case: () -> T): Result<T> {
    val said = ByteArrayOutputStream()
    val (out, err) = System.out to System.err
    PrintStream(said, true, Charsets.UTF_8).let { System.setOut(it); System.setErr(it) }
    val result = try { runCatching(case) } finally { System.setOut(out); System.setErr(err) }
    if (result.isFailure) out.write(said.toByteArray())
    return result
}
