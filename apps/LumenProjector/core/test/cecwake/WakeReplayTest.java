// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.cec.CecWakeFlag;
import org.lumen.hdmi.HdmiLink;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Replays an HDMI-CEC wake of the Z9X HB with a soundbar on HDMI 1 (eARC) and a source on HDMI 2 (a tester's Yandex
 * module, 2026-11-26) against WakeRules, EarcRules, HdmiLink and the CEC defaults table, and compares it with stock.
 *
 * Evidence the model is built from:
 * <ul>
 *   <li>Stock timing: X50 stock sniffer power-on (the working notes): TV Report Physical Address
 *       11:46:57.060, Give System Audio Mode Status 11:47:09.552 (discovery done, 12.49 s), one Request Short Audio
 *       Descriptor 05:A4:02:07:0A:0C at 11:47:10.370; no Request ARC Termination at the wake.</li>
 *   <li>AOSP (Lumen services.jar HdmiCecLocalDeviceTv.changeSystemAudioMode:386-392): an app's setSystemAudioMode while
 *       a DeviceDiscoveryAction runs turns System Audio off (and so ARC: Request ARC Termination).</li>
 *   <li>RequestSadAction: the enabled query_sad codecs, four per message (MAX_SAD_PER_REQUEST = 4).</li>
 *   <li>HB vendor (logs 2026-11-04 15:40:08-15 and 20:10:54-55): "updateEdidInfo: bEnableArc:0|1" on every ARC end and
 *       start, and "Update EDID by Audio System SAD Info" for every Report Short Audio Descriptor with codecs while
 *       ARC is up, each with that answer's codecs only. The LG soundbar there answered LPCM 1, AC-3 2, AAC 6, DTS 7,
 *       E-AC-3 10, DTS-HD 11, MAT 12.</li>
 * </ul>
 * Each EDID rewrite of the inputs is a chance for the source on HDMI 2 to see a hot plug (the picture drop); stock has
 * two at a wake (ARC on, one SAD answer). Args: the CEC defaults table (devices/_image/cec_defaults.tsv), the wake
 * lines of a tester's report journal. Also the stock scenario table of the CEC power switches ({@link #stockTable}).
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
        noRelinkNoEarcRestart();
        stockTable();
        wakeSource();
        if (a.length > 1) lr9meqzpReplay(a[1]);
        System.out.println("cec wake replay: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    /** A projector's vendor wake flag (stock setCecWakeUp) as the PM sees it: cec0 = the last write. */
    static final class Vendor implements CecWakeFlag.Vendor {
        Boolean cec0;
        int writes;
        boolean up = true;

        @Override public boolean read() throws Exception {
            if (!up) throw new Exception("HAL not connected");
            return Boolean.TRUE.equals(cec0);
        }

        @Override public void write(boolean on) throws Exception {
            if (!up) throw new Exception("HAL not connected");
            cec0 = on;
            writes++;
        }
    }

    static final class Marks implements CecWakeFlag.Marks {
        boolean held;
        Boolean kept;

        @Override public boolean held() { return held; }
        @Override public void setHeld(boolean h) { held = h; }
        @Override public Boolean kept() { return kept; }
        @Override public void setKept(Boolean on) { kept = on; }
    }

    /**
     * The stock behaviour of the two switches, scenario by scenario (stock XGIMI newsettings SignalRepository setCEC /
     * setDeviceAutoStart write the vendor flag, libxgimi Msrv_Tv_Control::init writes its stored value at every start
     * of the TV service, libporting PlatformSys::setCecWakeUp -> MI_PM_SetAttr -> mik.ko pm_set_wakeup_config("cec0"),
     * the same function /sys/mtk_pm/wakeup_source/cec0 calls; G0082, the RS 20 line, G0130). What stock does in each
     * row Lumen does too (CecWakeFlag as CecSettings and CecPolicy call it, WakeRules); the one owner difference is the
     * power off.
     */
    static void stockTable() {
        List<String> log = new ArrayList<>();
        // HDMI-CEC off: the flag off (stock setCEC(false)), whatever the wake row says; nothing wakes
        Vendor v = new Vendor();
        eq("HDMI-CEC off, wake row on: vendor flag off (cec0 0), as stock setCEC(false)", true,
                CecWakeFlag.follow(v, false, true, "HDMI-CEC off", log) && Boolean.FALSE.equals(v.cec0));
        eq("HDMI-CEC off: no HDMI wake", "HDMI-CEC off", WakeRules.wakeBlock(false, true));
        eq("HDMI-CEC not readable: no HDMI wake", "HDMI-CEC not available", WakeRules.wakeBlock(null, true));
        // HDMI-CEC on, wake on: the flag on, an HDMI device wakes at any hour, during the first setup too
        eq("HDMI-CEC on, wake on: vendor flag on (cec0 1)", true,
                CecWakeFlag.follow(v, true, true, "wake on", log) && Boolean.TRUE.equals(v.cec0));
        eq("HDMI-CEC on, wake on: an HDMI device may wake it (no hour, no setup check: stock has none)", null,
                WakeRules.wakeBlock(true, true));
        // wake off: the flag off
        eq("HDMI-CEC on, wake off: vendor flag off", true,
                CecWakeFlag.follow(v, true, false, "wake off", log) && Boolean.FALSE.equals(v.cec0));
        eq("HDMI-CEC on, wake off: no HDMI wake", "turn on with an HDMI device is off", WakeRules.wakeBlock(true, false));
        eq("wake row not readable: no HDMI wake", "turn on with an HDMI device is off", WakeRules.wakeBlock(true, null));
        eq("a row that cannot be read writes nothing", false, CecWakeFlag.follow(v, true, null, "unknown", log));
        // every start writes the switches' value (stock: the TV service writes its stored value at its start)
        v = new Vendor();
        Marks m = new Marks();
        eq("first start: the flag follows the switches", true, CecWakeFlag.atStart(v, m, true, true, "start", log) && v.cec0);
        v.cec0 = false;                 // the switch changed in the framework's settings while the app was not running
        eq("every start: the flag follows the switches again", true,
                CecWakeFlag.atStart(v, m, true, true, "start", log) && v.cec0);
        eq("every start: no once-per-unit mark, a later start writes the new value", true,
                CecWakeFlag.atStart(v, m, true, false, "start", log) && !v.cec0);
        eq("start with the vendor service down: not done, the caller retries", false,
                CecWakeFlag.atStart(down(), new Marks(), true, true, "start", log));
        // a real power off: Q13: the flag off until the next start, then the switches' value back
        v = new Vendor();
        m = new Marks();
        CecWakeFlag.follow(v, true, true, "wake on", log);
        eq("power off (Q13): the flag off, no HDMI-CEC cold start", true, CecWakeFlag.holdOff(v, m, log) && !v.cec0 && m.held);
        eq("the start after the power off: the switches' value back, the hold released", true,
                CecWakeFlag.atStart(v, m, true, true, "start", log) && v.cec0 && !m.held);
        Marks m2 = new Marks();
        Vendor d = down();
        CecWakeFlag.holdOff(d, m2, log);
        eq("power off with the HAL down: still held (the next start writes the value)", true, m2.held);
        eq("start after it with the HAL down: held until a start goes through", true,
                !CecWakeFlag.atStart(d, m2, true, true, "start", log) && m2.held);
        d.up = true;
        eq("the retried start goes through: the value back, released", true,
                CecWakeFlag.atStart(d, m2, true, true, "start", log) && d.cec0 && !m2.held);
        // "Alice, turn on" / a console's One Touch Play from STR: the PM wakes the SoC (cec0), the lamp at once, it stays
        // on; the vendor names cec0 as the wake source: no remote prompt
        eq("Alice / One Touch Play from STR: the vendor names cec0, an HDMI wake", true,
                WakeRules.wokeByHdmi(true, WakeRules.CEC_WAKE_SOURCE));
        // a wake by the remote: the user's
        eq("wake by the BLE remote (HB bt-gpio id 0x2C): the user's wake", false, WakeRules.wokeByHdmi(true, 0x2C));
        eq("wake by a projector key or the IR remote (another id): the user's wake", false, WakeRules.wokeByHdmi(true, 1));
        eq("the vendor cannot tell (HAL error, a family without the call): the user's wake", false,
                WakeRules.wokeByHdmi(true, null));
        eq("no STR during the sleep (CPU kept awake): a stale cec0 id of an earlier sleep is not this wake", false,
                WakeRules.wokeByHdmi(false, WakeRules.CEC_WAKE_SOURCE));
        try {
            eq("a family without the vendor call names no wake source", null, new Vendor().wakeSource());
        } catch (Exception e) {
            eq("the default wake source throws nothing", null, e);
        }
    }

    static Vendor down() {
        Vendor v = new Vendor();
        v.up = false;
        return v;
    }

    /** The vendor's wake source ids (dtbo wakeup-source nodes of G0082, the RS 20 line and G0130: cec0 id 0x4). */
    static void wakeSource() {
        eq("cec0's id in the dtbo (every wakeup-source/cec0 node of G0082, RS 20 1.6.52 and G0130: id = <0x4>)", 4,
                WakeRules.CEC_WAKE_SOURCE);
        eq("dvi0 (id 0x2), dvi2 (0x3), dvi1 (0x12), dvi3 (0x13): never an HDMI-CEC wake", "false false false false",
                WakeRules.wokeByHdmi(true, 0x2) + " " + WakeRules.wokeByHdmi(true, 0x3) + " "
                        + WakeRules.wokeByHdmi(true, 0x12) + " " + WakeRules.wokeByHdmi(true, 0x13));
        eq("one second of suspend marks an STR sleep", 1_000L, WakeRules.SUSPENDED_MIN_MS);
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
            eq(w + "one <Request Short Audio Descriptor>, the stock codecs AC-3 DTS E-AC-3 TrueHD (05:A4:02:07:0A:0C)",
                    Arrays.asList(DISCOVERY_DONE_MS + " 05:A4:02:07:0A:0C"), sads(bus));
            eq(w + "the HB vendor rewrites the inputs' EDID twice, as on stock (ARC on, one SAD answer)", 2, edidRewrites);
        }
        eq("lamp-only standby exit: the app may still ask the soundbar (no framework restart)", true,
                WakeRules.appSystemAudioRequest(false));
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
     * a tester's report (HB beta27, 05:52-06:10 local): every CEC wake his Yandex module asked for came while the wake
     * setting was off for the sleep (the removed per-sleep guard: CecPolicy.suspendOtp with the night guard's old
     * default 01:00-07:00), and the projector refused each &lt;Text View On&gt; with &lt;Feature Abort&gt; 0D:04. Now
     * the setting is switched off only by a real power off (test/cecwake/run.sh holds CecPolicy to that) and the
     * switches alone decide, at every hour, as on stock: each of these would be a wake.
     */
    static void lr9meqzpReplay(String journal) throws IOException {
        List<String> lines = Files.readAllLines(Paths.get(journal), StandardCharsets.UTF_8);
        boolean wakeOff = false;
        int refusedOnUnit = 0, unexplained = 0, refusedNow = 0;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("#") || l.length() < 19) continue;
            if (l.contains("'tv_wake_on_one_touch_play' to '0'")) wakeOff = true;
            if (l.contains("'tv_wake_on_one_touch_play' to '1'")) wakeOff = false;
            if (!l.contains("[R]:<Text View On>")) continue;
            boolean refused = i + 1 < lines.size() && lines.get(i + 1).contains("[S]:<Feature Abort> 0B:00:0D:04");
            if (!refused) continue;                                         // the projector was already waking
            refusedOnUnit++;
            if (!wakeOff) unexplained++;
            if (WakeRules.wakeBlock(true, true) != null) refusedNow++;      // his switches: HDMI-CEC on, wake on
        }
        eq("LR-UB3SQB: refused <Text View On> found in the journal", true, refusedOnUnit >= 13);
        eq("LR-UB3SQB: every refusal came while the wake setting was off for the sleep", 0, unexplained);
        eq("LR-UB3SQB: with his switches on, none is refused now (no hour rule)", 0, refusedNow);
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
