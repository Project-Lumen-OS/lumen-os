// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The texts of a report about HDMI, the settings and power: what a report about CEC or sound needs, and no app that ran. */
final class DumpsTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    /**
     * hdmi.txt (HdmiDump): a CEC report must show the projector's CEC history, power status and System Audio flag
     * whole, and from dumpsys audio only the HDMI / ARC / System Audio lines, never the apps that played sound.
     * Lines from the stock HB G0148 dump with a box on HDMI 2 and a soundbar on ARC (2026-11-17), a Yandex <Standby>.
     */
    @Test void hdmi() {
        String cec = "mProhibitMode: false\nmPowerStatus: 0\n  mSystemAudioActivated: true\n"
                + "  tv_send_standby_on_sleep (int): 0 (default: 0) [modifiable]\n"
                + "    mActiveSource: (0x08, 0x2000)\n    mArcEstablished: true\n"
                + "    [R] time=2026-11-26 21:00:01 message=<Standby> 80:36\n"
                + "    [S] time=2026-11-26 21:00:01 message=<Feature Abort> 08:00:36:01 (ACK)\n"
                + "    [R] time=2026-11-26 21:01:10 message=<Set System Audio Mode> 5F:72:00";
        String audio = "Audio routes:\n  mMainType=0x0\n  mBluetoothName=null\n"
                + "  mHdmiSystemAudioSupported=true\n"
                + "absolute volume devices: [AudioDeviceAttributes: role:output type:hdmi_arc addr: name:]\n"
                + "  AudioPlaybackConfiguration piid:63 deviceId:2 type:android.media.SoundPool u/pid:10123/4567 "
                + "state:started attr:AudioAttributes: usage=USAGE_MEDIA package=com.example.player\n"
                + "  AudioPlaybackConfiguration piid:71 state:started package=com.google.android.katniss.search\n"
                + "Force use for media: FORCE_NONE\n"
                + "  Devices: out speaker(0x2), hdmi arc(0x40000)\n";
        String t = HdmiDump.text(cec, "1 CEC messages\n11-26 17:43:49.318 [R]:<Active Source> BF:82:20:00\n", audio);
        check(t.contains("message=<Standby> 80:36") && t.contains("<Feature Abort> 08:00:36:01"),
                "hdmi.txt keeps the CEC history whole");
        check(t.contains("mPowerStatus: 0") && t.contains("mSystemAudioActivated: true") && t.contains("mArcEstablished: true"),
                "hdmi.txt keeps the power status, System Audio and ARC");
        check(t.contains("mHdmiSystemAudioSupported=true") && t.contains("type:hdmi_arc") && t.contains("hdmi arc(0x40000)")
                && t.contains("Force use for media"), "hdmi.txt keeps the HDMI, ARC and forced route lines of dumpsys audio");
        check(!t.contains("com.example.player") && !t.contains("katniss.search") && !t.contains("mBluetoothName"),
                "hdmi.txt drops the audio lines without HDMI or ARC (apps that played sound)");
        check(t.indexOf("== dumpsys hdmi_control") < t.indexOf("== CEC messages of the system log")
                && t.indexOf("[R]:<Active Source> BF:82:20:00") > t.indexOf("== CEC messages of the system log")
                && t.indexOf("== CEC messages of the system log") < t.indexOf("== dumpsys audio"),
                "hdmi.txt: CEC state, then the system log journal, then audio");
        String none = HdmiDump.text(null, null, null);
        check(none.contains("== dumpsys hdmi_control\n(not readable)") && none.contains("lines)\n(not readable)")
                && none.contains("(CecJournal)\n(not read)"), "hdmi.txt names a part it could not read");
        StringBuilder big = new StringBuilder();
        while (big.length() <= HdmiDump.CAP + 10) big.append("[R] <Report Power Status> 50:90:00\n");
        String c = HdmiDump.cap(big.toString());
        check(c.length() < HdmiDump.CAP + 100 && c.contains("(cut at " + HdmiDump.CAP + " characters"),
                "hdmi.txt parts are capped and say so");
    }

    private static String cecLine(String time, String dir, String msg) {
        return "11-26 " + time + "  1000   962  " + (dir.equals("R") ? "1210" : "1290") + " D HDMI    : [" + dir + "]:" + msg;
    }

    /** A soundbar poll pair at {@code time} (17:mm:ss): its question to the projector and the projector's answer. */
    private static void barPoll(CecJournal j, String time, String status) {
        j.add(cecLine(time + ".201", "R", "<Give Device Power Status> 50:8F"));
        j.add(cecLine(time + ".210", "S", "<Report Power Status> 05:90:" + status));
    }

    /**
     * The CEC journal (CecJournal): the framework's [R]/[S] lines of the system log in order, the power polls of a
     * soundbar counted so that a whole evening fits (a tester's report: the bar on 5 asked every 2 s, the dump kept
     * 4 minutes and lost the box's &lt;Active Source&gt; of 17:43:49), every other message whole.
     */
    @Test void theJournalOfCec() {
        CecJournal j = new CecJournal();
        j.add("11-26 17:27:08.386  1000   962   962 V DeviceDiscoveryAction:   Device features: arc_rx: ?");
        j.add("11-26 17:27:09.002  1000   962  1210 D HDMI    : Hotplug event:[port:1, connected:true]");
        for (int i = 0; i < 300; i++) {
            barPoll(j, String.format(java.util.Locale.US, "17:%02d:%02d", 30 + i * 2 / 60, i * 2 % 60), "00");
            if (i % 30 == 0) {                                           // the projector's own minute poll of the box
                j.add(cecLine(String.format(java.util.Locale.US, "17:%02d:%02d.500", 30 + i * 2 / 60, i * 2 % 60), "S",
                        "<Give Device Power Status> 0B:8F"));
                j.add(cecLine(String.format(java.util.Locale.US, "17:%02d:%02d.530", 30 + i * 2 / 60, i * 2 % 60), "R",
                        "<Report Power Status> B0:90:00"));
            }
        }
        j.add(cecLine("17:43:49.318", "R", "<Active Source> BF:82:20:00"));
        barPoll(j, "17:43:50", "00");
        barPoll(j, "17:43:52", "00");
        barPoll(j, "17:43:54", "01");
        barPoll(j, "17:43:56", "01");
        j.add("11-26 17:44:00.100  1000   962  1290 W HdmiCecController: Failed to send <Give Device Power Status> 0B:8F with errorCode=1");
        j.add(cecLine("17:44:00.090", "S", "<Give Device Power Status> 0B:8F"));
        j.add(cecLine("17:44:02.090", "S", "<Give Device Power Status> 0B:8F"));
        j.add("11-26 17:44:23.604   962  1210 D HDMI    : [R]:<Active Source> BF:82:20:00");    // adb logcat, no uid column
        j.add(cecLine("17:44:24.000", "R", "<Report Power Status> 50:90:01"));
        j.add("11-26 17:44:25.000  1000   962   962 I HdmiControlService: onStandby");
        j.add("11-26 17:44:26.000  1000   962   962 D HDMI_X  : [R]:<Standby> 0F:36");
        String t = j.text("D");
        String[] raw = t.split("\n");                       // padded: a wrong count fails a check, never throws
        String[] l = Arrays.copyOf(raw, Math.max(raw.length, 16));
        Arrays.fill(l, raw.length, l.length, "");
        check(l[0].equals((600 + 20 + 1 + 8 + 2 + 2) + " CEC messages from 11-26 17:27:09.002 to 11-26 17:44:24.000, "
                + "log.tag.HDMI \"D\", repeated power status questions counted"), "journal header: messages, span, the prop: " + l[0]);
        check(l[1].equals("11-26 17:27:09.002 Hotplug event:[port:1, connected:true]"), "journal keeps other HDMI lines");
        check(l[2].equals("11-26 17:30:00.201 to 11-26 17:39:58.210 x300 [R]:<Give Device Power Status> 50:8F answer "
                + "[S]:<Report Power Status> 05:90:00"), "journal: 300 soundbar polls are one counted line: " + l[2]);
        check(l[3].equals("11-26 17:30:00.500 to 11-26 17:39:00.530 x10 [S]:<Give Device Power Status> 0B:8F answer "
                + "[R]:<Report Power Status> B0:90:00"), "journal: the minute poll of another device counts on its own: " + l[3]);
        check(l[4].equals("11-26 17:43:49.318 [R]:<Active Source> BF:82:20:00"), "journal: the 17:43:49 event in its place");
        check(l[5].startsWith("11-26 17:43:50.201 to 11-26 17:43:52.210 x2 ") && l[5].endsWith("05:90:00")
                && l[6].startsWith("11-26 17:43:54.201 to 11-26 17:43:56.210 x2 ") && l[6].endsWith("05:90:01"),
                "journal: a changed answer is its own line (standby)");
        check(l[7].equals("11-26 17:44:00.100 W HdmiCecController: Failed to send <Give Device Power Status> 0B:8F with errorCode=1"),
                "journal keeps a failed send with its level and tag");
        check(l[8].equals("11-26 17:44:00.090 to 11-26 17:44:02.090 x2 [S]:<Give Device Power Status> 0B:8F (no answer)")
                && l[9].equals("11-26 17:44:23.604 [R]:<Active Source> BF:82:20:00"),
                "journal: unanswered questions counted, a line without the uid column read");
        check(l[10].equals("11-26 17:44:24.000 [R]:<Report Power Status> 50:90:01") && raw.length == 11,
                "journal: a power report nobody asked for is a message; other tags left out");
        check(new CecJournal().text("").contains("no CEC lines in the system log; log.tag.HDMI is \"\""),
                "journal: none found names the prop");
        CecJournal big = new CecJournal();
        for (int i = 0; i < CecJournal.MAX_LINES + 5; i++) {
            big.add(cecLine(String.format(java.util.Locale.US, "18:%02d:%02d.%03d", i / 60000 % 60, i / 1000 % 60, i % 1000),
                    "R", "<User Control Pressed> 40:44:41"));
        }
        String b = big.text(null);
        check(b.contains("\n(5 older lines left out)\n") && !b.contains("18:00:00.004 [R]") && b.contains("18:00:00.005 [R]") && b.contains("18:00:04.004 [R]")
                && b.split("\n").length == CecJournal.MAX_LINES + 2 && b.contains("log.tag.HDMI unknown"),
                "journal keeps the newest lines and says how many older ones were left out");
    }

    /**
     * settings.txt (SettingsDump): the Settings rows about HDMI, CEC, ARC, eARC and sound, the CEC settings block of
     * dumpsys hdmi_control and the app's own switches; a tester's report had none of them.
     */
    @Test void settings() {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"hdmi_control_enabled", "1"});
        rows.add(new String[] {"encoded_surround_output", "0"});
        rows.add(new String[] {"volume_music_hdmi_arc", "15"});
        rows.add(new String[] {"search_engine", "x"});
        rows.add(new String[] {"wifi_on", "1"});
        rows.add(new String[] {"charging_sounds_enabled", "1"});
        rows.add(new String[] {"monarch_mode", "1"});
        rows.add(new String[] {"hdmi_system_audio_status_enabled", null});
        String g = SettingsDump.table("Settings.Global", rows, null);
        check(g.startsWith("== Settings.Global (keys about HDMI, CEC, ARC, eARC and sound)\n")
                && g.contains("\nencoded_surround_output=0\n") && g.contains("\nhdmi_control_enabled=1\n")
                && g.contains("\nvolume_music_hdmi_arc=15\n") && g.contains("\nhdmi_system_audio_status_enabled=(null)\n")
                && g.contains("\ncharging_sounds_enabled=1\n"), "settings: HDMI, ARC, surround, sound keys kept: " + g);
        check(!g.contains("search_engine") && !g.contains("wifi_on") && !g.contains("monarch"),
                "settings: other keys left out ('arc' only as a whole word: search, monarch)");
        check(g.indexOf("encoded_surround") < g.indexOf("hdmi_control") && g.indexOf("hdmi_control") < g.indexOf("volume_music"),
                "settings: rows sorted by key");
        check(SettingsDump.table("Settings.Secure", null, "SecurityException").contains("(not readable: SecurityException)"),
                "settings: a refused table says why");
        check(SettingsDump.table("Settings.System", Collections.singletonList(new String[] {"font_scale", "1.0"}), null)
                .contains("(no such key among 1 rows)"), "settings: a table without such keys says so");

        String dump = "HdmiControlService (dumpsys)\nmProhibitMode: false\nCEC settings:\n"
                + "  hdmi_cec_enabled (int): 1 (default: 1) [modifiable]\n"
                + "  tv_wake_on_one_touch_play (int): 0 (default: 0) [modifiable]\n"
                + "  earc_enabled (int): 1 (default: 1) [modifiable]\nmMhlController: \neARC local device: None.\n";
        String cec = SettingsDump.cecPart(dump);
        check(cec.equals("== HDMI-CEC settings of the framework (dumpsys hdmi_control)\n"
                + "hdmi_cec_enabled (int): 1 (default: 1) [modifiable]\n"
                + "tv_wake_on_one_touch_play (int): 0 (default: 0) [modifiable]\n"
                + "earc_enabled (int): 1 (default: 1) [modifiable]\n"), "settings: the CEC settings block, nothing after it: " + cec);
        check(SettingsDump.cecPart(null).contains("(dumpsys hdmi_control not readable)")
                && SettingsDump.cecPart("mProhibitMode: false\n").contains("(no CEC settings block in the dump)"),
                "settings: a missing dump or block is named");

        check(SettingsDump.keepPrefsFile("lumen_cec.xml") && SettingsDump.keepPrefsFile("lumen_audio_output.xml")
                && SettingsDump.keepPrefsFile("power_policy.xml") && !SettingsDump.keepPrefsFile("report_prefs.xml")
                && !SettingsDump.keepPrefsFile("lumen_cec.xml.bak"), "settings: the app's CEC / sound / power files only");
        String x = SettingsDump.prefs("lumen_cec.xml", "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
                + "    <int name=\"cec_night_choice\" value=\"4\" />\n    <boolean name=\"cec_defaults_v1_applied\" value=\"true\" />\n"
                + "    <string name=\"cec_last_wake\">hdmi 2</string>\n    <long name=\"t\" value=\"12\" />\n</map>\n");
        check(x.equals("[lumen_cec.xml]\ncec_night_choice=4\ncec_defaults_v1_applied=true\ncec_last_wake=hdmi 2\nt=12\n"),
                "settings: a preferences file as key=value lines: " + x);
        check(SettingsDump.prefs("a_cec.xml", "<map />").endsWith("(empty)\n") && SettingsDump.prefs("a_cec.xml", null)
                .endsWith("(not readable)\n"), "settings: an empty or unreadable file is named");

        // the journal drops HdmiCecConfig's read lines (a user report: most of its 725 lines), keeps a written value
        CecJournal j = new CecJournal();
        j.add("11-27 05:51:08.312  1000   922  1389 D HDMI    : Getting CEC setting value 'hdmi_cec_enabled'.");
        j.add("11-27 05:51:08.312  1000   922  1389 D HDMI    : Reading 'hdmi_cec_enabled' shared preference.");
        j.add("11-27 05:52:11.427  1000   922  1389 D HDMI    : Updating CEC setting 'tv_wake_on_one_touch_play' to '0'.");
        j.add("11-27 05:52:11.427  1000   922  1389 D HDMI    : Setting 'tv_wake_on_one_touch_play' shared pref.");
        j.add(cecLine("05:52:18.801", "R", "<Text View On> B0:0D"));
        j.add(cecLine("05:52:18.802", "S", "<Feature Abort> 0B:00:0D:04"));
        String[] jl = j.text("D").split("\n");
        check(jl.length == 4 && jl[1].equals("11-27 05:52:11.427 Updating CEC setting 'tv_wake_on_one_touch_play' to '0'.")
                && jl[2].endsWith("[R]:<Text View On> B0:0D") && jl[3].endsWith("[S]:<Feature Abort> 0B:00:0D:04"),
                "journal: setting reads left out, the written value and the refused wake kept: " + Arrays.toString(jl));
    }

    @Test void power() {
        String dump = "POWER MANAGER (dumpsys power)\n\nPower Manager State:\n  mWakefulness=Asleep\n  mWakefulnessChanging=false\n"
                + "  mLastSleepReason=power_button\n\nSettings and Configuration:\n  mScreenOffTimeoutSetting=600000\n\n"
                + "Wake Locks: size=2\n  PARTIAL_WAKE_LOCK              'AudioMix' ACQ=-5s (uid=1041 ws=WorkSource{10101 com.example.player})\n"
                + "  PARTIAL_WAKE_LOCK              '*job*/com.example.player/.Sync' ACQ=-1s (uid=10101)\n\n"
                + "Suspend Blockers: size=1\n  PowerManagerService.WakeLocks: ref count=1\n\n"
                + "Display Power: state=OFF\n\nUid states:\n  UID 10101: PROCESS_STATE_TOP  ACTIVE count=1 state=2\n"
                + "Looper state:\n  Looper (power, tid 120) {9e1c}\n";
        String t = PowerDump.text(dump);
        check(t.contains("mWakefulness=Asleep") && t.contains("mLastSleepReason=power_button")
                && t.contains("mScreenOffTimeoutSetting=600000") && t.contains("Display Power: state=OFF"), "power: the state stays");
        check(t.contains("Wake Locks: size=2") && t.contains("(2 lines left out)"), "power: the wake lock header with the count");
        check(!t.contains("com.example.player") && !t.contains("AudioMix") && !t.contains("UID 10101"), "power: no app named");
        check(t.contains("Uid states:") && t.contains("Suspend Blockers: size=1") && !t.contains("ref count"), "power: other app blocks out");
        check(PowerDump.text(null).contains("(not readable)"), "power: a missing dump is named");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 40_000; i++) big.append("  mSetting").append(i).append("=1\n");
        String c = PowerDump.text(big.toString());
        check(c.length() < PowerDump.CAP + 200 && c.contains("(cut at "), "power: capped");
        // hdmi.txt from the helper's dumps: one path, a missing helper answer names both parts
        check(HdmiDump.text(null, null, null).contains("(not readable)"), "hdmi: no helper answer is named, nothing else read");
    }
}
