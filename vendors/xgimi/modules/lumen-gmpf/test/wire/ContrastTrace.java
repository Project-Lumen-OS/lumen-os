// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Wire;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.picture.ContrastFields;
import org.lumen.projector.picture.ContrastModes;
import org.lumen.projector.picture.PictureModes;

import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The wire trace of the option Same contrast and DBLE everywhere on one gmpf projector: the family's real clients over
 * the recording stubs, the one table (picture/ContrastFields), the family's picture mode rule (picture/ContrastModes)
 * and the one engine (org.lumen.aipq.PictureHold), against a vendor with state that keeps each setting per key
 * input-mode-videotype as the stock one does (xgimipq.db settings_field_info row 5 on the Z9X and the HB, libxgimi
 * per input on the Play 6): a picture mode, signal or input change loads that key's value (the one stored there, else
 * the key's default). First the calls of each setting as the clients send them (interface and code: the stock
 * getter and setter), then the scenarios: off = stock (no call), the option on, the user's rows, a picture mode
 * change, SDR to HDR10, HDR10 to Dolby Vision (left to the vendor), an input change, the family's refused mode, a
 * vendor move of dynamic black, the option off. Then the option Turn off DBLE in 3D (org.lumen.aipq.ThreeDBlack) next
 * to it, where the projector has the 3D calls: 3D on and off with it off (stock), with both on (DBLE off with its row's
 * setter, the hold leaves it in 3D, back with the hold's check after), 3D ended by an input change (given back on its
 * own input only). Then the option Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame over
 * ContrastFields.frame3d), where the projector has both original frame rate calls: off = stock (no call), on: off with
 * its row's setter before 3D, back when 3D ends, the user's change and the Ultra 120 Hz refusal left alone. Every block prints the transactions, the result, the vendor's value of each setting on screen and
 * the held values.
 *
 *   java ContrastTrace z9x|hb|p6
 */
public final class ContrastTrace {
    private static final StringBuilder OUT = new StringBuilder();
    private static String dev;
    private static GmpfBase<?> g;
    private static Gmpf2Base<?> g2;
    private static final Map<String, Integer> STORE = new TreeMap<>();
    private static PictureHold hold;
    private static ThreeDBlack t3d;
    private static ThreeDOriginalFrame frame;
    private static final List<Long> LATER = new ArrayList<>();

    /** The settings the vendor keeps per key, and the two picture readers of the hold's gate. */
    private static final String[] OPS = {ContrastFields.AI, ContrastFields.BLACK, ContrastFields.LOCAL,
            ContrastFields.DYNAMIC, "hdr", "mode"};

    // ------------------------------------------------------------------ the vendor with state
    private static final class Vendor implements Wire.Vendor {
        int input, mode, hdr, fmt3d = 1;
        /** The original frame rate (one for every key, as the professional page's switch), and Ultra 120 Hz on. */
        int frame;
        boolean ultra120;
        /** Interface and code of each getter ("get <op>") and setter ("set <op>") (found first, see codes()). */
        final Map<String, String> calls = new LinkedHashMap<>();
        /** The stored value of a setting per key input-mode-videotype. */
        final Map<String, Integer> stored = new TreeMap<>();
        String recording;
        String recorded;

        String key() { return input + "-" + mode + "-" + hdr; }

        /**
         * The key's default where nothing is stored: local contrast per picture mode (the u8ucd column of
         * tbl_PicMode_Setting, G0082 for the Z9X and the HB, G0058 for the Play 6), AI contrast off in the stock's HDR
         * modes and under HDR (settings_default 11), on elsewhere, dynamic black and dynamic contrast off
         * (settings_default 22, 23, 25, 26).
         */
        int byDefault(String op) {
            switch (op) {
                case ContrastFields.LOCAL: return ucd(mode);
                case ContrastFields.AI: return hdr != 0 || in(mode, 2, 21, 22, 23, 26, 27, 29) ? 0 : 1;
                default: return 0;
            }
        }

        int ucd(int m) {
            if (dev.equals("p6")) {
                if (in(m, 4, 6, 12, 14, 21, 22, 23, 25)) return 0;
                return in(m, 8, 9, 17) ? 1 : 2;
            }
            if (in(m, 2, 4, 6, 12, 14, 17, 21, 22, 23, 26, 27, 29)) return 0;
            return in(m, 8, 9) ? 1 : 2;
        }

        int value(String op) {
            if (op.equals("hdr")) return hdr;
            if (op.equals("mode")) return mode;
            if (op.equals("input")) return input;
            if (op.equals("3d")) return fmt3d;
            if (op.equals("to2d")) return 0;
            if (op.equals("frame")) return frame;
            Integer v = stored.get(key() + " " + op);
            return v != null ? v : byDefault(op);
        }

        @Override public void answer(String iface, int code, String args) {
            String call = iface + " " + code;
            if (recording != null) {
                recorded = call;
                return;
            }
            for (Map.Entry<String, String> e : calls.entrySet()) {
                if (!e.getValue().equals(call)) continue;
                String[] k = e.getKey().split(" ");
                Wire.SCRIPT.clear();
                if (k[0].equals("get")) {
                    Wire.SCRIPT.add(value(k[1]));
                } else {
                    String[] w = args.trim().split(" ");
                    String last = w[w.length - 1];
                    last = last.substring(last.indexOf(':') + 1);
                    int v = last.equals("true") ? 1 : last.equals("false") ? 0 : Integer.parseInt(last);
                    if (k[1].equals("frame")) frame = v;
                    else stored.put(key() + " " + k[1], v);
                    Wire.SCRIPT.add(1);
                }
                return;
            }
        }

        String screen() {
            StringBuilder s = new StringBuilder("vendor " + key() + (fmt3d != 1 ? " 3D " + fmt3d : "") + ":");
            if (calls.containsKey("get frame") && (frame != 0 || ultra120)) {
                s.append(" frame=").append(frame).append(ultra120 ? " ultra120" : "");
            }
            for (String op : new String[] {ContrastFields.AI, ContrastFields.BLACK, ContrastFields.LOCAL,
                    ContrastFields.DYNAMIC}) {
                if (calls.containsKey("get " + op)) s.append(' ').append(op).append('=').append(value(op));
            }
            return s.toString();
        }
    }

    private static final Vendor V = new Vendor();

    static boolean in(int v, int... set) {
        for (int x : set) if (x == v) return true;
        return false;
    }

    // ------------------------------------------------------------------ the trace
    public static void main(String[] a) throws Exception {
        dev = a[0];
        PictureModes.load(() -> new FileInputStream(System.getProperty("tables")));     // the model's own, as the app at its start
        Wire.PROPS.put("ro.vendor.build.version.incremental", "V6.16.24");
        Wire.PROPS.put("sys.lumen.nui_fifo", "ready");
        connect();
        if (dev.equals("p6")) {
            // the two stock vendor builds the guard accepts: v1.1.67 has the dynamic contrast calls five lower
            identity("fa2afea7cb29be93bba20d99a3d60adadbaebe32a9cfa14964b074c781910b37", true);
            codes("vendor v1.1.67");
            identity("6816d9efd3c7da9c522bfa05b090f7a0795081319ee20396d1343c81a6380157", false);
            codes("vendor v1.7.116 (the scenarios below)");
        } else {
            codes("");
        }
        Wire.vendor = V;
        PictureHold.Store store = new PictureHold.Store() {
            @Override public int get(String key, int none) { return STORE.getOrDefault(key, none); }
            @Override public boolean put(String key, int value) { STORE.put(key, value); return true; }
        };
        hold = new PictureHold(store);
        t3d = new ThreeDBlack(hold, store);
        frame = new ThreeDOriginalFrame(store);
        int first = dev.equals("p6") ? 3 : 1;      // Play 6: Custom (every held row there); Z9X, HB: Standard
        int second = dev.equals("p6") ? 1 : 9;     // Play 6: Movie (no dynamic contrast row); Z9X, HB: Sport
        V.input = 0;
        V.mode = first;
        V.hdr = GmpfBase.HDR_SDR;

        block("table (fields this projector holds: name and values its row writes)", () -> {
            StringBuilder s = new StringBuilder();
            for (PictureHold.Field f : table()) s.append(f.name).append(' ');
            return s.toString().trim();
        });
        block("option off (stock): event 5 picturemode:" + second + ", the trigger schedules nothing", () -> {
            V.mode = second;
            hold.onTvEvent(PictureHold.EVENT_PICTURE_MODE, "picturemode:" + second, LATER::add);
            int r = hold.checkAll(table());
            V.mode = first;
            return "later " + LATER + ", check " + result(r);
        });
        block("option on (the values on screen are held)", () -> hold.option(true, table()));
        block("user rows: AI contrast off, dynamic black on, local contrast 3 (high), dynamic contrast on", () -> {
            user(ContrastFields.AI, 0);
            user(ContrastFields.BLACK, 1);
            user(ContrastFields.LOCAL, 3);
            user(ContrastFields.DYNAMIC, 1);
            return "chosen";
        });
        trigger("picture mode " + name(first) + " -> " + name(second) + " (event 5 picturemode:" + second + ")",
                () -> V.mode = second,
                PictureHold.EVENT_PICTURE_MODE, "picturemode:" + second);
        trigger("SDR -> HDR10 (event 0 status:3)", () -> V.hdr = GmpfBase.HDR_HDR10, PictureHold.EVENT_SIGNAL,
                "status:3");
        trigger("HDR10 -> Dolby Vision (left to the vendor)", () -> V.hdr = GmpfBase.HDR_DOLBY_VISION,
                PictureHold.EVENT_SIGNAL, "status:3");
        trigger("Dolby Vision -> SDR on input 1 -> input 2", () -> { V.hdr = GmpfBase.HDR_SDR; V.input = 1; },
                PictureHold.EVENT_SIGNAL, "status:3");
        int[] refused = dev.equals("p6") ? new int[] {4, 7} : new int[] {25, 29};
        for (int m : refused) {
            trigger("picture mode -> " + name(m) + " (the family's rule: " + rule(m) + ")", () -> V.mode = m,
                    PictureHold.EVENT_PICTURE_MODE, "picturemode:" + m);
        }
        trigger("back to picture mode " + name(first) + " on input 1 (the vendor kept the written values there)",
                () -> { V.mode = first; V.input = 0; }, PictureHold.EVENT_PICTURE_MODE, "picturemode:" + first);
        block("screen on (the trigger of a wake and of every HAL connection)", () -> {
            hold.screenOn(LATER::add);
            return "later " + LATER;
        });
        LATER.clear();
        if (V.calls.containsKey("get " + ContrastFields.BLACK)) {
            // the user's light level, colour temperature, Boost, colour space or wall colour: the vendor turns dynamic
            // black off (stock DB_OFF), ContrastHold.mutex takes the screen's value as the row's own change would
            block("the user's light level: the vendor's DB_OFF:setlumenslevel, the hold takes the dynamic black on"
                    + " screen (ContrastHold.mutex)", () -> {
                V.stored.put(V.key() + " " + ContrastFields.BLACK, 0);
                hold.chose(ContrastFields.field(ContrastFields.BLACK, g, g2, ContrastModes::writable, t3d));
                return "held " + ContrastFields.BLACK + " " + STORE.get(ContrastFields.BLACK + "#0");
            });
            trigger("then picture mode " + name(first) + " -> " + name(second) + " (no dynamic black back over the"
                    + " light: LumensLevelMax:setDBon)", () -> V.mode = second, PictureHold.EVENT_PICTURE_MODE,
                    "picturemode:" + second);
            trigger("back to picture mode " + name(first), () -> V.mode = first, PictureHold.EVENT_PICTURE_MODE,
                    "picturemode:" + first);
        }
        block("option off (the held values forgotten)", () -> hold.option(false, ContrastFields.shapes()));
        trigger("picture mode " + name(first) + " -> " + name(second)
                        + " with the option off (stock: the vendor's values stay)",
                () -> V.mode = second, PictureHold.EVENT_PICTURE_MODE, "picturemode:" + second);
        if (V.calls.containsKey("get " + ContrastFields.BLACK) && V.calls.containsKey("get 3d")) threeD(first, second);
        else OUT.append("# no Turn off DBLE in 3D here: ").append(V.calls.containsKey("get 3d") ? "no dynamic black row"
                : "no 3D calls").append('\n');
        // the row exists exactly where the projector has both original frame rate calls (Gmpf2Base.hasNativeFrameRate)
        OUT.append("# the original frame rate row of Turn off Original frame rate in 3D: ")
                .append(frameRow() != null ? "here" : "none").append('\n');
        if (V.calls.containsKey("get frame") && V.calls.containsKey("get 3d")) frame3d();
        else OUT.append("# no Turn off Original frame rate in 3D here: ").append(V.calls.containsKey("get 3d")
                ? "no original frame rate calls" : "no 3D calls").append('\n');
        System.out.print(OUT);
    }

    /**
     * Turn off DBLE in 3D next to Same contrast and DBLE everywhere, as ContrastHold runs it: a 3D write's read-back (or
     * the 3D watch) hands the 3D read (192 / 193) to ThreeDBlack.look; a trigger's check looks first, then the hold.
     */
    private static void threeD(int first, int second) {
        V.mode = first;
        V.input = 0;
        V.hdr = GmpfBase.HDR_SDR;
        V.stored.put(V.key() + " " + ContrastFields.BLACK, 1);
        block("Turn off DBLE in 3D off (stock): 3D side by side on, then off", () -> {
            V.fmt3d = 2;
            int a = look();
            V.fmt3d = 1;
            return result(a) + " / " + result(look());
        });
        block("both options on: Same contrast and DBLE everywhere holds DBLE on, Turn off DBLE in 3D on", () -> {
            hold.option(true, table());
            return t3d.option(true);
        });
        block("3D side by side starts (the 3D write's read-back): DBLE off with its row's setter", () -> {
            V.fmt3d = 2;
            return result(look());
        });
        block("a menu read in the same 3D (read-back again): nothing", () -> result(look()));
        trigger("a picture mode event in 3D: the hold leaves DBLE off (192 in its gate)", () -> { },
                PictureHold.EVENT_PICTURE_MODE, "picturemode:" + first);
        block("3D off (the 3D write's read-back): DBLE given back, then the hold's check", () -> {
            V.fmt3d = 1;
            return result(look());
        });
        block("3D top and bottom on input 1: DBLE off", () -> {
            V.fmt3d = 3;
            return result(look());
        });
        block("the vendor ends 3D on an input change (the 3D watch sees it on input 2): nothing given back there (owed on"
                + " input 1), the hold's check after (its held DBLE on input 2)", () -> {
            V.fmt3d = 1;
            V.input = 1;
            return result(look());
        });
        trigger("back to input 1 (event 0 status:3): DBLE given back there, then the hold", () -> V.input = 0,
                PictureHold.EVENT_SIGNAL, "status:3");
        block("Turn off DBLE in 3D off, the hold on: 3D side by side on (stock, nothing written)", () -> {
            t3d.option(false);
            V.fmt3d = 2;
            return result(look());
        });
        block("the user's own DBLE row off in 3D: not held (192 in the hold's gate), the held on stays", () -> {
            user(ContrastFields.BLACK, 0);
            return "chose";
        });
        trigger("a picture mode event in that 3D: the hold leaves the user's DBLE off", () -> { },
                PictureHold.EVENT_PICTURE_MODE, "picturemode:" + first);
        trigger("3D off (the vendor's 192 reads off): the held DBLE back with the hold's check", () -> V.fmt3d = 1,
                PictureHold.EVENT_PICTURE_MODE, "picturemode:" + first);
        block("both options off", () -> t3d.option(false) && hold.option(false, ContrastFields.shapes()));
        trigger("picture mode " + name(first) + " -> " + name(second) + " with both off (stock)", () -> V.mode = second,
                PictureHold.EVENT_PICTURE_MODE, "picturemode:" + second);
    }

    /**
     * Turn off Original frame rate in 3D as display.HidlStereo and ContrastHold run it: before the 3D call (every other stock
     * refusal passed) ThreeDOriginalFrame.before3d on the row; a 3D read with 3D off (the 3D write's read-back, the 3D
     * watch, a trigger's check) ThreeDOriginalFrame.look. The stock refusal of switching it on is the Z9X family's
     * (hidl-gmpf ContrastModes.frameRefused: 157 Ultra 120 Hz, PanelRules.nativeFpsOn); here a flag of the vendor.
     */
    private static void frame3d() {
        V.mode = 1;
        V.input = 0;
        V.hdr = GmpfBase.HDR_SDR;
        V.fmt3d = 1;
        V.frame = 1;
        block("Turn off Original frame rate in 3D off (stock): a 3D pick with the original frame rate on, nothing read",
                () -> result(frame.before3d(frameRow())));
        block("the option on", () -> frame.option(true));
        block("3D side by side picked: the original frame rate off with its row's setter (284), read back (283)",
                () -> result(frame.before3d(frameRow())));
        block("3D on (read-back): nothing", () -> {
            V.fmt3d = 2;
            return result(frameLook());
        });
        block("3D off (read-back): the original frame rate back with its row's setter", () -> {
            V.fmt3d = 1;
            return result(frameLook());
        });
        block("3D picked with the original frame rate off already: nothing written, nothing owed", () -> {
            V.frame = 0;
            return result(frame.before3d(frameRow())) + " owed " + frame.owes();
        });
        block("3D picked again, the original frame rate on", () -> {
            V.frame = 1;
            int r = frame.before3d(frameRow());
            V.fmt3d = 2;
            return result(r);
        });
        block("the vendor ends 3D (an input change, the trigger's check): back on every input", () -> {
            V.fmt3d = 1;
            V.input = 1;
            return result(frameLook());
        });
        block("3D picked, then the user's own original frame rate on in 3D (the professional page): left on at the end",
                () -> {
            V.input = 0;
            V.frame = 1;
            int r = frame.before3d(frameRow());
            V.fmt3d = 2;
            V.frame = 1;
            V.fmt3d = 1;
            return result(r) + " / " + result(frameLook());
        });
        block("3D picked, Ultra 120 Hz on when 3D ends (stock refuses the original frame rate): left off, nothing owed",
                () -> {
            int r = frame.before3d(frameRow());
            V.ultra120 = true;
            int b = frameLook();
            V.ultra120 = false;
            return result(r) + " / " + result(b) + " owed " + frame.owes();
        });
        block("the option off", () -> frame.option(false));
        block("option off: a 3D pick with the original frame rate on (stock, nothing read)", () -> {
            V.frame = 1;
            return result(frame.before3d(frameRow()));
        });
        V.frame = 0;
    }

    /** ContrastFields.frame3d on the clients; Ultra 120 Hz on: the vendor's flag (the family's 157 read). */
    private static ThreeDOriginalFrame.Frame frameRow() {
        return ContrastFields.frame3d(g2, () -> V.ultra120);
    }

    /** ContrastHold.lookFrame: the 3D now (192 / 193), ThreeDOriginalFrame.look on the row. */
    private static int frameLook() throws Exception {
        ThreeDMode m = ThreeDMode.read(g.getCurrent3DFormat(), g.is3DTo2DEnabled());
        return frame.look(m == null ? null : m.on(), frameRow());
    }

    /** ContrastHold.look: the 3D now (192 / 193 as stock get3dModeToResult), ThreeDBlack.look on the row's DBLE. */
    private static int look() throws Exception {
        ThreeDMode m = ThreeDMode.read(g.getCurrent3DFormat(), g.is3DTo2DEnabled());
        return t3d.look(m != null && m.glasses(), ContrastFields.dble3d(g, g2, ContrastModes::writable));
    }

    /** The raw picture mode (IGmpf 666) and its name (PictureModes, Play6MenuGates PM_*). */
    private static String name(int m) {
        String n;
        if (dev.equals("p6")) {
            n = m == 1 ? "Movie" : m == 3 ? "Custom" : m == 4 ? "Game" : m == 7 ? "TV" : "?";
        } else {
            n = m == 1 ? "Standard" : m == 9 ? "Sport" : m == 25 ? "Office" : m == 29 ? "Color accuracy" : "?";
        }
        return n + " (" + m + ")";
    }

    private static String rule(int m) {
        StringBuilder s = new StringBuilder();
        for (String f : new String[] {ContrastFields.AI, ContrastFields.BLACK, ContrastFields.LOCAL,
                ContrastFields.DYNAMIC}) {
            if (!V.calls.containsKey("get " + f)) continue;
            s.append(s.length() == 0 ? "" : ", ").append(f)
                    .append(ContrastModes.writable(f, m) ? " written" : " refused");
        }
        return s.toString();
    }

    private interface Change { void run(); }

    /** A change of the vendor's picture, its event, then the checks the trigger schedules (as the HAL thread would). */
    private static void trigger(String title, Change c, int type, String msg) {
        block(title, () -> {
            c.run();
            LATER.clear();
            hold.onTvEvent(type, msg, LATER::add);
            StringBuilder s = new StringBuilder("later " + LATER);
            for (Long ms : LATER) {
                s.append(", check +").append(ms).append(" ms ");
                if (t3d.active()) s.append("3D ").append(result(look())).append(", ");      // ContrastHold.check
                s.append(result(hold.checkAll(table())));
            }
            LATER.clear();
            return s.toString();
        });
    }

    /** The user's own row: the client's setter, then the row's chose (read back: the held value). */
    private static void user(String field, int v) throws Exception {
        PictureHold.Field f = ContrastFields.field(field, g, g2, ContrastModes::writable, t3d);
        if (f == null) return;
        switch (field) {
            case ContrastFields.AI: g2.setAiContrast(v == 1); break;
            case ContrastFields.BLACK: g2.setDynamicBlack(v == 1); break;
            case ContrastFields.LOCAL: g.setLocalContrast(v); break;
            default: g2.setDynamicContrast(v == 1); break;
        }
        hold.chose(f);
    }

    private static PictureHold.Field[] table() { return ContrastFields.table(g, g2, ContrastModes::writable, t3d); }

    private static String result(int r) {
        return new String[] {"SKIPPED", "SAME", "WRITTEN", "FAILED"}[r];
    }

    // ------------------------------------------------------------------ the clients
    private static void connect() throws Exception {
        String[] names = dev.equals("p6") ? new String[] {"Play6Gmpf", "Play6Gmpf2"} : new String[] {"GmpfClient",
                "Gmpf2Client"};
        Class<?> gc = Class.forName("org.lumen.projector.hal." + names[0]);
        java.lang.reflect.Constructor<?> ctor = null;
        for (java.lang.reflect.Constructor<?> c : gc.getDeclaredConstructors()) {
            if (c.getParameterCount() == 1 && c.getParameterTypes()[0].isInterface()) ctor = c;
        }
        ctor.setAccessible(true);
        g = (GmpfBase<?>) ctor.newInstance(proxy(ctor.getParameterTypes()[0]));
        java.lang.reflect.Constructor<?> c2 =
                Class.forName("org.lumen.projector.hal." + names[1]).getDeclaredConstructor();
        c2.setAccessible(true);
        g2 = (Gmpf2Base<?>) c2.newInstance();
        Wire.LOG.clear();
        for (Method m : gc.getMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (!m.getName().equals("connect") || t.length == 0) continue;
            if (t.length == 2) m.invoke(g, proxy(t[0]), 7L); else m.invoke(g, proxy(t[0]));
            break;
        }
        OUT.append("# ").append(dev).append(": ").append(g.getClass().getSimpleName()).append(", ")
                .append(g2.getClass().getSimpleName()).append('\n');
    }

    /** The Play 6 IGmpf2 identity guard opened on a stock vendor build (its recorded hash; P6WireTrace passes). */
    private static void identity(String hash, boolean nui) throws Exception {
        if (nui) Wire.PROPS.put("sys.lumen.nui_fifo", "ready"); else Wire.PROPS.remove("sys.lumen.nui_fifo");
        Wire.reset(0);
        g2.getClass().getMethod("dropConnection").invoke(g2);
        byte[] vec = new byte[16];
        vec[8] = 2;
        byte[] data = new byte[64];
        System.arraycopy(unhex(hash), 0, data, 0, 32);
        System.arraycopy(unhex("ec7fd79ed02dfa85bc499426adae3ebe23ef0524f3cd6957139324b83b18ca4c"), 0, data, 32, 32);
        Wire.SCRIPT.add(vec);
        Wire.SCRIPT.add(data);
        g2.getClass().getMethod("verifyIdentity").invoke(g2);
        Wire.SCRIPT.clear();
    }

    private interface Op { void run() throws Exception; }

    /** The interface and code of every getter and setter the hold uses, as the clients send them (one call each). */
    private static void codes(String label) throws Exception {
        if (!label.isEmpty()) OUT.append("# ").append(label).append('\n');
        Map<String, Boolean> has = new LinkedHashMap<>();
        has.put(ContrastFields.AI, g2.hasAiContrast());
        has.put(ContrastFields.BLACK, g2.hasDynamicBlack());
        has.put(ContrastFields.LOCAL, g.hasLocalContrast());
        has.put(ContrastFields.DYNAMIC, g2.hasDynamicContrast());
        has.put("frame", g2.hasNativeFrameRate());
        Map<String, Op> ops = new LinkedHashMap<>();
        ops.put("get " + ContrastFields.AI, g2::getAiContrast);
        ops.put("set " + ContrastFields.AI, () -> g2.setAiContrast(true));
        ops.put("get " + ContrastFields.BLACK, g2::getDynamicBlack);
        ops.put("set " + ContrastFields.BLACK, () -> g2.setDynamicBlack(true));
        ops.put("get " + ContrastFields.LOCAL, g::getLocalContrast);
        ops.put("set " + ContrastFields.LOCAL, () -> g.setLocalContrast(1));
        ops.put("get " + ContrastFields.DYNAMIC, g2::getDynamicContrast);
        ops.put("set " + ContrastFields.DYNAMIC, () -> g2.setDynamicContrast(true));
        ops.put("get hdr", g::getHdrType);
        ops.put("get mode", g::getPictureModeRaw);
        ops.put("get input", g::getCurrentInputSource);
        ops.put("get 3d", g::getCurrent3DFormat);
        ops.put("get to2d", g::is3DTo2DEnabled);
        ops.put("get frame", g2::getNativeFrameRate);                  // Turn off Original frame rate in 3D
        ops.put("set frame", () -> g2.setNativeFrameRate(false));
        Wire.vendor = V;
        for (Map.Entry<String, Op> e : ops.entrySet()) {
            String op = e.getKey().split(" ")[1];
            if (has.containsKey(op) && !has.get(op)) {
                OUT.append("call ").append(e.getKey()).append(": not on this projector (no table row)\n");
                continue;
            }
            Wire.reset(0);
            V.recording = e.getKey();
            V.recorded = null;
            try {
                e.getValue().run();
            } catch (Exception x) {
                OUT.append("call ").append(e.getKey()).append(": ").append(x.getClass().getSimpleName()).append('\n');
                continue;
            } finally {
                V.recording = null;
            }
            if (V.recorded == null) {                                  // the client answers without a call here
                OUT.append("call ").append(e.getKey()).append(": not on this projector (no call)\n");
                continue;
            }
            V.calls.put(e.getKey(), V.recorded);
            OUT.append("call ").append(e.getKey()).append(": ").append(V.recorded).append('\n');
        }
        Wire.vendor = null;
        Wire.SCRIPT.clear();
    }

    private interface Call { Object run() throws Exception; }

    private static void block(String title, Call c) {
        Wire.LOG.clear();
        Wire.reset(0);
        String res;
        try {
            res = "= " + c.run();
        } catch (Throwable t) {
            Throwable x = t instanceof java.lang.reflect.InvocationTargetException ? t.getCause() : t;
            res = "! " + x.getClass().getSimpleName() + ": " + x.getMessage();
        }
        OUT.append("C ").append(title).append('\n');
        for (String l : Wire.LOG) OUT.append("  ").append(l).append('\n');
        OUT.append("  ").append(res).append('\n');
        OUT.append("  ").append(V.screen()).append('\n');
        StringBuilder held = new StringBuilder();
        for (Map.Entry<String, Integer> e : STORE.entrySet()) {
            held.append(held.length() == 0 ? "" : ", ").append(e.getKey()).append('=')
                    .append(e.getValue() == Integer.MIN_VALUE ? "none" : String.valueOf(e.getValue()));
        }
        OUT.append("  held {").append(held).append("}\n");
    }

    private static Object proxy(Class<?> iface) {
        return Proxy.newProxyInstance(ContrastTrace.class.getClassLoader(), new Class<?>[] {iface},
                (p, m, a) -> m.getDeclaringClass() == Object.class && m.getName().equals("hashCode") ? 7 : null);
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
