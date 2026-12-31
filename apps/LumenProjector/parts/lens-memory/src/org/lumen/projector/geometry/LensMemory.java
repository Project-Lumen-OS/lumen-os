// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The list of the stored lens positions as the stock's settings keep it (DataRepository, DataViewModel), plain Java over {@link LensMemoryHal}
 * on the vendor's thread (LensMemoryTest). A new position gets the next id (the largest one + 1, 1 for an empty list, as getLensMemoryNewId of
 * the stock) and a name that the user typed; the stock refuses an empty or a taken one. A rename is an update with rename_only, a save over a
 * position one with update_all. OK on a position lets the vendor move the zoom and the lens shift back, put back what it stored with them
 * (keystone corners, light level, iris) and focus by itself (NimbleOpt_Process of its library). The same list serves the network API without
 * the page ({@link LensRecall}): one move at a time, whoever asks.
 */
public final class LensMemory {
    /** One stored position. */
    public static final class Entry {
        public final int id;
        public final String name;

        public Entry(int id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override public String toString() { return id + ":" + name; }
    }

    /** The answer of a save or a rename. */
    public enum Save { DONE, EMPTY_NAME, TAKEN_NAME, FULL, REFUSED }

    /**
     * The answer of a move to a stored position. WITH_AUTOFOCUS: the position stands, but its option "restore without
     * autofocus" was on and the vendor's own recall had to bring it, which ends in an autofocus.
     */
    public enum Recall { DONE, WITH_AUTOFOCUS, BUSY, REFUSED }

    /**
     * Lumen's own values of each position beside the vendor's list: the position as Lumen read it at the save, or when the
     * vendor had brought the lens there (LensSnapshot text, key {@link #SNAP} + id), and the option "restore without
     * autofocus" (key {@link #NO_AF} + id, "1" = on; absent = off, the stock recall). The app keeps them in its preferences
     * ({@link LensMemoryStore}).
     */
    public interface Store {
        String get(String key);

        /** {@code value} null removes the key. */
        void put(String key, String value);
    }

    /** For the texts of the vendor. It reads a whole number as a Long. */
    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    static final String SNAP = "snap.", NO_AF = "noaf.";
    static final String RENAME_ONLY = "rename_only", UPDATE_ALL = "update_all";

    private final LensMemoryHal h;
    /** The lens of Lumen's own reads and restore, null: no copies are kept, and every recall is the vendor's. */
    private final LensSnapshot.Lens lens;
    private final Store store;
    private LensSnapshot.Clock clock = LensSnapshot.REAL;
    private Consumer<Integer> arrived = iris -> { };

    public LensMemory(LensMemoryHal h, LensSnapshot.Lens lens, Store store) {
        this.h = h;
        this.lens = lens;
        this.store = store;
    }

    /**
     * {@code then} runs after every move that brought the lens to its position, on the thread of the move, also when the vendor did not take all of the rest: the
     * light level, the iris and the corners are other ones now. It hears the iris of Lumen's copy of the position, null when that does not name one.
     */
    public LensMemory arrives(Consumer<Integer> then) {
        arrived = then;
        return this;
    }

    /** The tests' clock of the waits for the motors. */
    void clock(LensSnapshot.Clock c) {
        clock = c;
    }

    /** A move to a stored position runs now (any thread). */
    public static boolean moving() {
        return GeometryOwner.isOpen(GeometryOwner.Tool.MEMORY);
    }

    /** The stored positions in the vendor's order, none for a list that the vendor has never written. It throws when the answer is no list. */
    public List<Entry> list() throws Exception {
        return parseList(h.lensList());
    }

    /**
     * The id the lens stands on now (curID when isAtPosition), else -1. Some firmwares write isAtPosition as one raw
     * byte 0 or 1, which no JSON reader takes: it is read as false or true.
     */
    public int current() throws Exception {
        String t = h.lensStatus();
        return parse(t == null ? null : t.replace("\u0001", "true").replace("\u0000", "false")) instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("isAtPosition")) ? idOf(m.get("curID")) : -1;
    }

    /** Stores the lens position under a new name (stock: the next id). */
    public Save create(String name) throws Exception {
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

    /** New name, same position. */
    public Save rename(Entry e, String name) throws Exception {
        String n = clean(name);
        if (n.isEmpty()) return Save.EMPTY_NAME;
        if (taken(list(), n, e.id)) return Save.TAKEN_NAME;
        return h.lensUpdate(e.id, json(e.id, n, RENAME_ONLY)) ? Save.DONE : Save.REFUSED;
    }

    /** The position where the lens is now, under the same name. */
    public boolean update(Entry e) throws Exception {
        if (!h.lensUpdate(e.id, json(e.id, e.name, UPDATE_ALL))) return false;
        keep(e.id);
        return true;
    }

    public boolean delete(Entry e) throws Exception {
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
    public boolean kept(int id) {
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

    /** Lumen has a lens to move by itself, so a position has the option "restore without autofocus". */
    public boolean hasOwnWay() { return lens != null; }

    /** The option of this position (off by default: the stock recall). */
    public boolean noAutofocus(int id) {
        return lens != null && "1".equals(store.get(NO_AF + id));
    }

    /** The values behind the option, for the log: what the copy knows ("-" = that value could not be read at the save). */
    public String copyText(int id) {
        return store.get(SNAP + id);
    }

    /**
     * Turns the option on or off. The vendor's list has no values, so a position that was saved in the system of XGIMI or before
     * Lumen lost its data has no copy: it is read now when the lens stands there, else after the next move to it.
     */
    public void noAutofocus(int id, boolean on) {
        store.put(NO_AF + id, on ? "1" : null);
        if (!on || kept(id)) return;
        try {
            if (current() == id) learn(id);
        } catch (Exception e) {
            // not read: the next move there
        }
    }

    /** From the page. */
    public Recall recall(int id) throws Exception { return recall(id, () -> true); }

    /**
     * The move to the stored position {@code id}: the vendor's one call of OK on its row, or, with the position's
     * option "restore without autofocus" on and Lumen's whole copy of it, Lumen's own restore (LensSnapshot: the vendor's
     * order without the autofocus). DONE when every part went through, REFUSED otherwise, BUSY (nothing sent) while
     * another move runs or a page has the lens: the vendor answers once the lens stopped and focused, seconds later, and it has
     * the motors until then. With the option on, a position without a whole copy and a restore whose zoom or shift did not
     * arrive are brought by the vendor too (WITH_AUTOFOCUS), so the picture is never left half way. Lumen reads then where the
     * lens stands, and the next move there is its own. {@code may} is asked before each thing that moves; after a no
     * nothing more goes out (REFUSED).
     */
    public Recall recall(int id, BooleanSupplier may) throws Exception {
        Object move = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.MEMORY, move)) return Recall.BUSY;
        try {
            return move(id, may);
        } finally {
            GeometryOwner.closed(move);
        }
    }

    private Recall move(int id, BooleanSupplier may) throws Exception {
        boolean own = noAutofocus(id);
        LensSnapshot copy = own ? copy(id) : null;
        if (copy != null) {
            LensSnapshot.Outcome o = copy.restore(lens, clock, may);
            if (copy.learned() != null) store.put(SNAP + id, copy.learned().encode());
            if (o != LensSnapshot.Outcome.LENS_AWAY) {
                arrivedAt(copy);
                return o == LensSnapshot.Outcome.DONE ? Recall.DONE : Recall.REFUSED;
            }
        }
        h.stopOurs();
        if (!may.getAsBoolean() || !h.lensApply(id)) return Recall.REFUSED;
        arrivedAt(copy(id));
        if (!own) return Recall.DONE;
        learn(id);
        return Recall.WITH_AUTOFOCUS;
    }

    private void arrivedAt(LensSnapshot copy) { arrived.accept(copy == null || copy.iris == LensSnapshot.NONE ? null : copy.iris); }

    // ------------------------------------------------------------------ the wire texts

    /**
     * The vendor's list: some firmwares write count and ids as numbers, others as strings. An answer that is no list is no empty one: the next
     * position would get the number of one that is there, and the vendor keeps both.
     */
    static List<Entry> parseList(String text) {
        if (text == null || text.trim().isEmpty()) return Collections.emptyList();
        Object o = parse(text), mem = o instanceof Map ? ((Map<?, ?>) o).get("memories") : null;
        if (!(mem instanceof List)) {
            if (o instanceof Map && idOf(((Map<?, ?>) o).get("count")) == 0) return Collections.emptyList();
            throw new IllegalStateException("no list of lens positions: " + text);
        }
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
        String n = String.valueOf(o);
        return n.matches("-?[0-9]{1,9}") ? Integer.parseInt(n) : -1;
    }

    private static Object parse(String text) {
        try {
            return GSON.fromJson(text, Object.class);
        } catch (JsonParseException e) {
            return null;
        }
    }

    /** Stock getLensMemoryNewId: the largest id + 1, 1 for an empty list. */
    public static int newId(List<Entry> list) {
        int max = 0;
        for (Entry e : list) max = Math.max(max, e.id);
        return max + 1;
    }

    /** No place for one more position: the vendor's six slots are taken, or no id is left to send. */
    public static boolean full(List<Entry> list) {
        return list.size() >= LensMemoryHal.SLOTS || newId(list) > LensMemoryHal.ID_MAX;
    }

    static boolean taken(List<Entry> list, String name, int except) {
        for (Entry e : list) if (e.id != except && e.name.equals(name)) return true;
        return false;
    }

    /**
     * The name as it is stored: trimmed, no control characters, no quote or backslash (older firmwares write the name into their
     * list text unescaped, so one quote would make the whole list unreadable), at most NAME_MAX chars.
     */
    static String clean(String name) {
        if (name == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : name.trim().toCharArray()) if (c >= ' ' && c != 0x7f && c != '"' && c != '\\') b.append(c);
        String s = b.toString().trim();
        return s.length() > LensMemoryHal.NAME_MAX ? s.substring(0, LensMemoryHal.NAME_MAX).trim() : s;
    }

    /** The stock MemoriesDTO: {"id":1,"name":"...","option":"..."}, option left out when null. An older firmware keeps the name as it stands here, so HTML characters are not escaped. */
    static String json(int id, String name, String option) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("name", name);
        if (option != null) o.addProperty("option", option);
        return o.toString();
    }
}
