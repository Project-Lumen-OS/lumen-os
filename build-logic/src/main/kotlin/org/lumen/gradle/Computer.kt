// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import javax.inject.Inject
import org.gradle.api.Project
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations

/**
 * The packages of this computer with their versions, by a digest, and the image of a runner of GitHub: an input of each test that starts programs which are installed here. The root project
 * has it as `extra["computer"]`. Null where no program keeps such a list.
 */
abstract class Computer : ValueSource<String, ValueSourceParameters.None> {
    @get:Inject abstract val processes: ExecOperations

    override fun obtain(): String? = runCatching {
        val list = ByteArrayOutputStream()
        processes.exec { commandLine("dpkg-query", "-W", "-f", "\${Package} \${Architecture} \${Version} \${db:Status-Abbrev}\n"); standardOutput = list }
        val text = list.toString().lines().sorted().joinToString("\n")
        "${System.getenv("ImageVersion").orEmpty()} ${HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))}"
    }.getOrNull()

    companion object {
        fun register(p: Project) { p.extensions.extraProperties["computer"] = p.providers.of(Computer::class.java) {} }

        /** The program [name] in the folders of PATH, null if none of them has it. */
        fun program(name: String): File? = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }
    }
}
