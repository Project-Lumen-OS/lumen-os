// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package parity;

import android.content.Context;

import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.cec.CecSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The vendor's own "turn on with an HDMI device" flag (lumen-cec CecWakeFlag through CecSettings), against the stock
 * facts it is built from:
 * <ul>
 *   <li>Stock writers (newsettings SignalRepository, Z9X 6.15.62 :894-919, HB G0130 :896-921, G0148 :1024-1050, Play 6
 *       1.8.127 :902-922): setDeviceAutoStart(z) = setCecWakeUp(z) + both framework halves (z on also HDMI-CEC on),
 *       setCEC(false) = setCecWakeUp(false) + both halves off, setCEC(true) writes no flag; the row shows
 *       getCecWakeUpState. newsettings writes nothing at a start; the vendor TV service writes its stored value at
 *       every start (libxgimi Msrv_Tv_Control::init -> Device_HdmiInput::setCecWakeUp, G0082, RS 20 1.6.52, G0130), and
 *       the setters store it first (Msrv_Tv_Control::setCecWakeUp: database, then the device), with no compare.</li>
 *   <li>The gate: every vendor HDMI-CEC HAL returns before the framework callback for opcode 0x36 while the flag is
 *       off (HB xgimi_hdmi_cec.mt5873.so gmTvEvent @0x14590, Play 6 hdmi_cec.mt5889.so gmTvEvent, Z9X / X50
 *       cec-service.xgimi "CEC_MESSAGE_STANDBY, wake up state false, return"), and reads the flag for every frame.</li>
 *   <li>The PM wake: libporting PlatformSys::setCecWakeUp sets bit 11 of the PM wakeup config (MI_PM_GetAttr 3,
 *       MI_PM_SetAttr 0x101) at the call; PlatformSys::suspend, PlatformCec::suspend and XGIMISys::GoToShutdown do
 *       not touch it, and stock's power off (PowerManagerService getShutdownMode 1: shutdownOrRebootInternal) has no
 *       CEC step: with the flag on a powered-off unit keeps the CEC wake armed.</li>
 * </ul>
 * Args: the LR-ETTRBV replay lines (lr_ettrbv_standby.txt), the LR-9MEQZP CEC journal (cecwake/lr_9meqzp_wake.txt).
 */
public final class WakeFlagTest {
    private static int pass, fail;

    public static void main(String[] a) throws IOException {
        rules();
        settings();
        startHoldRelease();
        if (a.length > 0) replay(a[0], a.length > 1 ? a[1] : null);
        powerOff();
        System.out.println("cec wake flag: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ the plain rule

    /** A vendor flag in memory: its value, its PM CEC wake bit (set by every write, libporting), every call. */
    static final class Fake implements CecWakeFlag.Vendor {
        Boolean flag;               // null = the call fails
        boolean pmCec;
        boolean failWrite;
        final List<String> calls = new ArrayList<>();

        Fake(Boolean flag) {
            this.flag = flag;
            pmCec = Boolean.TRUE.equals(flag);
        }

        @Override public boolean read() throws Exception {
            calls.add("read");
            if (flag == null) throw new Exception("not connected");
            return flag;
        }

        @Override public void write(boolean on) throws Exception {
            calls.add("write " + on);
            if (failWrite || flag == null) throw new Exception("not connected");
            flag = on;
            pmCec = on;                         // PlatformSys::setCecWakeUp: bit 11 of the PM wakeup config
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

    static void rules() {
        eq("rows on, on: flag on", true, CecWakeFlag.wanted(true, true));
        eq("HDMI-CEC off: flag off (stock setCEC(false))", false, CecWakeFlag.wanted(false, true));
        eq("turn on with a device off: flag off (stock setDeviceAutoStart(false))", false, CecWakeFlag.wanted(true, false));
        eq("both off: flag off", false, CecWakeFlag.wanted(false, false));

        List<String> log = new ArrayList<>();
        eq("no vendor flag (X50 driver writes it itself): nothing", false, CecWakeFlag.follow(null, true, true, "x", log));
        Fake f = new Fake(false);
        eq("a row unknown: no write", false, CecWakeFlag.follow(f, null, true, "x", log));
        eq("a row unknown: no call at all", "[]", f.calls.toString());
        boolean guessed;
        try {
            guessed = CecWakeFlag.follow(f, true, null, "x", log);
        } catch (RuntimeException e) {
            guessed = true;
        }
        eq("the wake row unknown: no write", false, guessed);
        eq("the wake row unknown: no call at all", "[]", f.calls.toString());
        eq("follow writes the rows' value", true, CecWakeFlag.follow(f, true, true, "x", log));
        eq("follow writes without a read (stock writes unconditionally)", "[write true]", f.calls.toString());
        f.failWrite = true;
        eq("a failed write is reported", false, CecWakeFlag.follow(f, true, false, "x", log));
        eq("the log names the failure", true, log.get(log.size() - 1).contains("FAILED"));

        Fake v = new Fake(false);
        Marks m = new Marks();
        log.clear();
        eq("start: written", true, CecWakeFlag.atStart(v, m, true, true, "start", log));
        eq("start: the evleo unit's off flag is on now", Boolean.TRUE, v.flag);
        eq("start: written without a read (the stock TV service writes its value unconditionally)", "[write true]",
                v.calls.toString());
        eq("start: logged with its reason", true, log.get(0).contains("(start)"));
        v.calls.clear();
        eq("every start writes the rows' value again (a row changed elsewhere follows)", true,
                CecWakeFlag.atStart(v, m, true, false, "start", log) && Boolean.FALSE.equals(v.flag));
        eq("every start: one write, no read", "[write false]", v.calls.toString());

        Fake down = new Fake(null);
        Marks m2 = new Marks();
        eq("start: HAL not connected, not done (the caller retries)", false, CecWakeFlag.atStart(down, m2, true, true, "start", log));
        down.flag = false;
        eq("start: done at the retry", true, CecWakeFlag.atStart(down, m2, true, true, "start", log) && Boolean.TRUE.equals(down.flag));
        eq("start: rows unknown, nothing written", false, CecWakeFlag.atStart(new Fake(false), new Marks(), null, true, "start", log));
        eq("start: no vendor flag, nothing", false, CecWakeFlag.atStart(null, new Marks(), true, true, "start", log));

        Fake p = new Fake(true);
        Marks pm = new Marks();
        eq("power off: written off", true, CecWakeFlag.holdOff(p, pm, log));
        eq("power off: flag off", Boolean.FALSE, p.flag);
        eq("power off: held", true, pm.held);
        Fake ph = new Fake(true);
        Marks phm = new Marks();
        CecWakeFlag.holdOff(ph, phm, log);
        eq("held: the start puts the rows' value back and clears the mark", true,
                CecWakeFlag.atStart(ph, phm, true, true, "start", log) && Boolean.TRUE.equals(ph.flag) && !phm.held);
        eq("release: rows' value back", true, CecWakeFlag.release(p, pm, true, true, log));
        eq("release: flag on", Boolean.TRUE, p.flag);
        eq("release: mark cleared", false, pm.held);
        eq("release without a hold: nothing", false, CecWakeFlag.release(p, pm, true, false, log));
        Fake pf = new Fake(true);
        pf.failWrite = true;
        Marks pfm = new Marks();
        CecWakeFlag.holdOff(pf, pfm, log);
        eq("power off with the write failing: still held (the start writes the rows' value)", true, pfm.held);
        pf.failWrite = false;
        eq("release after a failed hold write", true, CecWakeFlag.release(pf, pfm, true, false, log) && !pfm.held
                && Boolean.FALSE.equals(pf.flag));
        Fake rf = new Fake(true);
        Marks rfm = new Marks();
        rfm.held = true;
        rf.failWrite = true;
        eq("release failed: the mark stays for the next start", true, !CecWakeFlag.release(rf, rfm, true, true, log) && rfm.held);

        // a family whose page owns the flag (the X50 line): the value before the power off comes back, not the rows'
        Fake k = new Fake(true);
        Marks km = new Marks();
        eq("page family, power off: written off", true, CecWakeFlag.holdOffKeeping(k, km, log) && Boolean.FALSE.equals(k.flag));
        eq("page family, power off: the value before is kept", Boolean.TRUE, km.kept);
        eq("page family, power off: read first, then off", "[read, write false]", k.calls.toString());
        eq("page family, a second shutdown broadcast keeps the first value", true,
                CecWakeFlag.holdOffKeeping(k, km, log) && Boolean.TRUE.equals(km.kept));
        eq("page family, release: the kept value back (rows ignored)", true, CecWakeFlag.releaseKept(k, km, false, false, log)
                && Boolean.TRUE.equals(k.flag));
        eq("page family, release: marks cleared", true, !km.held && km.kept == null);
        eq("page family, release without a hold: nothing", false, CecWakeFlag.releaseKept(k, km, true, true, log));
        Fake ks = new Fake(false);
        Marks ksm = new Marks();
        ksm.kept = true;   // a stop between the two marks of a release: held cleared, kept not yet
        eq("page family, a kept value without a hold: nothing written", true,
                !CecWakeFlag.releaseKept(ks, ksm, true, true, log) && ks.calls.isEmpty());
        Fake ko = new Fake(false);
        Marks kom = new Marks();
        CecWakeFlag.holdOffKeeping(ko, kom, log);
        eq("page family, the user's off survives a power off (the rows on)", true,
                CecWakeFlag.releaseKept(ko, kom, true, true, log) && Boolean.FALSE.equals(ko.flag));
        Fake ku = new Fake(null);
        Marks kum = new Marks();
        CecWakeFlag.holdOffKeeping(ku, kum, log);
        eq("page family, HAL down at the power off: held, value unknown", true, kum.held && kum.kept == null);
        ku.flag = false;
        eq("page family, value unknown: the framework switches decide", true, CecWakeFlag.releaseKept(ku, kum, true, true, log)
                && Boolean.TRUE.equals(ku.flag) && !kum.held);
        Fake kf = new Fake(true);
        Marks kfm = new Marks();
        CecWakeFlag.holdOffKeeping(kf, kfm, log);
        kf.failWrite = true;
        eq("page family, release failed: marks stay for the next try", true,
                !CecWakeFlag.releaseKept(kf, kfm, true, true, log) && kfm.held && Boolean.TRUE.equals(kfm.kept));
    }

    // ------------------------------------------------------------------ CecSettings: the rows write the flag

    /** The flag in World.hal (the parity world's vendor HAL), as the page's stub policy registers it. */
    static final CecWakeFlag.Vendor HAL = new CecWakeFlag.Vendor() {
        @Override public boolean read() throws Exception {
            Boolean v = World.halCall("getCecWakeUpState", null);
            if (v == null) throw new Exception("getCecWakeUpState failed");
            return v;
        }

        @Override public void write(boolean on) throws Exception {
            if (World.halCall("setCecWakeUp", on) == null) throw new Exception("setCecWakeUp failed");
            World.hal.put("getCecWakeUpState", on);
        }
    };

    static Context world(int cec, int wake, Boolean flag) {
        World.reset();
        World.hdmi.cec = cec;
        World.hdmi.wake = wake;
        World.hal.put("getCecWakeUpState", flag);
        CecSettings.useVendorWake(HAL);
        return new Context();
    }

    static List<String> halEvents() {
        List<String> out = new ArrayList<>();
        for (String e : World.EVENTS) if (e.contains("hal.set")) out.add(e.substring(e.indexOf("hal.")));
        return out;
    }

    static void settings() {
        Context c = world(1, 0, false);
        CecSettings.useVendorWake(null);
        CecSettings.setWake(c, true);
        CecSettings.setMaster(c, false);
        eq("no vendor flag registered (X50 family): the rows write no flag", "[]", halEvents().toString());
        eq("no vendor flag registered: the start is done at once (nothing to retry)", true,
                CecSettings.startVendorWake(c, "start"));

        c = world(1, 0, false);
        CecSettings.setWake(c, true);
        eq("turn on with a device on (HDMI-CEC on): setCecWakeUp(true)", "[hal.setCecWakeUp(true)]", halEvents().toString());
        c = world(1, 1, true);
        CecSettings.setWake(c, false);
        eq("turn on with a device off: setCecWakeUp(false)", "[hal.setCecWakeUp(false)]", halEvents().toString());
        c = world(1, 1, true);
        CecSettings.setMaster(c, false);
        eq("HDMI-CEC off: setCecWakeUp(false) (stock setCEC(false))", "[hal.setCecWakeUp(false)]", halEvents().toString());
        CecSettings.setMaster(c, true);
        eq("HDMI-CEC on again, the greyed wake row kept on: the flag back on",
                "[hal.setCecWakeUp(false), hal.setCecWakeUp(true)]", halEvents().toString());
        c = world(1, 0, false);
        CecSettings.setMaster(c, false);
        CecSettings.setMaster(c, true);
        eq("HDMI-CEC on again, wake row off: the flag stays off",
                "[hal.setCecWakeUp(false), hal.setCecWakeUp(false)]", halEvents().toString());
        c = world(1, 1, true);
        World.hdmiSetThrows.add("setTvWakeOnOneTouchPlay");
        CecSettings.setWake(c, false);
        eq("the framework refused the row: no flag write (the row still shows on)", "[]", halEvents().toString());
        c = world(1, 1, true);
        CecSettings.setSendStandby(c, false);
        eq("another row (turn devices off with the projector): no flag write", "[]", halEvents().toString());
        c = world(1, 1, true);
        World.hal.put("setCecWakeUp", null);
        eq("a failed flag write does not fail the row", true, CecSettings.setWake(c, true));
    }

    static void startHoldRelease() {
        // evleo790: CEC on, wake on (owner default), the vendor flag off (beta31 never wrote it)
        Context c = world(1, 1, false);
        eq("first start: done", true, CecSettings.startVendorWake(c, "start"));
        eq("first start: the flag gets the rows' value", Boolean.TRUE, World.hal.get("getCecWakeUpState"));
        CecSettings.startVendorWake(c, "start");
        eq("second start: written again (as the stock TV service at its start)",
                "[hal.setCecWakeUp(true), hal.setCecWakeUp(true)]", halEvents().toString());
        CecSettings.setWake(c, false);
        CecSettings.startVendorWake(c, "start");
        eq("the user's later off survives a restart", Boolean.FALSE, World.hal.get("getCecWakeUpState"));
        c = world(1, 1, false);
        World.hdmi.wake = 0;            // the wake switch changed in the framework's own settings, not on this page
        CecSettings.startVendorWake(c, "start");
        eq("a switch changed elsewhere: the next start brings the flag in line", Boolean.FALSE,
                World.hal.get("getCecWakeUpState"));

        c = world(1, 1, false);
        World.hal.put("setCecWakeUp", null);
        eq("HAL not there at the start: not done", false, CecSettings.startVendorWake(c, "start"));
        World.hal.remove("setCecWakeUp");
        eq("HAL there at the retry: done", true, CecSettings.startVendorWake(c, "start"));
        eq("HAL not there at the first start: written at the retry", Boolean.TRUE, World.hal.get("getCecWakeUpState"));

        c = world(1, 1, true);
        CecSettings.holdVendorWakeOff(c);
        eq("power off: flag off", Boolean.FALSE, World.hal.get("getCecWakeUpState"));
        eq("power off: held", true, CecSettings.vendorWakeHeld(c));
        CecSettings.startVendorWake(c, "start");
        eq("next start: flag back on", Boolean.TRUE, World.hal.get("getCecWakeUpState"));
        eq("next start: released", false, CecSettings.vendorWakeHeld(c));
        CecSettings.releaseVendorWake(c);
        eq("release only once", "[hal.setCecWakeUp(false), hal.setCecWakeUp(true)]",
                halEvents().toString());

        c = world(0, 1, true);
        CecSettings.startVendorWake(c, "start");
        eq("HDMI-CEC off at the start: flag off", Boolean.FALSE, World.hal.get("getCecWakeUpState"));

        // the X50 line: its page writes the flag (stock sequences), CecSettings only holds it over a power off
        c = page(1, 1, false);
        CecSettings.setWake(c, true);
        CecSettings.setMaster(c, false);
        CecSettings.setMaster(c, true);
        eq("page family, a start without a power off: done", true, CecSettings.startVendorWake(c, "start"));
        eq("page family: the switches and the start write no flag", "[]", halEvents().toString());
        eq("page family: nothing held at a start without a power off", false, CecSettings.vendorWakeHeld(c)
                || CecSettings.releaseVendorWake(c));
        c = page(1, 0, true);
        CecSettings.holdVendorWakeOff(c);
        eq("page family, power off: flag off", Boolean.FALSE, World.hal.get("getCecWakeUpState"));
        eq("page family, power off: held", true, CecSettings.vendorWakeHeld(c));
        eq("page family, next start: the value before back (not the framework's off row)", true,
                CecSettings.releaseVendorWake(c) && Boolean.TRUE.equals(World.hal.get("getCecWakeUpState")));
        eq("page family: released", false, CecSettings.vendorWakeHeld(c));
        c = page(1, 1, false);
        CecSettings.holdVendorWakeOff(c);
        CecSettings.startVendorWake(c, "start");
        eq("page family: the user's off stays off over a power off", "[hal.setCecWakeUp(false), hal.setCecWakeUp(false)]",
                halEvents().toString());
    }

    /** The parity world with the flag registered the X50 way (the page driver owns it). */
    static Context page(int cec, int wake, Boolean flag) {
        Context c = world(cec, wake, flag);
        CecSettings.usePageVendorWake(HAL);
        return c;
    }

    // ------------------------------------------------------------------ replay of LR-ETTRBV and LR-9MEQZP

    static final Pattern RX = Pattern.compile("^(\\S+ \\S+) .*CEC_HAL : gmtv callback: RX_CEC_MSG, info is size:\\d+,"
            + "initiator:(\\d+),destination:(\\d+),opcode:(\\d+)");
    static final Pattern FW = Pattern.compile("^(\\S+ \\S+) .*HDMI    : \\[R\\]:<([^>]+)> ([0-9A-F]{2}):([0-9A-F]{2})");

    /** The vendor gate (every family's CEC HAL): a received frame reaches the framework unless it is a Standby
     *  (0x36) while the vendor flag is off. Returns the framework's [R] line, null = dropped. */
    static String gate(int initiator, int dest, int opcode, boolean flag) {
        if (opcode == 0x36 && !flag) return null;
        return String.format("%X%X:%02X", initiator, dest, opcode);
    }

    static void replay(String path, String journal) throws IOException {
        List<String> lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
        List<int[]> rx = new ArrayList<>();
        List<String> fwSeen = new ArrayList<>();
        int reads = 0;
        for (String l : lines) {
            if (l.startsWith("#")) continue;
            Matcher m = RX.matcher(l);
            if (m.find()) rx.add(new int[] {Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))});
            Matcher f = FW.matcher(l);
            if (f.find()) fwSeen.add(f.group(3) + ":" + f.group(4));
            if (l.contains("CALLJUDGE [getCecWakeUpState:800] in")) reads++;
        }
        eq("replay: the vendor reads its flag once per received frame", rx.size(), reads);
        int standbys = 0;
        for (int[] r : rx) if (r[2] == 0x36) standbys++;
        eq("replay: two <Standby> from the module (14:07:23.580, 14:14:01.052)", 2, standbys);

        // beta31 as recorded: the flag off on the unit (no Lumen writer on the HB): the gate model gives the log
        List<String> fwOff = new ArrayList<>();
        for (int[] r : rx) { String o = gate(r[0], r[1], r[2], false); if (o != null) fwOff.add(o); }
        eq("replay, flag off (beta31): the model gives exactly the framework frames of the log", fwSeen.toString(), fwOff.toString());

        // this build: every start writes the rows' value (evleo's CEC on, wake on)
        Context c = world(1, 1, false);
        CecSettings.startVendorWake(c, "start");
        boolean flag = Boolean.TRUE.equals(World.hal.get("getCecWakeUpState"));
        List<String> fwOn = new ArrayList<>();
        for (int[] r : rx) { String o = gate(r[0], r[1], r[2], flag); if (o != null) fwOn.add(o); }
        int got = 0;
        for (String o : fwOn) if (o.equals("B0:36")) got++;
        eq("replay, this build: both <Standby> B0:36 reach the framework (patch 0002: any device -> sleep)", 2, got);
        eq("replay, this build: every other frame unchanged", fwSeen.size() + 2, fwOn.size());

        // the user switched the row off: stock drops the Standby again (on stock "Alice, turn off" works exactly
        // when the row is on)
        CecSettings.setWake(c, false);
        boolean off = Boolean.TRUE.equals(World.hal.get("getCecWakeUpState"));
        int gotOff = 0;
        for (int[] r : rx) if ("B0:36".equals(gate(r[0], r[1], r[2], off))) gotOff++;
        eq("replay, row off: the Standby is dropped, as on stock", 0, gotOff);

        if (journal != null) {
            // LR-9MEQZP (beta27, 11-27): the framework got the module's Standby, so the gate was open then (the flag
            // was on), and the projector slept: the same frame, the flag the only difference
            int seen = 0;
            for (String l : Files.readAllLines(Paths.get(journal), StandardCharsets.UTF_8)) {
                if (l.contains("[R]:<Standby> B0:36")) seen++;
            }
            eq("LR-9MEQZP: the framework got <Standby> B0:36 while the flag was on", true, seen > 0);
        }
    }

    // ------------------------------------------------------------------ power off blocks a CEC cold start

    static void powerOff() {
        // the vendor PM bit follows every flag write (PlatformSys::setCecWakeUp); nothing of the vendor's sleep or
        // shutdown path clears it, so a power off with the flag on keeps the CEC wake armed (stock power off too)
        Fake stock = new Fake(true);
        eq("stock power off with the row on: the PM CEC wake stays armed", true, stock.pmCec);
        Fake v = new Fake(false);
        Marks m = new Marks();
        List<String> log = new ArrayList<>();
        CecWakeFlag.atStart(v, m, true, true, "start", log);
        eq("this build, rows on: PM CEC wake armed while on (STR wake by HDMI-CEC as stock)", true, v.pmCec);
        CecWakeFlag.holdOff(v, m, log);
        eq("Lumen power off (ACTION_SHUTDOWN): PM CEC wake off -> no CEC cold start (Q13)", false, v.pmCec);
        CecWakeFlag.atStart(v, m, true, true, "start", log);
        eq("the next start: PM CEC wake back with the rows", true, v.pmCec && !m.held);

        // the X50 line (its page writes the flag as stock): the same hold
        Fake x = new Fake(true);
        Marks xm = new Marks();
        CecWakeFlag.holdOffKeeping(x, xm, log);
        eq("X50 line power off: PM CEC wake off -> no CEC cold start (Q13)", false, x.pmCec);
        CecWakeFlag.releaseKept(x, xm, null, null, log);
        eq("X50 line, the next start: PM CEC wake back as before", true, x.pmCec);
    }

    static void eq(String what, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }
}
