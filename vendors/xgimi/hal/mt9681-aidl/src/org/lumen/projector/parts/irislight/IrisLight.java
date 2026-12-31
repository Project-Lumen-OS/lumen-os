// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import org.lumen.aipq.PictureHold;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.picture.PictureChecks;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PicturePageSequences;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The user's option "Allow lowering brightness at F5.5 and F7" (picture.iris_light, off = stock): the light level at
 * f/5.5 and f/7 may go DOWN from the stock light, never above it. The vendor forces the light level 10 at f/5.5 and f/7
 * (xgimipq.db settings_t_chain aperture_f_num 55 / 70 -> lumens_level 10, extend 0) without storing it. Live on the X50
 * G0111 V1.3.38 (2026-11-30, the vendor log): each "_SetApertureFNum 55" runs "_setDispLumensLevel u8Level=10,
 * isSave=0" and the lasers go to the level 10 entry of the vendor's table for that stop, while DisplayManager 7 keeps
 * reading the stored level; DisplayManager 6 at f/5.5 and f/7 is taken (stored for every iris); a picture mode change,
 * and the same iris sent again, run the aperture chain again (10 again); back at f/2..f/4 the vendor puts the stored
 * level on (extend 5).
 *
 * <p>Never above the stock light: the vendor's level 10 at a narrow stop has its own colour point with one laser at its
 * maximum and the others cut, so its level 9 (and at f/7 level 8) can drive MORE green and blue than the stock 10
 * there. The light row therefore offers 1 up to {@link #top}: the highest level c such that every level 1..c is at or
 * below the level 10 entry on every current of every laser ({@link #cap}) in every table this unit's vendor may drive at that
 * stop: its own pre-generated tables of every zoom segment, lumens mode and table type, read at the app's start
 * ({@link UnitLaserTables}; they come from each unit's factory calibration, so the top differs per unit and per zoom:
 * one X50 Ultra gives f/5.5 5, f/7 7 over all zoom segments). No readable tables: the option is not offered and the
 * stock lock stays. A level kept above the top of the stop on screen (the other stop's top is higher, a level of an
 * older build) is lowered to it. Only in a picture mode whose lumens mode (the vendor's pick of the table:
 * StockLight.lumensMode, the model's xgimipq.db) has tables on this unit ({@link #free}): in any other (performance, PC, office,
 * a mode the data does not name) the vendor's 10 stays and the row is held, as stock.
 *
 * <p>With the option on Lumen keeps ONE user level for the narrow stops:
 * - the light row at f/5.5 or f/7 sends it with the stock light setter (PicturePageSequences.lightSend, read back) and keeps it;
 * - after an iris change to f/5.5 or f/7 and after each vendor reload (PictureHolds) it is sent again. A check always
 *   sends, it never asks a getter first: no getter Lumen may call shows the forced 10 (DisplayManager 7 reads the
 *   stored level in every read taken under it; 178 reads 1000 at any level); the read-back after
 *   a send proves only that the stock setter took and stored the level, not what the lasers do;
 * - the user's open iris level (the vendor's stored level before the first narrow one took its place) is kept and put
 *   back when the iris opens again or the option goes off; off at f/5.5 or f/7 also sends the iris again, so the vendor
 *   forces its 10 as stock does.
 * No level chosen yet: nothing is sent, the vendor's 10 (the stock light) stays and the row shows the top level. The
 * dynamic iris stays the vendor's. Plain Java, the caller's HAL thread.
 */
public final class IrisLight {
    private IrisLight() {}

    /** The option, the user's level for f/5.5 and f/7, the user's open iris level a narrow one replaced (0 = none). */
    static final String OPTION = "iris_light", NARROW = "iris_light_narrow", OPEN = "iris_light_open";
    /** f/5.5 and f/7 (GmTvManager 199 / 200 values), the narrow iris the option frees. */
    static final int F5_5 = PicturePageSequences.IRIS_F5_5, F7 = PicturePageSequences.IRIS_F7;
    /** The fixed iris values that leave the light level free in stock: f/2.0, f/3.0, f/3.5 (single iris), f/4.0. */
    private static final int[] OPEN_IRIS = {20, 30, 35, 40};
    /** The stock default the vendor forces at a narrow stop: level 10, the last row of a table. */
    private static final int STOCK = PictureHal.LIGHT_MAX;

    /** Where the option and the levels are kept (the app's preferences, a map in the tests); null: off, nothing kept. */
    private static volatile PictureHold.Store sStore;
    /** The top level of this model at f/5.5 and at f/7 ({@link #offer}), 0 = no table. */
    private static volatile int sTop55, sTop70;
    /** This model (its picture modes' lumens modes, StockLight.lumensMode); null = none. */
    private static volatile String sModel;
    /** The lumens modes with tables on this unit (UnitLaserTables.modes); empty = none. */
    private static volatile Set<Integer> sModes = Collections.emptySet();
    /** Where this unit's tables are read: UnitLaserTables.DIR, a fixture in the tests. */
    private static volatile File sUnitDir = new File(UnitLaserTables.DIR);

    /** The app's store, once at its start (PictureHoldStore). */
    public static void use(PictureHold.Store s) { sStore = s; }

    /** Where {@link #offer} reads this unit's tables (the host tests point it at a fixture). */
    static void unitDir(File dir) { sUnitDir = dir; }

    /**
     * This model (Mt9681Features at its start; null: its stock has no option): the top level of each narrow stop from
     * this unit's own laser tables. False, with no top and no lumens mode, when they cannot be read or leave no level at
     * or below the stock light at a stop: the option is then not offered (the stock lock).
     */
    public static boolean offer(String bootModel) {
        UnitLaserTables u = bootModel == null ? null : UnitLaserTables.read(sUnitDir);
        int t55 = u == null ? 0 : cap(u.at(F5_5)), t70 = u == null ? 0 : cap(u.at(F7));
        boolean ok = t55 > 0 && t70 > 0;
        sModel = ok ? bootModel : null;
        sTop55 = ok ? t55 : 0;
        sTop70 = ok ? t70 : 0;
        sModes = ok ? u.modes() : Collections.<Integer>emptySet();
        return ok;
    }

    /**
     * The highest level c such that every level 1..c is at or below the level 10 entry (the stock light of that stop)
     * on every current, in every table (one per lumens mode: [level - 1][currents]); 0 without a table.
     */
    static int cap(List<int[][]> tables) {
        if (tables == null || tables.isEmpty()) return 0;
        int c = STOCK;
        for (int[][] t : tables) c = Math.min(c, capOf(t));
        return c;
    }

    private static int capOf(int[][] t) {
        int[] stock = t[STOCK - 1];
        int c = 0;
        for (int lv = 1; lv <= STOCK; lv++) {
            if (brighter(t[lv - 1], stock)) break;
            c = lv;
        }
        return c;
    }

    private static boolean brighter(int[] entry, int[] stock) {
        for (int i = 0; i < stock.length; i++) if (entry[i] > stock[i]) return true;
        return false;
    }

    /** The top level the light row takes at {@code iris}: its cap at f/5.5 and f/7, 0 at any other iris. */
    public static int top(int iris) {
        return iris == F5_5 ? sTop55 : iris == F7 ? sTop70 : 0;
    }

    public static boolean narrow(int iris) { return iris == F5_5 || iris == F7; }

    /**
     * Whether the option frees the light level now: {@code iris} f/5.5 or f/7 and the picture mode in a lumens mode
     * with tables on this unit (no other table is known to stay at or below the stock light). An offered unit always has
     * a top level of at least 1 at both stops ({@link #offer}).
     */
    public static boolean free(PictureHal h, int iris) throws Exception { return narrow(iris) && tabled(h); }

    private static boolean tabled(PictureHal h) throws Exception {
        int picture = h.pictureMode();
        StockLight l = StockLight.of(sModel);
        return l != null && sModes.contains(l.lumensMode(picture));
    }

    static boolean open(int iris) {
        for (int v : OPEN_IRIS) if (v == iris) return true;
        return false;
    }

    private static int get(String key) {
        PictureHold.Store s = sStore;
        try {
            return s == null ? 0 : s.get(key, 0);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Keeps a value; false when there is no store or it did not take it (read back). */
    private static boolean put(String key, int v) {
        PictureHold.Store s = sStore;
        try {
            return s != null && s.put(key, v) && s.get(key, 0) == v;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean level(int v) { return v >= PictureHal.LIGHT_MIN && v <= PictureHal.LIGHT_MAX; }

    public static boolean on() { return get(OPTION) == 1; }

    /** The user's level for the narrow stops as kept, 0 when none was chosen. */
    private static int kept() {
        int v = get(NARROW);
        return level(v) ? v : 0;
    }

    /**
     * The user's level at the narrow stop {@code iris}, never above its top (a level kept above it is lowered to the
     * top); 0 when none was chosen or the stop has no top.
     */
    static int narrowLevel(int iris) {
        int v = kept(), t = top(iris);
        return v == 0 || t == 0 ? 0 : Math.min(v, t);
    }

    /** A value to hold: the option on and a narrow level chosen. */
    public static boolean holding() { return on() && kept() > 0; }

    /**
     * The level the light row shows at f/5.5 or f/7 with the option on: the user's level, else the top level (the
     * vendor's stock 10 stays on until the user lowers it).
     */
    public static int shown(int iris) {
        int n = narrowLevel(iris);
        return n > 0 ? n : top(iris);
    }

    /**
     * The light row at f/5.5 or f/7 with the option on: {@code level} (the row lowered it to {@link #top}) sent with the
     * stock setter, read back and kept for the narrow stops.
     */
    public static int lightSend(PictureHal h, int level, boolean boost) throws Exception {
        keepOpen(h, false);
        int back = PicturePageSequences.lightSend(h, level, boost);
        if (back == level) put(NARROW, level);
        return back;
    }

    /** The iris row: the stock send, with the option on also the narrow level after it or the open level put back. */
    public static int irisSend(PictureHal h, int level, boolean boost) throws Exception {
        if (!on()) return PicturePageSequences.irisSend(h, level);
        int before = h.irisLevel();
        if (narrow(level) && !narrow(before)) keepOpen(h, open(before));   // still the user's open level
        if (open(level)) dimBeforeOpening(h, before, boost);
        int back = PicturePageSequences.irisSend(h, level);
        try {
            if (narrow(back)) {
                int n = narrowLevel(back);
                if (n > 0 && tabled(h)) PicturePageSequences.lightSend(h, n, boost);   // after the vendor's forced 10, read back
            } else if (open(back)) {
                if (open(before)) put(OPEN, 0);                         // the stored level is the user's open one
                else putOpenBack(h, boost);
            }
        } finally {
            PictureChecks.irisSet(back);                                 // the checks after the vendor's late setters, or after a level that got lost
        }
        return back;
    }

    /**
     * One hold check ({@code PictureHolds}): at f/5.5 or f/7 the narrow level (at most the stop's top) sent again,
     * whatever 7 reads (7 keeps showing the stored level while the vendor drives its 10), else nothing. WRITTEN when the
     * stock setter took it (read back by 7).
     */
    public static int check(PictureHal h, boolean boost) throws Exception {
        if (!holding() || h == null) return PictureHold.SKIPPED;
        int n = narrowLevel(h.irisLevel());
        if (n == 0 || !tabled(h)) return PictureHold.SKIPPED;
        keepOpen(h, false);
        return PicturePageSequences.lightSend(h, n, boost) == n ? PictureHold.WRITTEN : PictureHold.FAILED;
    }

    /**
     * The option row. On: kept, and a narrow level chosen before is on the light again (at most the top). Off: the
     * user's open level back in the vendor's store and, at f/5.5 or f/7 (or wherever that level was sent), the iris sent
     * again, so the vendor runs its own chain (10 at f/5.5 and f/7) as stock. False when the option was not kept.
     */
    public static boolean optionSet(PictureHal h, boolean want, boolean boost) throws Exception {
        boolean held = holding();
        if (!put(OPTION, want ? 1 : 0)) return false;
        if (want) {
            check(h, boost);
            return true;
        }
        int iris = h.irisLevel();
        if (open(iris)) {
            put(OPEN, 0);
            return true;
        }
        boolean sent = putOpenBack(h, boost);
        if (sent || held && narrow(iris)) PicturePageSequences.irisSend(h, iris);
        return true;
    }

    /**
     * The user's open level kept from the vendor's stored level (DisplayManager 7), which is still that level until a
     * narrow one is sent: {@code fresh} (coming from an open iris) replaces a kept one, else only when none is kept.
     */
    private static void keepOpen(PictureHal h, boolean fresh) throws Exception {
        if (!fresh && level(get(OPEN))) return;
        int stored = h.lightLevel();
        if (level(stored)) put(OPEN, stored);
    }

    /**
     * Leaving f/5.5 or f/7 for an open iris with a narrow level held above the user's open level: the open level (at
     * most the top of the stop the light is still at) goes to the vendor's store BEFORE the iris opens. The vendor puts
     * its stored level on when the iris opens (settings_t_chain aperture_f_num 20 / 30 / 40 -> lumens_level, extend 5),
     * and that stored level is the narrow one the light row sent (DisplayManager 6 stores at any iris). Sent the other
     * way round (iris first, open level after) the narrow level runs for a moment at the open iris: a light flash
     * whenever the narrow level is above the open one (only possible with an open level below the stop's top).
     * This order only moves the light down at the narrow stop and then up to the open level: no step above either.
     * The user's narrow level stays kept (the stock setter, not {@link #lightSend}).
     */
    private static void dimBeforeOpening(PictureHal h, int before, boolean boost) throws Exception {
        if (!narrow(before) || !holding() || !tabled(h)) return;
        int open = get(OPEN), n = narrowLevel(before);
        if (!level(open) || n == 0 || open >= n) return;
        PicturePageSequences.lightSend(h, Math.min(open, top(before)), boost);
    }

    /**
     * The kept open level back in the vendor's store when another level took its place (sent with the stock setter,
     * read back), then forgotten. True when it was sent.
     */
    private static boolean putOpenBack(PictureHal h, boolean boost) throws Exception {
        int open = get(OPEN);
        if (!level(open)) return false;
        if (h.lightLevel() == open) {
            put(OPEN, 0);
            return false;
        }
        if (PicturePageSequences.lightSend(h, open, boost) == open) put(OPEN, 0);
        return true;
    }

    /** The same for the rows of the light (the part iris-light). */
    static final NarrowLight LIGHT = new NarrowLight() {
        @Override public boolean offer(String bootModel) { return IrisLight.offer(bootModel); }
        @Override public boolean on() { return IrisLight.on(); }
        @Override public boolean free(PictureHal h, int iris) throws Exception { return IrisLight.free(h, iris); }
        @Override public int shown(int iris) { return IrisLight.shown(iris); }
        @Override public int top(int iris) { return IrisLight.top(iris); }
        @Override public int lightSend(PictureHal h, int level, boolean boost) throws Exception { return IrisLight.lightSend(h, level, boost); }
        @Override public int irisSend(PictureHal h, int iris, boolean boost) throws Exception { return IrisLight.irisSend(h, iris, boost); }
        @Override public boolean optionSet(PictureHal h, boolean want, boolean boost) throws Exception { return IrisLight.optionSet(h, want, boost); }
        @Override public boolean holding() { return IrisLight.holding(); }
        @Override public boolean narrow(int iris) { return IrisLight.narrow(iris); }
        @Override public int check(PictureHal h, boolean boost) throws Exception { return IrisLight.check(h, boost); }
    };
}
