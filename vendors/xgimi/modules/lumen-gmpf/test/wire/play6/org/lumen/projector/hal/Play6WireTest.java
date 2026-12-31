// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwParcel;
import android.os.Wire;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

/**
 * The clients of the Play 6 (IGmpf, and IGmpf2 behind the guard that asks which vendor it is) say to the vendor what they always said, byte for byte. P6Api
 * names every member as it was named when the session was recorded. Each is called with a fixed set of arguments and patterns of answers, once with the
 * calls of the vendor v1.7.116 and once with those of v1.1.67. Then sessions as the app has them: the boot, the guard, structs, calls that fail, and
 * the vendor calls back.
 */
final class Play6WireTest {
    static final String HASH_V1_7_116 = "6816d9efd3c7da9c522bfa05b090f7a0795081319ee20396d1343c81a6380157";
    static final String HASH_V1_1_67 = "fa2afea7cb29be93bba20d99a3d60adadbaebe32a9cfa14964b074c781910b37";
    static final String HASH_IBASE = "ec7fd79ed02dfa85bc499426adae3ebe23ef0524f3cd6957139324b83b18ca4c";
    private static final int[] INTS = {-201, -200, -1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 16, 17, 20, 25, 44, 50,
            100, 101, 160, 200, 201, 1080, 1920, 20000, 20001};
    private static final int[] FEW = {-1, 0, 1, 2, 5, 13, 50, 100, 160};

    private final Session now = new Session();

    @TestFactory
    Stream<DynamicTest> theVendorHearsWhatItAlwaysHeard() throws Exception {
        Session.loadModes();
        P6Api.init();
        now.call("connect", 0, () -> P6Api.call("g.connect(DeathRecipient,long)", P6Api.deathRecipient(), 7L));
        String[][] passes = {{"nui-off", HASH_V1_7_116, "v1.7.116"}, {"nui-on", HASH_V1_1_67, "v1.1.67"}};
        for (String[] p : passes) {
            if (p[0].equals("nui-on")) Wire.PROPS.put("sys.lumen.nui_fifo", "ready"); else Wire.PROPS.remove("sys.lumen.nui_fifo");
            now.heading("pass " + p[0] + " vendor " + p[2]);
            openGuard("identity " + p[2], p[1]);
            sweep();
        }
        Wire.PROPS.put("sys.lumen.nui_fifo", "ready");
        now.heading("scripted");
        scripted();
        return now.isAsRecorded("g0058.txt");
    }

    // ------------------------------------------------------------------ the sweep over every member
    private void sweep() {
        for (String key : P6Api.keys()) {
            if (key.startsWith("g.connect(") || key.endsWith(".dropConnection()")) continue;
            String[] types = types(key);
            int[] seeds = types.length == 0 ? new int[] {0, 1, 2, 3} : new int[] {0, 2};
            for (Object[] args : cases(types)) {
                for (int s : seeds) {
                    Wire.clock += 100_000;
                    now.call(key + show(args) + " s" + s, s, () -> P6Api.show(P6Api.call(key, args)));
                }
            }
        }
    }

    static String[] types(String key) {
        String inner = key.substring(key.indexOf('(') + 1, key.length() - 1);
        return inner.isEmpty() ? new String[0] : inner.split(",");
    }

    private static Object[] values(String t) {
        switch (t) {
            case "int": return Session.box(INTS);
            case "boolean": return new Object[] {false, true};
            case "long": return new Object[] {7L};
            case "float": return new Object[] {0f, 0.5f, 10f, 10.5f, 45f, 45.5f, -1f};
            case "String": return new Object[] {HASH_V1_7_116, HASH_V1_1_67, HASH_IBASE, "bad", null};
            default: return P6Api.values(t);
        }
    }

    private static List<Object[]> cases(String[] t) {
        Object[][] all = new Object[t.length][], few = new Object[t.length][];
        for (int i = 0; i < t.length; i++) {
            all[i] = values(t[i]);
            few[i] = t[i].equals("int") ? Session.box(FEW) : all[i];
        }
        return Session.cases(all, few, FEW, Play6WireTest::show);
    }

    // ------------------------------------------------------------------ scripted sessions
    private static Object[] r(Object... v) { return v; }

    private void step(String title, Object[] script, String key, Object... args) {
        Wire.clock += 50;
        now.call(title + " " + key + show(args), 0, () -> {
            for (Object x : script) Wire.SCRIPT.add(x);
            return P6Api.show(P6Api.call(key, args));
        });
    }

    /** The IBase getHashChain reply of IGmpf2: the hidl_vec header (2 elements), then the two hashes. */
    private static Object[] chain(String first) {
        byte[] vec = new byte[16];
        vec[8] = 2;
        byte[] data = new byte[64];
        System.arraycopy(Session.unhex(first), 0, data, 0, 32);
        System.arraycopy(Session.unhex(HASH_IBASE), 0, data, 32, 32);
        return r(vec, data);
    }

    private void openGuard(String title, String hash) {
        step(title, new Object[0], "g2.dropConnection()");
        step(title, chain(hash), "g2.verifyIdentity()");
    }

    /** A 326-byte 186 reply: mode 0, the four corners at their places of the 9 x 9 grid (row stride 36, from byte 2). */
    private static byte[] kst(int[][] corners, int extra) {
        byte[] b = new byte[326];
        int[][] rc = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int c = 0; c < 4; c++) {
            int off = 2 + rc[c][0] * 36 + rc[c][1] * 4;
            b[off] = (byte) corners[c][0];
            b[off + 1] = (byte) (corners[c][0] >> 8);
            b[off + 2] = (byte) corners[c][1];
            b[off + 3] = (byte) (corners[c][1] >> 8);
        }
        b[2 + 8] = (byte) extra;
        return b;
    }

    private void scripted() throws Exception {
        Wire.clock += 100_000;
        // the boot handshake in the order of BootHandshake, then the power-on UI ready of UiReady17
        step("handshake", r(), "g.setSystemUiReady()");
        step("handshake", r(true), "g.goToBootCompleted(int)", 0);
        step("handshake", r(), "g.setBootAnimFinished()");
        step("handshake", r(true), "g.goToBootCompleted(int)", 1);
        step("handshake", r(2), "g.getBootAnimState()");
        step("handshake", r(), "g.sendPowerOnUiReady()");
        // the identity guard: an unknown hash closes it for the connection, nothing is sent until a reconnect
        openGuard("guard unknown", HASH_IBASE);
        step("guard unknown", r(1), "g2.getGamma()");
        step("guard unknown", r(), "g2.isIdentityOpen()");
        step("guard unknown", r(1), "g2.verifyIdentity()");
        step("guard unreadable", r(), "g2.dropConnection()");
        byte[] bad = new byte[16];
        bad[8] = 9;
        step("guard unreadable", r(bad), "g2.verifyIdentity()");
        step("guard unreadable", r(1), "g2.setGamma(int)", 2);
        // a transport failure of the guard's own read leaves it unknown: the next call reconnects and reads again
        step("guard transport", r(), "g2.dropConnection()");
        Wire.failNext = true;
        step("guard transport", chain(HASH_V1_7_116), "g2.getGamma()");
        Object[] again = chain(HASH_V1_7_116);
        step("guard transport", r(again[0], again[1], 4), "g2.getGamma()");
        step("guard transport", r(), "g2.isIdentityOpen()");
        // IGmpf2 down: not available, nothing sent
        step("guard down", r(), "g2.dropConnection()");
        Wire.PROPS.put("down:xgimi.hardware.gmpf@1.0::IGmpf2", "1");
        step("guard down", r(), "g2.verifyIdentity()");
        step("guard down", r(), "g2.getGamma()");
        Wire.PROPS.remove("down:xgimi.hardware.gmpf@1.0::IGmpf2");
        // v1.1.67: the remapped codes and a method the old vendor does not have
        openGuard("guard v1.1.67", HASH_V1_1_67);
        step("guard v1.1.67", r(true), "g2.setGameModeState(boolean)", true);
        step("guard v1.1.67", r(1f), "g2.getPowerSupplyVoltage()");
        step("guard v1.1.67", r(true), "g2.getSmartAutofocus()");
        step("guard v1.1.67", r(), "g2.liveHashChain()");
        openGuard("guard v1.7.116", HASH_V1_7_116);
        // a failed IGmpf2 transaction drops the binder and the guard: the next call reconnects and checks again
        Wire.failNext = true;
        step("guard drop", r(1), "g2.getGamma()");
        Object[] c3 = chain(HASH_V1_7_116);
        step("guard drop", r(c3[0], c3[1], 3), "g2.getGamma()");
        // IGmpf transport errors: the binder stays
        Wire.failNext = true;
        step("error", r(1), "g.getLampLevel()");
        step("error", r(7), "g.getLampLevel()");
        step("error", r(), "g.isConnected()");
        // structs
        int[][] full = {{0, 0}, {1920, 0}, {1920, 1080}, {0, 1080}};
        step("struct", r(kst(full, 0)), "g.getKeystonePoints()");
        step("struct", r(kst(new int[][] {{0, 0}, {1921, 0}, {1920, 1080}, {0, 1080}}, 3)), "g.getKeystonePoints()");
        step("struct", r(new byte[12]), "g.getKeystonePoints()");
        step("struct", r(new byte[] {0, 15, 0, 0, 112, 8, 0, 0, 1, 1, 0, 0, 102, 23, 0, 0}), "g.getHdmiInfo()");
        step("struct", r(new byte[] {4, 6, 8, 0}), "g.getRgbLevels()");
        step("struct", r(0, Session.ints(-1, 1, -200, 200)), "g.getZoomStepRange()");
        step("struct", r(0, Session.ints(0, 5)), "g.getZoomStep()");
        step("struct", r(0, new byte[4]), "g.getZoomStep()");
        step("struct", r("feature_a;feature_b"), "g.getAllFeatureList()");
        step("struct", r(true, Session.ints(0, 1, 2)), "g2.getGameModeProp()");
        step("struct", r(false, Session.ints(0, 1, 2)), "g2.getGameModeProp()");
        step("struct", r(true, Session.floats(-10f, 10f, 0f, 0f)), "g2.getScreenRotation()");
        step("struct", r(true, Session.floats(-50f, 10f, 0f, 0f)), "g2.getScreenRotation()");
        step("struct", r(false, Session.floats(-10f, 10f, 0f, 0f)), "g2.getScreenRotation()");
        step("struct", r(true, Session.floats(-10f, 10f, 11f, 0f)), "g2.getScreenRotation()");
        step("struct", r(19.5f), "g2.getPowerSupplyVoltage()");
        step("struct", r(-12.5f), "g2.getStandVerticalAngle()");
        // the stock keystone reset (129 only after a 6)
        step("sequence", r(6, true), "g.resetKeystone()");
        step("sequence", r(5), "g.resetKeystone()");
        // every argument of the equalizer and the light levels at and beyond its bounds
        int[][] peq = {{1, -120, 50, 5}, {13, 60, 20000, 160}, {0, 0, 1000, 10}, {14, 0, 1000, 10}, {1, -121, 1000, 10},
                {1, 61, 1000, 10}, {1, 0, 49, 10}, {1, 0, 20001, 10}, {1, 0, 1000, 4}, {1, 0, 1000, 161}};
        for (int[] p : peq) step("peq", r(1), "g.setPeqBand(int,int,int,int)", p[0], p[1], p[2], p[3]);
        int[][] rgb = {{1, 1, 1}, {10, 10, 10}, {0, 5, 5}, {5, 11, 5}, {5, 5, 0}, {3, 7, 9}};
        for (int[] c : rgb) step("rgb", r(), "g.setRgbLevels(int,int,int)", c[0], c[1], c[2]);
        // the vendor calls our callbacks: an event, the IBase codes, a parse error
        callbacks();
    }

    private void callbacks() throws Exception {
        String[][] regs = {{"focus", "g.connectFocusManager(Play6FocusCallback)", "Play6FocusCallback"},
                {"power", "g.connectPowerManager(Play6PowerCallback)", "Play6PowerCallback"},
                {"music", "g.connectMusicPlayer(Play6MusicPlayerCallback)", "Play6MusicPlayerCallback"},
                {"tv", "g.setTvListener(TvEventSink)", "TvEventSink"},
                {"heat", "g.setTemperatureListener(TemperatureEventSink)", "TemperatureEventSink"}};
        for (String[] reg : regs) {
            Wire.lastBinder = null;
            step("callback " + reg[0], r(), reg[1], P6Api.values(reg[2])[0]);
            Object cb = Wire.lastBinder;
            if (cb == null) {
                now.line("! no " + reg[0] + " callback binder");
                continue;
            }
            java.lang.reflect.Method on = cb.getClass().getMethod("onTransact", int.class, HwParcel.class, HwParcel.class, int.class);
            on.setAccessible(true);
            int[] codes = {1, 0x0f43484e, 0x0f445343, 0x0f504e47, 0x0f485348, 0x0f524546, 0x0f444247, 0x0f494e54, 0x0f535953, 99};
            for (int code : codes) {
                for (int parse = 0; parse < 2; parse++) {
                    final int bad = parse;
                    now.call("callback " + reg[0] + " onTransact " + code + (bad == 1 ? " parse error" : ""), 0, () -> {
                        if (bad == 0) {
                            Wire.SCRIPT.add(5);
                            Wire.SCRIPT.add(reg[0].equals("music") ? 82 : "value");
                            Wire.SCRIPT.add(reg[0].equals("music") ? 1 : "value");
                        } else {
                            Wire.SCRIPT.add("not an int");
                        }
                        on.invoke(cb, code, new HwParcel(), new HwParcel(), 0);
                        return null;
                    });
                }
            }
        }
    }

    static String show(Object[] a) {
        StringBuilder s = new StringBuilder("(");
        for (int i = 0; i < a.length; i++) s.append(i == 0 ? "" : ",").append(a[i] == null ? "null" : P6Api.show(a[i]));
        return s.append(')').toString();
    }
}
