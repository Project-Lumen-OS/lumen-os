// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The HDMI-CEC defaults of every Lumen image (vendors/xgimi/cec_defaults.tsv, shipped as the app asset
 * {@value #ASSET}): the stock value of each framework setting, per device where its stock differs, and the
 * switches a device puts back to stock once after the update to this table. The image's framework RRO carries the
 * same values (./gradlew generateCec), so a unit that never stored a value has them already; the one-time
 * step is only for a value the old Lumen image may have stored by itself. Plain Java, host tested. Lines ('#' starts
 * a comment):
 * <pre>
 *   default  SETTING  VALUE          the stock value of an HdmiCecConfig setting
 *   device   DEVICE  SETTING  VALUE  the stock value on one device where it differs
 *   owner    SETTING  VALUE          Lumen's own value on every image where it differs from stock
 *   reset    DEVICE  SETTING         put the stock value back once on that device (the all-on step runs after it)
 *   stock_again  SETTING  0|1        1: Lumen's own value of SETTING goes back to stock: the image ships the stock
 *                                    value, the all-on step leaves its row alone, and a unit whose user never switched
 *                                    that row gets the stock value once ({@link #stockAgainOnce}); 0: Lumen's own value
 * </pre>
 * Every HDMI-CEC switch is ON on every family; units of an older table get them ON once
 * ({@link #allOnOnce}), after that a user's choice is never touched again.
 */
public final class CecDefaults {
    /** The one-time step of this version ran on a unit (a new reset line needs a new version). */
    public static final int VERSION = 1;
    public static final String ASSET = "lumen_cec/defaults.tsv";

    private final Map<CecSetting, String> defaults = new EnumMap<>(CecSetting.class), owner = new EnumMap<>(CecSetting.class),
            stockAgain = new EnumMap<>(CecSetting.class);
    private final Map<String, Map<CecSetting, String>> devices = new HashMap<>();
    private final Map<String, List<CecSetting>> resets = new HashMap<>();

    /** One kind of line: how many fields it has, its name with them, and what it says. */
    private record Directive(int fields, BiConsumer<CecDefaults, String[]> take) { }

    private static final Map<String, Directive> DIRECTIVES = Map.of(
            "default", new Directive(3, (t, f) -> put(t.defaults, setting(f[1]), f[2])),
            "device", new Directive(4, (t, f) -> put(t.devices.computeIfAbsent(f[1], k -> new EnumMap<>(CecSetting.class)), setting(f[2]), f[3])),
            "owner", new Directive(3, (t, f) -> put(t.owner, setting(f[1]), f[2])),
            "stock_again", new Directive(3, (t, f) -> {
                CecSetting s = setting(f[1]);
                if (!s.writable() || s.row == null) throw new IllegalArgumentException(s.key + " is no switch of the page");
                put(t.stockAgain, s, f[2]);
            }),
            "reset", new Directive(3, (t, f) -> {
                CecSetting s = setting(f[2]);
                if (!s.writable()) throw new IllegalArgumentException(s.key + " is no switch of the app");
                List<CecSetting> l = t.resets.computeIfAbsent(f[1], k -> new ArrayList<>());
                if (l.contains(s)) throw new IllegalArgumentException("reset " + f[1] + " " + s.key + " twice");
                l.add(s);
            }));

    private CecDefaults() {}

    /** Parses the table text. Throws IllegalArgumentException naming the bad line. */
    public static CecDefaults parse(String text) {
        CecDefaults t = new CecDefaults();
        String[] lines = text == null ? new String[0] : text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replaceFirst("#.*", "").trim();
            if (line.isEmpty()) continue;
            String[] f = line.split("\\s+");
            Directive d = DIRECTIVES.get(f[0]);
            try {
                if (d == null) throw new IllegalArgumentException("unknown directive " + f[0]);
                if (f.length != d.fields) throw new IllegalArgumentException(d.fields + " fields expected");
                d.take.accept(t, f);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("defaults line " + (i + 1) + ": " + e.getMessage() + ": " + lines[i]);
            }
        }
        for (CecSetting s : CecSetting.values()) {
            if (!t.defaults.containsKey(s)) throw new IllegalArgumentException("no default for " + s.key);
        }
        for (CecSetting s : t.stockAgain.keySet()) {
            if (!t.owner.containsKey(s)) throw new IllegalArgumentException("stock_again " + s.key + " without an owner line");
        }
        return t;
    }

    private static CecSetting setting(String key) {
        CecSetting s = CecSetting.of(key);
        if (s == null) throw new IllegalArgumentException("unknown setting " + key);
        return s;
    }

    private static void put(Map<CecSetting, String> m, CecSetting s, String v) {
        if (s.writable() && !"0".equals(v) && !"1".equals(v)) throw new IllegalArgumentException(s.key + " is 0 or 1");
        if (m.put(s, v) != null) throw new IllegalArgumentException(s.key + " given twice");
    }

    /** The stock value of a setting on a device (an HdmiCecConfig value: "0" / "1" for a switch). */
    public String stock(String device, CecSetting s) {
        return devices.getOrDefault(device, Map.of()).getOrDefault(s, defaults.get(s));
    }

    /** The value the image of a device ships: the line "owner", else the stock one. */
    public String value(String device, CecSetting s) {
        return owner.containsKey(s) && !stockAgain(s) ? owner.get(s) : stock(device, s);
    }

    /** Lumen's own value of s goes back to stock (a stock_again line with 1). */
    public boolean stockAgain(CecSetting s) { return "1".equals(stockAgain.get(s)); }

    /** The rows of {@link #ALL_ON} the all-on step still turns on (a stock_again row is left alone). */
    public List<CecRow> allOn() {
        return ALL_ON.stream().filter(r -> Arrays.stream(CecSetting.values()).noneMatch(s -> s.row == r && stockAgain(s))).toList();
    }

    /**
     * Once per unit and setting (the caller's persisted flag): every stock_again switch gets the stock value, also where
     * the user had switched its row (for everyone, once; afterwards the user's choice stays). A held
     * switch-off counts as on, as in {@link #apply}. True when it is complete; false = a switch could not be read or
     * written, run it again at the next start. Every decision to log.
     */
    public boolean stockAgainOnce(String device, Unit u, List<String> log) {
        boolean done = true;
        for (CecSetting s : CecSetting.values()) {
            if (!stockAgain(s)) continue;
            done &= toStock(s, "1".equals(stock(device, s)), u, log, " (owner value back to stock, once)");
        }
        return done;
    }

    /** The switches the device puts back to stock once, in table order. */
    public List<CecSetting> resets(String device) { return Collections.unmodifiableList(resets.getOrDefault(device, List.of())); }

    /** What the one-time step reads and writes on the unit (lumen-cec CecStockDefaults, a fake in the tests). */
    public interface Unit {
        /** The switch now; null = unknown (no CEC service yet). */
        Boolean on(CecSetting s);

        /** False when the framework refused it. */
        boolean set(CecSetting s, boolean on);

        /** A power off switched it off for a while and the next start turns it on again (CecVendorWake). */
        boolean heldOff(CecSetting s);

        /** That later switch-on is not wanted any more. */
        void dropHold(CecSetting s);

        /** The user switched this row of the Lumen HDMI-CEC page. */
        boolean userChose(CecRow row);
    }

    /**
     * The one-time step on a device: every reset switch whose value (counting a held switch-off as on) is not the
     * stock one gets the stock value, unless the user switched its row in the Lumen menu. True when it is complete;
     * false = a switch could not be read or written, run it again at the next start. Every decision goes to log.
     */
    public boolean apply(String device, Unit u, List<String> log) {
        boolean done = true;
        for (CecSetting s : resets(device)) {
            boolean stock = "1".equals(stock(device, s));
            if (s.row != null && u.userChose(s.row)) {
                log.add(s.key + ": kept, the user chose it in the menu");
                continue;
            }
            done &= toStock(s, stock, u, log, "");
        }
        return done;
    }

    /**
     * One switch to its stock value (a held switch-off counts as on, the hold is dropped). False = unknown now or
     * refused: the caller runs its step again at the next start. Every decision to log, {@code why} after a change.
     */
    private static boolean toStock(CecSetting s, boolean stock, Unit u, List<String> log, String why) {
        Boolean now = u.on(s);
        if (now == null) {
            log.add(s.key + ": unknown now, again at the next start");
            return false;
        }
        boolean held = u.heldOff(s);
        if ((now || held) == stock) {
            log.add(s.key + ": already stock (" + (stock ? 1 : 0) + ")");
            return true;
        }
        if (now != stock && !u.set(s, stock)) {
            log.add(s.key + ": refused, again at the next start");
            return false;
        }
        if (held) u.dropHold(s);
        log.add(s.key + ": " + (now || held ? 1 : 0) + " -> stock " + (stock ? 1 : 0) + why);
        return true;
    }

    /**
     * The switches of the HDMI-CEC page the user wants ON on every family: master, turn on with an HDMI
     * device, turn off devices with the projector (and the projector follows the device), switch to a device when it
     * turns on, remote controls the device, soundbar sound (System Audio / ARC) and soundbar on with the projector.
     */
    public static final List<CecRow> ALL_ON = List.of(CecRow.MASTER, CecRow.WAKE,
            CecRow.SEND_STANDBY, CecRow.SWITCH, CecRow.REMOTE, CecRow.SOUNDBAR, CecRow.SOUNDBAR_ON);

    /** The switches of the page (lumen-cec CecStockDefaults over CecSettings, a fake in the tests). */
    public interface Rows {
        /** The switch now; null = unknown now (service not up), {@link #absent} = this projector has no such row. */
        Boolean on(CecRow r);

        boolean absent(CecRow r);

        /** False when it was refused. */
        boolean set(CecRow r, boolean on);

        /** The one-time step ran on this unit (a persisted flag, kept across reboots and updates). */
        boolean done();

        void markDone();
    }

    /**
     * Once per unit, on the first start of the build that brought the decision: every switch of
     * {@code rows} ({@link #allOn} of a table) goes ON, also one the user had switched off before; the flag is set only when every present
     * switch is ON, so an unknown or refused one is tried again at the next start. After that it never runs again: a
     * switch the user turns off stays off. True when it changed something.
     */
    public static boolean allOnOnce(Rows u, List<CecRow> rows, List<String> log) {
        if (u.done()) return false;
        boolean complete = true, changed = false;
        for (CecRow r : rows) {
            if (u.absent(r)) {
                log.add(r + ": not on this projector");
                continue;
            }
            Boolean now = u.on(r);
            if (now == null) {
                log.add(r + ": unknown now, again at the next start");
                complete = false;
            } else if (now) {
                log.add(r + ": already on");
            } else if (u.set(r, true)) {
                log.add(r + ": 0 -> 1 (default, once)");
                changed = true;
            } else {
                log.add(r + ": refused, again at the next start");
                complete = false;
            }
        }
        if (complete) u.markDone();
        return changed;
    }
}
