// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host checks of the X50 family's HDMI-CEC page (cec-core): the stock sequences of CecSequences (newsettings
 * signal/SignalRepository setCEC / setDeviceAutoStart / isDeviceAutoStart) over a fake vendor and framework, the
 * X50Cec driver's rows, the page in X50MenuPages and the profiles of every X50 family model.
 *   java org.lumen.x50.projector.CecRowsTest GSI_DIR
 */
public final class CecRowsTest {
    private static final Check CHECK = new Check("CecRowsTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    /** The vendor (TV 52 / 53) and the framework in one log, in call order. */
    static final class Fake implements CecHal, CecSequences.Framework {
        final List<String> log = HalTrace.list();
        boolean wake, cec, standby, wakeOnPlay;
        /** the vendor call fails (binder gone, refused by the guard) */
        boolean halThrows;
        /** the vendor answers false to a set (stock ignores that answer) */
        boolean halSaysFalse;
        /** this framework write fails */
        String fwFails = "";
        /** the framework reads answer null (no CEC service) */
        boolean fwUnknown;

        @Override public boolean cecWakeUp() throws Exception {
            log.add("53");
            if (halThrows) throw new Exception("53");
            return wake;
        }

        @Override public boolean cecWakeUpSet(boolean on) throws Exception {
            log.add("52(" + on + ")");
            if (halThrows) throw new Exception("52");
            wake = on;
            return !halSaysFalse;
        }

        @Override public boolean cecSet(boolean on) {
            log.add("cec(" + on + ")");
            if (fwFails.equals("cec")) return false;
            cec = on;
            return true;
        }

        @Override public boolean sendStandbySet(boolean on) {
            log.add("standby(" + on + ")");
            if (fwFails.equals("standby")) return false;
            standby = on;
            return true;
        }

        @Override public boolean wakeOnPlaySet(boolean on) {
            log.add("wakeOnPlay(" + on + ")");
            if (fwFails.equals("wakeOnPlay")) return false;
            wakeOnPlay = on;
            return true;
        }
    }

    static final String[] DEVICES = FamilyModels.DEVICES;

    public static void main(String[] a) throws Exception {
        sequences();
        failures();
        stockReadNoStartWrite();
        statics(new File(a[0]));
        profiles(new File(a[0]));
        CHECK.done();
    }

    static void sequences() {
        Fake f = new Fake();
        ok("CEC control on: setCEC(true) = HDMI-CEC on only", CecSequences.master(f, f, true)
                && f.log.equals(List.of("cec(true)")));
        f.log.clear();
        ok("CEC control off: setCEC(false) = HDMI-CEC off, 52(false), send standby off, wake on play off, in stock order",
                CecSequences.master(f, f, false)
                && f.log.equals(List.of("cec(false)", "52(false)", "standby(false)", "wakeOnPlay(false)")));
        f.log.clear();
        ok("turn on with a device on: setDeviceAutoStart(true) = 52(true), send standby on, wake on play on, HDMI-CEC on",
                CecSequences.wake(f, f, true)
                && f.log.equals(List.of("52(true)", "standby(true)", "wakeOnPlay(true)", "cec(true)")));
        ok("... and the three values are on", f.wake && f.standby && f.wakeOnPlay && f.cec);
        f.log.clear();
        ok("turn on with a device off: 52(false), send standby off, wake on play off, HDMI-CEC left on",
                CecSequences.wake(f, f, false)
                && f.log.equals(List.of("52(false)", "standby(false)", "wakeOnPlay(false)")) && f.cec);
        f.log.clear();
        f.wake = true;
        ok("the switch reads TV 53 only", Boolean.TRUE.equals(CecSequences.wakeRead(f)) && f.log.equals(List.of("53")));
        f.log.clear();
        org.lumen.cec.CecWakeFlag.Vendor v = CecSequences.vendor(f);
        boolean read;
        try {
            read = v.read();
            v.write(false);
        } catch (Exception e) {
            read = false;
        }
        ok("the power-off hold's flag: read = 53, write = 52, nothing else", read && !f.wake
                && f.log.equals(List.of("53", "52(false)")));
    }

    static void failures() {
        Fake f = new Fake();
        f.halThrows = true;
        ok("a failed 52 fails the switch but every framework step is still sent (stock simpleCatch)",
                !CecSequences.wake(f, f, true)
                && f.log.equals(List.of("52(true)", "standby(true)", "wakeOnPlay(true)", "cec(true)")));
        f.log.clear();
        ok("a failed 52 fails CEC off, the rest still sent", !CecSequences.master(f, f, false)
                && f.log.equals(List.of("cec(false)", "52(false)", "standby(false)", "wakeOnPlay(false)")));
        f.log.clear();
        ok("a failed 53 = unknown (null), not off", CecSequences.wakeRead(f) == null);
        f = new Fake();
        f.halSaysFalse = true;
        ok("52's boolean is not a result (stock ignores it, 53 is read back)", CecSequences.wake(f, f, true));
        for (String step : new String[]{"cec", "standby", "wakeOnPlay"}) {
            f = new Fake();
            f.fwFails = step;
            boolean on = CecSequences.wake(f, f, true);
            ok("a failed framework " + step + " fails the switch, all four steps sent", !on && f.log.size() == 4);
        }
        f = new Fake();
        f.fwFails = "cec";
        ok("a failed HDMI-CEC write fails CEC on", !CecSequences.master(f, f, true));
    }

    /**
     * Stock (newsettings SignalRepository of dianapro, dianamax, athena35ultramax; XgimiService GimiCommonService):
     * the switch shows TV 53 only (isDeviceAutoStart) and nothing writes the framework halves outside the two setters,
     * not at a start either. a tester's X50 (2026-11-26 13:52) showed TV 53 on with both framework halves 0: the same state
     * a stock unit has out of the box. The old start sync rewrote tv_send_standby_on_sleep to 1 at every start, after
     * the maintainer's one-time stock 0 (cec_defaults.tsv stock_again).
     */
    static void stockReadNoStartWrite() {
        Fake f = new Fake();
        f.wake = true;
        ok("TV 53 on, both framework halves off: the switch shows on, as stock", Boolean.TRUE.equals(CecSequences.wakeRead(f)));
        ok("... and nothing is written by the read", f.log.equals(List.of("53")) && !f.standby && !f.wakeOnPlay && !f.cec);
        f = new Fake();
        f.standby = true;
        f.wakeOnPlay = true;
        ok("TV 53 off, framework on: the switch shows off, as stock", Boolean.FALSE.equals(CecSequences.wakeRead(f)));
        f = new Fake();
        f.halThrows = true;
        ok("TV 53 unreadable: unknown", CecSequences.wakeRead(f) == null);
    }

    static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static void statics(File gsi) throws Exception {
        File src = new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector");
        String drv = read(new File(src, "X50Cec.java"));
        ok("X50Cec: the stock page's three rows and their tips, in stock order", drv.contains(
                "EnumSet.of(CecRow.MASTER, CecRow.MASTER_NOTE, CecRow.WAKE, CecRow.WAKE_NOTE,\n            CecRow.SWITCH)"));
        ok("X50Cec: no row greys out with HDMI-CEC off (stock)", drv.contains("public boolean rowsNeedMaster() { return false; }"));
        ok("X50Cec: the two power rows through the stock sequences", drv.contains("return CecSequences.master(hal, framework(c), on);")
                && drv.contains("return CecSequences.wake(hal, framework(c), on);")
                && drv.contains("return CecSequences.wakeRead(hal);"));
        String app = read(new File(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java"));
        ok("no framework CEC write at a start (stock): no start sync in the driver, the sequences or the App",
                !drv.contains("sync") && !read(new File(src, "CecSequences.java")).contains("static boolean sync(")
                && !app.contains("syncAtStart") && app.contains("CecStockDefaults.applyOnce(this)"));
        ok("X50Cec: HDMI-CEC read from the framework as stock SignalManager.isCecSwitch", drv.contains("return CecSettings.masterOn(c);"));
        ok("X50Cec: the framework half on HdmiControlManager (lumen-cec CecSettings)",
                drv.contains("@Override public boolean cecSet(boolean on) { return CecSettings.setMaster(c, on); }")
                && drv.contains("@Override public boolean sendStandbySet(boolean on) { return CecSettings.setSendStandby(c, on); }")
                && drv.contains("@Override public boolean wakeOnPlaySet(boolean on) { return CecSettings.setWake(c, on); }"));
        String pages = read(new File(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50MenuPages.java"));
        ok("X50MenuPages: settings.cec = the shared page over X50Cec on the menu's HAL thread",
                pages.contains("case SETTINGS_CEC: return cec(menu);") && pages.contains("new X50Cec(X50Menu.halThread())"));
        String gmpf = read(new File(src, "Gmpf.java"));
        ok("Gmpf: 53 / 52 with their calls", gmpf.contains("return call(GmpfCall.GET_CEC_WAKE_UP_STATE, null, Parcel::readBoolean);")
                && gmpf.contains("return call(GmpfCall.SET_CEC_WAKE_UP, p -> p.writeBoolean(on), Parcel::readBoolean);"));
        // the sender of 52 is Gmpf (its Call), the only caller CecSequences; the enum row (GmpfCall) and the code
        // (HalCodes) only name it
        List<String> senders = new ArrayList<>(), propWriters = new ArrayList<>();
        for (File f : src.listFiles()) {
            String t = read(f);
            if (t.contains("\"persist.vendor.xgimi.onetouchplay")) propWriters.add(f.getName());
            boolean sends = t.contains("GmpfCall.SET_CEC_WAKE_UP") || t.contains("cecWakeUpSet(");
            if (sends && !Arrays.asList("CecSequences.java", "Gmpf.java", "CecHal.java").contains(f.getName())) {
                senders.add(f.getName());
            }
        }
        ok("52 is sent only through CecSequences (Gmpf, CecHal): " + senders, senders.isEmpty());
        ok("the stock XRMService one-touch-play property is not written (no reader on a Lumen image): " + propWriters,
                propWriters.isEmpty());
        String allowed = read(new File(gsi, "devices/g0111/research/allowed_lumenprojector.tsv"));
        ok("allow list: 52 / 53 with their ranges", allowed.contains("GmTvManager\t52\tsetCecWakeUp\tboolean(boolean)\targs:0..1\t")
                && allowed.contains("GmTvManager\t53\tgetCecWakeUpState\tboolean()\targs:-\t"));
    }

    static void profiles(File gsi) throws Exception {
        for (String c : DEVICES) {
            MenuProfile p = Mt9681FeaturesTest.profile(gsi, c);
            ok(c + ": settings.cec listed", p.has(FeatureId.SETTINGS_CEC));
            String recipe = Check.recipe(gsi, c, "LumenProjector");
            ok(c + ": the recipe has the lumen-cec module", recipe.contains("\nmodule    lumen-cec\n"));
        }
    }
}
