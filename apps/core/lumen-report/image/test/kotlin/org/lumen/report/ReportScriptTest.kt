// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.copyTo
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.readLines
import kotlin.io.path.readText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.say

/**
 * Somebody sends a problem report, and lumen_report.sh collects the logs for the app: no other app can read them, they are gone when the app has read them, and nothing that
 * is personal is in them. A line that cannot be cleaned is left out.
 */
class ReportScriptTest {
    @AutoClose private val unit = Projector()
    /** What the app sees when it hears `ok`, for each answer: a copy of the folder. */
    private val seen = mutableListOf<Path>()
    private val modes = mutableListOf<Map<String, String>>()
    /** What the app does then. */
    private var app: (String) -> Unit = { unit.properties["sys.lumen.report.ack"] = it }
    private var log = LOG
    private val dumps = mutableMapOf("hdmi_control" to "HDMI CEC: device TV, logical address 0, osd name \"TV\"", "audio" to "Audio: STREAM_MUSIC index 5, bluetooth device $MAC",
        "power" to "Wake Locks: size=1\n  PARTIAL_WAKE_LOCK \"*sync*/com.google/$MAIL\" ACQ=-1s")

    init {
        Tree.file("apps/core/lumen-report/image/lumen_scrub.sh").copyTo(unit.write("/system/etc/lumen/lumen_scrub.sh", ""), overwrite = true)
        unit.properties["ro.lumen.report.url"] = "https://stats.lumen-os.net/lumen/v1/report"
        packages("org.lumen.projector 10057 0 /data/user/0/org.lumen.projector platform:privapp:targetSdkVersion=34 3003")
        unit.folder("/dev")
        uptime("9001.50")
        unit.program("logcat") { args -> say(if ("crash" in args) "11-26 10:00:01.000 10057  2000  2005 E AndroidRuntime: FATAL EXCEPTION: main (mail $MAIL)" else log) }
        unit.program("dmesg") { say("[  12.000000] wlan: connected to ssid=$WIFI bssid $MAC\n[  13.000000] usb 1-1: new device") }
        unit.program("dumpsys") { args -> say(dumps[args.last()] ?: "Can't find service: ${args.last()}") }
        unit.program("setprop") { (name, value) ->
            unit.properties[name] = value
            if (name == ANSWER && value.endsWith(" ok")) {
                seen.add(unit.beside.resolve("seen${seen.size}").also { unit.file(OUT).toFile().copyRecursively(it.toFile()) })
                modes += unit.file(OUT).toFile().walk().associate { it.name to PosixFilePermissions.toString(Files.getPosixFilePermissions(it.toPath())) }
                app(value.removeSuffix(" ok"))
            }
            done
        }
    }

    private fun packages(vararg rows: String) = unit.write("/data/system/packages.list", (rows.toList() + "com.example.player 10101 0 /data/user/0/com.example.player default:targetSdkVersion=33 3003").joinToString("") { it + "\n" })
    private fun uptime(seconds: String) = unit.write("/proc/uptime", "$seconds 100.00\n")

    private fun run() = unit.run(Tree.file("apps/core/lumen-report/image/lumen_report.sh"), with = mapOf("LUMEN_REPORT_ROOT" to "${unit.root}", "LUMEN_REPORT_ACK_STEPS" to "5"))
    private fun ask(token: String): String? {
        unit.properties[REQUEST] = token
        run()
        return unit.properties[ANSWER]
    }

    private val answers get() = unit.calls("setprop").filter { it.startsWith(ANSWER) }.map { it.removePrefix("$ANSWER ") }
    private val collected get() = unit.calls.map { "$it" }.filter { it.startsWith("logcat") || it.startsWith("dumpsys") || it.startsWith("dmesg") }
    private val left get() = unit.file(OUT).toFile().list().orEmpty().filter { !it.startsWith(".last") }

    @Test fun theAppFindsEachLogAndNobodyElseCanReadThem() {
        assertThat(ask("k3x9-1")).isEqualTo("k3x9-1 ok")
        val there = seen.single()
        assertThat(there.toFile().list()!!.toList()).containsAtLeastElementsIn(FILES + "token")
        assertThat(there.toFile().list()!!.toList()).containsNoneOf(".raw", ".scrubbed")
        assertThat(there.resolve("token").readText()).isEqualTo("k3x9-1\n")
        for (file in FILES + "token") assertWithMessage(file).that(modes.single()[file]).isEqualTo("rw-r-----")
        assertThat(modes.single()["lumen_report"]).isEqualTo("rwxr-x---")
        val owners = unit.calls("chown")
        assertThat(owners).containsAtLeast("0:10057 ${unit.root}$OUT", "0:10057 ${unit.root}$OUT/logcat.txt.new")   // the number of the app, from the list of the packages
        assertThat(owners.filter { !it.startsWith("0:10057 ") }).isEmpty()
        assertThat(collected).containsAtLeast("logcat -d -D -b main,system,events -v threadtime -v uid", "logcat -d -b crash -v threadtime -v uid", "dmesg", "dumpsys -t 5 hdmi_control", "dumpsys -t 5 audio", "dumpsys -t 5 power")
        assertThat(left).isEmpty()   // the app has read them
    }

    @Test fun withoutAWordOfTheAppTheyGoToo() {
        app = {}
        assertThat(ask("n0ack-1")).isEqualTo("n0ack-1 ok")
        assertThat(seen.single().resolve("logcat.txt").exists()).isTrue()
        assertThat(left).isEmpty()
    }

    /** Many reports came without these logs because something here takes too long at a start, and none of them said what. */
    @Test fun theAppSeesWhatTakesLong() {
        var early = ""
        unit.program("dmesg") {
            early = unit.read("$OUT/times.txt")   // before the token is there
            assertThat(unit.has("$OUT/token")).isFalse()
            uptime("9021.75")
            say("[  13.000000] usb 1-1: new device")
        }
        ask("s-1")
        assertThat(early.lines().first()).isEqualTo("s-1")
        assertThat(early.trim().lines().last()).isEqualTo("9001.50 read kernel.txt")
        assertThat(seen.single().resolve("times.txt").readLines()).containsExactly("s-1", "9001.50 names.txt", "9001.50 read logcat.txt", "9001.50 scrub logcat.txt", "9001.50 read crash.txt",
            "9001.50 scrub crash.txt", "9001.50 read kernel.txt", "9021.75 scrub kernel.txt", "9021.75 hdmi_control.txt", "9021.75 audio.txt", "9021.75 power.txt", "9021.75 kept starts", "9021.75 ready").inOrder()
        assertThat(modes.single()["times.txt"]).isEqualTo("rw-r-----")
        assertThat(left).isEmpty()
    }

    // ---- what is personal

    private fun nothingPersonal(folder: Path) {
        val all = FILES.joinToString("") { folder.resolve(it).readText() }
        for (value in listOf(MAIL, MAC, "Ivanov", "configKey", "hunter2", "Qwerty123", "k-777", "s-999", "c-1", "eyJhbGci", "AbC123xyz", "Zx9q77")) assertWithMessage(value).that(all).doesNotContain(value)
    }

    @Test fun nothingPersonalIsInThemAndTheRestIsStillThere() {
        ask("a-1")
        nothingPersonal(seen.single())
        val log = seen.single().resolve("logcat.txt").readText()
        for (text in listOf("SSID=<ssid>", "psk=<secret>", "Authorization: <secret>", "access_token=<secret>&sig=<secret>&page=2", "Account {name=<account>", "\"<ssid>\"WPA_PSK",
            "android.hardware.audio@7.1::IDevicesFactory and vendor.foo@1.0-service.so", "<Report Physical Address> 2.0.0.0", "\n--------- switch to events\n")) assertWithMessage(text).that(log).contains(text)
        for ((file, text) in mapOf("kernel.txt" to "usb 1-1: new device", "hdmi_control.txt" to "osd name \"TV\"", "audio.txt" to "STREAM_MUSIC", "power.txt" to "Wake Locks")) assertThat(seen.single().resolve(file).readText()).contains(text)
    }

    /** Half a name is worse than a whole one: nobody recognises it later, and what is left of it still says whose projector this is. */
    @Test fun aNameGoesAsAWhole() {
        val names = listOf("Anna Karenina Home", "Karenin's room", "Kids' Karenina's room", "Дом Карениных 5G", "Karenina, 2nd floor", "Karenina (guest) net", "The \"Karenin\" net")
        val forms = listOf("SSID: %s, BSSID: x, Supplicant state: COMPLETED", "SSID: \"%s\", BSSID: x", "Trying to associate with SSID '%s'", "ssid=%s rssi=-60 state: COMPLETED",
            "SupplicantState ssid: %s bssid: x nid: 0 state: COMPLETED", "WifiInfo[ssid=%s]", "{\"ssid\":\"%s\",\"rssi\":-60}", "mWifiSsid=\"%s\" rssi=-60", "password: %s", "psk=\"%s\" key_mgmt=WPA-PSK")
        log = forms.flatMap { form -> names.map { "11-26 10:00:00.020  1000  1200  1215 I Wifi: " + form.format(it) } }.joinToString("\n") + "\n$NEWEST"
        ask("w-1")
        val lines = seen.single().resolve("logcat.txt").readLines()
        assertThat(lines).hasSize(forms.size * names.size + 1)
        for (line in lines) for (part in listOf("Karenin", "room", "Home", "guest", "floor", "net", "Карениных", "5G")) assertWithMessage(line).that(line).doesNotContain(part)
        for ((at, rest) in mapOf(0 to "SSID: <ssid>, BSSID: x, Supplicant state: COMPLETED", 3 to "ssid=<ssid> rssi=-60 state: COMPLETED", 4 to "ssid: <ssid> bssid: x nid: 0 state: COMPLETED",
            5 to "WifiInfo[ssid=<ssid>]", 6 to "{\"ssid\":<ssid>,\"rssi\":-60}", 7 to "mWifiSsid=<ssid> rssi=-60", 9 to "psk=<secret> key_mgmt=WPA-PSK"))
            for (line in lines.subList(at * names.size, (at + 1) * names.size)) assertThat(line).endsWith(rest)
    }

    /** Android tells the app none of them, so that it could not take them out of the other lines. */
    @Test fun theAppHearsWhichNamesTheSystemKnows() {
        unit.write("/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml", "<Network>\n<string name=\"ConfigKey\">&quot;$WIFI&quot;WPA_PSK</string>\n<string name=\"SSID\">&quot;$WIFI&quot;</string>\n" +
            "<string name=\"PreSharedKey\">&quot;hunter2-secret&quot;</string>\n</Network>\n")
        unit.write("/data/misc/bluedroid/bt_config.conf", "[Adapter]\nName = Our projector\n\n[$MAC]\nName = Anna's Buds\nAliase = Buds of Anna\nLinkKey = 00112233\n")
        ask("k-1")
        assertThat(seen.single().resolve("names.txt").readLines()).containsExactly("wifi &quot;$WIFI&quot;", "bluetooth Our projector", "bluetooth Anna's Buds", "bluetooth Buds of Anna")
        assertThat(modes.single()["names.txt"]).isEqualTo("rw-r-----")
        assertThat(left).isEmpty()
    }

    /** sed and grep of Android 14 end in the middle of such a log, so the script has awk do it. */
    @Test fun lettersOfOtherLanguagesCutNothingOff() {
        log += "\n11-26 10:00:00.020  1000  1200  1215 I Telecom: PhoneAccount registered TSI.rPA(cap)@AAw\uD83D\uDD12 owner $MAIL" +
            "\n11-26 10:00:00.021  1000  1200  1216 I WifiService: Сеть SSID=\"$WIFI\" psk=中文secret\n$NEWEST"
        ask("u-1")
        nothingPersonal(seen.single())
        val lines = seen.single().resolve("logcat.txt").readLines()
        assertThat(lines.last()).isEqualTo(NEWEST)
        assertThat(lines.takeLast(3).first()).endsWith("TSI.rPA(cap)@AAw\uD83D\uDD12 owner <email>")
        assertThat(lines.takeLast(2).first()).endsWith("Сеть SSID=<ssid> psk=<secret>")
        assertThat(Tree.text("apps/core/lumen-report/image/lumen_scrub.sh").lines()).contains("scrub() { awk \"\$SCRUB_AWK\"; }")
        for (script in listOf("scrub", "report", "logkeep")) assertWithMessage(script).that(Tree.text("apps/core/lumen-report/image/lumen_$script.sh")).doesNotContainMatch("sed -E|grep -E")
    }

    @Test fun whatCannotBeCleanedIsLeftOut() {
        unit.program("awk") { Answer(139) }
        assertThat(ask("d-1")).isEqualTo("d-1 ok")
        for (file in FILES) assertThat(seen.single().resolve(file).readText()).isEqualTo("(left out: the text could not be scrubbed)\n")
        assertThat(unit.file(OUT).toFile().list()!!.toList()).containsExactly(".last")
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(unit.file("$OUT/.last")))).isEqualTo("rw-------")
    }

    @Test fun aLongLogKeepsItsEndAndALongDumpItsBeginning() {
        log = (0 until 90_000).joinToString("\n") { "11-26 10:00:00.%03d  1000  1200  1210 I Filler: line %06d padding padding padding".format(it % 1000, it) } + "\n" + NEWEST
        dumps["audio"] = (0 until 40_000).joinToString("\n") { "Wake lock line %06d padding padding padding padding".format(it) }
        ask("c-1")
        assertThat(log.length).isGreaterThan(6 shl 20)
        assertThat(seen.single().resolve("logcat.txt").fileSize()).isAtMost(6 shl 20)
        assertThat(seen.single().resolve("logcat.txt").readLines().last()).isEqualTo(NEWEST)
        assertThat(seen.single().resolve("audio.txt").fileSize()).isAtMost(256 shl 10)
        assertThat(seen.single().resolve("audio.txt").readLines().first()).contains("line 000000")
    }

    // ---- who is served

    @Test fun whatIsNoTokenGetsNoAnswerAndNothingRuns() {
        for (token in listOf("", "ABC", "a b", "a;rm", "x$(id)", "../x", "abcdefghijklmnopqrstuvwxy", "k_1")) assertThat(ask(token)).isNull()
        assertThat(collected).isEmpty()
        assertThat(unit.has(OUT)).isFalse()
        assertThat(ask("abcdefghijklmnopqrstuvwx")).isEqualTo("abcdefghijklmnopqrstuvwx ok")
    }

    @Test fun twoCollectionsHaveATimeBetweenThem() {
        ask("b-1")
        unit.forget()
        uptime("9010.00")
        assertThat(ask("b-2")).isEqualTo("b-2 busy")
        assertThat(collected).isEmpty()
        uptime("9011.60")
        assertThat(ask("b-3")).isEqualTo("b-3 ok")
        unit.forget()
        run()   // this request has its answer, and init only looks for a newer one
        assertThat(answers).isEmpty()
    }

    @Test fun withoutReportsOrWithoutTheirAppNothingIsCollected() {
        unit.properties["ro.lumen.report.url"] = "off"
        assertThat(ask("o-1")).isEqualTo("o-1 refused")
        unit.properties["ro.lumen.report.url"] = "https://stats.lumen-os.net/lumen/v1/report"
        packages("org.lumen.projectorX 10300 0 /data/user/0/x default 3003", "orgXlumen.projector 10301 0 /data/user/0/y default 3003")   // they only look like it
        assertThat(ask("o-2")).isEqualTo("o-2 none")
        assertThat(collected).isEmpty()
    }

    @Test fun onTheX50TheAppIsTheSystem() {
        packages("org.lumen.x50.projector 1000 0 /data/user/0/org.lumen.x50.projector platform:privapp:targetSdkVersion=34 3003")
        assertThat(ask("x-1")).isEqualTo("x-1 ok")
        assertThat(unit.calls("chown")).contains("0:1000 ${unit.root}$OUT/token.new")
    }

    @Test fun aRequestThatComesWhileTheFilesWaitIsServedToo() {
        app = { if (it == "n-1") { unit.properties[REQUEST] = "n-2"; uptime("9050.00") } }
        ask("n-1")
        assertThat(answers).containsExactly("n-1 ok", "n-2 ok").inOrder()
        assertThat(seen[1].resolve("token").readText()).isEqualTo("n-2\n")
    }

    @Test fun initStartsItAsRootBehindTheStartOfAndroidAlone() {
        val rc = Rc(Tree.text("apps/core/lumen-report/image/lumen_report.rc"))
        val properties = mutableMapOf<String, String>()
        val init = Init(listOf(rc), properties)
        init.trigger("early-init")
        assertThat(properties["log.tag.HDMI"]).isEqualTo("D")   // before system_server starts, or its lines about CEC are missing
        init.set(REQUEST, "a")
        assertThat(init.starts).isEmpty()
        init.set("sys.boot_completed", "1")
        assertThat(init.starts).containsExactly("lumen_report", "lumen_report")   // and once more behind its end, for a request that came too late
        assertThat(rc.services.getValue("lumen_report").command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_report.sh")
        assertThat(rc.services.getValue("lumen_report").options).containsAtLeast("seclabel u:r:su:s0", "oneshot", "disabled")
        assertThat(rc.at("boot")).contains("mkdir /dev/lumen_report 0750 root system")
    }

    private companion object {
        const val REQUEST = "sys.lumen.report.req"
        const val ANSWER = "sys.lumen.report.done"
        const val OUT = "/dev/lumen_report"
        val FILES = listOf("logcat.txt", "crash.txt", "kernel.txt", "hdmi_control.txt", "audio.txt", "power.txt")

        // put together here: the check before a publication takes any whole address in the tree for that of a person
        const val MAIL = "anna.k" + "@" + "example.org"
        const val MAC = "1c:2b:3a" + ":4d:5e:6f"
        const val WIFI = "Ivanov Home 5G"
        const val NEWEST = "11-26 10:59:59.999  1000  1200  1210 I Last: the newest line"
        val LOG = """
            --------- beginning of main
            11-26 10:00:00.001  1000  1200  1210 I HdmiControlService: <Report Physical Address> 2.0.0.0
            11-26 10:00:00.002  1000  1200  1211 I WifiService: connect SSID="$WIFI" BSSID=$MAC psk="hunter2-secret"
            11-26 10:00:00.003  1010  1300  1301 D wpa_supplicant: wlan0: Trying to associate with SSID '$WIFI'
            11-26 10:00:00.004  1010  1300  1302 D wpa_supplicant: CTRL-EVENT-CONNECTED [id=0 id_str=%7B%22configKey%22%3A%22MyNet]
            11-26 10:00:00.005  1000  1200  1212 I WifiConfigManager: "$WIFI"WPA_PSK saved, network key "$WIFI"wpa2-psk
            11-26 10:00:00.006 10057  2000  2001 I LumenReport: account Account {name=$MAIL, type=com.google}
            11-26 10:00:00.007 10101  2100  2101 D OkHttp: Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            11-26 10:00:00.008 10101  2100  2102 D OkHttp: GET https://api.example.net/v1/feed?user=1&access_token=AbC123xyz&sig=Zx9q77&page=2
            11-26 10:00:00.009  1041  1400  1401 I audioserver: loaded android.hardware.audio@7.1::IDevicesFactory and vendor.foo@1.0-service.so
            11-26 10:00:00.010  1000  1200  1213 W PowerManagerService: Password=Qwerty123 api_key: k-777 session_id=s-999 cookie=c-1
            --------- switch to events
            11-26 10:00:00.011  1000  1200  1214 I am_proc_start: [0,2000,10057,org.lumen.projector,service,{org.lumen.projector/x}]
            """.trimIndent()
    }
}
