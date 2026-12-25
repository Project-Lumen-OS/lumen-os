// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The picture values of every input (a TITAN user on AVS, 2026-11-30: "copy calibration settings across all inputs
 * for the same picture mode"; rule 2.0: a user wish is an option, off = stock).
 *
 * <p>Stock keeps every picture value the user sets per input, picture mode and signal type: the vendor's user store
 * (/data/xgimidisp.db, table disp_settings, owner key window-input-mode-video_type) on every XGIMI line Lumen runs on
 * (xgimipq.db settings_field_info of Z9X, RS 20, HB, X50, TITAN, RS30, MIRA; the live Z9X store). Only the light
 * level, the lens mode, the iris, the HDR screen size and gain and, on some models, Ultra 120 Hz are one value for
 * every input; stock has no menu to copy between inputs. The vendor stores a value for the input, picture mode and
 * signal type on screen only, so a copy is written with the vendor's own setters (this adapter's
 * {@link ProjectorFeatures#set}, the same path as a press in the menu) the next time another input shows that
 * picture mode and signal type ({@link #check}). SDR, HDR10, HLG, Dolby Vision and the others stay apart, as in
 * stock.
 *
 * <p>Copied: the rows of {@link #VALUES} and the levels of {@link #LEVELS} the model's profile has and the picture page
 * shows now. Never copied: the light level and Boost, the iris, the HDR and Dolby Vision screen size and gain, the
 * style filter, rainbow reduction (one value for every input in stock), the picture mode itself, the automatic mode
 * switch (it changes the mode while the values are written), Ultra 120 Hz (output timing), 3D, aspect ratio and the
 * HDMI rows, and nothing of the factory calibration: the adapters have no such call.
 *
 * <p>Three user actions: {@link #copy} (this input's values of the mode and signal type on screen go to every other
 * input, with a question in the menu), {@link #undo} (every input that took the copy gets back the values it had
 * before) and {@link #setSame} (Same settings on all inputs: a copy now, then every change of a copied value is
 * shared the same way). The yes to the switch is for the rows that the menu has then: one that a later release adds is shared
 * once the user changes it, never because of another one ({@link #goesAlong}). Plain Java on the main thread, the adapter
 * answers there too. With no copy stored and the switch off nothing reads or writes anything: stock.
 *
 * <p>A fourth, Copy into Game ({@link #copyToGame}, AVS TITAN 2026-12-15: the Filmmaker look in game mode): the
 * vendor runs its low latency game processing only in its own game picture (libxgimi PQCfg game=1 of picture 4 only,
 * libporting PlatformPicture::setPqMode m_bGameModeEnable), so another picture mode in game mode leaves it. The values
 * of the mode on screen go into the game picture instead, for this signal type on every input, with the same setters
 * as a press while that game picture is on screen (game mode on: {@link PictureNow#GAME}). The rows that
 * add frames of delay and the dynamic black (it dims the light source) are left out, the picture mode is never
 * written, Undo copy gives every game picture back what it had.
 */
public final class InputCopy {

    /** The vendor's input of the picture on screen ({@link ProjectorFeatures#readInput}); null: not read. */
    public interface Source {
        void read(Consumer<Integer> onMain);
    }

    /** Where the copies live (the app's own preferences): one text, empty when nothing is stored. */
    public interface Store {
        String load();

        void save(String text);
    }

    /** What an action did. */
    public enum Outcome { DONE, LOCKED, FAILED, NONE }

    /** The outcome of an action, the picture mode and signal type it was for, and how many values were written. */
    public static final class Done {
        public final Outcome outcome;
        /** The stock note of a locked picture page (LOCKED), else null. */
        public final ProjectorFeatures.Note note;
        public final String mode;
        public final HdrFormat format;
        public final int written;

        Done(Outcome outcome, ProjectorFeatures.Note note, String mode, HdrFormat format, int written) {
            this.outcome = outcome;
            this.note = note;
            this.mode = mode;
            this.format = format;
            this.written = written;
        }

        @Override public String toString() { return outcome + " " + mode + "|" + format + " written " + written; }
    }

    /**
     * The single value rows, in the order they are written: the vendor links some of them (xgimipq.db
     * settings_t_chain: the HDR tone mapping sets the AI contrast, the dynamic black switch its level), so the one a
     * link moves comes after the one that moves it, the colour temperature before its white balance, the gamma curve
     * before its value.
     */
    public static final FeatureId[] VALUES = {
            FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS,
            FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP,
            FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN,
            FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET,
            FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST,
            FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING, FeatureId.PICTURE_NOISE,
            FeatureId.PICTURE_SUPER_RES};

    /**
     * Rows with one value per level: {the level choice, its sliders}. The 11 point white balance per grey level and
     * the colour correction per colour; the choice is the page's own state (it picks what the sliders show), never a
     * value of its own, and it is back on its level after every pass.
     */
    public static final FeatureId[][] LEVELS = {
            {FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
                    FeatureId.PICTURE_WB11_BLUE},
            {FeatureId.PICTURE_CC_COLOR, FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION,
                    FeatureId.PICTURE_CC_LIGHTNESS}};

    /** The stock resets of this mode's values: with the switch on, every value is shared again after one. */
    public static final Set<FeatureId> RESETS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_RESET, FeatureId.PICTURE_PRO_RESET,
            FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET,
            FeatureId.PICTURE_DB_RESET));

    /**
     * The rows Copy into Game leaves out: the ones that add frames of delay (closed while the game mode runs,
     * {@link PictureSettingsRule#GAME_LATENCY}) and the dynamic black, which dims the light source itself.
     */
    public static final Set<FeatureId> NOT_INTO_GAME;

    static {
        EnumSet<FeatureId> s = EnumSet.copyOf(PictureSettingsRule.GAME_LATENCY);
        s.addAll(EnumSet.of(FeatureId.PICTURE_DB_SWITCH,
                FeatureId.PICTURE_DB_LEVEL, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING));
        NOT_INTO_GAME = Collections.unmodifiableSet(s);
    }

    /**
     * What every release with the switch could share. The professional rows came into the menu of some projectors after it, so a text
     * without {@link Stored#asked} that knows none of them is from a release where the yes was not for them.
     */
    private static final Set<FeatureId> FROM_THE_START = Collections.unmodifiableSet(EnumSet.of(FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST,
            FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_SUPER_RES));

    /** The text version of the store. */
    static final String VERSION = "inputs 1";

    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final Source source;
    private final Store store;
    private Stored stored;
    private boolean busy;
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();

    /** The adapter's own input read ({@link ProjectorFeatures#readInput}). */
    public InputCopy(ProjectorFeatures dev, MenuProfile profile, Store store) { this(dev, profile, dev::readInput, store); }

    public InputCopy(ProjectorFeatures dev, MenuProfile profile, Source source, Store store) {
        this.dev = dev;
        this.profile = profile;
        this.source = source;
        this.store = store;
    }

    // ================================================================== what the menu shows

    /** Same settings on all inputs is on (any thread). */
    public boolean same() { return shown().same; }

    /** A copy or the switch is stored: only then does anything read the device ({@link #check}). */
    public boolean active() {
        Stored s = stored();
        return s.same || !s.entries.isEmpty();
    }

    /** A copy of the picture mode and signal type of {@code now} can be undone (any thread). */
    public boolean canUndo(MenuState now) {
        String k = key(now);
        return k != null && shown().undo.contains(k);
    }

    /** Copy into Game is offered: the mode and signal type on screen were read and the mode is not the game picture. */
    public boolean canGame(MenuState now) {
        return key(now) != null && !PictureNow.GAME.equals(now.get(FeatureId.PICTURE_MODE));
    }

    /**
     * The key of a state: the picture mode token and the signal format. Null when either was not read, for a mode that no
     * list names (two of them would share one key), and for the game picture where the vendor keeps no values of the user
     * for it (a profile without Copy into Game).
     */
    public String key(MenuState st) {
        if (st == null) return null;
        String mode = st.get(FeatureId.PICTURE_MODE);
        HdrFormat f = st.format();
        if (mode == null || f == null || PictureNow.OTHER.equals(mode)) return null;
        if (PictureNow.GAME.equals(mode) && !profile.has(FeatureId.PICTURE_INPUTS_GAME)) return null;
        return mode + "|" + f.name();
    }

    // ================================================================== the user's actions

    /** Copy to all inputs: this input's values of the mode and signal type on screen go to every other input. */
    public void copy(Consumer<Done> done) { serial(() -> doCopy(false, done)); }

    /**
     * Copy into Game: the values of the mode and signal type on screen, without {@link #NOT_INTO_GAME}, become the game
     * picture's for this signal type on every input; each game picture takes them the next time it is on screen
     * ({@link #check}), Undo copy there gives it back what it had. Nothing is written now.
     */
    public void copyToGame(Consumer<Done> done) { serial(() -> doGame(done)); }

    /** A write of {@code f} changes a value that the inputs share. */
    public static boolean shares(FeatureId f) { return f != null && (indexOf(VALUES, f) >= 0 || RESETS.contains(f) || levelGroup(f) >= 0); }

    /** Undo the last copy of the mode and signal type on screen; Same settings on all inputs goes off with it. */
    public void undo(Consumer<Done> done) { serial(() -> doUndo(done)); }

    /** Same settings on all inputs: on = a copy now ({@link #copy}), then every change is shared; off = stock again. */
    public void setSame(boolean on, Consumer<Done> done) {
        if (!on) {
            stored().same = false;
            save();
            done.accept(new Done(Outcome.DONE, null, null, null, 0));
            return;
        }
        serial(() -> doCopy(true, done));
    }

    /**
     * A write the user made in the menu, with its read-back ({@code f} a copied row or a reset): with the switch on,
     * every value of the row's mode and signal type that changed is shared with the other inputs, as far as it {@link #goesAlong}.
     */
    public void afterWrite(FeatureId f, MenuState after) {
        if (!stored().same || after == null || !shares(f)) return;
        boolean reset = RESETS.contains(f);
        int group = levelGroup(f);
        serial(() -> source.read(input -> {
            Here h = here(input, after);
            if (h == null || lockOf(after) != null) { finish(); return; }
            Entry e = stored().entries.get(h.key);
            String level = group < 0 ? null : after.get(LEVELS[group][0]), own = group < 0 ? f.id : f.id + "@" + level;
            Consumer<Map<String, String>> go = vals -> {
                vals.keySet().removeIf(k -> !k.equals(own) && !goesAlong(f, k, e));
                share(h, vals);
                finish();
            };
            if (e == null || reset) {                       // a new mode or a reset: the whole set of values once
                capture(h, go);
                return;
            }
            Map<String, String> vals = singles(after);      // a write can move other values (the stock links)
            if (level != null && shown(after, f)) vals.put(own, after.get(f));
            go.accept(vals);
        }));
    }

    /**
     * The value {@code k} is shared because of a write of {@code f}: the yes to the switch was for its row, the inputs share it already,
     * or {@code f} is the reset of its page. The reset of the whole picture mode is not: it says nothing about rows that were not asked for.
     */
    private boolean goesAlong(FeatureId f, String k, Entry e) {
        String row = k.split("@", 2)[0];
        if (stored().asked.contains(row) || e != null && e.vals.containsKey(k)) return true;
        if (f == FeatureId.PICTURE_PRO_RESET) return !FROM_THE_START.contains(FeatureId.of(row));
        return RESETS.contains(f) && f != FeatureId.PICTURE_RESET && row.startsWith(f.id.substring(0, f.id.lastIndexOf('.') + 1));
    }

    /**
     * The input on screen takes what it still has to take for its mode and signal type (a copy, a shared change, the
     * values an undo puts back). Called when the menu opens, after a picture mode change and on the vendor's input,
     * signal and picture mode events. Nothing stored: nothing read.
     */
    public void check(Consumer<Done> done) {
        if (!active()) { done.accept(new Done(Outcome.NONE, null, null, null, 0)); return; }
        serial(() -> readHere(h -> {
            if (h == null) { end(done, Outcome.FAILED, null, null, 0); return; }
            Entry e = stored().entries.get(h.key);
            Map<String, String> back = e == null ? null : e.back.get(h.input);
            Map<String, String> need = e == null ? Collections.emptyMap() : e.need(h.input);
            if (back == null && need.isEmpty()) { end(done, Outcome.NONE, h, null, 0); return; }
            ProjectorFeatures.Note lock = lockOf(h.st);
            if (lock != null) { end(done, Outcome.LOCKED, h, lock, 0); return; }   // later, when the page is open
            capture(h, cur -> {
                if (back == null && e.undo > 0) {                          // what Undo gives back: each value as it was before it was taken first
                    Map<String, String> before = e.before.computeIfAbsent(h.input, i -> new LinkedHashMap<>());
                    for (String k : need.keySet()) if (cur.containsKey(k)) before.putIfAbsent(k, cur.get(k));
                }
                Map<String, String> want = new LinkedHashMap<>();
                if (back != null) want.putAll(back);
                want.putAll(need);
                write(h, cur, want, n -> {
                    e.back.remove(h.input);
                    if (!e.vals.isEmpty()) e.taken.put(h.input, e.ver);
                    if (e.empty()) stored().entries.remove(h.key);
                    save();
                    end(done, Outcome.DONE, h, null, n);
                });
            });
        }));
    }

    private void doCopy(boolean turnOn, Consumer<Done> done) {
        readHere(h -> {
            if (h == null) { end(done, Outcome.FAILED, null, null, 0); return; }
            ProjectorFeatures.Note lock = lockOf(h.st);
            if (lock != null) { end(done, Outcome.LOCKED, h, lock, 0); return; }
            capture(h, vals -> {
                if (vals.isEmpty()) { end(done, Outcome.FAILED, h, null, 0); return; }
                Entry old = stored().entries.get(h.key);
                Entry e = new Entry();
                e.ver = (old == null ? 0 : old.ver) + 1;
                for (Map.Entry<String, String> v : vals.entrySet()) e.put(v.getKey(), v.getValue());
                e.taken.put(h.input, e.ver);
                e.undo = e.ver;
                stored().entries.put(h.key, e);
                if (turnOn) {
                    stored().same = true;
                    stored().asked = rows(EnumSet.allOf(FeatureId.class));
                }
                save();
                end(done, Outcome.DONE, h, null, vals.size());
            });
        });
    }

    private void doGame(Consumer<Done> done) {
        readHere(h -> {
            if (h == null) { end(done, Outcome.FAILED, null, null, 0); return; }
            if (!canGame(h.st)) { end(done, Outcome.NONE, h, null, 0); return; }   // the game picture itself
            ProjectorFeatures.Note lock = lockOf(h.st);
            if (lock != null) { end(done, Outcome.LOCKED, h, lock, 0); return; }   // AI, Performance: the stock note
            capture(h, vals -> {
                vals.keySet().removeIf(k -> NOT_INTO_GAME.contains(FeatureId.of(k.split("@", 2)[0])));
                if (vals.isEmpty()) { end(done, Outcome.FAILED, h, null, 0); return; }
                String key = PictureNow.GAME + "|" + h.st.format().name();
                Entry old = stored().entries.get(key);
                Entry e = new Entry();
                e.ver = (old == null ? 0 : old.ver) + 1;
                for (Map.Entry<String, String> v : vals.entrySet()) e.put(v.getKey(), v.getValue());
                e.undo = e.ver;                              // no game picture has it yet, this input's neither
                stored().entries.put(key, e);
                save();
                end(done, Outcome.DONE, h, null, vals.size());
            });
        });
    }

    private void doUndo(Consumer<Done> done) {
        readHere(h -> {
            if (h == null) { end(done, Outcome.FAILED, null, null, 0); return; }
            Entry e = stored().entries.get(h.key);
            if (e == null || e.undo == 0) { end(done, Outcome.NONE, h, null, 0); return; }
            Entry back = new Entry();                       // only the values to put back remain
            back.ver = e.ver;
            back.back.putAll(e.before);
            for (Map.Entry<Integer, Map<String, String>> b : e.back.entrySet()) back.back.putIfAbsent(b.getKey(), b.getValue());
            if (back.empty()) stored().entries.remove(h.key);
            else stored().entries.put(h.key, back);
            stored().same = false;                           // the switch would share the copy again
            save();
            Map<String, String> mine = back.back.get(h.input);
            if (mine == null) { end(done, Outcome.DONE, h, null, 0); return; }
            capture(h, cur -> write(h, cur, mine, n -> {     // the input on screen gets its values back now
                back.back.remove(h.input);
                if (back.empty()) stored().entries.remove(h.key);
                save();
                end(done, Outcome.DONE, h, null, n);
            }));
        });
    }

    /** {@code vals} of the input on screen become the shared values; the other inputs take what changed. */
    private void share(Here h, Map<String, String> vals) {
        Entry e = stored().entries.get(h.key);
        if (e == null) e = new Entry();
        boolean changed = false;
        for (Map.Entry<String, String> v : vals.entrySet()) {
            if (v.getValue().equals(e.vals.get(v.getKey()))) continue;
            if (!changed) { e.ver++; changed = true; }
            e.put(v.getKey(), v.getValue());
        }
        if (!changed) return;
        e.taken.put(h.input, e.ver);
        stored().entries.put(h.key, e);
        save();
    }

    // ================================================================== device passes

    /** The picture page as it is now: every copied value it shows, the levels read one by one. */
    private void capture(Here h, Consumer<Map<String, String>> cb) {
        Map<String, String> out = singles(h.st);
        sweep(h.st, 0, out, cb);
    }

    private Map<String, String> singles(MenuState st) {
        Map<String, String> out = new LinkedHashMap<>();
        for (FeatureId f : VALUES) if (inProfile(f) && shown(st, f)) out.put(f.id, st.get(f).trim());
        return out;
    }

    private void sweep(MenuState st, int group, Map<String, String> out, Consumer<Map<String, String>> cb) {
        if (group >= LEVELS.length) { cb.accept(out); return; }
        FeatureId[] g = LEVELS[group];
        FeatureId choice = g[0];
        List<String> levels = profile.options(choice);
        if (!inProfile(choice) || !shown(st, choice) || levels.isEmpty()) { sweep(st, group + 1, out, cb); return; }
        String home = st.get(choice);
        step(levels, 0, choice, (level, after) -> {
            for (int i = 1; i < g.length; i++) {
                if (inProfile(g[i]) && shown(after, g[i])) out.put(g[i].id + "@" + level, after.get(g[i]).trim());
            }
        }, () -> dev.set(choice, home, r -> sweep(st, group + 1, out, cb)));
    }

    private interface AtLevel { void at(String level, MenuState after); }

    /** Each level of {@code levels} chosen in turn, {@code at} with its read-back, then {@code end}. */
    private void step(List<String> levels, int i, FeatureId choice, AtLevel at, Runnable end) {
        if (i >= levels.size()) { end.run(); return; }
        String level = levels.get(i);
        dev.set(choice, level, r -> {
            if (r != null && r.kind == ResultKind.DONE && r.after != null && level.equals(r.after.get(choice))) {
                at.at(level, r.after);
            }
            step(levels, i + 1, choice, at, end);
        });
    }

    /**
     * Writes {@code want} where it differs from {@code cur} (the input's values now) with the adapter's own setter, in
     * the order of {@link #VALUES}, then the levels; a row stock refuses or asks about now is left as it is.
     * {@code done} gets the number of values the device took.
     */
    private void write(Here h, Map<String, String> cur, Map<String, String> want, Consumer<Integer> done) {
        List<String[]> singles = new ArrayList<>();
        for (FeatureId f : VALUES) {
            String v = want.get(f.id);
            if (v != null && !v.equals(cur.get(f.id))) singles.add(new String[]{f.id, v});
        }
        int[] n = {0};
        writeSingles(h.st, singles, 0, n, () -> writeLevels(h.st, cur, want, 0, n, () -> again(want, n, done)));
    }

    /**
     * One more pass over the single values a vendor link moved after they were written (the colour temperature puts
     * its white balance back, the tone mapping its AI contrast): each is written once more, then left as stock has it.
     */
    private void again(Map<String, String> want, int[] n, Consumer<Integer> done) {
        dev.read(st -> {
            List<String[]> todo = new ArrayList<>();
            for (FeatureId f : VALUES) {
                String v = want.get(f.id);
                if (v != null && st != null && shown(st, f) && !v.equals(st.get(f).trim())) todo.add(new String[]{f.id, v});
            }
            if (todo.isEmpty() || st == null) { done.accept(n[0]); return; }
            writeSingles(st, todo, 0, new int[1], () -> done.accept(n[0]));
        });
    }

    private void writeSingles(MenuState st, List<String[]> todo, int i, int[] n, Runnable end) {
        if (i >= todo.size()) { end.run(); return; }
        FeatureId f = FeatureId.of(todo.get(i)[0]);
        String v = todo.get(i)[1];
        if (!allowed(f, v, st)) { writeSingles(st, todo, i + 1, n, end); return; }
        dev.set(f, v, r -> {
            if (r != null && r.kind == ResultKind.DONE) n[0]++;
            writeSingles(st, todo, i + 1, n, end);
        });
    }

    private void writeLevels(MenuState st, Map<String, String> cur, Map<String, String> want, int group, int[] n,
                             Runnable end) {
        if (group >= LEVELS.length) { end.run(); return; }
        FeatureId[] g = LEVELS[group];
        FeatureId choice = g[0];
        List<String> levels = new ArrayList<>();
        for (String level : profile.options(choice)) {
            for (int i = 1; i < g.length; i++) {
                String k = g[i].id + "@" + level, v = want.get(k);
                if (v != null && !v.equals(cur.get(k))) { levels.add(level); break; }
            }
        }
        String home = st.get(choice);
        if (levels.isEmpty() || home == null || !inProfile(choice)) { writeLevels(st, cur, want, group + 1, n, end); return; }
        writeLevel(g, levels, 0, cur, want, n, () -> dev.set(choice, home, r -> writeLevels(st, cur, want, group + 1, n, end)));
    }

    private void writeLevel(FeatureId[] g, List<String> levels, int i, Map<String, String> cur, Map<String, String> want,
                            int[] n, Runnable end) {
        if (i >= levels.size()) { end.run(); return; }
        String level = levels.get(i);
        dev.set(g[0], level, r -> {
            if (r == null || r.kind != ResultKind.DONE || r.after == null || !level.equals(r.after.get(g[0]))) {
                writeLevel(g, levels, i + 1, cur, want, n, end);    // the level did not come up: left as it is
                return;
            }
            List<String[]> todo = new ArrayList<>();
            for (int s = 1; s < g.length; s++) {
                String k = g[s].id + "@" + level, v = want.get(k);
                if (v != null && !v.equals(cur.get(k))) todo.add(new String[]{g[s].id, v});
            }
            writeSingles(r.after, todo, 0, n, () -> writeLevel(g, levels, i + 1, cur, want, n, end));
        });
    }

    /** Stock allows this write now without a question (the adapter's own rules, as for a press). */
    private boolean allowed(FeatureId f, String v, MenuState st) {
        try {
            return dev.blocked(f, v, st) == null && dev.confirm(f, v, st) == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The stock note while the picture page is closed (AI and Performance modes, a running game), else null. */
    private ProjectorFeatures.Note lockOf(MenuState st) {
        FeatureId probe = null;
        for (FeatureId f : VALUES) if (inProfile(f) && st.get(f) != null) { probe = f; break; }
        if (probe == null) return null;
        ProjectorFeatures.Note n = dev.locked(probe, st);
        return n != null ? n : dev.blocked(probe, null, st);
    }

    // ================================================================== helpers

    private void readHere(Consumer<Here> cb) {
        source.read(input -> {
            if (input == null || input < 0 || !dev.ready()) { cb.accept(null); return; }
            dev.read(st -> cb.accept(here(input, st)));
        });
    }

    private Here here(Integer input, MenuState st) {
        String k = key(st);
        return input == null || input < 0 || k == null ? null : new Here(input, st, k);
    }

    private boolean inProfile(FeatureId f) {
        if (f.parent == FeatureId.PICTURE_PQ) return profile.has(FeatureId.PICTURE_PQ) && profile.items(FeatureId.PICTURE_PQ).contains(f.item);
        return profile.has(f);
    }

    private static boolean shown(MenuState st, FeatureId f) {
        return st != null && st.get(f) != null && !st.hidden(f) && !st.disabled(f);
    }

    private static int indexOf(FeatureId[] a, FeatureId f) {
        for (int i = 0; i < a.length; i++) if (a[i] == f) return i;
        return -1;
    }

    /** The level group whose slider {@code f} is, else -1 (the level choice itself is no value). */
    static int levelGroup(FeatureId f) {
        for (int g = 0; g < LEVELS.length; g++) for (int i = 1; i < LEVELS[g].length; i++) if (LEVELS[g][i] == f) return g;
        return -1;
    }

    private void end(Consumer<Done> done, Outcome o, Here h, ProjectorFeatures.Note note, int n) {
        String mode = h == null ? null : h.st.get(FeatureId.PICTURE_MODE);
        HdrFormat f = h == null ? null : h.st.format();
        try {
            done.accept(new Done(o, note, mode, f, n));
        } finally {
            finish();
        }
    }

    /** One pass at a time: a press while another pass runs waits for it. */
    private void serial(Runnable r) {
        if (busy) { queue.add(r); return; }
        busy = true;
        r.run();
    }

    private void finish() {
        Runnable next = queue.poll();
        if (next != null) next.run();
        else busy = false;
    }

    private Stored stored() {
        if (stored == null) {
            Stored s = Stored.parse(store.load());
            if (s.asked == null) s.asked = rows(s.knowsProfessional() ? EnumSet.allOf(FeatureId.class) : FROM_THE_START);
            stored = s;
        }
        return stored;
    }

    /** The rows of the menu that a copy takes, those of {@code of}. */
    private Set<String> rows(Set<FeatureId> of) {
        Set<String> out = new LinkedHashSet<>();
        for (FeatureId f : VALUES) if (of.contains(f) && inProfile(f)) out.add(f.id);
        for (FeatureId[] g : LEVELS) for (int i = 1; i < g.length; i++) if (of.contains(g[i]) && inProfile(g[i])) out.add(g[i].id);
        return out;
    }

    private void save() {
        shown = new Shown(stored());
        store.save(stored().text());
    }

    /** What the menu shows of the stored copies. It is read on another thread than the one that changes them. */
    private static final class Shown {
        final boolean same;
        final Set<String> undo = new HashSet<>();

        Shown(Stored s) {
            same = s.same;
            for (Map.Entry<String, Entry> e : s.entries.entrySet()) if (e.getValue().undo > 0) undo.add(e.getKey());
        }
    }

    private volatile Shown shown;

    private Shown shown() {
        Shown s = shown;
        if (s == null) shown = s = new Shown(Stored.parse(store.load()));
        return s;
    }

    /** The input, its state and key. */
    private static final class Here {
        final int input;
        final MenuState st;
        final String key;

        Here(int input, MenuState st, String key) {
            this.input = input;
            this.st = st;
            this.key = key;
        }
    }

    // ================================================================== what is stored

    /** One picture mode and signal type: its shared values, what each input took, what Undo gives back. */
    static final class Entry {
        /** The newest version of a value in it. */
        int ver;
        /** The version of the copy Undo belongs to, 0: no copy to undo. */
        int undo;
        final Map<String, String> vals = new LinkedHashMap<>();
        final Map<String, Integer> vers = new LinkedHashMap<>();
        final Map<Integer, Integer> taken = new TreeMap<>();
        /** The values an input had before it took the copy (Undo gives them back). */
        final Map<Integer, Map<String, String>> before = new TreeMap<>();
        /** The values Undo gives back to an input the next time it shows this mode. */
        final Map<Integer, Map<String, String>> back = new TreeMap<>();

        void put(String k, String v) {
            vals.put(k, v);
            vers.put(k, ver);
        }

        int took(int input) {
            Integer t = taken.get(input);
            return t == null ? 0 : t;
        }

        /** The values {@code input} has not taken yet. */
        Map<String, String> need(int input) {
            int t = took(input);
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, String> v : vals.entrySet()) {
                Integer at = vers.get(v.getKey());
                if (at != null && at > t) out.put(v.getKey(), v.getValue());
            }
            return out;
        }

        boolean empty() { return vals.isEmpty() && back.isEmpty(); }
    }

    /** The switch and every entry, as one text (tab separated lines; values are tokens and numbers). */
    static final class Stored {
        boolean same;
        /** The rows that the yes to the switch was for; null in a text of a release that did not write them down. */
        Set<String> asked;
        final Map<String, Entry> entries = new TreeMap<>();

        /** An input has shared a row that was not in every menu {@link #FROM_THE_START}. */
        boolean knowsProfessional() {
            for (Entry e : entries.values()) {
                for (String k : e.vals.keySet()) if (!FROM_THE_START.contains(FeatureId.of(k.split("@", 2)[0]))) return true;
            }
            return false;
        }

        String text() {
            if (!same && entries.isEmpty()) return "";
            StringBuilder b = new StringBuilder(VERSION).append('\n');
            if (same) b.append("same\n");
            if (same && asked != null) b.append("asked\t").append(String.join("\t", asked)).append('\n');
            for (Map.Entry<String, Entry> me : entries.entrySet()) {
                Entry e = me.getValue();
                b.append("entry\t").append(me.getKey()).append('\t').append(e.ver).append('\t').append(e.undo).append('\n');
                for (Map.Entry<String, String> v : e.vals.entrySet()) {
                    b.append("val\t").append(v.getKey()).append('\t').append(e.vers.get(v.getKey())).append('\t')
                            .append(v.getValue()).append('\n');
                }
                for (Map.Entry<Integer, Integer> t : e.taken.entrySet()) {
                    b.append("taken\t").append(t.getKey()).append('\t').append(t.getValue()).append('\n');
                }
                values(b, "before", e.before);
                values(b, "back", e.back);
            }
            return b.toString();
        }

        private static void values(StringBuilder b, String tag, Map<Integer, Map<String, String>> m) {
            for (Map.Entry<Integer, Map<String, String>> i : m.entrySet()) {
                if (i.getValue().isEmpty()) b.append(tag).append('\t').append(i.getKey()).append('\n');
                for (Map.Entry<String, String> v : i.getValue().entrySet()) {
                    b.append(tag).append('\t').append(i.getKey()).append('\t').append(v.getKey()).append('\t')
                            .append(v.getValue()).append('\n');
                }
            }
        }

        /** The stored text; anything it cannot read gives nothing stored (stock). */
        static Stored parse(String text) {
            Stored s = new Stored();
            if (text == null || text.isEmpty()) return s;
            try {
                String[] lines = text.split("\n");
                if (!VERSION.equals(lines[0])) return new Stored();
                Entry e = null;
                for (int i = 1; i < lines.length; i++) {
                    String[] p = lines[i].split("\t", -1);
                    switch (p[0]) {
                        case "same": s.same = true; break;
                        case "asked": s.asked = new LinkedHashSet<>(Arrays.asList(p).subList(1, p.length)); break;
                        case "entry":
                            e = new Entry();
                            e.ver = Integer.parseInt(p[2]);
                            e.undo = Integer.parseInt(p[3]);
                            s.entries.put(p[1], e);
                            break;
                        case "val":
                            e.vals.put(p[1], p[3]);
                            e.vers.put(p[1], Integer.parseInt(p[2]));
                            break;
                        case "taken": e.taken.put(Integer.parseInt(p[1]), Integer.parseInt(p[2])); break;
                        case "before":
                        case "back": {
                            Map<Integer, Map<String, String>> m = "before".equals(p[0]) ? e.before : e.back;
                            Map<String, String> vs = m.computeIfAbsent(Integer.parseInt(p[1]), k -> new LinkedHashMap<>());
                            if (p.length >= 4) vs.put(p[2], p[3]);
                            break;
                        }
                        default: break;
                    }
                }
                return s;
            } catch (RuntimeException ex) {
                return new Stored();
            }
        }
    }
}
