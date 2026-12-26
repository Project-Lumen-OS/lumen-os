// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SourcesTest {
    /** On a neutral tree. What is left out here would be missing in a rehearsal. */
    @Test fun whatABuildMakesIsNoSource(@TempDir root: Path) {
        val sources = setOf("settings.gradle.kts", "build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties", "part/build.gradle.kts",
            // "build" is a name like any other for a package, for a folder that is no project, and for a file.
            "part/src/main/kotlin/neutral/build/Note.kt", "part/src/main/java/neutral/build/inner/build/Note.java", "part/contracts/build/note.txt", "part/contracts/plain/build",
            // A project of its own below src, as the graphs of some tests.
            "part/src/test/graph/build.gradle.kts", "part/src/test/graph/gradle/wrapper/gradle-wrapper.jar")
        val left = setOf("gradle/wrapper/gradle-wrapper.jar", ".git/HEAD", ".gradle/9.8.0/neutral.lock", ".kotlin/sessions/neutral", "build/neutral.txt", "part/.gradle/neutral.lock",
            "part/build/classes/neutral/build/Note.class", "part/src/test/graph/build/neutral.txt",
            // A copy of sources that a test has made is still an output.
            "part/build/tmp/copy/build.gradle.kts", "part/build/tmp/copy/src/neutral/build/Note.kt")
        for (file in sources + left) root.resolve(file).let { Files.createDirectories(it.parent); Files.writeString(it, "neutral\n") }
        val seen = sourcesOf(root)
        check(seen == sources) { "lost ${sources - seen}, not a source ${seen - sources}" }
    }
}
