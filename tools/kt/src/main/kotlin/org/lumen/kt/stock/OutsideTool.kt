// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import java.io.File
import org.lumen.kt.ToolError
import org.lumen.kt.Tree

/** A program of the Android SDK or of its NDK: from the newest build tools of ANDROID_HOME, from the NDK that ANDROID_NDK_HOME names, or else from the PATH. */
class OutsideTool(private val name: String) {
    private val file: String = listOf(System.getenv("ANDROID_HOME") to "build-tools", System.getenv("ANDROID_NDK_HOME") to "toolchains/llvm/prebuilt").firstNotNullOfOrNull { (home, place) ->
        home?.let { File(it, place).listFiles() }?.sortedBy { it.name }?.flatMap { listOf(File(it, name), File(it, "bin/$name")) }?.lastOrNull { it.canExecute() }?.path
    } ?: name

    fun lines(vararg words: String): List<String> {
        val answer = try { Tree.exec(listOf(file) + words, null) } catch (wrong: java.io.IOException) { throw ToolError("there is no $name. ANDROID_HOME names the SDK, ANDROID_NDK_HOME the NDK (docs/ENVIRONMENT.md)") }
        if (answer.rc != 0) throw ToolError("$name ${words.last()}: ${answer.err.decodeToString().trim()}")
        return answer.out.decodeToString().lines()
    }
}
