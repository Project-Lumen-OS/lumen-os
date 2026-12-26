// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.shell

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test

/** The made-up projector itself. */
class ProjectorTest {
    @AutoClose private val unit = Projector()

    private fun script(text: String): Path = unit.beside.resolve("script.sh").also { it.writeText(text) }

    @Test fun aStandInHearsItsArgumentsAndAnswersAsTheTestSays() {
        val heard = mutableListOf<List<String>>()
        unit.program("mount") { heard += it; Answer(3, out = "two\nlines, one without an end", err = "no room\n") }
        val end = unit.run(script("mount 'a  b' '' 'c\nd' é 2>\$TMPDIR/err; echo \" \$?\"; cat \$TMPDIR/err\nexit 5"))
        assertThat(heard).containsExactly(listOf("a  b", "", "c\nd", "é"))
        assertThat(end.said).isEqualTo("two\nlines, one without an end 3\nno room\n")
        assertThat(end.exit).isEqualTo(5)
        assertThat(unit.calls("mount")).containsExactly("a  b  c\nd é")
    }

    @Test fun aLongAnswerAndAFileComeWhole() {
        val long = "0123456789".repeat(20_000)
        unit.program("dmesg") { say(long) }
        unit.program("logcat") { Answer(file = unit.write("/log", byteArrayOf(0, 1, 2))) }
        assertThat(unit.run(script("dmesg | wc -c; logcat | wc -c")).lines.map { it.trim() }).containsExactly("200001", "3")
    }

    @Test fun aSleepTakesNoTimeAndTheClockGoesOn() {
        unit.later(3000.0) { unit.properties["there"] = "yes" }
        val end = unit.run(script("a=\$(date +%s); while [ -z \"\$(getprop there)\" ]; do sleep 1000; done; echo \$((\$(date +%s) - a)); date '+%Y-%m-%d %H:%M:%S %z'"))
        assertThat(end.lines).containsExactly("3000", "2025-12-13 05:16:40 +0000").inOrder()
    }

    @Test fun aScriptThatGoesOnStandsStillUntilTimeGoesBy() {
        val runs = unit.start(script("trap 'exit 7' TERM\nn=0; while :; do setprop n \$n; n=\$((n + 1)); sleep 1; done"))
        assertThat(unit.properties["n"]).isEqualTo("0")
        unit.pass(1.0)
        assertThat(unit.properties["n"]).isEqualTo("1")
        unit.pass(5.0)
        assertThat(unit.properties["n"]).isEqualTo("6")
        runs.signal("TERM")
        assertThat(runs.ended()).isEqualTo(7)
    }

    /** Such a script once wrote 10 GB, long after its test. */
    @Test fun aScriptWhoseTestIsGoneEndsByItself() {
        val runs = unit.start(script("while :; do n=\$(getprop n); (sleep 1); echo on; done"))
        unit.door.close()
        unit.pass(1.0)
        assertThat(runs.ended()).isEqualTo(128 + 9)
        assertThat(runs.said.lines().count { it == "on" }).isAtMost(1)
    }

    @Test fun initDoesWhatTheFileSays() {
        val rc = Rc("""
            # a comment
            on init
                setprop ro.a ${'$'}{b:-c}
                setprop d ${'$'}{none}
            on property:go=* && property:ro.a=c
                setprop more 1
                start one
            on property:init.svc.one=stopped && property:more=1
                setprop more 0
                start one
            service one /bin/one with words
                oneshot
            """.trimIndent())
        val properties = mutableMapOf<String, String>()
        val did = mutableListOf<String>()
        val init = Init(listOf(rc), properties) { did += "${it.command} ${properties["init.svc.one"]}" }
        init.trigger("init")
        assertThat(properties).containsExactly("ro.a", "c")
        init.set("go", "1")
        assertThat(did).containsExactly("/bin/one with words running", "/bin/one with words running")
        assertThat(rc.services.getValue("one").options).containsExactly("oneshot")
    }

    @Test fun aFaultIsAPairOfTextsThatStandsOnceInItsFile() {
        val (one, two) = Faults.read("""
            |# a comment
            |== a/file.sh
            |
            |# the first group
            |nobody asks
            |-  if this
            |-
            |+  if that
            |it goes
            |-x
            |-y
            |+z
            |-w
            |""".trimMargin().lines())
        assertThat(one.file to one.why).isEqualTo("a/file.sh" to "nobody asks")
        assertThat(one.plant("a\n  if this\nb")).isEqualTo("a\n  if thatb")
        assertThat(two.plant("wx\nyv")).isEqualTo("zv")
        assertThat(runCatching { one.plant("  if this\n  if this\n") }.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)
    }
}
