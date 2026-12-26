// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.scripts

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.Tree

class ScriptsTest {
    @TempDir lateinit var root: File

    @Test fun `a script may be where nothing else can be`() {
        for (file in listOf("platform/image/a.sh", "vendors/v/lines/l/image/a.sh", "devices/d/image/a.sh", "release/x/image/a.sh", "apps/core/m/image/a.sh", "vendors/v/modules/m/assets/m/a.sh",
            "image-plan/ci/a.sh", "platform/kernel/tools/a.sh", "vendors/v/kernel/hub/build.sh", "vendors/v/modules/m/kernel/tools/a.sh", "lineage/container.sh", "lineage/patches/wifi/a.sh", "apps/airplay/jni/a.sh"))
            assertWithMessage(file).that(Scripts.misplaced(file)).isNull()
    }

    @Test fun `any other script is refused, and the answer says what to do`() {
        for (file in listOf("tools/a.sh", "apps/home/test/a.sh", "platform/image/test/a.sh", "platform/kernel/hub/test/a.sh", "vendors/v/modules/m/kernel/test/a.sh", "lineage/patches/wifi/test/a.sh", "image-plan/ci/deep/a.sh", "a.sh"))
            assertWithMessage(file).that(Scripts.misplaced(file)).contains("$file: a shell script that has no home here. One stays shell only if it runs on the projector")
        for (file in listOf("tools/a.py", "platform/image/a.py", "platform/kernel/tools/a.py", "image-plan/ci/a.py", "tools/devices/a.py", "tools/stats/server/a.py")) assertWithMessage(file).that(Scripts.misplaced(file)).contains("$file: Python. Write it in Kotlin")
    }

    @Test fun `a star behind a temporary folder that nobody has looked at is named`() {
        fun faults(vararg lines: String) = Scripts.unchecked("a.sh", lines.asList())
        assertThat(faults("X=\$(mktemp -d)", "chmod 755 \"\$X/bin/\"*")).containsExactly("a.sh:2: a star behind \$X, and nobody asks whether the mktemp of line 1 has made it")
        assertThat(faults("f() {", "  set -e", "  local X=\$(mktemp -d)", "  rm -rf \${X}/*", "}")).hasSize(1)
        for (sound in listOf(arrayOf("set -eu", "X=\$(mktemp -d)", "rm \"\$X\"/*"), arrayOf("X=\$(mktemp -d) || exit 1", "rm \"\$X\"/*"), arrayOf("X=\$(mktemp -d)", ": \"\${X:?}\"", "rm \"\$X\"/*"),
            arrayOf("X=\$(mktemp -d)", "# rm \"\$X\"/*", "rm \"\$Y\"/*", "rm -rf \"\$X\""))) assertWithMessage(sound.joinToString("; ")).that(faults(*sound)).isEmpty()
    }

    @Test fun `the guard asks the files that Git knows`() {
        fun file(name: String, text: String = "") = File(root, name).also { it.parentFile.mkdirs(); it.writeText(text) }
        fun check(): Pair<Int, String> = ByteArrayOutputStream().let { out -> Kt.run(listOf("scripts", "--root", root.path, "check"), Io(PrintStream(out, true), System.err)) to out.toString() }
        Tree.git(root, "init", "-q")
        file("platform/image/a.sh", "echo\n")
        Tree.git(root, "add", ".")
        file("tools/not_yet.py")
        assertThat(check()).isEqualTo(0 to "scripts: 1, each one where it belongs\n")
        Tree.git(root, "add", ".")
        assertThat(check().first).isEqualTo(1)
        assertThat(check().second).contains("tools/not_yet.py: Python")
    }
}
