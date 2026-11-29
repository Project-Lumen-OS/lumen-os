// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.hdmi.HdmiLink;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Replays an HDMI-CEC wake of the Z9X HB with a soundbar on HDMI 1 (eARC) and a source on HDMI 2 (evleo790's Yandex
 * module, 2026-11-26) against WakeRules, EarcRules, HdmiLink and the CEC defaults table, and compares it with stock.
 *
 * Evidence the model is built from:
 * <ul>
 *   <li>Stock timing: X50 stock sniffer power-on (~/lumen-build-tmp/x50-cec-live-1126/ref): TV Report Physical Address
 *       11:46:57.060, Give System Audio Mode Status 11:47:09.552 (discovery done, 12.49 s), one Request Short Audio
 *       Descriptor <mac> at 11:47:10.370; no Request ARC Termination at the wake.</li>
 *   <li>AOSP (Lumen services.jar HdmiCecLocalDeviceTv.changeSystemAudioMode:386-392): an app's setSystemAudioMode while
 *       a DeviceDiscoveryAction runs turns System Audio off (and so ARC: Request ARC Termination).</li>
 *   <li>RequestSadAction: the enabled query_sad codecs, four per message (MAX_SAD_PER_REQUEST = 4).</li>
 *   <li>HB vendor (logs 2026-11-04 15:40:08-15 and 20:10:54-55): "updateEdidInfo: bEnableArc:0|1" on every ARC end and
 *       start, and "Update EDID by Audio System SAD Info" for every Report Short Audio Descriptor with codecs while
 *       ARC is up, each with that answer's codecs only. The LG soundbar there answered LPCM 1, AC-3 2, AAC 6, DTS 7,
 *       E-AC-3 10, DTS-HD 11, MAT 12.</li>
 * </ul>
 * Each EDID rewrite of the inputs is a chance for the source on HDMI 2 to see a hot plug (the picture drop); stock has
 * two at a wake (ARC on, one SAD answer). Arg: the CEC defaults table (devices/_image/cec_defaults.tsv).
 */
public final class WakeReplayTest {
    private static int pass, fail;

    static final long DISCOVERY_DONE_MS = 12_490;          // stock X50 trace
    static final int[] LG_CODECS = {1, 2, 6, 7, 10, 11, 12};
    static final String[] CODEC_KEYS = {"lpcm", "dd", "mpeg1", "mp3", "mpeg2", "aac", "dts", "atrac", "onebitaudio",
            "ddp", "dtshd", "truehd", "dst", "wmapro", "max"};

    public static void main(String[] a) throws IOException {
        Map<String, String> table = defaults(a[0]);
        wakeReplay(table);
        stormReplay();
        noRelinkNoEarcRestart();
        if (a.length > 1) nightGuardReplay(a[1]);
        if (a.length > 2) wakeReason(a[2]);
        System.out.println("cec wake replay: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    /**
     * Which STR wake is a CEC wake (WakeRules.cecWake, wakeHelperInImage). Evidence: HB G0130 beta30 (hb-live-1128
     * cyc1..3, unattended_stream.txt): the image had no wake reason helper, every query ended in "wake reason helper:
     * no answer (sys.z9x.wake_now='')" and every BLE remote wake after an armed sleep was taken for a CEC wake (card
     * "Turned on by an HDMI device" after 90 s, sleep 30 s later, storm pause after the fourth). Z9X beta (beta-1126c
     * live_z9x): the helper answers "(null)" at the sleep and "keypad0" after a remote wake. Arg: the repository root
     * (the real overlay/v1/z9x_power_cec.rc names the script).
     */
    static void wakeReason(String repo) throws IOException {
        eq("helper silent after an armed sleep (HB beta30, BLE wake): the user's wake", null,
                WakeRules.cecWake(true, null, null));
        eq("helper silent, name known at the sleep: the user's wake", null, WakeRules.cecWake(true, "keypad0", null));
        eq("helper answers cec0 after an armed sleep: a CEC wake", "PM51 cec0", WakeRules.cecWake(true, "keypad0", "cec0"));
        eq("helper answers CEC0 (case): a CEC wake", "PM51 CEC0", WakeRules.cecWake(true, "(null)", "CEC0"));
        eq("helper answers cec0 twice in a row: still a CEC wake", "PM51 cec0, unchanged since the sleep",
                WakeRules.cecWake(true, "cec0", "cec0"));
        eq("helper answers keypad0 (Z9X remote wake): the user's wake", null, WakeRules.cecWake(true, "(null)", "keypad0"));
        eq("helper answers bt-gpio (HB BLE wake, id 0x2C): the user's wake", null, WakeRules.cecWake(true, "cec0", "bt-gpio"));
        eq("helper answers ir0: the user's wake", null, WakeRules.cecWake(true, "cec0", "ir0"));
        eq("helper answers an empty name (node absent): the user's wake", null, WakeRules.cecWake(true, "", ""));
        eq("cec0 after a sleep that was not armed: the user's wake", null, WakeRules.cecWake(false, "keypad0", "cec0"));
        eq("silent helper after a sleep that was not armed: the user's wake", null, WakeRules.cecWake(false, null, null));

        String rc = new String(Files.readAllBytes(Paths.get(repo, "overlay/v1/z9x_power_cec.rc")), StandardCharsets.UTF_8);
        String script = WakeRules.wakeHelperScript(rc);
        eq("the real z9x_power_cec.rc runs its script from /system/etc", true, script != null && script.startsWith("/system/etc/"));
        eq("the script the rc runs is overlay/v1/z9x_power_wake.sh by name", true,
                script != null && script.endsWith("/z9x_power_wake.sh"));
        eq("an rc without the service names no script", null, WakeRules.wakeHelperScript("on boot\n    write /x 1\n"));
        eq("another service of the same shape is not the helper", null,
                WakeRules.wakeHelperScript("service other_helper /system/bin/sh /system/etc/x.sh\n"));
        eq("the helper service run by another program names no script", null,
                WakeRules.wakeHelperScript("service z9x_power_wake /system/bin/toybox /system/etc/a/w.sh\n"));
        eq("the helper service after another one is found", "/system/etc/a/w.sh", WakeRules.wakeHelperScript(
                "service other_helper /system/bin/sh /system/etc/x.sh\nservice z9x_power_wake /system/bin/sh /system/etc/a/w.sh\n"));
        eq("no rc text: no script", null, WakeRules.wakeHelperScript(null));

        Path img = Files.createTempDirectory("wakehelper");
        try {
            eq("helper absent (no rc, no script: the HB beta30 image): not in the image", false,
                    WakeRules.wakeHelperInImage(img.toString()));
            put(img, script, "#!/system/bin/sh\n");
            eq("only the script, no rc: not in the image", false, WakeRules.wakeHelperInImage(img.toString()));
            put(img, WakeRules.WAKE_HELPER_RC, rc);
            eq("rc and the script at the path the rc runs (Z9X image): in the image", true,
                    WakeRules.wakeHelperInImage(img.toString()));
            Files.delete(img.resolve(script.substring(1)));
            put(img, "/system/etc/z9x_power_wake.sh", "#!/system/bin/sh\n");
            eq("rc with the script at another path (the export path system/etc/): not in the image", false,
                    WakeRules.wakeHelperInImage(img.toString()));
            put(img, WakeRules.WAKE_HELPER_RC, "on boot\n");
            eq("an rc without the helper service: not in the image", false, WakeRules.wakeHelperInImage(img.toString()));
        } finally {
            try (java.util.stream.Stream<Path> s = Files.walk(img)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    static void put(Path root, String abs, String text) throws IOException {
        Path p = root.resolve(abs.substring(1));
        Files.createDirectories(p.getParent());
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    /** One wake: what reaches the CEC bus and how often the HB vendor rewrites the inputs' EDID. */
    static void wakeReplay(Map<String, String> table) {
        for (boolean androidWoke : new boolean[] {true}) {
            List<String> bus = new ArrayList<>();
            int edidRewrites = 0;
            boolean arcUp = false;
            long appRequestAt = WakeRules.appSystemAudioRequest(androidWoke) ? WakeRules.AVR_ON_DELAY_MS : -1;
            if (appRequestAt >= 0 && appRequestAt < DISCOVERY_DONE_MS) {
                // AOSP: System Audio off during the discovery; nothing was up yet, but the soundbar is told to end ARC
                bus.add(appRequestAt + " 05:C4");
            }
            // discovery done: the framework's own System Audio and ARC start
            bus.add(DISCOVERY_DONE_MS + " 05:7D");
            bus.add(DISCOVERY_DONE_MS + " 05:C3");
            arcUp = true;
            edidRewrites++;                                     // updateEdidInfo bEnableArc:1
            List<int[]> batches = sadBatches(table);
            for (int[] b : batches) {
                StringBuilder s = new StringBuilder(DISCOVERY_DONE_MS + " 05:A4");
                for (int c : b) s.append(String.format(":%02X", c));
                bus.add(s.toString());
                if (arcUp && answers(b)) edidRewrites++;        // Update EDID by Audio System SAD Info
            }
            String w = androidWoke ? "STR wake: " : "standby exit: ";
            eq(w + "no app System Audio Mode Request while the framework's discovery runs (stock: none)", false,
                    appRequestAt >= 0 && appRequestAt < DISCOVERY_DONE_MS);
            eq(w + "no <Request ARC Termination> at the wake (stock trace)", false, contains(bus, "05:C4"));
            eq(w + "ARC is started by the framework when the discovery is done, stock time 12.49 s", true,
                    bus.contains(DISCOVERY_DONE_MS + " 05:C3"));
            eq(w + "one <Request Short Audio Descriptor>, the stock codecs AC-3 DTS E-AC-3 TrueHD (<mac>)",
                    Arrays.asList(DISCOVERY_DONE_MS + " <mac>"), sads(bus));
            eq(w + "the HB vendor rewrites the inputs' EDID twice, as on stock (ARC on, one SAD answer)", 2, edidRewrites);
        }
        eq("lamp-only standby exit: the app may still ask the soundbar (no framework restart)", true,
                WakeRules.appSystemAudioRequest(false));
    }

    /** evleo790: "Alice, turn on" / "Alice, turn off" a few times; then a CEC wake must still be allowed. */
    static void stormReplay() {
        WakeRules.Storm s = new WakeRules.Storm();
        long t = 1_000_000;
        for (int i = 0; i < 6; i++) {
            long wake = t;
            t += 60_000;                                        // watched a minute, then the module's <Standby>
            s.onSleep(t, wake, true);
            t += 120_000;
        }
        eq("six on/off cycles by the HDMI device in 18 min: CEC wake not paused", false, s.paused());
        eq("those cycles count as no unwanted wake", 0, s.count());

        WakeRules.Storm u = new WakeRules.Storm();
        t = 1_000_000;
        for (int i = 0; i < 4; i++) {
            long wake = t;
            t += 30_000;                                        // the user turns it off with the remote
            u.onSleep(t, wake, false);
            t += 60_000;
        }
        eq("four CEC wakes the user turned off within 2 min: paused (storm limit kept)", true, u.paused());
        eq("a remote key ends the pause", true, u.onUserKey());
        eq("after the key: not paused", false, u.paused());

        WakeRules.Storm late = new WakeRules.Storm();
        eq("a sleep 2 min or later after the CEC wake does not count", null,
                late.onSleep(1_000_000 + WakeRules.QUICK_SLEEP_MS, 1_000_000, false));
        eq("a sleep with no CEC wake does not count", null, late.onSleep(5_000_000, -1, false));
        WakeRules.Storm three = new WakeRules.Storm();
        for (int i = 0; i < 3; i++) three.onNobodyThere(1_000_000 + i * 1_000L);
        eq("three unwanted wakes: not yet paused", false, three.paused());
        three.onNobodyThere(1_004_000);
        eq("the fourth within 30 min: paused", true, three.paused());
        WakeRules.Storm spread = new WakeRules.Storm();
        for (int i = 0; i < 4; i++) spread.onNobodyThere(1_000_000 + i * (WakeRules.STORM_WINDOW_MS / 2 + 1));
        eq("four unwanted wakes spread over more than 30 min: not paused", false, spread.paused());
    }

    /** The wake itself must not re-open the HDMI port or restart ARC on the app's side. */
    static void noRelinkNoEarcRestart() {
        // picture stable 3 s after the wake, then a short drop (the EDID rewrite) of under 2 s
        eq("a drop shorter than the relink time: no EDID flip (HdmiLink.relinkNow)", false,
                HdmiLink.relinkNow(2_000, 15_000, true, true, 0, 0));
        eq("eARC not linked at the wake: EarcLink adds no ARC output", EarcStep.NONE,
                EarcRules.step(0, false, false, true));
        eq("a plain ARC soundbar's vendor event at the wake: no eARC link", 0,
                EarcRules.eventStatus(EarcRules.EVENT_EARC, "eARCstate:0"));
    }

    // ------------------------------------------------------------------ model helpers

    static List<int[]> sadBatches(Map<String, String> table) {
        List<Integer> codecs = new ArrayList<>();
        for (int i = 0; i < CODEC_KEYS.length; i++) {
            // LineageOS 21 default (no table row): every codec on
            if (!"0".equals(table.getOrDefault("query_sad_" + CODEC_KEYS[i], "1"))) codecs.add(i + 1);
        }
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < codecs.size(); i += 4) {
            int[] b = new int[Math.min(4, codecs.size() - i)];
            for (int j = 0; j < b.length; j++) b[j] = codecs.get(i + j);
            out.add(b);
        }
        return out;
    }

    static boolean answers(int[] batch) {
        for (int c : batch) for (int l : LG_CODECS) if (c == l) return true;
        return false;
    }

    static List<String> sads(List<String> bus) {
        List<String> out = new ArrayList<>();
        for (String s : bus) if (s.contains(" 05:A4")) out.add(s);
        return out;
    }

    static boolean contains(List<String> bus, String frame) {
        for (String s : bus) if (s.endsWith(" " + frame)) return true;
        return false;
    }

    static Map<String, String> defaults(String path) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8)) {
            String[] f = line.split("#", 2)[0].trim().split("\\s+");
            if (f.length == 3 && "default".equals(f[0])) m.put(f[1], f[2]);
        }
        return m;
    }

    /**
     * evleo790 LR-9MEQZP (HB beta27, 05:52-06:10 local): every CEC wake his Yandex module asked for came while the wake
     * setting was off for the sleep (CecPolicy.suspendOtp with the night guard's old default 01:00-07:00), and the
     * projector refused each &lt;Text View On&gt; with &lt;Feature Abort&gt; 0D:04. Replayed from the journal lines: the old
     * default refuses every one of them, the new default (off, as stock: no XGIMI stock has a night guard, the X50
     * family never had one) allows them all; a choice the user stored on the CEC page still works.
     */
    static void nightGuardReplay(String journal) throws IOException {
        List<String> lines = Files.readAllLines(Paths.get(journal), StandardCharsets.UTF_8);
        boolean wakeOff = false;
        int asked = 0, refusedOnUnit = 0, refusedOld = 0, refusedNew = 0, unexplained = 0;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("#") || l.length() < 19) continue;
            int hour = Integer.parseInt(l.substring(6, 8));
            if (l.contains("'tv_wake_on_one_touch_play' to '0'")) wakeOff = true;
            if (l.contains("'tv_wake_on_one_touch_play' to '1'")) wakeOff = false;
            if (!l.contains("[R]:<Text View On>")) continue;
            boolean refused = i + 1 < lines.size() && lines.get(i + 1).contains("[S]:<Feature Abort> 0B:00:0D:04");
            if (!refused) continue;                                         // the projector was already waking
            asked++;
            refusedOnUnit++;
            if (!wakeOff) unexplained++;
            if (NightGuard.blocks(4, hour)) refusedOld++;                   // the old default, 01:00-07:00
            if (NightGuard.blocks(NightGuard.choice(null), hour)) refusedNew++;
        }
        eq("LR-9MEQZP: refused <Text View On> found in the journal", true, refusedOnUnit >= 13);
        eq("LR-9MEQZP: every refusal came while the wake setting was off for the sleep", 0, unexplained);
        eq("LR-9MEQZP: the old night guard default refuses every one (05:xx / 06:xx local)", asked, refusedOld);
        eq("LR-9MEQZP: no night guard by default, every one is a wake", 0, refusedNew);
        eq("night guard: no stored choice is off", 0, NightGuard.choice(null));
        eq("night guard: a stored choice is kept", 4, NightGuard.choice(4));
        eq("night guard: a broken stored value is off", 0, NightGuard.choice(99));
        eq("night guard: 1-7 refuses at 1:00 and 6:59, not at 7:00 or 0:59", "true true false false",
                NightGuard.blocks(4, 1) + " " + NightGuard.blocks(4, 6) + " " + NightGuard.blocks(4, 7) + " " + NightGuard.blocks(4, 0));
        eq("night guard: 22-7 spans midnight", "true true true false",
                NightGuard.blocks(1, 22) + " " + NightGuard.blocks(1, 0) + " " + NightGuard.blocks(1, 6) + " " + NightGuard.blocks(1, 12));
        eq("night guard: off never refuses", false, NightGuard.blocks(0, 3));
        eq("night guard: describe", "off 1:00-7:00", NightGuard.describe(0) + " " + NightGuard.describe(4));
    }

    static void eq(String what, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) pass++;
        else {
            fail++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
