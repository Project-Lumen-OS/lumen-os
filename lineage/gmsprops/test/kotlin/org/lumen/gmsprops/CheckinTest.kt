// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gmsprops

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.lumen.shell.Answer
import org.lumen.shell.Native
import org.lumen.shell.Projector
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.say

/**
 * The projector has started, and Google may say that it does not know the device: the helper asks Google for one check-in in a start, once the network is there and Google's own one
 * had its time, and again when an answer runs out. It only reads the files of Google. This is the helper itself (gmsprops_init.c) with its own times; the test plays Google and lets
 * the hours go by.
 */
@Execution(ExecutionMode.SAME_THREAD)   // it looks at every process of this computer
class CheckinTest {
    /** What Google does when somebody asks for a check-in. */
    private enum class Google { ALLOWS, BLOCKS, SAYS_THE_SAME, DOES_NOT_FINISH }

    @AutoClose private val unit = Projector()
    private var google = Google.ALLOWS
    private var network: ServerSocket? = null
    private val port = ServerSocket(0).use { it.localPort }
    private val helper = build()
    private val gsf = unit.file("$GSF/gservices.db")
    private val identity = "serial 2 procs 15 " + Regex("(?m)^FINGERPRINT=(.*)$").find(CONF)!!.groupValues[1]
    /** The databases that it has opened. */
    private val asked = mutableListOf<String>()

    init {
        unit.write("/system/etc/lumen/gms_props.conf", CONF)
        unit.folder("/data/system/lumen")
        unit.properties[GAPPS] = "mounted:6"
        lastCheckin(1000)
        unit.write("$GSF/gservices.db-journal", "of Google")
        unit.program("am") { args ->
            check(args == listOf("broadcast", "-a", "android.server.checkin.CHECKIN")) { args }
            when (google) {
                Google.ALLOWS -> verdict("1", 25 * 3600)
                Google.BLOCKS -> verdict("3")
                else -> {}
            }
            if (google != Google.DOES_NOT_FINISH) lastCheckin(unit.clock.toLong() * 1000)
            say("Broadcast completed: result=0")
        }
        // It keeps the newest answers in a file of their own beside the database until it has time, and so does this one.
        unit.program("sqlite3") { (mode, copy, question) ->
            check(mode == "-batch" && question == "select name || '=' || value from main where name in ('uncertified_status', 'uncertified_status_expiration_time_ms');") { question }
            asked += copy.removePrefix("${unit.root}")
            val rows = listOf(copy, "$copy-wal").map { java.nio.file.Path.of(it) }.filter { it.exists() }.flatMap { it.readText().lines() }.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            Answer(out = rows.filter { it.value.isNotEmpty() }.entries.joinToString("") { "${it.key}=${it.value}\n" })
        }
        verdict("3")
        online()
    }

    private fun build(): java.nio.file.Path {
        val source = unit.beside.resolve("source").createDirectories()
        Tree.copy(source, "lineage/gmsprops")
        fun text(path: String) = "\"${unit.file(path)}\""
        val places = mapOf("SYS_FILE" to text("/system/etc/lumen/gms_props.conf"), "DATA_FILE" to text(UPDATE), "GSERVICES" to text("$GSF/gservices.db"), "CHECKIN_XML" to text(XML), "MARKER" to text(MARKER),
            "COPY_DIR" to text(COPY), "AM" to "\"${unit.standIn("am")}\"", "SQLITE" to "\"${unit.standIn("sqlite3")}\"", "NET_HOST" to "\"127.0.0.1\"", "NET_PORT" to "\"$port\"",
            "clock_nanosleep" to "host_sleep", "clock_gettime" to "host_clock").map { (name, value) -> "-D$name=$value" }
        val program = Native.compile(source, "helper", *STRICT, "-O1", "-Ilineage/gmsprops/test/host", *places.toTypedArray(), "$SOURCE/gmsprops_conf.c", "$SOURCE/gmsprops_checkin.c", "$SOURCE/gmsprops_init.c", "lineage/gmsprops/test/host/host_stubs.c")
        return unit.beside.resolve("helper.sh").also { it.writeText("exec '$program' \"\$@\"\n") }
    }

    /** Google's answer about the device lies in its database, and it runs out in so many seconds. */
    private fun verdict(status: String, seconds: Long? = null) {
        unit.write("$GSF/gservices.db", "android_id=4536896016232575549\n")
        unit.write("$GSF/gservices.db-wal", "uncertified_status=$status\nuncertified_status_expiration_time_ms=${seconds?.let { (unit.clock.toLong() + it) * 1000 } ?: ""}\n")
    }
    private fun verdict(status: String, seconds: Int) = verdict(status, seconds.toLong())
    private val status get() = Regex("uncertified_status=(.*)").find(gsf.resolveSibling("gservices.db-wal").readText())!!.groupValues[1]
    private fun lastCheckin(ms: Long) = unit.write(XML, "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <long name=\"CheckinService_lastCheckinSuccessTime\" value=\"$ms\" />\n</map>\n")

    private fun online() { network = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port)) }.also { door -> thread(isDaemon = true) { runCatching { while (true) door.accept().close() } } } }
    private fun offline() { network?.close() }

    private lateinit var service: Projector.Running
    /** The projector starts, and [hours] go by. How often it has asked Google. */
    private fun starts(hours: Double = 24.0): Int {
        if (::service.isInitialized) service.signal("KILL")
        unit.forget()
        service = unit.start(helper, "checkin")
        unit.pass(hours * 3600)
        assertThat(unit.has(COPY)).isFalse()
        assertThat(service.goesOn).isTrue()
        return questions
    }

    private val questions get() = unit.calls("am").size
    private val log get() = unit.calls("log").map { it.removePrefix("-t LumenGmsProps ") }
    private val marker get() = unit.read(MARKER).trim()

    @Test fun aBlockedDeviceAsksOnceInItsFirstStart() {
        assertThat(starts(hours = 1.0)).isEqualTo(1)
        assertThat(log.take(2)).containsExactly("checkin: no check-in with this identity yet, asking once the network is up",
            "checkin: no check-in with this identity yet, asked for a check-in (broadcast sent), it finished, status 3 -> status 1, expires in 1499 min").inOrder()
        assertThat(marker).isEqualTo(identity)
        assertThat(status).isEqualTo("1")
        assertThat(asked.toSet()).containsExactly("$COPY/g.db")   // a copy, and never the database of Google
    }

    @Test fun anAllowedDeviceIsLeftAloneAndTheFilesOfGoogleAreOnlyRead() {
        starts(hours = 1.0)
        val folders = listOf(GSF, XML.substringBeforeLast('/')).map(unit::file)
        fun files() = folders.flatMap { folder -> folder.toFile().listFiles()!!.sorted().map { it.name to it.readBytes().toList() } }
        gsf.toFile().setReadOnly()
        val before = files()
        assertThat(starts(hours = 12.0)).isEqualTo(0)
        assertThat(log.first()).matches("checkin: not needed, status 1, expires in 14\\d\\d min")
        assertThat(files()).isEqualTo(before)
    }

    @Test fun aDeviceThatStaysBlockedAsksOnceInEachStart() {
        google = Google.BLOCKS
        starts()
        for (again in 1..2) {
            assertThat(starts()).isEqualTo(1)
            assertThat(log).contains("checkin: not allowed, asked for a check-in (broadcast sent), it finished, status 3 -> status 3")
            assertThat(marker).isEqualTo(identity)
        }
    }

    @Test fun anAnswerThatRunsOutIsRenewedOnce() {
        starts(hours = 1.0)
        verdict("1", -120)
        assertThat(starts(hours = 1.0)).isEqualTo(1)
        assertThat(log[1]).matches("checkin: allowed status expired, asked for a check-in \\(broadcast sent\\), it finished, status 1, expires in -\\d min -> status 1, expires in 1499 min")
        // while the projector runs, too
        google = Google.SAYS_THE_SAME
        assertThat(starts(hours = 24.0)).isEqualTo(0)
        unit.pass(12 * 3600.0)
        assertThat(questions).isEqualTo(1)
        // Google does not renew it, and nobody asks for the same one again
        unit.pass(48 * 3600.0)
        assertThat(questions).isEqualTo(1)
    }

    @Test fun aCheckinThatNeverFinishesLeavesNoMark() {
        google = Google.DOES_NOT_FINISH
        assertThat(starts()).isEqualTo(1)
        assertThat(log.any { "no finished check-in seen" in it }).isTrue()
        assertThat(marker).isEmpty()
    }

    /** Google's own check-in goes first, a minute after the network is there. */
    @Test fun itWaitsForTheNetworkAndForGoogle() {
        offline()
        starts(hours = 0.5)
        assertThat(questions).isEqualTo(0)
        online()
        unit.pass(30.0)
        assertThat(questions).isEqualTo(0)
        unit.pass(55.0)
        assertThat(questions).isEqualTo(0)
        unit.pass(3600.0)
        assertThat(questions).isEqualTo(1)
        assertThat(marker).isEqualTo(identity)
    }

    @Test fun whenGoogleWasFasterNobodyAsks() {
        unit.write(MARKER, "$identity\n")
        unit.later(30.0) { verdict("1", 25 * 3600) }
        assertThat(starts(hours = 1.0)).isEqualTo(0)
    }

    // ---- when it is off

    @Test fun theSwitchTurnsItOffAlsoWhileItWaits() {
        unit.properties[SWITCH] = "0"
        assertThat(starts()).isEqualTo(0)
        unit.properties[SWITCH] = ""
        unit.later(30.0) { unit.properties[SWITCH] = "0" }   // while Google's own check-in has its time
        assertThat(starts()).isEqualTo(0)
        unit.properties[SWITCH] = ""
        offline()
        val naps = mutableListOf<String>()
        unit.before = { _, call -> if (call.program == "sleep") naps += call.args[0] }
        unit.later(100.0) { unit.properties[SWITCH] = "0" }
        assertThat(starts()).isEqualTo(0)
        assertThat(naps.first() to naps.last()).isEqualTo("30" to "1800")   // it does not look for the network any more
    }

    /** The one word of every model decides, and the old one only where there is no other. */
    @Test fun itOnlyWorksWithTheServicesOfGoogle() {
        for ((now, before, asks) in listOf(Triple("mounted:6", "", 1), Triple("builtin", "", 1), Triple("", "ok", 1), Triple("", "skip", 1), Triple("none", "ok", 0), Triple("mounted:6", "none", 1), Triple("", "none", 0), Triple("", "", 0))) {
            unit.file(MARKER).toFile().delete()
            verdict("3")
            unit.properties += mapOf(GAPPS to now, "sys.z9x.gapps" to before)
            assertWithMessage("$now, $before").that(starts(hours = 1.0)).isEqualTo(asks)
        }
    }

    @Test fun anUpdateOfItsDataCanTurnItOff() {
        for (data in listOf(CONF.replace("\nserial=2\n", "\nserial=3\n").replace(Regex("(?m)^PROCESSES=.*"), "PROCESSES=com.google.android.gms.unstable,com.android.vending"), "serial=3\n")) {
            unit.write(UPDATE, data)
            assertThat(starts()).isEqualTo(0)
        }
    }

    // ---- the processes of Google

    /** A process with the name of one of Google's, with our library in it or without. It looks at every process of this computer, as on a projector. */
    private fun process(name: String, library: java.nio.file.Path?) = ProcessBuilder("bash", "-c", "exec -a $name sleep 600").apply { library?.let { environment()["LD_PRELOAD"] = "$it" } }.start()

    @Test fun aProcessWithoutTheIdentityEndsBeforeTheCheckin() {
        unit.beside.resolve("library.c").writeText("int lumen_gmsprops_test;\n")
        val library = Native.compile(unit.beside, "liblumen_gmsprops.so", "-shared", "-fPIC", "library.c")
        val (without, with) = process("com.google.android.gms", null) to process("com.google.android.gms.persistent", library)
        try {
            unit.until("both have their names") { listOf(without, with).all { it.info().commandLine().isPresent && "sleep" !in java.io.File("/proc/${it.pid()}/cmdline").readText().substringBefore('\u0000') } }
            assertThat(starts(hours = 1.0)).isEqualTo(1)
            assertThat(log.any { it.endsWith(" (Google processes without the identity restarted first)") }).isTrue()
            assertThat(without.isAlive).isFalse()
            assertThat(with.isAlive).isTrue()
        } finally { without.destroy(); with.destroy() }
    }

    @Test fun itSetsTheWrapOfTheFourProcessesAndOfNoOtherApp() {
        val google = listOf("com.google.android.gms.unstable", "com.android.vending", "com.google.android.gms", "com.google.android.gms.persistent").map { "wrap.$it" }
        unit.properties["wrap.com.netflix.ninja"] = "LD_PRELOAD=/data/local/tmp/other.so"   // somebody's own
        assertThat(unit.run(helper, "apply").exit).isEqualTo(0)
        assertThat(unit.calls("setprop")).containsExactlyElementsIn(google.map { "$it LD_PRELOAD=liblumen_gmsprops.so" })
        unit.forget()
        unit.run(helper, "apply")
        assertThat(unit.calls("setprop")).isEmpty()
        unit.properties[GAPPS] = "none"
        unit.run(helper, "apply")
        assertThat(unit.calls("setprop")).containsExactlyElementsIn(google.map { "$it " })
    }

    @Test fun itSaysHowItStands() {
        starts(hours = 1.0)
        assertThat(unit.run(helper, "status").said).contains("checkin: status 1, expires in 14")
        assertThat(unit.run(helper, "status").said).contains(" min, helper check-in finished with this identity, GMS last checked in at ")
        assertThat(unit.run(helper, "other").exit).isEqualTo(2)
    }

    private companion object {
        const val SOURCE = "lineage/gmsprops/src"
        const val GSF = "/data/data/com.google.android.gsf/databases"
        const val XML = "/data/data/com.google.android.gms/shared_prefs/Checkin.xml"
        const val MARKER = "/data/system/lumen/gms_checkin.state"
        const val COPY = "/data/system/lumen/.gservices"
        const val UPDATE = "/data/system/lumen/gms_props.conf"
        const val GAPPS = "sys.lumen.gapps"
        const val SWITCH = "persist.sys.lumen.gms_compat"
        val CONF = Tree.text("devices/_image/gmsprops/gms_props.conf")
        val STRICT = arrayOf("-std=c11", "-D_GNU_SOURCE", "-Wextra", "-Wno-unused-parameter")
    }
}
