// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gmsprops

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.shell.Native
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/** The identity that four processes of Google see: its rules in C (test_gmsprops.c has the questions), the one of the image, and what init and the helper may do. */
class IdentityTest {
    @TempDir lateinit var place: Path
    private val source = "lineage/gmsprops/src"
    private val strict = arrayOf("-std=c11", "-D_GNU_SOURCE", "-Wextra", "-Wno-unused-parameter")

    private fun questions(name: String, vararg words: String): Path {
        Tree.copy(place, "lineage/gmsprops")
        return Native.compile(place, name, *strict, *words, "$source/gmsprops_conf.c", "$source/gmsprops_checkin.c", "lineage/gmsprops/test/test_gmsprops.c")
    }

    @Test fun theRulesHold() {
        val end = Native.run(place, "${questions("rules", "-O2")}")
        assertThat(end.lines.filter { it.startsWith("FAIL") }).isEmpty()
        assertThat(end.exit).isEqualTo(0)
        assertThat(end.lines.last()).matches("[1-9]\\d+ checks, 0 failed")
    }

    /** No byte is read behind the end of a file that somebody made up. */
    @Test fun theyReadNothingThatIsNotTheirs() {
        val end = Native.run(place, "${questions("careful", "-O1", "-g", "-fsanitize=address,undefined", "-fno-omit-frame-pointer")}", with = mapOf("ASAN_OPTIONS" to "detect_leaks=1", "UBSAN_OPTIONS" to "halt_on_error=1"))
        assertWithMessage(end.said).that(end.exit).isEqualTo(0)
    }

    @Test fun theImageHasAGoodIdentityForTheFourProcesses() {
        Tree.copy(place, "lineage/gmsprops", IMAGE)
        val end = Native.run(place, "${Native.compile(place, "check", *strict, "-O2", "$source/gmsprops_conf.c", "$source/gmsprops_check.c")}", "$IMAGE/gms_props.conf")
        assertWithMessage(end.said).that(end.exit).isEqualTo(0)
        assertThat(end.lines.first()).startsWith("$IMAGE/gms_props.conf: ok, serial 2, ")
        assertThat(end.lines.filter { it.startsWith("  process ") }.map { it.trim() }).containsExactly("process com.google.android.gms.unstable (+3 extras)", "process com.android.vending", "process com.google.android.gms",
            "process com.google.android.gms.persistent").inOrder()
        assertThat(end.lines.single { it.startsWith("  ro.build.fingerprint=") }).matches("  ro\\.build\\.fingerprint=google/[^ ]*:user/release-keys")
    }

    /** Nothing but this: the helper owns every wrap property, and init sets none. */
    @Test fun initRunsTheHelperWhenTheServicesOfGoogleComeOrTheSwitchMoves() {
        val rc = Rc(Tree.text("$IMAGE/lumen_gmsprops.rc"))
        assertThat(rc.actions.map { Triple(it.trigger, it.properties, it.commands) }).containsExactly(
            Triple("post-fs-data", emptyMap<String, String>(), listOf("mkdir /data/system/lumen 0755 system system")),
            Triple(null, mapOf("sys.lumen.gapps" to "*"), listOf("exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops apply")),
            Triple(null, mapOf("persist.sys.lumen.gms_compat" to "*"), listOf("exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops restart")),
            Triple(null, mapOf("sys.boot_completed" to "1"), listOf("start lumen_gmsprops_checkin")))
        val service = rc.services.values.single()
        assertThat(service.name to service.command).isEqualTo("lumen_gmsprops_checkin" to "/system/bin/lumen_gmsprops checkin")
        assertThat(service.options).containsExactly("user root", "group root inet", "seclabel u:r:su:s0", "oom_score_adjust -1000", "oneshot", "disabled")
    }

    // ---- the helper as the image has it: CheckinTest builds it with other places

    private fun defines(file: String) = Tree.text("$source/$file").lines().mapNotNull { Regex("#define (\\w+) (\"[^\"]*\"|\\d+)( .*)?").matchEntire(it)?.destructured?.let { (name, value) -> name to value.trim('"') } }.toMap()

    @Test fun theLibraryAndTheHelperReadTheSameFiles() {
        val shared = mapOf("SWITCH" to "persist.sys.lumen.gms_compat", "SYS_FILE" to "/system/etc/lumen/gms_props.conf", "DATA_FILE" to "/data/system/lumen/gms_props.conf")
        for (file in listOf("gmsprops_hook.c", "gmsprops_init.c")) assertWithMessage(file).that(defines(file).filterKeys { it in shared }).isEqualTo(shared)
        assertThat(defines("gmsprops_conf.h").filterKeys { it.startsWith("GP_GAPPS") }).containsExactly("GP_GAPPS", "sys.lumen.gapps", "GP_GAPPS_OLD", "sys.z9x.gapps")
    }

    @Test fun theCheckinHasItsPlacesAndItsTimes() {
        val said = defines("gmsprops_init.c")
        for ((name, value) in mapOf("GSERVICES" to "/data/data/com.google.android.gsf/databases/gservices.db", "CHECKIN_XML" to "/data/data/com.google.android.gms/shared_prefs/Checkin.xml",
            "MARKER" to "/data/system/lumen/gms_checkin.state", "COPY_DIR" to "/data/system/lumen/.gservices", "AM" to "/system/bin/am", "SQLITE" to "/system/bin/sqlite3", "NET_HOST" to "android.clients.google.com",
            "NET_PORT" to "443", "NET_POLL_S" to "30", "SETTLE_S" to "60", "ROUND_S" to "1800", "CHECKIN_WAIT_S" to "180", "STEP_S" to "5", "LAG_S" to "20", "CHECKIN_ACTION" to "android.server.checkin.CHECKIN"))
            assertWithMessage(name).that(said[name]).isEqualTo(value)
    }

    /** A program that it must never start leaves no trace in a run on this computer, so this one asks the text. */
    @Test fun itStartsTwoProgramsAndNeverChangesAFileOfGoogle() {
        val text = Tree.text("$source/gmsprops_init.c")
        assertThat(Regex("char \\*const \\w+\\[] = \\{(\\w+|\"[^\"]*\")").findAll(text).map { it.groupValues[1] }.toList()).containsExactly("SQLITE", "AM")
        val used = text.lines().map { it.trim() }.filter { ("GSERVICES" in it || "CHECKIN_XML" in it) && !it.startsWith("#") }
        assertThat(used).containsExactly("if (copy_file(GSERVICES, COPY_DIR \"/g.db\")) break;", "copy_file(GSERVICES \"-wal\", COPY_DIR \"/g.db-wal\");", "ssize_t n = slurp(CHECKIN_XML, x, sizeof(x) - 1);")
        assertThat(text).contains("int in = open(from, O_RDONLY | O_CLOEXEC), out, ok = 1;")
        val gone = Regex("(?<![a-z_])(unlink|rmdir|rename|remove|f?truncate)\\(([^)]*)\\)").findAll(text).map { it.groupValues[2] }.toSet()
        assertThat(gone.filter { !it.startsWith("COPY_DIR") && !it.startsWith("MARKER \".new\"") }).isEmpty()
    }

    private companion object {
        const val IMAGE = "devices/_image/gmsprops"
    }
}
