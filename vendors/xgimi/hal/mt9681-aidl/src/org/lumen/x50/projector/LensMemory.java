// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.MenuJson;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The stock lens memory list of the X50 Ultra and Ultra Max (newsettings DataRepository / DataViewModel), plain Java over
 * {@link LensMemoryHal} on the page's HAL thread (host-tested, test/GeometryTest). Save = 109 with the next id (the
 * largest id + 1, 1 for an empty list, stock getLensMemoryNewId) and a name the user typed (stock refuses an empty or a
 * taken name); rename = 108 rename_only; save here again = 108 update_all; delete = 110; OK on a position = 107: the
 * vendor moves zoom and lens shift back and puts back what it stored with them (keystone corners, light level, iris)
 * and focuses by itself (libxgimi NimbleOpt_Process, gsi-stock analysis). The same list serves the
 * network API without the page (X50Features as ProjectorFeatures.LensPositions): one move at a time, whoever asks.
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

    /** The answer of a move to a stored position. */
    enum Recall { DONE, BUSY, REFUSED }

    static final String RENAME_ONLY = "rename_only", UPDATE_ALL = "update_all";

    /**
     * A 107 is out (it answers once the lens stopped and focused, seconds later): the page's and the network API's
     * moves share it, so two moves never overlap, whatever object or thread sends them.
     */
    private static final AtomicBoolean MOVING = new AtomicBoolean();

    private final LensMemoryHal h;

    LensMemory(LensMemoryHal h) {
        this.h = h;
    }

    /** A move to a stored position runs now (any thread). */
    static boolean moving() {
        return MOVING.get();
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
        return h.lensCreate(id, json(id, n, null)) ? Save.DONE : Save.REFUSED;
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
        return h.lensUpdate(e.id, json(e.id, e.name, UPDATE_ALL));
    }

    boolean delete(Entry e) throws Exception {
        return h.lensDelete(e.id);
    }

    /** OK on a position: the vendor moves the lens there (107); false, nothing sent, while another move runs. */
    boolean apply(Entry e) throws Exception {
        return recall(e.id) == Recall.DONE;
    }

    /**
     * The move to the stored position {@code id}, the 107 of OK on its row and nothing else: DONE when the vendor
     * answered true, REFUSED when it answered false, BUSY (nothing sent) while another move runs.
     */
    Recall recall(int id) throws Exception {
        if (!MOVING.compareAndSet(false, true)) return Recall.BUSY;
        try {
            return h.lensApply(id) ? Recall.DONE : Recall.REFUSED;
        } finally {
            MOVING.set(false);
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
