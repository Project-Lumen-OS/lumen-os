// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import org.lumen.menu.MenuJson;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.parts.zoom.ZoomHal;
import org.lumen.projector.picture.PicturePageHal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The stock lens memory list of the X50 Ultra and Ultra Max (newsettings DataRepository / DataViewModel), plain Java over
 * {@link LensMemoryHal} on the page's HAL thread (host-tested, LensMemoryTest). Save = 109 with the next id (the
 * largest id + 1, 1 for an empty list, stock getLensMemoryNewId) and a name the user typed (stock refuses an empty or a
 * taken name); rename = 108 rename_only; save here again = 108 update_all; delete = 110; OK on a position = 107: the
 * vendor moves zoom and lens shift back and puts back what it stored with them (keystone corners, light level, iris)
 * and focuses by itself (libxgimi NimbleOpt_Process, stock analysis). The same list serves the
 * network API without the page (Mt9681Features as ProjectorFeatures.LensPositions): one move at a time, whoever asks.
 */
final class LensMemory {
    /** One stored position. */
    static final class Entry {
        final int id;
        final String name;

        Entry(int id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override public String toString() { return id + ":" + name; }
    }

    /** The answer of a save or a rename. */
    enum Save { DONE, EMPTY_NAME, TAKEN_NAME, FULL, REFUSED }

    /**
     * The answer of a move to a stored position. WITH_AUTOFOCUS: the position stands, but its option "restore without
     * autofocus" was on and the vendor's own recall had to bring it, which ends in an autofocus.
     */
    enum Recall { DONE, WITH_AUTOFOCUS, BUSY, REFUSED }

    /**
     * Lumen's own values of each position beside the vendor's list: the position as Lumen read it at the save, or when the
     * vendor had brought the lens there (LensSnapshot text, key {@link #SNAP} + id), and the option "restore without
     * autofocus" (key {@link #NO_AF} + id, "1" = on; absent = off, the stock recall). The app keeps them in its preferences
     * (LensMemoryActivity.store).
     */
    interface Store {
        String get(String key);

        /** {@code value} null removes the key. */
        void put(String key, String value);
    }

    /** A store in memory (the tests; a unit whose app has no preferences keeps nothing past the process). */
    static final class MemoryStore implements Store {
        private final java.util.Map<String, String> map = new java.util.concurrent.ConcurrentHashMap<>();

        @Override public String get(String key) { return map.get(key); }

        @Override public void put(String key, String value) {
            if (value == null) map.remove(key);
            else map.put(key, value);
        }
    }

    static final String SNAP = "snap.", NO_AF = "noaf.";
    /** A corner counts as put back within this many pixels: half of the stock keystone step to the side. */
    static final int CORNER_NEAR = 3;

    static final String RENAME_ONLY = "rename_only", UPDATE_ALL = "update_all";

    private final LensMemoryHal h;
    /**
     * The lens Lumen's own reads and restore use (LensMemoryGmpf in the app, through {@link #lens}), null: none kept, every recall
     * is the stock 107.
     */
    private final LensSnapshot.Lens lens;
    private final Store store;
    private LensSnapshot.Clock clock = LensSnapshot.REAL;

    LensMemory(LensMemoryHal h) {
        this(h, null, null, new MemoryStore());
    }

    LensMemory(LensMemoryHal h, ZoomHal hal, PicturePageHal page, Store store) {
        this.h = h;
        this.lens = hal == null ? null : lens(hal, page);
        this.store = store;
    }

    /** The page's list with Lumen's own copies: one client that is both the list's calls and the lens reads and moves. */
    static <T extends LensMemoryHal & ZoomHal> LensMemory withCopies(T h, PicturePageHal page, Store store) {
        return new LensMemory(h, h, page, store);
    }

    /** The family's calls as the lens snapshot asks for them: the stock pages' reads and moves over the zoom and the light. */
    static LensSnapshot.Lens lens(ZoomHal h, PicturePageHal page) {
        return new LensSnapshot.Lens() {
            @Override public void zoomStart() throws Exception {
                GeometryOwed.owe(GeometryOwed.ZOOM);
                h.zoomStart();
            }

            @Override public void zoomFinish() throws Exception {
                h.zoomFinish();
                GeometryOwed.paid(GeometryOwed.ZOOM);
            }

            @Override public int[] zoomStep() throws Exception { return h.zoomStep(); }

            @Override public int[] zoomLimitStep() throws Exception { return h.zoomLimitStep(); }

            @Override public int zoomOptical(int step) throws Exception { return h.zoomOptical(step); }

            @Override public int zoomDigital(int step) throws Exception { return h.zoomDigital(step); }

            @Override public int zoomLimit(int zone) throws Exception { return h.zoomLimit(zone); }

            @Override public String shiftHalls() throws Exception { return h.shiftHalls(); }

            @Override public boolean shiftAim(LensSnapshot.Axis axis, int hall) throws Exception {
                return h.shiftAim(axis == LensSnapshot.Axis.H ? ZoomHal.SHIFT_AIM_H : ZoomHal.SHIFT_AIM_V, hall);
            }

            @Override public int irisLevel() throws Exception { return page.irisLevel(); }

            @Override public void irisLevelSet(int level) throws Exception { page.irisLevelSet(level); }

            @Override public int lightLevel() throws Exception { return page.lightLevel(); }

            @Override public boolean lightTakes(int level) { return level >= PicturePageHal.LIGHT_MIN && level <= PicturePageHal.LIGHT_MAX; }

            @Override public void lightLevelSet(int level) throws Exception { page.lightLevelSet(level); }

            /** The keystone grid's four corners (Keystone.CORNER order), in the four-point mode only. */
            @Override public int[] corners() throws Exception { return Keystone.corners(h.keystoneGet()); }

            /**
             * The corners into the grid the unit has now, checked as the corner page checks; none sent if they stand. The
             * answer of 15 says nothing: the vendor's 0 for "done" arrives as false (its own recall takes 0 as done, the
             * corner page does not look at it), so the grid is read again.
             */
            @Override public boolean cornersBack(int[] c) throws Exception {
                Keystone.Grid g = h.keystoneGet();
                if (g == null || g.mode != Keystone.MODE_FOUR_POINT) return false;
                if (Arrays.equals(c, Keystone.corners(g))) return true;
                Keystone.Grid n = g.copy();
                for (int i = 0; i < 4; i++) {
                    n.x[Keystone.CORNER[i]] = c[2 * i];
                    n.y[Keystone.CORNER[i]] = c[2 * i + 1];
                }
                if (!h.keystoneCheck(n)) return false;
                h.keystoneApply(n);
                return stand(c, Keystone.corners(h.keystoneGet()));
            }
        };
    }

    /** The corners read back after a write are the ones asked for, give or take the vendor's rounding. */
    private static boolean stand(int[] want, int[] now) {
        if (now == null) return false;
        for (int i = 0; i < want.length; i++) if (Math.abs(want[i] - now[i]) > CORNER_NEAR) return false;
        return true;
    }

    /** The tests' clock of the waits for the motors. */
    void clock(LensSnapshot.Clock c) {
        clock = c;
    }

    /** A move to a stored position runs now (any thread). */
    static boolean moving() {
        return GeometryOwner.isOpen(GeometryOwner.Tool.MEMORY);
    }

    /** The stored positions in the vendor's order (111); a list the vendor did not fill reads empty. */
    List<Entry> list() throws Exception {
        return parseList(h.lensList());
    }

    /**
     * The id the lens stands on now (121 curID when isAtPosition), else -1. v1.3.38 streams isAtPosition as one raw
     * byte 0 or 1, which no JSON reader takes: it is read as false or true.
     */
    int current() throws Exception {
        String t = h.lensStatus();
        Object o = parse(t == null ? null : t.replace("\u0001", "true").replace("\u0000", "false"));
        if (!(o instanceof Map)) return -1;
        Map<?, ?> m = (Map<?, ?>) o;
        return Boolean.TRUE.equals(m.get("isAtPosition")) ? idOf(m.get("curID")) : -1;
    }

    /** Stores the lens position under a new name (stock: the next id). */
    Save create(String name) throws Exception {
        String n = clean(name);
        if (n.isEmpty()) return Save.EMPTY_NAME;
        List<Entry> now = list();
        if (taken(now, n, -1)) return Save.TAKEN_NAME;
        if (full(now)) return Save.FULL;
        int id = newId(now);
        if (!h.lensCreate(id, json(id, n, null))) return Save.REFUSED;
        keep(id);
        return Save.DONE;
    }

    /** New name, same position (108 rename_only). */
    Save rename(Entry e, String name) throws Exception {
        String n = clean(name);
        if (n.isEmpty()) return Save.EMPTY_NAME;
        if (taken(list(), n, e.id)) return Save.TAKEN_NAME;
        return h.lensUpdate(e.id, json(e.id, n, RENAME_ONLY)) ? Save.DONE : Save.REFUSED;
    }

    /** The position where the lens is now, under the same name (108 update_all). */
    boolean update(Entry e) throws Exception {
        if (!h.lensUpdate(e.id, json(e.id, e.name, UPDATE_ALL))) return false;
        keep(e.id);
        return true;
    }

    boolean delete(Entry e) throws Exception {
        if (!h.lensDelete(e.id)) return false;
        store.put(SNAP + e.id, null);
        store.put(NO_AF + e.id, null);
        return true;
    }

    /** After a save the vendor took: Lumen's own read of the same position (LensSnapshot), none when unreadable. */
    private void keep(int id) {
        if (lens == null) return;
        LensSnapshot s = LensSnapshot.read(lens);
        store.put(SNAP + id, s == null ? null : s.encode());
    }

    /** Lumen's own copy of this position, null: none, or one without the zoom or the lens shift (LensSnapshot.whole). */
    private LensSnapshot copy(int id) {
        LensSnapshot s = lens == null ? null : LensSnapshot.decode(store.get(SNAP + id));
        return s != null && s.whole() ? s : null;
    }

    /** Lumen keeps its own whole copy of this position. */
    boolean kept(int id) {
        return copy(id) != null;
    }

    /**
     * The lens stands at this position by the vendor's own word: Lumen reads where that is, so that the next move there needs no
     * autofocus. A read without the zoom or the lens shift changes nothing.
     */
    private void learn(int id) {
        LensSnapshot s = lens == null ? null : LensSnapshot.read(lens);
        if (s != null && s.whole()) store.put(SNAP + id, s.encode());
    }

    /** The option of this position (off by default: the stock recall). */
    boolean noAutofocus(int id) {
        return "1".equals(store.get(NO_AF + id));
    }

    /** The values behind the option, for the log: what the copy knows ("-" = that value could not be read at the save). */
    String copyText(int id) {
        return store.get(SNAP + id);
    }

    /**
     * Turns the option on or off. The vendor's list has no values, so a position that was saved in the system of XGIMI or before
     * Lumen lost its data has no copy: it is read now when the lens stands there, else after the next move to it.
     */
    void noAutofocus(int id, boolean on) {
        store.put(NO_AF + id, on ? "1" : null);
        if (!on || kept(id)) return;
        try {
            if (current() == id) learn(id);
        } catch (Exception e) {
            // not read: the next move there
        }
    }

    /**
     * The move to the stored position {@code id}: the 107 of OK on its row and nothing else, or, with the position's
     * option "restore without autofocus" on and Lumen's whole copy of it, Lumen's own restore (LensSnapshot: the vendor's
     * order without the autofocus). DONE when every part went through, REFUSED otherwise, BUSY (nothing sent) while
     * another move runs or a page has the lens: a 107 answers once the lens stopped and focused, seconds later, and it has
     * the motors until then. With the option on, a position without a whole copy and a restore whose zoom or shift did not
     * arrive are brought by the 107 too (WITH_AUTOFOCUS), so the picture is never left half way. Lumen reads then where the
     * lens stands, and the next move there is its own.
     */
    Recall recall(int id) throws Exception {
        Object move = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.MEMORY, move)) return Recall.BUSY;
        try {
            boolean own = noAutofocus(id);
            LensSnapshot copy = own ? copy(id) : null;
            if (copy != null) {
                LensSnapshot.Outcome o = copy.restore(lens, clock);
                if (o == LensSnapshot.Outcome.DONE) return Recall.DONE;
                if (o == LensSnapshot.Outcome.PICTURE_AWAY) return Recall.REFUSED;
            }
            if (!h.lensApply(id)) return Recall.REFUSED;
            if (!own) return Recall.DONE;
            learn(id);
            return Recall.WITH_AUTOFOCUS;
        } finally {
            GeometryOwner.closed(move);
        }
    }

    // ------------------------------------------------------------------ the wire texts

    /** The vendor's list: v1.2.64 writes count and ids as numbers, v1.3.38 (cJSON from std::to_string) as strings. */
    static List<Entry> parseList(String text) {
        Object o = parse(text);
        if (!(o instanceof Map)) return Collections.emptyList();
        Object mem = ((Map<?, ?>) o).get("memories");
        if (!(mem instanceof List)) return Collections.emptyList();
        List<Entry> out = new ArrayList<>();
        for (Object x : (List<?>) mem) {
            if (!(x instanceof Map)) continue;
            int i = idOf(((Map<?, ?>) x).get("id"));
            Object name = ((Map<?, ?>) x).get("name");
            if (i < LensMemoryHal.ID_MIN || i > LensMemoryHal.ID_MAX) continue;    // Lumen could not send it back
            out.add(new Entry(i, name instanceof String ? (String) name : ""));
        }
        return out;
    }

    /** An id as a JSON number or a string of digits, else -1. */
    static int idOf(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (!(o instanceof String) || !((String) o).matches("-?[0-9]{1,9}")) return -1;
        return Integer.parseInt((String) o);
    }

    private static Object parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            return MenuJson.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Stock getLensMemoryNewId: the largest id + 1, 1 for an empty list. */
    static int newId(List<Entry> list) {
        int max = 0;
        for (Entry e : list) max = Math.max(max, e.id);
        return max + 1;
    }

    /** No place for one more position: the vendor's six slots are taken, or no id is left to send. */
    static boolean full(List<Entry> list) {
        return list.size() >= LensMemoryHal.SLOTS || newId(list) > LensMemoryHal.ID_MAX;
    }

    static boolean taken(List<Entry> list, String name, int except) {
        for (Entry e : list) if (e.id != except && e.name.equals(name)) return true;
        return false;
    }

    /**
     * The name as it is stored: trimmed, no control characters, no quote or backslash (v1.2.64 writes the name into its
     * list text unescaped, so one quote would make the whole list unreadable), at most NAME_MAX chars.
     */
    static String clean(String name) {
        if (name == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : name.trim().toCharArray()) if (c >= ' ' && c != 0x7f && c != '"' && c != '\\') b.append(c);
        String s = b.toString().trim();
        return s.length() > LensMemoryHal.NAME_MAX ? s.substring(0, LensMemoryHal.NAME_MAX).trim() : s;
    }

    /** The stock MemoriesDTO as Gson writes it: {"id":1,"name":"...","option":"..."}, option left out when null. */
    static String json(int id, String name, String option) {
        StringBuilder b = new StringBuilder("{\"id\":").append(id).append(",\"name\":");
        quote(b, name);
        if (option != null) {
            b.append(",\"option\":");
            quote(b, option);
        }
        return b.append('}').toString();
    }

    private static void quote(StringBuilder b, String s) {
        b.append('"');
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < ' ') b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        b.append('"');
    }
}
