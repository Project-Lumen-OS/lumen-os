// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File

/** The repository that the tests run in, for the few questions about its own files. */
val repository: File = File(requireNotNull(System.getProperty("repository")))

/** The refusal that [action] ends with. */
inline fun <reified T : Throwable> refusal(action: () -> Unit): String {
    try {
        action()
    } catch (e: Throwable) {
        if (e is T) return e.message.orEmpty()
        throw e
    }
    throw AssertionError("nothing was refused")
}

fun File.put(path: String, text: String): File = File(this, path).apply { parentFile.mkdirs() }.also { it.writeText(text) }
